package app.darrio.guard

import android.app.Service
import android.content.*
import android.os.*
import go.Seq
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val MAX_CONFIG_BYTES = 4*1024*1024+65536

/**
 * Only this unexported service loads libgojni. The system TUN, the packet gate
 * and the state machine stay in GuardService even during a native crash.
 */
class CoreBridgeService : Service() {
    private val lock=Any()
    private var current:NativeSession?=null
    private var destroyed=false
    private fun release(owner:IBinder)=synchronized(lock){
        if(current?.owner==owner){
            val old=current
            current=null
            old?.close()
        }
    }
    private val bridge=object:ICoreBridge.Stub(){
        override fun begin(owner:IBinder,input:ParcelFileDescriptor,packets:ParcelFileDescriptor?):Boolean {
            return packets.use { pair->
                ParcelFileDescriptor.AutoCloseInputStream(input).use { pipe->
                    if(Binder.getCallingUid()!=android.os.Process.myUid())return false
                    val stream=DataInputStream(pipe)
                    fun readConfig():String {
                        val n=stream.readInt()
                        require(n in 0..MAX_CONFIG_BYTES)
                        return ByteArray(n).also(stream::readFully).toString(Charsets.UTF_8)
                    }
                    try {
                        val probe=readConfig()
                        val route=readConfig()
                        require(probe.isNotEmpty() && stream.read()==-1)
                        require((pair==null)==route.isEmpty())
                        synchronized(lock) {
                            if(destroyed || current!=null)return false
                            val session=NativeSession(owner){release(owner)}
                            current=session
                            try {
                                session.start(this@CoreBridgeService,probe,route,pair)
                                if(!session.running || !owner.isBinderAlive){
                                    release(owner)
                                    false
                                }else true
                            }catch(t:Throwable){
                                release(owner)
                                throw t
                            }
                        }
                    }catch(_:Throwable){
                        // Never send native error text or a node credential through Binder.
                        false
                    }
                }
            }
        }
        override fun running(owner:IBinder)=synchronized(lock){
            Binder.getCallingUid()==android.os.Process.myUid() && current?.owner==owner && current?.running==true
        }
        override fun finish(owner:IBinder){
            if(Binder.getCallingUid()==android.os.Process.myUid())release(owner)
        }
    }
    override fun onBind(intent:Intent):IBinder=bridge
    override fun onDestroy(){
        synchronized(lock){
            destroyed=true
            current?.owner?.let(::release)
        }
        super.onDestroy()
    }
}

private class NativeSession(val owner:IBinder, onLoss:()->Unit):Closeable {
    private val death=IBinder.DeathRecipient { onLoss() }
    private var data:CoreController?=null
    private var health:CoreController?=null
    val running get()=health?.isRunning==true && data?.isRunning!=false
    fun start(ctx:Context,probe:String,route:String,pair:ParcelFileDescriptor?){
        owner.linkToDeath(death,0)
        Seq.setContext(ctx.applicationContext)
        Libv2ray.initCoreEnv(File(ctx.noBackupFilesDir,"core").absolutePath,"")
        val cb=object:CoreCallbackHandler{
            override fun onEmitStatus(code:Long,message:String?)=0L
            override fun startup()=0L
            override fun shutdown()=0L
        }
        // Initialise the loopback-only controller first. The application gate
        // stays closed until both controllers and the exit checks are ready.
        health=Libv2ray.newCoreController(cb).also { it.startLoop(probe,0) }
        if(pair!=null){
            data=Libv2ray.newCoreController(cb).also { it.startLoop(route,pair.fd) }
        }
    }
    override fun close(){
        runCatching { owner.unlinkToDeath(death,0) }
        runCatching { data?.stopLoop() }
        runCatching { health?.stopLoop() }
        data=null
        health=null
    }
}

/** One lease per verification. An old disconnect must never pause a newer node. */
internal class CoreLink(context:Context, private val fault:()->Unit):Closeable,ServiceConnection {
    // Bound blocking Binder calls so a stalled native worker cannot also stall
    // the verification/stop queue. A full executor rejects new calls closed.
    companion object {
        private val calls=ThreadPoolExecutor(0,3,20,TimeUnit.SECONDS,SynchronousQueue(),
            ThreadFactory{job->Thread(job,"darrio-control").apply{isDaemon=true}})
    }
    private fun call(seconds:Long,op:()->Boolean):Boolean {
        val result=try {calls.submit(Callable { op() })} catch(_:RejectedExecutionException){return false}
        return try {result.get(seconds,TimeUnit.SECONDS)}
        catch(_:Exception){result.cancel(true);false}
    }
    private val app=context.applicationContext
    private val ready=CountDownLatch(1)
    private val lease=Binder()
    private val failed=AtomicBoolean()
    private val death=IBinder.DeathRecipient { lost() }
    private var bound=false
    @Volatile private var closed=false
    @Volatile private var bridge:ICoreBridge?=null
    @Volatile private var started=false
    val alive get()=started && !closed && !failed.get() && bridge?.asBinder()?.isBinderAlive==true
    fun responsive()=alive && call(4){bridge?.running(lease)==true}
    private fun lost(){
        if(!closed && failed.compareAndSet(false,true)){
            ready.countDown()
            fault()
        }
    }
    override fun onServiceConnected(name:ComponentName,binder:IBinder){
        if(closed || failed.get() || ready.count==0L)return
        try{
            binder.linkToDeath(death,0)
            bridge=ICoreBridge.Stub.asInterface(binder)
            if(closed)runCatching{binder.unlinkToDeath(death,0)}
            ready.countDown()
        }catch(_:RemoteException){lost()}
    }
    override fun onServiceDisconnected(name:ComponentName)=lost()
    override fun onBindingDied(name:ComponentName)=lost()
    override fun onNullBinding(name:ComponentName)=lost()

    @Synchronized fun start(probe:String,route:String,fd:Int?) {
        check(Looper.myLooper()!=Looper.getMainLooper())
        check(!closed && !bound)
        val payload=listOf(probe.toByteArray(),route.toByteArray())
        demand(payload.all{it.size<=MAX_CONFIG_BYTES},"节点配置过大")
        bound=app.bindService(Intent(app,CoreBridgeService::class.java),this,Context.BIND_AUTO_CREATE)
        demand(bound && ready.await(15,TimeUnit.SECONDS) && !failed.get(),"网络内核连接失败")
        val target=bridge ?: issue("网络内核未就绪")
        // Do not put large strings in the Binder transaction, files, intents or logs.
        val (input,output)=ParcelFileDescriptor.createPipe()
        input.use {
            thread(name="darrio-config",isDaemon=true){
                try{
                    DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(output)).use{stream->
                        for(bytes in payload){
                            stream.writeInt(bytes.size)
                            stream.write(bytes)
                        }
                    }
                }catch(_:IOException){ /* worker died or refused the payload */ }
                finally{payload.forEach{it.fill(0)}}
            }
            fd?.let(ParcelFileDescriptor::fromFd).use{pair->
                started=call(25){
                    try{target.begin(lease,input,pair)}
                    catch(_:RemoteException){lost();false}
                }
            }
        }
        demand(alive,"网络内核未能启动")
    }
    @Synchronized override fun close(){
        if(closed)return
        closed=true
        val target=bridge
        bridge=null
        if(target!=null){
            runCatching{target.asBinder().unlinkToDeath(death,0)}
            if(!failed.get())call(4){target.finish(lease);true}
        }
        if(bound)runCatching{app.unbindService(this)}
    }
}
