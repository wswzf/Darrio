package app.darrio.guard

import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants.*
import android.system.StructPollfd
import kotlinx.coroutines.*
import java.io.Closeable
import java.io.FileDescriptor
import java.net.InetAddress
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/**
 * Keep ownership of the system TUN until a verified stop. The core gets the opposite
 * end of a datagram pair. Packet boundaries survive and no restart removes the VPN.
 * The closed state consumes rather than queues packets. Never fall back to a direct socket.
 */
class PacketGate(private val vpn:ParcelFileDescriptor, private val fault:()->Unit): Closeable {
    private val local=FileDescriptor()
    private val remote:ParcelFileDescriptor
    @Volatile var used=false; private set
    val fd get():Int {
        check(!used)
        used=true
        return remote.fd
    }
    private val io=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val dnsLimit=Semaphore(20)
    private val guard=Any()
    @Volatile private var running=true
    @Volatile private var link:Link?=null
    private class Link(val engine:Engine,val server:String,val dns:ByteArray?)
    @Volatile var tx=0L; private set
    @Volatile var rx=0L; private set
    @Volatile var dropped=0L; private set
    @Volatile var dnsCount=0L; private set
    val healthy get()=running && loop.isAlive
    val open get()=link!=null
    private val loop:Thread
    init {
        val peer=FileDescriptor()
        // Bionic maps SOCK_NONBLOCK to O_NONBLOCK on the four Android ABIs.
        // Request the flags atomically. Os.fcntlInt was not public until API 30.
        val flags=if(android.os.Build.VERSION.SDK_INT>=29) SOCK_NONBLOCK or SOCK_CLOEXEC
            else O_NONBLOCK or (if(android.os.Build.VERSION.SDK_INT>=27) O_CLOEXEC else 0)
        Os.socketpair(AF_UNIX,SOCK_DGRAM or flags,0,local,peer)
        try {
            remote=ParcelFileDescriptor.dup(peer)
        } catch(t:Throwable){Os.close(local);throw t}
        finally {Os.close(peer)}
        loop=thread(name="darrio-packets",isDaemon=true) {
            runCatching {Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND)}
            try { pump() } catch(_:Throwable) {
                if(running){block();running=false;fault()}
            }
        }
    }

    fun allow(engine:Engine, options:Options)=synchronized(guard) {
        demand(healthy && engine.alive,"转发组件已停止")
        val dns=if(options.dnsHttps)InetAddress.getByName(options.dns).address else null
        link=Link(engine,options.dns,dns)
    }
    fun block():Long {
        val start=SystemClock.elapsedRealtimeNanos()
        synchronized(guard){link=null}
        return (SystemClock.elapsedRealtimeNanos()-start)/1000
    }
    private fun pump(){
        val fds=arrayOf(vpn.fileDescriptor,local)
        val batch=Array(2){i->StructPollfd().apply {fd=fds[i];events=POLLIN.toShort()}}
        val data=ByteArray(65536)
        while(running){
            try {
                if(Os.poll(batch,160)==0)continue
                for (i in 0..1) {
                    val status=batch[i].revents.toInt()
                    if(status and (POLLERR or POLLHUP or POLLNVAL)!=0) throw IllegalStateException()
                    if(status and POLLIN==0) continue
                    for (k in 0 until 32){
                        val before=link
                        val size=try{Os.read(fds[i],data,0,data.size)} catch(e:ErrnoException){if(e.errno==EAGAIN)break else throw e}
                        if(size<=0)throw IllegalStateException()
                        if(before==null || before !==link){dropped++; continue}
                        if (i==0 && before.dns!=null && DnsFrame.accepts(data,size,before.dns)) {
                            encryptedDns(before,data.copyOf(size))
                        } else synchronized(guard) {
                            if(before===link && send(fds[1-i],data,size)) {
                                if(i==0) tx+=size else rx+=size
                            } else dropped++
                        }
                    }
                }
            }catch(e:ErrnoException){if(e.errno!=EINTR && e.errno!=EAGAIN)throw e}
        }
    }
    private fun send(fd:FileDescriptor, data:ByteArray,size:Int)=try{
        Os.write(fd,data,0,size)==size
    }catch(e:ErrnoException){if(e.errno==EAGAIN || e.errno==ENOBUFS)false else throw e}

    private fun encryptedDns(current:Link, packet:ByteArray) {
        if(!dnsLimit.tryAcquire()){dropped++;return}
        io.launch {
            try {
                if(current!==link)return@launch
                val payload=current.engine.dns(packet.copyOfRange(28,packet.size),current.server)
                val result=DnsFrame.reply(packet,payload)
                synchronized(guard){
                    if(current===link && send(vpn.fileDescriptor,result,result.size)){
                        tx+=packet.size
                        rx+=result.size
                        dnsCount++
                    }
                }
            } catch(_:Exception){dropped++}
            finally {dnsLimit.release()}
        }
    }
    override fun close(){
        block()
        running=false;io.cancel()
        runCatching {loop.join(600)}
        runCatching {remote.close()}
        runCatching {Os.close(local)}
    }
}

/** Only UDP requests for the explicitly selected IPv4 resolver. Other traffic is unchanged. */
object DnsFrame {
    private fun u16(b:ByteArray,i:Int)=((b[i].toInt() and 255) shl 8) or (b[i+1].toInt() and 255)
    private fun put16(b:ByteArray,i:Int,v:Int){b[i]=(v ushr 8).toByte();b[i+1]=v.toByte()}
    fun accepts(b:ByteArray,n:Int,dest:ByteArray):Boolean = n>=40 && b[0]==0x45.toByte() && b[9]==17.toByte()
        && u16(b,6) and 0x3fff==0 && u16(b,22)==53 && u16(b,24)+20==n && u16(b,2)==n
        && dest.size==4 && (0..3).all{b[16+it]==dest[it]}
    fun reply(query:ByteArray,payload:ByteArray):ByteArray {
        val answer=if(payload.size<=1472)payload else query.copyOfRange(28,query.size).apply {
            this[2]=(this[2].toInt() or 0x82).toByte()
        }
        val p=ByteArray(28+answer.size)
        query.copyInto(p,0,0,20)
        query.copyInto(p,12,16,20)
        query.copyInto(p,16,12,16)
        query.copyInto(p,20,22,24)
        query.copyInto(p,22,20,22)
        put16(p,2,p.size);put16(p,24,p.size-20)
        p[8]=64
        put16(p,10,0)
        var sum=0
        for(i in 0..18 step 2) sum+=u16(p,i)
        while(sum>65535) sum=(sum and 65535)+(sum ushr 16)
        put16(p,10,sum.inv())
        answer.copyInto(p,28)
        return p
    }
}

