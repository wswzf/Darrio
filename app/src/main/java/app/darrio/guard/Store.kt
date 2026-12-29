package app.darrio.guard

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DarrioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The private engine process never opens the node store, registers photo
        // observers or restores UI state. User state belongs to the VPN process.
        val processName=if(android.os.Build.VERSION.SDK_INT>=28)Application.getProcessName() else
            runCatching { File("/proc/self/cmdline").inputStream().use{input->
                val buf=ByteArray(256)
                val count=input.read(buf)
                String(buf,0,count,Charsets.UTF_8).substringBefore('\u0000')
            }}.getOrNull() ?: getSystemService(android.app.ActivityManager::class.java)
                .runningAppProcesses?.firstOrNull { it.pid==android.os.Process.myPid() }?.processName
        if(processName=="$packageName:engine")return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel("vpn","连接状态",NotificationManager.IMPORTANCE_LOW),
            NotificationChannel("alert","保护与隐私提醒",NotificationManager.IMPORTANCE_HIGH)
        ))
        Store.init(this)
        Store.scope.launch {
            File(cacheDir,"clean").listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>86_400_000L }?.forEach {it.delete()}
        }
    }
}

fun InputStream.bounded(max:Int=MAX_IMPORT):ByteArray {
    val out=ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while (true) {
        val n=read(buffer)
        if(n<0) break
        demand(out.size()+n<=max,"数据量超过限制")
        out.write(buffer,0,n)
    }
    return out.toByteArray()
}

object Backup {
    private val magic="DARRIO-BACKUP-1\n".toByteArray()
    private fun key(password:CharArray,salt:ByteArray):SecretKey {
        val spec=PBEKeySpec(password,salt,320000,256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES") }
        finally {spec.clearPassword();password.fill('\u0000')}
    }
    fun encode(data:VaultData, password:CharArray):ByteArray {
        demand(password.size>=10,"备份密码至少 10 个字符")
        val salt=ByteArray(16).also{SecureRandom().nextBytes(it)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(password,salt))
        cipher.updateAAD(magic)
        return magic+salt+cipher.iv+cipher.doFinal(data.json().toByteArray())
    }
    fun decode(raw:ByteArray,password:CharArray):VaultData {
        val i=magic.size
        demand(raw.size>i+44 && raw.copyOfRange(0,i).contentEquals(magic),"这不是Darrio的加密备份")
        try {
            val c=Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE,key(password,raw.copyOfRange(i,i+16)),GCMParameterSpec(128,raw,i+16,12))
            c.updateAAD(magic)
            val data=VaultData.parse(String(c.doFinal(raw,i+28,raw.size-i-28),Charsets.UTF_8))
            data.nodes.forEach(CoreSpec::validate)
            data.feeds.forEach { checkHttps(it.url) }
            return data
        } catch(_:Exception){issue("无法解密，请检查密码和文件完整性")}
    }
}

object Store {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    lateinit var app:Application
        private set
    val prefs by lazy {app.getSharedPreferences("local",Context.MODE_PRIVATE)}
    private val file by lazy { AtomicFile(File(app.noBackupFilesDir,"vault.v1")) }
    private const val KEY="darrio.local.v1"
    private val key:SecretKey by lazy {
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        store.getKey(KEY,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    private val _data=MutableStateFlow(VaultData())
    val data=_data.asStateFlow()
    val state=MutableStateFlow(Connection())
    val options=MutableStateFlow(Options())
    val events=MutableStateFlow<List<String>>(emptyList())
    val fault=MutableStateFlow("")
    val ready=CompletableDeferred<Unit>()
    val loaded=MutableStateFlow(false)
    val targetPackage get()=if(BuildConfig.DEBUG && prefs.getBoolean("test_target",false)) "app.darrio.fixture" else CLAUDE
    fun init(context:Application) {
        app=context
        with(prefs) {
            options.value=Options(getInt("interval",5),getInt("delay",3500),getInt("loss",40),getInt("ipInterval",60),
                getString("endpoint",DEFAULT_CHECK)!!,getString("ping",DEFAULT_PING)!!,getBoolean("direct",false),
                getBoolean("watch",false),getInt("theme",0),getString("dns","1.1.1.1")!!,getBoolean("httpsDns",true),
                getBoolean("check",true),getBoolean("onboarded",false),getBoolean("mask",true))
            events.value=getString("events","").orEmpty().lines().filter(String::isNotBlank)
            if(getBoolean("wasActive",false)) state.value=Connection(Phase.LOST,"上次连接意外结束，请重新验证")
        }
        scope.launch {
            try {
                if(file.baseFile.exists() || File(file.baseFile.path+".bak").exists()){
                    val packet=file.readFully()
                    val c=Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,packet,0,12))
                    _data.value=VaultData.parse(String(c.doFinal(packet,12,packet.size-12),Charsets.UTF_8))
                }
            } catch(_:Exception){fault.value="无法读取本机密钥或节点库，已禁止覆盖。可用加密备份恢复。"}
            finally { loaded.value=true;ready.complete(Unit) }
            PhotoWatch.sync()
        }
    }

