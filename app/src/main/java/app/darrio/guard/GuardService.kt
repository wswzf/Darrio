package app.darrio.guard

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.*
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

class GuardService: VpnService() {
    companion object {
        const val CONNECT="app.darrio.START"
        const val HOLD="app.darrio.HOLD"
        const val STOP="app.darrio.REQUEST_STOP"
        const val SWITCH="app.darrio.REQUEST_CHANGE"
        const val CHECK="app.darrio.CHECK_STOPPED"
        const val RESUME="app.darrio.RECHECK"
        const val CANCEL="app.darrio.CANCEL"
        private const val TRIP="app.darrio.TRIP"
        private const val REVOKED="app.darrio.REVOKED"
        private const val ID=70
        fun command(ctx:Context,action:String,id:String="") {
            ContextCompat.startForegroundService(ctx, Intent(ctx,GuardService::class.java).setAction(action).putExtra("target",id))
        }
    }

    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val monitorLock=Any()
    private val epoch=AtomicLong()
    private data class Request(val what:String,val target:String="",val reason:String="",val generation:Long=0,val micros:Long=0)
    private val commands=Channel<Request>(Channel.UNLIMITED)
    @Volatile private var vpn:ParcelFileDescriptor?=null
    @Volatile private var gate:PacketGate?=null
    @Volatile private var engine:Engine?=null
    @Volatile private var expected:Network?=null
    @Volatile private var closing=false
    @Volatile private var revoked=false
    private var watcher:Job?=null
    private val cm by lazy { getSystemService(ConnectivityManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private val current get()=Store.state.value
    private val always get()=Build.VERSION.SDK_INT>=29 && isAlwaysOn
    private val locked get()=Build.VERSION.SDK_INT>=29 && isLockdownEnabled
    private val cb=object:ConnectivityManager.NetworkCallback(){
        override fun onLost(network:Network) { if(network==expected)trip("底层网络已断开") }
        override fun onAvailable(network:Network) {
            if(cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true)return
            if(expected!=null && network!=expected && cm.activeNetwork==network)trip("手机切换了网络，请重新验证出口")
        }
        override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities) {
            if(network==expected && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))trip("底层网络不可用")
        }
    }

