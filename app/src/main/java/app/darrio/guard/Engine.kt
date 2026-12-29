package app.darrio.guard

import android.content.Context
import android.os.SystemClock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit

class Engine(private val context: Context,private val node: Node, fault:()->Unit={}) : Closeable {
    val access=LocalAccess()
    private val worker=CoreLink(context,fault)
    @Volatile private var closed=false
    private var process:Process?=null
    val http:OkHttpClient=OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP,InetSocketAddress("127.0.0.1",access.port)))
        .proxyAuthenticator { _,resp ->
            if(resp.request.header("Proxy-Authorization")!=null) null
            else resp.request.newBuilder().header("Proxy-Authorization",Credentials.basic(access.user,access.secret)).build()
        }.followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(6,TimeUnit.SECONDS).readTimeout(7,TimeUnit.SECONDS).callTimeout(10,TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(0,1,TimeUnit.SECONDS)).build()
    private val direct=http.newBuilder().proxy(Proxy.NO_PROXY).proxyAuthenticator(Authenticator.NONE).build()
    private val resolver=http.newBuilder().connectionPool(ConnectionPool(2,45,TimeUnit.SECONDS)).build()
    val alive get()=worker.alive && (!node.relay || process?.isAlive==true)

    fun responsive()=alive && worker.responsive()

    @Synchronized fun start(fd:Int?) {
        check(!closed)
        Devices.abiProblem(context)?.let(::issue)
        CoreSpec.validate(node)
        val rules=context.assets.open("routing-v2.json").use{it.readBytes()}
        CoreSpec.verified(rules)
        val extra=if(node.relay) LocalAccess().also { startRelay(it) } else null
        val probe=CoreSpec.xray(rules,node,access,extra,false)
        val route=if(fd!=null) CoreSpec.xray(rules,node,access,extra,true) else ""
        val dir=File(context.noBackupFilesDir,"core").apply {mkdirs()}
        val db=mapOf("geoip.dat" to "ccffaf79d3d76e0474ebdf5c9abc33cd6912f68a22898abddf32c8c063f0eeef",
            "geosite.dat" to "6de2e208199d93ecec3dd6d28a81ae78be4649c3b31605ae70e40ed3d6b47184")
        synchronized(CoreSpec) {
            db.forEach { (name,hash)->
                val dest=File(dir,name)
                if (!dest.isFile || streamHash(dest)!=hash){
                    val tmp=File(dir,"$name.tmp")
                    context.assets.open(name).use{src->tmp.outputStream().use{out->src.copyTo(out)}}
                    demand(streamHash(tmp)==hash && tmp.renameTo(dest),"离线分流数据库未通过校验")
                }
            }
        }
        worker.start(probe,route,fd)
        demand(alive,"网络内核未能启动")
    }

    private fun startRelay(auth:LocalAccess) {
        val extra=CoreSpec.singleAdapter(node)
        val app=File(context.applicationInfo.nativeLibraryDir,if(extra)"libtransport.so" else "librelay.so")
        val args=if(extra)listOf(app.absolutePath) else listOf(app.absolutePath,"run","-c","stdin")
        val proc=ProcessBuilder(args).directory(context.cacheDir)
            .apply { environment()["DARRIO_PARENT_PID"]=android.os.Process.myPid().toString() }
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        process=proc
        proc.outputStream.use{it.write(CoreSpec.relay(node,auth).toByteArray())}
        val start=SystemClock.elapsedRealtime()
        val timeout=if(node.kind in Tunnels.types)15000 else 4500
        while(proc.isAlive && SystemClock.elapsedRealtime()-start<timeout){
            try {Socket().use{it.connect(InetSocketAddress("127.0.0.1",auth.port),120)};return}
            catch(_:Exception){Thread.sleep(40)}
        }
        issue("补充内核加载失败，请核对协议和节点参数")
    }

    fun latency(url:String,timeout:Int=8000):Int {
        checkHttps(url)
        val t=SystemClock.elapsedRealtime()
        val call=http.newCall(Request.Builder().url(url).header("Cache-Control","no-cache").get().build())
        call.timeout().timeout(timeout.toLong(),TimeUnit.MILLISECONDS)
        call.execute().use { demand(it.isSuccessful,"连通性探测未通过") }
        return (SystemClock.elapsedRealtime()-t).toInt().coerceAtLeast(1)
    }

    fun ip(url:String,compare:Boolean=false):String {
        checkHttps(url)
        val client=if(compare)direct else http
        val raw=client.newCall(Request.Builder().url(url).header("Cache-Control","no-cache").build()).execute().use {
            demand(it.isSuccessful,"出口检测服务暂不可用")
            it.body!!.byteStream().bounded(4096).toString(Charsets.UTF_8).trim()
        }
        val address=when{
            raw.startsWith('{')->JSONObject(raw).str("ip")
            raw.lines().any{it.startsWith("ip=")} -> raw.lines().first{it.startsWith("ip=")}.substringAfter('=')
            else -> raw
        }.trim()
        return numericIp(address) ?: issue("出口检测格式不正确，请检查探测地址")
    }

    fun dns(query:ByteArray,server:String):ByteArray {
        val media="application/dns-message"
        val call=resolver.newCall(Request.Builder().url("https://$server/dns-query")
            .header("Accept",media).post(query.toRequestBody(media.toMediaType())).build())
        call.timeout().timeout(6,TimeUnit.SECONDS)
        return call.execute().use {
            demand(it.isSuccessful,"域名解析失败")
            val raw=it.body!!.byteStream().bounded(4096)
            demand(raw.size>=12 && raw[0]==query[0] && raw[1]==query[1] && raw[2].toInt() and 128 != 0, "解析响应无效")
            raw
        }
    }
    fun cancelCalls(){http.dispatcher.cancelAll();direct.dispatcher.cancelAll();resolver.dispatcher.cancelAll()}
    @Synchronized override fun close() {
        if(closed)return
        closed=true
        cancelCalls()
        worker.close()
        process?.let{p->
            runCatching { p.destroy(); if (!p.waitFor(300,TimeUnit.MILLISECONDS)) p.destroyForcibly() }
        }
        process=null
        http.connectionPool.evictAll()
        resolver.connectionPool.evictAll()
    }
}

fun streamHash(file:File):String {
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use{input->
        val bytes=ByteArray(65536)
        while(true){
            val count=input.read(bytes)
            if(count<0)break
            digest.update(bytes,0,count)
        }
    }
    return digest.digest().joinToString(""){"%02x".format(java.util.Locale.ROOT,it)}
}

fun numericIp(s:String):String? {
    if (s.length !in 2..45) return null
    if(s.contains(':')) {
        if(!s.matches(Regex("[0-9a-fA-F.:]+")))return null
    } else {
        val parts=s.split('.')
        if(parts.size!=4 || parts.any {it.isEmpty() || !it.all(Char::isDigit) || it.length>3 || it.toInt() !in 0..255}) return null
    }
    return runCatching { InetAddress.getByName(s).hostAddress }.getOrNull()
}

