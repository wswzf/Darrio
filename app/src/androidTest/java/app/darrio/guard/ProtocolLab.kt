package app.darrio.guard

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** All traffic terminates at the offline TLS test fixture. No public relay or user credentials are used. */
@RunWith(AndroidJUnit4::class)
class ProtocolLab {
    private val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    private val cli=File(ctx.applicationInfo.nativeLibraryDir,"librelay.so")
    private val jobs=mutableListOf<Process>()
    private val id="44952ff8-61a1-42a9-8575-29bfdb658227"
    private val pass="test-only-secret"
    private val key="AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
    private val tlsName="local.darrio.test"
    private val endpoint="https://health.darrio.test/ip"
    private fun start(config:JSONObject) {
        val p=ProcessBuilder(cli.absolutePath,"run","-c","stdin").directory(ctx.cacheDir)
            .redirectErrorStream(true).start()
        jobs.add(p)
        val started=java.util.concurrent.CountDownLatch(1)
        config.put("log",obj("level" to "info"))
        thread(isDaemon=true){
            try { p.inputStream.bufferedReader().useLines{lines->lines.forEach{line->
                if(line.contains("sing-box started ("))started.countDown()
                if(line.contains("ERROR") || line.contains("FATAL")) Log.i("DarrioLab","local protocol: "+line.take(220))
            }} } catch(_:java.io.IOException){ /* The fixture is being shut down. */ }
        }
        p.outputStream.use{it.write(config.toString().toByteArray())}
        assertTrue("local endpoint did not become ready",started.await(15,TimeUnit.SECONDS) && p.isAlive)
    }
    private fun startAdapter(config:JSONObject,ca:String){
        val remote=config.getJSONObject("node")
        assertEquals("naive",remote.getString("type"))
        assertEquals("127.0.0.1",remote.getString("server"))
        assertFalse(remote.has("trustAnchor"))
        remote.put("trustAnchor",ca)
        val program=File(ctx.applicationInfo.nativeLibraryDir,"libtransport.so")
        val proc=ProcessBuilder(program.absolutePath).directory(ctx.cacheDir)
            .apply { environment()["DARRIO_PARENT_PID"]=android.os.Process.myPid().toString() }
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        jobs.add(proc)
        proc.outputStream.use{it.write(config.toString().toByteArray())}
        val end=android.os.SystemClock.elapsedRealtime()+15000
        while(proc.isAlive && android.os.SystemClock.elapsedRealtime()<end) {
            try{
                java.net.Socket().use{it.connect(java.net.InetSocketAddress("127.0.0.1",config.getInt("port")),160)}
                return
            }catch(_:java.io.IOException){Thread.sleep(50)}
        }
        fail("单节点适配器未就绪")
    }
    private fun stop(){
        jobs.reversed().forEach{p->runCatching{p.destroy();if(!p.waitFor(500,TimeUnit.MILLISECONDS))p.destroyForcibly()}}
        jobs.clear()
    }
    @Test fun exchange(){
        require(BuildConfig.DEBUG && ctx.packageName.endsWith(".dev"))
        val gen=ProcessBuilder(cli.absolutePath,"generate","tls-keypair",tlsName).directory(ctx.cacheDir).start()
        val pem=gen.inputStream.bufferedReader().use{it.readText()}
        assertEquals(0,gen.waitFor())
        val marker="-----BEGIN CERTIFICATE-----"
        assertTrue(pem.contains(marker))
        val secret=pem.substringBefore(marker)
        val cert=marker+pem.substringAfter(marker)
        val serverTls=obj("enabled" to true,"certificate" to arr(cert),"key" to arr(secret))
        val error=mutableListOf<String>()
        fun trial(label:String,scheme:String,inbound:JSONObject,options:String="",tls:Boolean=false) {
            try {
                val port=LocalAccess().port
                val ins=inbound.put("listen","127.0.0.1").put("listen_port",port)
                if(tls)ins.put("tls",serverTls)
                val sink=obj("type" to "socks","tag" to "sink","server" to "127.0.0.1","server_port" to 18480)
                start(obj("inbounds" to arr(ins),"outbounds" to arr(sink),"route" to obj("final" to "sink")))
                val url=scheme+"127.0.0.1:"+port+"?sni="+tlsName+"&"+options
                val n=Importer.link(url)
                val node=if(tls){
                    // Scope trust in the ephemeral test certificate to the test client process only.
                    val access=LocalAccess()
                    val config=JSONObject(CoreSpec.relay(n,access))
                    if(CoreSpec.singleAdapter(n)){
                        assertEquals(label=="Naive-QUIC",config.getJSONObject("node").getBoolean("quic"))
                        startAdapter(config,cert)
                    }else{
                        config.getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls").put("certificate",arr(cert))
                        start(config)
                    }
                    Importer.link("socks5://"+access.user+":"+access.secret+"@127.0.0.1:"+access.port)
                }else n
                Engine(ctx,node).use{e->
                    e.start(null)
                    assertEquals("203.0.113.19",e.ip(endpoint))
                }
                Log.i("DarrioLab","exchange OK $label")
            }catch(t:Throwable){
                error+=label
                Log.w("DarrioLab","exchange failed $label "+t.javaClass.simpleName+" "+t.message?.take(120))
            }finally{stop()}
        }
        val users=arr(obj("username" to "test","password" to pass))
        val vuser=arr(obj("name" to "fixture","uuid" to id))
        val puser=arr(obj("name" to "fixture","password" to pass))
        if (InstrumentationRegistry.getArguments().getString("extendedTransport")=="1") {
            fun over(kind:String,users:org.json.JSONArray,transport:JSONObject)=
                obj("type" to kind,"users" to users,"transport" to transport)
            val ws=obj("type" to "ws","path" to "/lab")
            val h2=obj("type" to "http","host" to arr(tlsName),"path" to "/lab")
            val upgrade=obj("type" to "httpupgrade","path" to "/lab")
            val grpc=obj("type" to "grpc","service_name" to "lab")
            val quic=obj("type" to "quic")
            trial("VMess-WS","vmess://$id@",over("vmess",vuser,ws),"type=ws&path=%2Flab")
            trial("Trojan-WS","trojan://$pass@",over("trojan",puser,ws),"type=ws&path=%2Flab&security=none")
            trial("VLESS-HTTPUpgrade","vless://$id@",over("vless",vuser,upgrade),"type=httpupgrade&path=%2Flab")
            trial("VMess-HTTPUpgrade","vmess://$id@",over("vmess",vuser,upgrade),"type=httpupgrade&path=%2Flab")
            trial("Trojan-HTTPUpgrade-TLS","trojan://$pass@",over("trojan",puser,upgrade),"type=httpupgrade&path=%2Flab&security=tls",true)
            trial("VLESS-gRPC","vless://$id@",over("vless",vuser,grpc),"type=grpc&serviceName=lab")
            trial("VLESS-H2","vless://$id@",over("vless",vuser,h2),"type=h2&path=%2Flab&security=tls",true)
            trial("VMess-H2","vmess://$id@",over("vmess",vuser,h2),"type=http&path=%2Flab&security=tls",true)
            trial("Trojan-H2","trojan://$pass@",over("trojan",puser,h2),"type=h2&path=%2Flab&security=tls",true)
            trial("VMess-QUIC","vmess://$id@",over("vmess",vuser,quic),"type=quic&security=tls",true)
            trial("VLESS-QUIC","vless://$id@",over("vless",vuser,quic),"type=quic&security=tls",true)
            trial("SS-ChaCha20","ss://chacha20-ietf-poly1305:$pass@",obj("type" to "shadowsocks","method" to "chacha20-ietf-poly1305","password" to pass))
            trial("Naive-HTTPS","naive+https://test:$pass@",obj("type" to "naive","users" to users),tls=true)
            trial("Naive-QUIC","naive+quic://test:$pass@",obj("type" to "naive","users" to users),tls=true)
            assertTrue("failed "+error.joinToString(),error.isEmpty())
            return
        }
        trial("SOCKS5-auth","socks5://test:$pass@",obj("type" to "socks","users" to users))
        trial("HTTP-auth","http://test:$pass@",obj("type" to "http","users" to users))
        trial("Trojan","trojan://$pass@",obj("type" to "trojan","users" to puser),"security=none")
        trial("VLESS","vless://$id@",obj("type" to "vless","users" to vuser))
        trial("VMess","vmess://$id@",obj("type" to "vmess","users" to vuser))
        trial("VLESS-WS","vless://$id@",obj("type" to "vless","users" to vuser,"transport" to obj("type" to "ws","path" to "/lab")),"type=ws&path=%2Flab")
        trial("SS","ss://aes-256-gcm:$pass@",obj("type" to "shadowsocks","method" to "aes-256-gcm","password" to pass))
        trial("SS2022","ss://2022-blake3-aes-256-gcm:$key@",obj("type" to "shadowsocks","method" to "2022-blake3-aes-256-gcm","password" to key))
        trial("Snell4","snell://$pass@",obj("type" to "snell","version" to 5,"psk" to pass),"version=4")
        trial("Snell5","snell://$pass@",obj("type" to "snell","version" to 5,"psk" to pass),"version=5")
        trial("Snell6","snell://$pass@",obj("type" to "snell","version" to 6,"psk" to pass),"version=6")
        trial("AnyTLS","anytls://$pass@",obj("type" to "anytls","users" to puser),tls=true)
        trial("Hysteria","hysteria://$pass@",obj("type" to "hysteria","up_mbps" to 50,"down_mbps" to 50,"users" to arr(obj("name" to "fixture","auth_str" to pass))),tls=true)
        trial("Hysteria2","hy2://$pass@",obj("type" to "hysteria2","users" to puser),tls=true)
        val tuic=arr(obj("uuid" to id,"name" to "fixture","password" to pass))
        trial("TUIC","tuic://$id:$pass@",obj("type" to "tuic","users" to tuic),tls=true)
        assertTrue("failed "+error.joinToString(),error.isEmpty())
    }
}
