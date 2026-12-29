package app.darrio.guard

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.concurrent.TimeUnit

data class NewVersion(val name:String,val code:Int,val url:String,val hash:String,val size:Long,val abi:String)
object Updates {
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(14,TimeUnit.SECONDS).build()
    @Suppress("DEPRECATION")
    fun certificate(c:Context):ByteArray {
        val pm=c.packageManager
        val cert=if(Build.VERSION.SDK_INT>=28)pm.getPackageInfo(c.packageName,PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo!!.apkContentsSigners.single()
        else pm.getPackageInfo(c.packageName,PackageManager.GET_SIGNATURES).signatures!!.single()
        return cert.toByteArray()
    }
    fun parse(data:ByteArray,cert:ByteArray,location:String,arch:List<String>):NewVersion{
        val request=location.toHttpUrlOrNull() ?: issue("更新地址无效")
        checkHttps(location)
        demand(request.query==null && request.fragment==null && request.pathSegments.last()=="release.json","请使用不含查询参数的 release.json 地址")
        demand(data.size in 1..64000,"更新清单大小无效")
        val outer=JSONObject(String(data,Charsets.UTF_8))
        val signed=Base64.getDecoder().decode(outer.getString("payload"))
        val signature=Base64.getDecoder().decode(outer.getString("signature"))
        val key=CertificateFactory.getInstance("X.509").generateCertificate(cert.inputStream()).publicKey
        val valid=Signature.getInstance("SHA256withRSA").run {initVerify(key);update(signed);verify(signature)}
        demand(valid,"更新清单签名与当前应用不符")
        val payload=JSONObject(String(signed,Charsets.UTF_8))
        demand(payload.str("package")=="app.darrio.guard","此更新不适用于 Darrio")
        val packages=payload.getJSONArray("packages").objects()
        demand(packages.size in 1..5 && packages.distinctBy{it.str("abi")}.size==packages.size,"安装包架构列表无效")
        val file=(arch+"universal").firstNotNullOfOrNull{abi->packages.firstOrNull{it.str("abi")==abi}}
            ?:issue("没有适合当前设备的安装包")
        val name=file.str("file")
        val hash=file.str("sha256")
        demand(name.matches(Regex("Darrio-[A-Za-z0-9_.-]{1,96}\\.apk")) &&
            hash.matches(Regex("[a-f0-9]{64}")) && file.getLong("size")>0,"安装包信息无效")
        val url=request.resolve(name) ?: issue("安装包地址无效")
        demand(url.isHttps && url.host==request.host && url.port==request.port,"更新来源无效")
        val version=payload.getString("version").cleanTitle()
        val code=payload.getInt("code")
        demand(version.isNotBlank() && code>0,"版本信息无效")
        return NewVersion(version,code,url.toString(),hash,file.getLong("size"),file.str("abi"))
    }
    fun query(c:Context,location:String):NewVersion{
        checkHttps(location)
        val url=location.toHttpUrlOrNull()!!
        demand(url.query==null && url.fragment==null && url.pathSegments.last()=="release.json","请填写下载站的 release.json 地址，不附带查询参数")
        val bytes=http.newCall(Request.Builder().url(url).header("Cache-Control","no-cache").build()).execute().use{
            demand(it.isSuccessful,"无法读取更新清单，请检查下载站地址")
            it.body!!.byteStream().bounded(64000)
        }
        return try{parse(bytes,certificate(c),location,Build.SUPPORTED_ABIS.toList())}
        catch(e:UserIssue){throw e}
        catch(_:Exception){issue("更新文件无效或签名校验失败")}
    }
}
