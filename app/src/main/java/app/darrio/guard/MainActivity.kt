package app.darrio.guard

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

data class Shared(val images:List<Uri> = emptyList(),val file:Uri?=null,val text:String="")

class MainActivity:ComponentActivity(){
    val received=mutableStateOf<Shared?>(null)
    val tick=mutableStateOf(0)
    val setup=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){
        tick.value++
        Devices.toast(this,if(it.resultCode==RESULT_OK)"请在工作资料中打开带公文包标记的 Darrio" else "未完成工作资料设置，仍可使用普通模式")
    }
    val vpnPermission=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){
        if(it.resultCode==RESULT_OK)launchVpn() else Devices.toast(this,"未授予 VPN 权限，保护未开启")
    }
    private val notifyPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){askVpn()}
    fun connect(){
        if(android.os.Build.VERSION.SDK_INT>=33 && !Devices.notifications(this) && !Store.prefs.getBoolean("askedNotifications",false)){
            Store.prefs.edit().putBoolean("askedNotifications",true).apply()
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }else askVpn()
    }
    private fun askVpn(){
        runCatching{
            val request=android.net.VpnService.prepare(this)
            if(request!=null)vpnPermission.launch(request) else launchVpn()
        }.onFailure{Devices.toast(this,"当前系统限制了 VPN 申请，请检查系统设置")}
    }
    private fun launchVpn(){
        runCatching {GuardService.command(this,GuardService.CONNECT)}.onFailure{Devices.toast(this,"无法启动连接，请检查系统后台限制")}
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        if(state==null)handle(intent)
        setContent { DarrioRoot(this) }
    }
    override fun onResume(){
        super.onResume()
        PhotoWatch.sync()
        tick.value++
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }
    private fun handle(intent:Intent){
        if(intent.action !in setOf(Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE))return
        val uris=runCatching {
            val list=mutableListOf<Uri>()
            if(intent.action==Intent.ACTION_SEND_MULTIPLE) {
                IntentCompat.getParcelableArrayListExtra(intent,Intent.EXTRA_STREAM,Uri::class.java)?.let{list.addAll(it)}
            }else IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java)?.let{ list.add(it) }
            intent.clipData?.let{content->
                for(i in 0 until minOf(content.itemCount,Photos.MAX_COUNT+1)) content.getItemAt(i).uri?.let{list.add(it)}
            }
            list.distinct().filter{uri->
                Photos.allowed(this,uri) && !uri.authority.orEmpty().substringAfterLast('@').startsWith(packageName+".",true) &&
                    (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0 &&
                    checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }.getOrDefault(emptyList())
        val t=runCatching {intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(MAX_IMPORT)?.toString().orEmpty()}.getOrDefault("")
        received.value=when{
            intent.type?.startsWith("image/")==true && uris.isNotEmpty()-> Shared(images=uris)
            uris.isNotEmpty()->Shared(file=uris.first())
            t.isNotBlank()->Shared(text=t)
            else->{Devices.toast(this,"没有收到可读取的文件。请在 Darrio 中选择照片或配置文件");null}
        }
    }
}

