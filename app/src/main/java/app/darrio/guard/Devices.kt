package app.darrio.guard

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Color
import android.location.LocationManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.util.Locale
import java.util.TimeZone

enum class CheckState { OK, WARN, MANUAL }
data class CheckItem(val label:String,val value:String,val state:CheckState,val action:Intent,val help:String)

object Devices {
    fun abiProblem(c:Context)=NativeAbi.issueFor(Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
        runCatching { android.system.Os.uname().machine }.getOrDefault(""),c.applicationInfo.nativeLibraryDir.orEmpty())
    fun installed(c:Context,pkg:String=Store.targetPackage)=runCatching {
        c.packageManager.getApplicationInfo(pkg,0).enabled
    }.getOrDefault(false)
    fun stopped(c:Context):Boolean?= runCatching {
        val info=c.packageManager.getApplicationInfo(Store.targetPackage,0)
        (info.flags and ApplicationInfo.FLAG_STOPPED)!=0
    }.getOrNull()
    fun details(c:Context,pkg:String=Store.targetPackage)=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",pkg,null))
    fun ownDetails(c:Context)=details(c,c.packageName)
    fun managed(c:Context):Boolean {
        if(Build.VERSION.SDK_INT>=30)return c.getSystemService(UserManager::class.java).isManagedProfile
        return owner(c) && runCatching{c.getSystemService(DevicePolicyManager::class.java).isManagedProfile(admin(c))}.getOrDefault(false)
    }
    fun owner(c:Context)=c.getSystemService(DevicePolicyManager::class.java).isProfileOwnerApp(c.packageName)
    fun supportsWork(c:Context)=runCatching{
        c.packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS) &&
            c.getSystemService(DevicePolicyManager::class.java).isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
    }.getOrDefault(false)
    fun admin(c:Context)=ComponentName(c,WorkAdmin::class.java)
    fun provision(c:Context)=Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
        .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,admin(c))
    fun assist(c:Context)=c.getSystemService(AccessibilityManager::class.java).getEnabledAccessibilityServiceList(
        android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any{
        it.resolveInfo.serviceInfo.packageName==c.packageName && it.resolveInfo.serviceInfo.name==ScreenGuard::class.java.name
    }
    fun toast(c:Context,message:String) {Handler(Looper.getMainLooper()).post{Toast.makeText(c,message,Toast.LENGTH_LONG).show()} }
    fun launch(c:Context,i:Intent?,fallback:Intent?=Intent(Settings.ACTION_SETTINGS)):Boolean{
        if(i!=null && runCatching{c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true}.getOrDefault(false))return true
        if(fallback!=null) runCatching{ c.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        toast(c,"没有可用入口，请在系统设置中手动查找")
        return false
    }
    fun openClaude(c:Context) {
        if(!Store.state.value.protected) {toast(c,"请先完成网络验证");return}
        launch(c,c.packageManager.getLaunchIntentForPackage(Store.targetPackage),details(c))
    }
    const val STORE_URL="https://play.google.com/store/apps/details?id=$CLAUDE"
    // A package called com.android.vending can be the system licence checker without a store activity.
    fun openStore(c:Context):Boolean {
        val play=Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=$CLAUDE")).setPackage("com.android.vending")
        val web=Intent(Intent.ACTION_VIEW,Uri.parse(STORE_URL)).addCategory(Intent.CATEGORY_BROWSABLE)
        return listOf(play,web).any { target->
            runCatching { c.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }
    fun installWork(c:Context):Boolean {
        if(managed(c) && owner(c)) {
            val manager=c.getSystemService(DevicePolicyManager::class.java)
            if(Build.VERSION.SDK_INT>=28 && runCatching{
                manager.isAffiliatedUser && manager.installExistingPackage(admin(c),CLAUDE)
            }.getOrDefault(false)){
                toast(c,"已在工作资料中安装，账号数据保持独立")
                return true
            }
            runCatching{manager.enableSystemApp(admin(c),"com.android.vending")}
        }
        return openStore(c)
    }
    fun copyOfficialAddress(c:Context):Boolean=runCatching {
        c.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Claude 官方安装页",STORE_URL))
    }.isSuccess
    fun provisioned(c:Context) {
        if(!managed(c) || !owner(c))return
        val mgr=c.getSystemService(DevicePolicyManager::class.java)
        runCatching {mgr.setProfileName(admin(c),"Darrio")}
        runCatching {mgr.setProfileEnabled(admin(c))}
    }
    fun notifications(c:Context)=androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled()
    private fun setting(c:Context,name:String):Boolean?=runCatching {Settings.Global.getInt(c.contentResolver,name)==1}.getOrNull()
    fun checklist(c:Context,node:Node?=Store.data.value.current):List<CheckItem> {
        val pkg=Store.targetPackage
        val work=managed(c)
        val sys=c.resources.configuration
        val languages=(0 until sys.locales.size()).map {sys.locales[it]}
        val zone=TimeZone.getDefault()
        val loc=if(Build.VERSION.SDK_INT>=28) c.getSystemService(LocationManager::class.java).isLocationEnabled else
            Settings.Secure.getInt(c.contentResolver,Settings.Secure.LOCATION_MODE,0)!=0
        val region=node?.region.orEmpty()
        val timeMatches=region.isEmpty() || android.icu.util.TimeZone.getAvailableIDs(region).any {it==zone.id}
        val langMatches=region.isEmpty() || languages.firstOrNull()?.country.equals(region,true)
        val info=runCatching{c.packageManager.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS)}.getOrNull()
        val granted=info?.requestedPermissions?.withIndex()?.any{(i,p)->
            (p==Manifest.permission.ACCESS_FINE_LOCATION || p==Manifest.permission.ACCESS_COARSE_LOCATION) &&
                ((info.requestedPermissionsFlags?.getOrNull(i) ?: 0) and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0
        } ?:false
        val tele=c.getSystemService(TelephonyManager::class.java)
        val sim=runCatching{tele?.simOperator.orEmpty()}.getOrDefault("")
        val simState=runCatching{tele?.simState}.getOrNull()
        val flight=setting(c,Settings.Global.AIRPLANE_MODE_ON)
        val ss=Store.state.value
        val vpn=Intent(Settings.ACTION_VPN_SETTINGS)
        val location=Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        val saving=c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        fun state(v:Boolean?)=when(v){true->CheckState.OK;false->CheckState.WARN;null->CheckState.MANUAL}
        val wifi=setting(c,"wifi_scan_always_enabled")
        val bt=setting(c,"ble_scan_always_enabled")
        val rows=mutableListOf<CheckItem>()
        abiProblem(c)?.let {
            rows+=CheckItem("安装包架构","需要通用版",CheckState.WARN,ownDetails(c),
                it+"。请保留当前数据，从原下载渠道获取相同签名的安装包。")
        }
        val usable=info!=null && info.applicationInfo?.enabled==true
        rows+=CheckItem("Claude",if(info==null)"当前空间未找到" else if(!usable)"已安装但未启用" else "已安装"+(info.versionName?.let{" · $it"} ?: ""),state(usable),
            if(info==null)Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id=$CLAUDE")) else details(c),
            "应用与 Darrio 必须安装在同一空间。安装后仍找不到时，请检查是否被停用、位于分身或工作资料中。")
        rows+=CheckItem("时区与日期",zone.id+" · "+(if(setting(c,"auto_time_zone")==true)"自动" else "手动或未知"),state(if(region.isEmpty())null else timeMatches),Intent(Settings.ACTION_DATE_SETTINGS),
            "核对当地的时间、日期和时区。可在节点详情设置地区代码，用于本地比对。")
        rows+=CheckItem("语言顺序",languages.take(2).joinToString(" / "){it.toLanguageTag()},
            state(if(region.isEmpty())null else langMatches),Intent(Settings.ACTION_LOCALE_SETTINGS),"按实际使用情况核对前两种系统语言。地区不一致只作提醒。")
        rows+=CheckItem("系统字体","缩放 "+(sys.fontScale*100).toInt()+"%",CheckState.MANUAL,Intent(Settings.ACTION_DISPLAY_SETTINGS),"厂商字体名称无法统一获取，可在显示设置中人工检查。")
        rows+=CheckItem("系统定位",if(loc)"已开启" else "已关闭",state(!loc),location,"关闭系统定位会影响导航等应用，请自行选择。")
        rows+=CheckItem("无线网络与蓝牙扫描",when {wifi==true||bt==true->"仍有扫描开启";wifi==false&&bt==false->"已关闭";else->"需手动确认"},
            state(if(wifi==true||bt==true)false else if(wifi==null||bt==null)null else true),location,
            "在定位服务中检查 Wi-Fi 扫描和蓝牙扫描，部分系统需要在更多设置中查找。")
        rows+=CheckItem("Claude 定位权限",if(info==null)"无法读取" else if(granted)"已授予" else "未授予或未申请",
            state(if(info==null)null else !granted),details(c),"在权限管理中核对精确位置和大致位置。")
        rows+=CheckItem("电话卡与飞行模式", when{
            sim.startsWith("460")->"主卡为中国大陆运营商"
            sim.isNotBlank()->"主卡国家码 "+sim.take(3)
            simState==TelephonyManager.SIM_STATE_ABSENT->"未检测到主卡"
            else -> "主卡状态未知"
        }+if(flight==true)" · 飞行模式" else "", state(if(sim.isEmpty())null else !sim.startsWith("460")),
            Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS),"仅检查系统可见的主卡，不读取号码。双卡和电子卡需自行核对。可根据需要停用电话卡或使用飞行模式配合无线网络。请先确认通话与短信不会受影响。")
        rows+=CheckItem("始终开启 VPN",if(!ss.active || Build.VERSION.SDK_INT<29)"需在系统中查看" else if(ss.always)"已开启" else "未开启",
            state(if(!ss.active || Build.VERSION.SDK_INT<29)null else ss.always),vpn,"选择 Darrio 后可设置开机恢复。始终开启时由系统控制关闭。")
        rows+=CheckItem("阻止未通过 VPN 的连接",if(!ss.active || Build.VERSION.SDK_INT<29)"需在系统中查看" else if(ss.lockdown)"已开启" else "未开启",
            state(if(!ss.active || Build.VERSION.SDK_INT<29)null else if(work)ss.lockdown else !ss.lockdown),vpn,
            if(work)"建议在独立工作资料中启用。同空间中其他应用会失去联网能力。" else "个人空间不建议开启，否则微信等未加入允许列表的应用会断网。未开启时，系统撤销 VPN 后无法保证阻断。")
        rows+=CheckItem("相机保存位置","需手动确认",CheckState.MANUAL,Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            "在相机设置中查看「保存位置信息」。Darrio 不会修改其他应用的设置。")
        rows+=CheckItem("启动提醒",if(assist(c))"已开启" else "可选",if(assist(c))CheckState.OK else CheckState.MANUAL,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),"仅比对前台窗口的来源包名，判断是否进入或离开 Claude。异常时遮挡 Claude，不读取文字、不保存应用列表、不模拟点击。")
        rows+=CheckItem("通知权限",if(notifications(c))"已允许" else "未开启",state(notifications(c)),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName),"用于通知网络异常和本地隐私风险。")
        val maker=Build.MANUFACTURER.lowercase(Locale.ROOT)
        val path=when(maker){
            "oppo","oneplus","realme" -> "电池 → 更多设置 → 应用耗电管理，检查允许后台活动与自启动。"
            "vivo","iqoo" -> "电池 → 后台耗电管理，查看高耗电和自启动权限。"
            "xiaomi","redmi","poco" -> "应用管理 → Darrio → 省电策略，检查后台限制和自启动。"
            "huawei","honor" -> "电池 → 应用启动管理，检查自动启动与后台活动。"
            "samsung" -> "电池 → 后台使用限制，检查休眠应用。"
            else -> "在电池设置中检查 Darrio 后台活动限制。"
        }
        rows+=CheckItem("后台运行",Build.MANUFACTURER+" · "+if(saving)"已忽略电池优化" else "受系统管理",
            state(if(saving)true else null),Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),path)
        return rows
    }
}