    @Synchronized fun change(recover:Boolean=false, f:(VaultData)->VaultData) {
        demand(ready.isCompleted,"正在读取本地节点")
        demand(recover || fault.value.isEmpty(),fault.value)
        val next=f(_data.value)
        demand(next.current!=null || next.nodes.isEmpty(),"当前节点不存在")
        val plain=next.json().toByteArray()
        demand(plain.size<=8*1024*1024,"本地节点库已满，请减少节点")
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key)
        val encrypted=c.iv+c.doFinal(plain)
        val dest=file.startWrite()
        try {dest.write(encrypted);file.finishWrite(dest)}
        catch(t:Throwable){file.failWrite(dest);throw t}
        _data.value=next
        fault.value=""
    }
    fun save(v:Options) {
        prefs.edit().putInt("interval",v.interval).putInt("delay",v.maxDelay).putInt("loss",v.lossLimit)
            .putInt("ipInterval",v.ipInterval).putString("endpoint",v.endpoint).putString("ping",v.ping).putBoolean("direct",v.compareDirect)
            .putBoolean("watch",v.watchPhotos).putInt("theme",v.theme).putString("dns",v.dns).putBoolean("httpsDns",v.dnsHttps)
            .putBoolean("check",v.checkEnv).putBoolean("onboarded",v.onboarded).putBoolean("mask",v.mask).apply()
        options.value=v
        PhotoWatch.sync()
    }
    @Synchronized fun record(message:String) {
        val time=SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(Date())
        events.value=(listOf("$time   $message")+events.value).take(150)
        prefs.edit().putString("events",events.value.joinToString("\n")).apply()
    }
    @Synchronized fun clearLog() { events.value=emptyList();prefs.edit().remove("events").apply() }
    fun note(c:Connection) {
        if(c.phase!=state.value.phase || c.note!=state.value.note) record(c.phase.title+"  "+c.note)
        state.value=c
    }
}
fun checkHttps(value:String) {
    val url=value.toHttpUrlOrNull()
    demand(url!=null && url.isHttps && url.username.isEmpty() && url.password.isEmpty(),"请输入有效的 HTTPS 网址")
}
object Feeds {
    private val http=OkHttpClient.Builder().followRedirects(true).followSslRedirects(false).callTimeout(25,TimeUnit.SECONDS).build()
    fun get(url:String,label:String,existing:Feed?=null):Pair<Feed,ImportResult> {
        checkHttps(url)
        val uri=url.toHttpUrlOrNull()!!
        val body=http.newCall(Request.Builder().url(uri).header("User-Agent","Darrio/"+BuildConfig.VERSION_NAME).build()).execute().use {
            demand(it.isSuccessful && it.request.url.isHttps, "订阅下载失败，请检查链接和权限")
            it.body?.byteStream()?.bounded()?.toString(Charsets.UTF_8) ?:issue("订阅内容为空")
        }
        val feed=Feed(existing?.id ?: url.toByteArray().sha256(),label.cleanTitle().ifBlank {uri.host},url,System.currentTimeMillis())
        return feed to Importer.parse(body)
    }
}