    override fun onCreate() {
        super.onCreate()
        cm.registerDefaultNetworkCallback(cb)
        scope.launch {
            Store.ready.await()
            for(req in commands) {
                if(closing)break
                try { handle(req) }
                catch(e:Throwable) {
                    if(closing)return@launch
                    if(BuildConfig.DEBUG) Log.e("DarrioTest","controller "+req.what,e)
                    val message=(e as? UserIssue)?.reason ?: "操作未完成，请检查网络、节点及系统授权"
                    if(vpn!=null) trip(message,force=true) else finishService(true,message)
                }
            }
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(closing || revoked)return START_NOT_STICKY
        val action=intent?.action
        val manual=action in setOf(CONNECT,HOLD,SWITCH,STOP,CHECK,CANCEL,RESUME)
        val what=if(manual)action!! else CONNECT
        startForeground(ID,notification(current))
        if(what==CONNECT && (current.active || vpn!=null))return START_STICKY
        if(what!=CONNECT && vpn==null && !current.active){
            if(current.phase!=Phase.PREPARING){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}
            return START_NOT_STICKY
        }
        val target=intent?.getStringExtra("target").orEmpty()
        if(what in setOf(HOLD,STOP,SWITCH)){
            interrupt(what,target,when(what){
                STOP ->"准备关闭连接";SWITCH->"准备更换节点";else->"已手动暂停"
            })
        }else {
            commands.trySend(Request(what,target,if(manual)"" else "auto",epoch.get()))
        }
        return START_STICKY
    }
    private fun trip(reason:String,force:Boolean=false,generation:Long?=null) {
        synchronized(monitorLock){
            if(closing || revoked || (generation!=null && epoch.get()!=generation))return
            if(!force && current.phase !in setOf(Phase.PREPARING,Phase.VERIFYING,Phase.ONLINE))return
            interrupt(TRIP,"",reason)
        }
    }
    // A stop never waits behind a reachability check or the queue.
    private fun interrupt(what:String,target:String,reason:String) {
        synchronized(monitorLock){
            if(revoked || closing)return
            val us=gate?.block() ?: 0
            val gen=epoch.incrementAndGet()
            expected=null
            watcher?.cancel()
            val pending=when(what){STOP->Pending.STOP;SWITCH->Pending.SWITCH;else->Pending.NONE}
            if(vpn!=null){
                val c=current.copy(phase=if(pending==Pending.NONE)Phase.BLOCKED else Phase.WAIT_STOP,
                    note=reason,pending=pending,target=target,blockMicros=us)
                Store.prefs.edit().putBoolean("paused",true).apply()
                Store.note(c)
            }
            commands.trySend(Request(what,target,reason,gen,us))
            engine?.cancelCalls()
        }
    }
    private fun push(c:Connection,alert:Boolean=false)=synchronized(monitorLock){
        if(revoked || closing)return@synchronized
        Store.note(c)
        nm.notify(ID,notification(c))
        if(alert)nm.notify(ID+1,notification(c,true))
    }
    private fun notification(c:Connection,alert:Boolean=false):Notification{
        val jump=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n=NotificationCompat.Builder(this,if(alert)"alert" else "vpn").setSmallIcon(R.drawable.ic_status)
            .setContentTitle("Darrio · "+if(c.active || c.phase==Phase.LOST)c.phase.title else "正在准备")
            .setContentText(c.note.ifBlank {"仅保护当前空间的 Claude"}).setOngoing(!alert)
            .setOnlyAlertOnce(!alert).setContentIntent(jump).setAutoCancel(alert)
            .setCategory(if(alert) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_SERVICE)
        if(c.protected && !alert){
            val pause=PendingIntent.getService(this,2,Intent(this,GuardService::class.java).setAction(HOLD),PendingIntent.FLAG_IMMUTABLE)
            n.addAction(R.drawable.ic_status,"紧急阻断",pause)
        }
        return n.build()
    }

    private suspend fun handle(req:Request) {
        if(req.generation!=epoch.get() || (revoked && req.what!=REVOKED))return
        when(req.what) {
            REVOKED -> { finishService(true,"系统收回了 VPN 权限，当前没有保护");return }
            CONNECT -> {
                if(vpn!=null)return
                if(prepare(this)!=null) {finishService(true,"需要重新授予系统 VPN 权限");return}
                val pkg=Store.targetPackage
                if(!Devices.installed(this,pkg)){finishService(true,"当前空间未安装 Claude，未建立隧道");return}
                val options=Store.options.value
                val builder=Builder().setSession("Darrio").setMtu(1500).setBlocking(false)
                    .addAddress("172.23.51.1",30).addAddress("fd72:ba5e:51::1",126)
                    .addRoute("0.0.0.0",0).addRoute("::",0).addDnsServer(options.dns)
                    .addAllowedApplication(pkg)
                    .setConfigureIntent(PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE))
                if(Build.VERSION.SDK_INT>=29)builder.setMetered(false)
                val desc=builder.establish() ?:issue("未取得系统 VPN 接口")
                vpn=desc
                Store.prefs.edit().putBoolean("wasActive",true).apply()
                push(Connection(Phase.PREPARING,"默认阻断，等待校验",lockdown=locked,always=always))
                gate=PacketGate(desc){trip("流量控制通道异常",true)}
                if(req.reason=="auto" && Store.prefs.getBoolean("paused",false)) {
                    interrupt(HOLD,"","已恢复暂停状态，等待手动验证")
                    return
                }
                verify(req.generation)
            }
            STOP,SWITCH,HOLD,TRIP -> {
                if(vpn==null){finishService(true,"未建立 VPN 连接");return}
                shutdownCore()
                if(req.generation!=epoch.get())return
                val pending=when(req.what){STOP->Pending.STOP;SWITCH->Pending.SWITCH;else->Pending.NONE}
                push(current.copy(phase=if(pending==Pending.NONE)Phase.BLOCKED else Phase.WAIT_STOP,
                    note=req.reason,pending=pending,target=req.target,blockMicros=req.micros,always=always,lockdown=locked),
                    req.what==TRIP)
            }
            CHECK -> {
                val c=current
                if(c.phase!=Phase.WAIT_STOP)return
                if(!Protection.canFinish(c.pending,Devices.stopped(this),always)){
                    val msg=if(always && c.pending==Pending.STOP && Devices.stopped(this)==true)"已确认停止，请在系统中关闭始终开启" 
                        else "未确认 Claude 已强行停止，继续阻断"
                    push(c.copy(note=msg,always=always,lockdown=locked))
                    return
                }
                if(c.pending==Pending.STOP) {finishService(false,"已确认应用停止");return}
                val next=Store.data.value.nodes.firstOrNull{it.id==c.target} ?:issue("指定节点已不存在")
                verify(req.generation,next)
            }
            CANCEL -> if(current.phase==Phase.WAIT_STOP){
                push(current.copy(phase=Phase.BLOCKED,pending=Pending.NONE,target="",note="操作已取消，仍在阻断"))
            }
            RESUME -> if(current.phase==Phase.BLOCKED) verify(req.generation)
        }
        if(vpn==null && !closing)finishService(true,"当前无可用隧道，请重新开启")
    }

