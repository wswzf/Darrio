package app.darrio.guard

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.*
import kotlin.concurrent.thread

/** The routing key is copied byte-for-byte. All three test exits terminate at local echo sockets. */
@RunWith(AndroidJUnit4::class)
class RuleLab {
    private val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    private val loop=InetAddress.getByName("127.0.0.1")
    private data class Case(val value:String,val tag:String,val port:Int=443,val net:String="tcp",var local:Int=0)
    @Test fun allDecisions() {
        require(BuildConfig.DEBUG && ctx.packageName.endsWith(".dev"))
        val cases=mutableListOf(
            Case("claude.ai","block",443,"udp"),
            Case("192.168.4.1","block",443,"udp"),
            Case("www.google.com","proxy"),
            Case("160.79.104.1","proxy"),
            Case("160.79.111.254","proxy"),
            Case("2607:6bc0::50","block"),
            Case("2607:6bc0:11::1","block"),
            Case("10.1.2.3","direct"),
            Case("100.65.12.34","direct"),
            Case("192.168.0.14","direct"),
            Case("www.baidu.com","direct"),
            Case("223.5.5.5","direct"),
            Case("9.9.9.9","proxy",65535),
            Case("unlisted.darrio.test","direct",8080),
            Case("darrio-route-verification.example.org","proxy",8080),
            Case("9.9.9.9","proxy",5353,"udp"))
        val raw=ctx.assets.open("routing-v2.json").use{it.readBytes()}
        val list=JSONArray(CoreSpec.verified(raw)).getJSONObject(1).getJSONArray("domain")
        for(i in 0 until list.length()){
            val match=list.getString(i)
            when{
                match.startsWith("domain:")->cases+=Case("sub."+match.substringAfter(':'),"proxy")
                match.startsWith("keyword:")->cases+=Case("foo-"+match.substringAfter(':')+".test","proxy")
            }
        }
        val n=Importer.link("socks5://127.0.0.1:22222")
        Engine(ctx,n).use{it.start(null)}
        val template=CoreSpec.xray(raw,n,LocalAccess())
        val root=JSONObject(template.substringBefore(",\"routing\":")+"}")
        val exits=JSONArray()
        val gates=JSONArray()
        val tcp=mutableListOf<ServerSocket>()
        val udp=mutableListOf<DatagramSocket>()
        val core=CoreLink(ctx){}
        try {
            for(tag in listOf("proxy","direct","block")){
                val server=ServerSocket(0,50,loop)
                tcp+=server
                val datagram=DatagramSocket(server.localPort,loop)
                udp+=datagram
                thread(isDaemon=true) {
                    while(!server.isClosed)try{
                        server.accept().use{s->
                            s.soTimeout=3000
                            s.getInputStream().read()
                            s.getOutputStream().write((tag+"\n").toByteArray())
                        }
                    }catch(_:Exception){}
                }
                thread(isDaemon=true){
                    while(!datagram.isClosed)try{
                        val pkt=DatagramPacket(ByteArray(64),64)
                        datagram.receive(pkt)
                        datagram.send(DatagramPacket(tag.toByteArray(),tag.length,pkt.socketAddress))
                    }catch(_:Exception){}
                }
                exits.put(obj("protocol" to "freedom","tag" to tag,"settings" to obj("redirect" to "127.0.0.1:"+server.localPort)))
            }
            val ports=mutableSetOf<Int>()
            cases.forEachIndexed{i,t->
                do{t.local=ServerSocket(0,1,loop).use{it.localPort}}while(!ports.add(t.local))
                gates.put(obj("tag" to "probe$i","protocol" to "tunnel","listen" to "127.0.0.1","port" to t.local,
                    "settings" to obj("address" to t.value,"port" to t.port,"network" to t.net)))
            }
            root.put("inbounds",gates).put("outbounds",exits)
            val config=root.toString().dropLast(1)+",\"routing\":"+template.substringAfter(",\"routing\":")
            assertTrue(config.contains(String(raw)))
            core.start(config,"",null)
            val failed=mutableListOf<String>()
            cases.forEachIndexed{i,t->
                val got=runCatching{
                    if(t.net=="tcp")Socket(loop,t.local).use{s->
                        s.soTimeout=2400
                        s.getOutputStream().write(1)
                        s.getInputStream().bufferedReader().readLine().orEmpty()
                    }else DatagramSocket().use{s->
                        s.soTimeout=2400
                        s.send(DatagramPacket(byteArrayOf(1,2,3),3,loop,t.local))
                        val pkt=DatagramPacket(ByteArray(64),64)
                        s.receive(pkt)
                        String(pkt.data,0,pkt.length)
                    }
                }.getOrElse{it.javaClass.simpleName}
                Log.i("DarrioLab","rule $i "+t.value+" "+t.net+"/"+t.port+" got=$got expected="+t.tag)
                if(got!=t.tag)failed+=t.value+" "+t.net+" "+got+" expected "+t.tag
            }
            assertTrue(failed.joinToString(),failed.isEmpty())
            assertEquals(46,cases.size)
        } finally {
            core.close()
            tcp.forEach{it.close()}
            udp.forEach{it.close()}
        }
    }
}