class WorkAdmin:DeviceAdminReceiver(){
    override fun onProfileProvisioningComplete(context:Context,intent:Intent)=Devices.provisioned(context)
}
class ProfileModeActivity:Activity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(Build.VERSION.SDK_INT>=31){
            val allowed=intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES).orEmpty()
            val mode=if(Build.VERSION.SDK_INT>=33 && DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE_ON_PERSONAL_DEVICE in allowed)
                DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE_ON_PERSONAL_DEVICE else DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
            if(allowed.isEmpty() || mode in allowed)setResult(RESULT_OK,Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE,mode))
        }
        finish()
    }
}
class ProfileReadyActivity:Activity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(Devices.managed(this) && Devices.owner(this)){Devices.provisioned(this);setResult(RESULT_OK)}
        finish()
    }
}

class ScreenGuard:AccessibilityService(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val wm by lazy {getSystemService(WindowManager::class.java)}
    private var shade:View?=null
    private var visible=false
    private var observer:Job?=null
    // Some Android releases only append package filters. A fixed filter cannot report departure.
    // Compare the window source only, without inspecting text, retaining a package list or logging events.
    override fun onServiceConnected(){
        super.onServiceConnected()
        observer?.cancel()
        observer=scope.launch {
            Store.state.collect{if(it.protected)removeShade() else if(visible)show()}
        }
    }
    override fun onAccessibilityEvent(e:AccessibilityEvent?) {
        if(e?.eventType!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)return
        val source=e.packageName?.toString() ?:return
        if(source!=Store.targetPackage) {
            if(e.className?.toString()?.startsWith("android.inputmethodservice.")==true)return
            if(source==packageName && shade!=null)return
            if(visible || shade!=null)dismiss()
            return
        }
        visible=true
        if(!Store.state.value.protected)show()
    }
    private fun show(){
        if(shade!=null)return
        val density=resources.displayMetrics.density
        fun px(dp:Int)=(dp*density).toInt()
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setPadding(px(28),px(40),px(28),px(40))
        }
        val container=ScrollView(this).apply{
            isFillViewport=true
            setBackgroundColor(Color.rgb(39,35,32))
            addView(content,FrameLayout.LayoutParams(-1,-2))
        }
        content.addView(ImageView(this).apply{setImageResource(R.mipmap.ic_launcher)},LinearLayout.LayoutParams(px(76),px(76)))
        fun line(text:String,size:Float) {
            content.addView(TextView(this).apply {this.text=text;textSize=size;gravity=Gravity.CENTER;setTextColor(Color.WHITE);setPadding(px(4),px(6),px(4),px(8))})
        }
        line("Darrio",18f)
        line(if(Store.state.value.blocked)"已阻断流量" else "连接尚未通过验证",24f)
        line("请先离开 Claude，检查节点或前往应用信息，点击「强行停止」。",16f)
        fun button(title:String,action:()->Unit){
            val main=title=="打开 Darrio"
            content.addView(Button(this).apply{
                text=title
                textSize=16f
                isAllCaps=false
                setTextColor(Color.WHITE)
                background=android.graphics.drawable.GradientDrawable().apply{
                    setColor(if(main) Color.rgb(181,71,37) else Color.rgb(72,65,58))
                    cornerRadius=px(16).toFloat()
                }
                setPadding(px(10),px(12),px(10),px(12))
                setOnClickListener {dismiss();action()}
            },LinearLayout.LayoutParams(-1,-2).apply{topMargin=px(12)})
        }
        button("打开 Darrio"){Devices.launch(this,Intent(this,MainActivity::class.java))}
        button("前往应用信息"){Devices.launch(this,Devices.details(this))}
        button("返回桌面"){performGlobalAction(GLOBAL_ACTION_HOME)}
        val params=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE)
        runCatching{wm.addView(container,params);shade=container}
    }
    private fun dismiss(){visible=false;removeShade()}
    private fun removeShade(){
        shade?.let {runCatching{wm.removeView(it)}};shade=null
    }
    override fun onInterrupt()=dismiss()
    override fun onDestroy(){scope.cancel();dismiss();super.onDestroy()}
}