    private fun shutdownCore() {
        gate?.block()
        expected=null
        watcher?.cancel()
        watcher=null
        engine?.close()
        engine=null
    }
    private fun verify(gen:Long,switchingTo:Node?=null) {
        shutdownCore()
        if(closing || revoked || gen!=epoch.get())return
        val previous=Store.data.value.selected
        val n=switchingTo ?: Store.data.value.current ?:issue("请先导入节点")
        val opts=Store.options.value
        val pfd=vpn ?:issue("连接已中断")
        // A replacement must not consume datagrams queued for an older node.
        if (gate?.healthy!=true || gate?.used==true) {
            gate?.close()
            gate=PacketGate(pfd){trip("流量控制通道异常",true)}
        }
        val g=gate!!
        val net=cm.activeNetwork ?:issue("未发现可用网络")
        val underlay=when {
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true -> "无线局域网"
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)==true->"移动网络"
            else -> "其他网络"
        }
        synchronized(monitorLock){
            if(gen!=epoch.get() || closing)return
            expected=net
            push(Connection(Phase.VERIFYING,"正在验证节点和出口地址",node=n.id,lockdown=locked,always=always,
                underlay=underlay,dns=opts.dns))
        }
        try {
            val e=Engine(this,n){ trip("网络内核异常退出，流量已阻断，请重新验证",true,gen) }
            engine=e
            e.start(g.fd)
            if(gen!=epoch.get())return
            val addr=e.ip(opts.endpoint)
            val direct=if(opts.compareDirect)e.ip(opts.endpoint,true)else null
            Protection.ipProblem(n,addr,direct)?.let(::issue)
            val elapsed=e.latency(opts.ping)
            demand(elapsed<=opts.maxDelay,"延迟超过设置的上限")
            val pinned=Protection.applyPin(n,addr)
            if(closing || revoked || gen!=epoch.get())return
            demand(net==cm.activeNetwork,"验证期间网络已切换")
            if(switchingTo!=null && Devices.stopped(this)!=true){
                interrupt(SWITCH,n.id,"验证期间 Claude 已重新启动，请再次强停")
                return
            }
            if(pinned!=n || switchingTo!=null) Store.change { data->
                val latest=data.nodes.firstOrNull{it.id==n.id} ?: issue("节点已移除")
                demand(data.selected==previous && gen==epoch.get() && n.fixed==latest.fixed &&
                    n.pinned==latest.pinned,"节点或连接状态已改变")
                data.update(latest.copy(pinned=pinned.pinned)).copy(selected=n.id)
            }
            synchronized(monitorLock){
                if(closing || revoked || gen!=epoch.get())return
                demand(net==cm.activeNetwork,"验证期间网络已切换")
                demand(Store.data.value.current?.id==n.id,"节点已改变")
                demand(switchingTo==null || Devices.stopped(this)==true,"验证期间 Claude 已重新启动，请再次强停")
                Store.prefs.edit().putBoolean("paused",false).apply()
                nm.cancel(ID+1)
                g.allow(e,opts)
                push(current.copy(phase=Phase.ONLINE,note=if(n.fixed)"固定出口已核对" else "动态出口监测中",
                    ip=addr,latency=elapsed,lastIpTime=System.currentTimeMillis(),started=SystemClock.elapsedRealtime()))
                watcher=scope.launch{watch(gen,pinned,e,g,opts)}
            }
        } catch(ex:Throwable) {
            if(BuildConfig.DEBUG)Log.e("DarrioTest","verify",ex)
            trip((ex as? UserIssue)?.reason ?: "节点或探测服务不可达，流量已阻断",true,gen)
        }
    }
    private suspend fun watch(gen:Long,n:Node,e:Engine,g:PacketGate,opts:Options){
        val window=ProbeWindow()
        var ipDue=SystemClock.elapsedRealtime()+opts.ipInterval*1000L
        try {
            while(currentCoroutineContext().isActive && gen==epoch.get()){
                delay(opts.interval*1000L)
                demand(e.responsive() && g.healthy && g.open,"内核已停止响应")
                demand(cm.activeNetwork==expected,"检测到网络切换")
                val ms=try{e.latency(opts.ping,min(10000,opts.maxDelay+1000))}catch(_:Exception){-1}
                val loss=window.record(ms>0)
                if(ms<=0){
                    // Close first. A transient failure can recover only after a fresh check on
                    // the same network and a re-check of the fixed exit, while packets are dropped.
                    synchronized(monitorLock){
                        if(gen!=epoch.get())return
                        val cost=g.block()
                        push(current.copy(phase=Phase.VERIFYING,note="探测失败，已阻断并复核中",loss=loss,blockMicros=cost))
                    }
                    demand(window.size<3 || loss<opts.lossLimit,"探测失败率超过上限")
                    val retry=try{e.latency(opts.ping,min(5500,opts.maxDelay+500))}catch(_:Exception){-1}
                    demand(retry in 1..opts.maxDelay,"连通性探测失败")
                    val addr=e.ip(opts.endpoint)
                    Protection.ipProblem(n,addr,if(opts.compareDirect)e.ip(opts.endpoint,true)else null)?.let(::issue)
                    synchronized(monitorLock){
                        if(closing || gen!=epoch.get())return
                        demand(expected==cm.activeNetwork,"手机切换了网络，请重新验证出口")
                        g.allow(e,opts)
                        push(current.copy(phase=Phase.ONLINE,note="出口已复核",ip=addr,latency=retry,lastIpTime=System.currentTimeMillis()))
                    }
                    continue
                }
                demand(ms<=opts.maxDelay,"延迟超过设置上限")
                demand(window.size<3 || loss<opts.lossLimit,"探测失败率超过上限")
                var ip=current.ip
                var time=current.lastIpTime
                if(SystemClock.elapsedRealtime()>=ipDue){
                    ip=e.ip(opts.endpoint)
                    val direct=if(opts.compareDirect)e.ip(opts.endpoint,true) else null
                    Protection.ipProblem(n,ip,direct)?.let(::issue)
                    if(ip!=current.ip)Store.record("动态出口已变化")
                    ipDue=SystemClock.elapsedRealtime()+opts.ipInterval*1000L
                    time=System.currentTimeMillis()
                }
                synchronized(monitorLock){
                    if(gen==epoch.get() && !closing)Store.state.value=current.copy(latency=ms,ip=ip,lastIpTime=time,
                        tx=g.tx,rx=g.rx,discarded=g.dropped,loss=loss,always=always,lockdown=locked)
                }
            }
        } catch(_:CancellationException){} catch(t:Throwable) {
            trip((t as? UserIssue)?.reason ?: "出口验证暂不可用",generation=gen)
        }
    }

    override fun onRevoke(){
        // The operating system has already withdrawn the TUN. Never report a protected state.
        synchronized(monitorLock){
            if(closing || revoked)return
            revoked=true
            gate?.block()
            val gen=epoch.incrementAndGet()
            expected=null
            watcher?.cancel()
            engine?.cancelCalls()
            Store.prefs.edit().putBoolean("paused",true).apply()
            val state=Connection(Phase.LOST,"系统已撤销 VPN，当前无保护")
            Store.note(state)
            nm.notify(ID,notification(state))
            commands.trySend(Request(REVOKED,generation=gen))
        }
    }
    private fun finishService(lost:Boolean,reason:String){
        synchronized(monitorLock){closing=true;epoch.incrementAndGet();gate?.block()}
        shutdownCore()
        gate?.close();gate=null
        runCatching {vpn?.close()};vpn=null
        Store.prefs.edit().putBoolean("wasActive",false).putBoolean("paused",lost).apply()
        val c=Connection(if(lost)Phase.LOST else Phase.OFF,reason)
        Store.note(c)
        nm.cancel(ID+1)
        if(lost)nm.notify(ID+1,notification(c,true))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy(){
        runCatching{cm.unregisterNetworkCallback(cb)}
        if(!closing){
            closing=true;epoch.incrementAndGet();gate?.block()
            Store.note(Connection(Phase.LOST,"服务被系统终止，请重新连接"))
            Store.scope.launch{ shutdownCore();gate?.close();runCatching{vpn?.close()} }
        }
        commands.close();scope.cancel()
        super.onDestroy()
    }
}

