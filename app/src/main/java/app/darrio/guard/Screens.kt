package app.darrio.guard

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.*

enum class Page { HOME,NODES,CHECK,PHOTO,SETTINGS }
enum class Window { ADD, RULES, SCAN, LINK, MANUAL, FEED, IMPORT, DETAIL, CHANGE, WORK, PRECHECK,
    STOP, LOG, METRICS, PHOTO_IN, HELP, MONITOR, BACKUP, INFO, PRIVACY, WATCH, CHECK_ITEM, ALBUM, PROFILE, FILE_IN, OFFLINE_SWITCH, OVPN, UPDATE }
class Hub(val host:MainActivity,private val scope:CoroutineScope) {
    var page by mutableStateOf(Page.HOME)
    var dialog by mutableStateOf<Window?>(null)
    var selectedNode by mutableStateOf<Node?>(null)
    var checked by mutableStateOf<CheckItem?>(null)
    var sharedFile by mutableStateOf<Uri?>(null)
    var incoming by mutableStateOf<List<Uri>>(emptyList())
    var link by mutableStateOf("")
    var feed by mutableStateOf<Feed?>(null)
    var preview by mutableStateOf<ImportResult?>(null)
    var collection by mutableStateOf<List<Photo>>(emptyList())
    var busy by mutableStateOf("")
    var error by mutableStateOf("")
    var checks by mutableStateOf<List<CheckItem>>(emptyList())
    var switchChecks by mutableStateOf<List<CheckItem>>(emptyList())
    var mainTarget by mutableStateOf(false)
    var goToStop by mutableStateOf(false)
    private var ticket=0L
    fun nav(p:Page){page=p;close()}
    fun close(){dialog=null;error="";link="";preview=null;feed=null;incoming=emptyList();sharedFile=null;selectedNode=null}
    fun show(w:Window){dialog=w;error=""}
    fun say(s:String)=Devices.toast(host,s)
    fun refresh(){
        scope.launch {
            val result=withContext(Dispatchers.IO){runCatching {Devices.checklist(host)}.getOrDefault(emptyList())}
            checks=result
            mainTarget=Devices.installed(host)
        }
    }
    fun <T> job(msg:String,block:()->T,success:(T)->Unit){
        if(busy.isNotEmpty()){say("请稍候，上一项操作仍在进行");return}
        val id=++ticket
        error=""
        busy=msg
        scope.launch {
            try {
                val data=withContext(Dispatchers.IO){block()}
                // Result callbacks can enqueue a second operation, for example reading then parsing.
                busy=""
                success(data)
            } catch(e:CancellationException){throw e}
            catch(e:Throwable){
                if(e is VirtualMachineError && e !is OutOfMemoryError)throw e
                val desc=when(e){
                    is UserIssue->e.reason
                    is SecurityException->"权限不足或文件授权已过期，请重新选择"
                    is java.io.IOException -> "读取或连接失败，请检查文件、网络及服务地址"
                    is OutOfMemoryError -> "图片过大，请选择分辨率较低的副本"
                    else->"操作失败，请检查输入内容和设备支持情况"
                }
                error=desc;say(desc)
            } finally{if(id==ticket)busy=""}
        }
    }
    fun mutate(message:String="已保存",block:(VaultData)->VaultData){
        job("正在保存",{Store.change(f=block)}){close();say(message);refresh()}
    }
    fun run(action:String,target:String=""){
        goToStop=action==GuardService.STOP || action==GuardService.SWITCH
        runCatching{GuardService.command(host,action,target)}.onFailure{goToStop=false;say("无法启动服务，请检查系统限制")}
    }
    fun start(){
        if(!Store.loaded.value){say("正在读取节点");return}
        if(Store.fault.value.isNotBlank()){show(Window.BACKUP);return}
        if(Store.data.value.current==null){show(Window.ADD);return}
        refresh()
        if(!Devices.installed(host)){show(Window.WORK);return}
        Devices.abiProblem(host)?.let{say(it);nav(Page.CHECK);return}
        if(!Store.options.value.onboarded || Store.options.value.checkEnv || otherVpn())show(Window.PRECHECK)
        else host.connect()
    }
    fun otherVpn():Boolean {
        val c=host.getSystemService(android.net.ConnectivityManager::class.java)
        return !Store.state.value.active && c.getNetworkCapabilities(c.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)==true
    }
    fun present(result:ImportResult,source:Feed?=null){
        if(result.originalRules){show(Window.RULES);say("这是内置的原始分流规则，无需重复导入");return}
        feed=source;preview=result;show(Window.IMPORT)
    }
    fun importText(value:String){
        val clean=value.trim()
        if(Tunnels.needsLogin(clean)){link=clean;show(Window.OVPN);return}
        if(clean.startsWith("https://") && !clean.contains('\n') && !clean.substringBefore('?').contains('@') &&
            (clean.removePrefix("https://").contains('/') || !clean.removePrefix("https://").contains(':'))){
            link=clean;feed=null;show(Window.FEED);return
        }
        job("正在解析节点",{Importer.parse(clean)}){present(it)}
    }
    fun readFile(u:Uri) {
        job("正在读取配置",{Photos.input(host,u).use{it.bounded().toString(Charsets.UTF_8)}}){importText(it)}
    }
    fun confirmSwitch(n:Node){
        selectedNode=n
        if(Store.data.value.selected==n.id)show(Window.DETAIL)
        else job("正在核对目标节点的使用环境",{Devices.checklist(host,n)}){
            switchChecks=it
            show(Window.CHANGE)
        }
    }
    fun inspect(list:List<Uri>){
        if(list.size>Photos.MAX_COUNT){say("每次最多选择 20 张照片");return}
        nav(Page.PHOTO)
        job("正在本机检查照片",{
            list.distinct().map{u->try {Photos.inspect(host,u)}catch(_:Exception){Photo(u,failure="文件不可用，请重新选择")}}
        }){collection=it}
    }
    fun qr(uri:Uri){
        job("正在本机识别二维码",{Qr.decodeImage(host,uri)}){importText(it)}
    }
}
@Composable fun DarrioRoot(host:MainActivity){
    val scope=rememberCoroutineScope()
    val ui=remember(host){Hub(host,scope)}
    val data by Store.data.collectAsStateWithLifecycle()
    val c by Store.state.collectAsStateWithLifecycle()
    val prefs by Store.options.collectAsStateWithLifecycle()
    val alert by Store.fault.collectAsStateWithLifecycle()
    val launch by host.received
    val review by PhotoWatch.review.collectAsStateWithLifecycle()
    LaunchedEffect(review,ui.busy){
        val uri=review
        if(uri!=null && ui.busy.isEmpty() && PhotoWatch.review.compareAndSet(uri,null))ui.inspect(listOf(uri))
    }
    val epoch by host.tick
    var saved by rememberSaveable{mutableIntStateOf(0)}
    LaunchedEffect(Unit){ui.page=Page.entries[saved]}
    LaunchedEffect(ui.page){saved=ui.page.ordinal}
    LaunchedEffect(epoch,c.phase,c.lockdown,c.always,data.selected,data.current?.region){ui.refresh()}
    LaunchedEffect(launch){
        launch?.let {s->
            host.received.value=null
            when {
                s.images.isNotEmpty()->{ui.incoming=s.images;ui.show(Window.PHOTO_IN)}
                s.file!=null->{ui.sharedFile=s.file;ui.show(Window.FILE_IN)}
                else->{ui.link=s.text;ui.show(Window.LINK)}
            }
        }
    }
    var previousPhase by remember{mutableStateOf(c.phase)}
    LaunchedEffect(c.phase){
        // A cold start from the share chooser must retain the received image or file.
        if(previousPhase!=c.phase && c.phase in setOf(Phase.WAIT_STOP,Phase.BLOCKED,Phase.LOST))ui.nav(Page.HOME)
        previousPhase=c.phase
        if(c.phase==Phase.WAIT_STOP && ui.goToStop){
            ui.goToStop=false
            if(Devices.stopped(host)!=true) Devices.launch(host,Devices.details(host))
        }
    }
    val secure=ui.dialog in setOf(Window.LINK,Window.FEED,Window.MANUAL,Window.BACKUP,Window.DETAIL,Window.OVPN,Window.SCAN,Window.IMPORT,Window.MONITOR,Window.PRIVACY,Window.METRICS,Window.UPDATE)
    DisposableEffect(secure){
        if(secure)host.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {if(secure)host.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)}
    }
    BackHandler(enabled=ui.dialog==null && ui.page!=Page.HOME){ui.nav(Page.HOME)}
    DarrioTheme(host,prefs.theme) {
        Scaffold(containerColor=colors.background,bottomBar={BottomBar(ui)},contentWindowInsets=WindowInsets.statusBars.union(WindowInsets.displayCutout)){padding->
            Box(Modifier.fillMaxSize().padding(padding),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=650.dp).fillMaxWidth().fillMaxHeight().padding(horizontal=20.dp)) {
                    Header(ui)
                    if(alert.isNotBlank()) Hint(alert,true)
                    if(ui.busy.isNotBlank() && ui.dialog==null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Muted(ui.busy)
                    }
                    if(ui.error.isNotBlank() && ui.dialog==null) Hint(ui.error,true)
                    key(ui.page){
                        if(ui.page==Page.NODES) NodeList(ui,data,c)
                        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=26.dp)){
                            when(ui.page){
                                Page.HOME->Home(ui,data,c,prefs)
                                Page.CHECK->Checks(ui,c)
                                Page.PHOTO->Gallery(ui)
                                Page.SETTINGS->SettingsPage(ui,prefs,c)
                                else->Unit
                            }
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalSheetProgress provides ui.busy) {
            when(ui.dialog){
                Window.ADD,Window.SCAN,Window.LINK,Window.FEED,Window.MANUAL,Window.DETAIL,Window.IMPORT,
                Window.FILE_IN,Window.OFFLINE_SWITCH,Window.OVPN,Window.CHANGE,Window.RULES-> NodeDialogs(ui,data,c)
                Window.PHOTO_IN,Window.ALBUM,Window.WATCH->PhotoDialogs(ui)
                null->Unit
                else->OtherDialogs(ui,c,prefs)
            }
        }
        if(ui.error.isNotBlank() && ui.dialog!=null && ui.busy.isBlank()) {
            AlertDialog(onDismissRequest={ui.error=""},title={Text("操作未完成")},text={Text(ui.error)},
                confirmButton={TextButton(onClick={ui.error=""}){Text("知道了")}})
        }
    }
}
@Composable fun Header(ui:Hub) {
    val icon=when(ui.page) {
        Page.HOME->glyph.History
        Page.NODES->glyph.Add
        Page.CHECK->glyph.Refresh
        Page.PHOTO->glyph.Info
        Page.SETTINGS->glyph.HelpOutline
    }
    val text=listOf("连接记录","添加节点","刷新检查","照片说明","使用指南")[ui.page.ordinal]
    val title=listOf("Darrio","我的节点","环境自检","照片隐私","设置")[ui.page.ordinal]
    Row(Modifier.fillMaxWidth().heightIn(min=78.dp).padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
        if(ui.page==Page.HOME) {
            Brand(37)
            Space(10)
            Text("Darrio",fontSize=29.sp,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,color=colors.onSurface,letterSpacing=(-.8).sp)
        }else TextLine(title,25,true)
        Spacer(Modifier.weight(1f))
        if(ui.page==Page.NODES) IconButton(onClick={ui.show(Window.RULES)}){Glyph(glyph.AltRoute,"查看分流规则")}
        IconButton(onClick={when(ui.page){
            Page.HOME->ui.show(Window.LOG)
            Page.CHECK->{ui.refresh();ui.say("已重新检查")}
            Page.PHOTO->ui.show(Window.ALBUM)
            Page.SETTINGS->ui.show(Window.HELP)
            Page.NODES->ui.show(Window.ADD)
        }},colors=IconButtonDefaults.iconButtonColors(containerColor=if(ui.page==Page.NODES)colors.primary else colors.surfaceContainer,
            contentColor=if(ui.page==Page.NODES)colors.onPrimary else colors.onSurface)) {
            Glyph(icon,text, size=23)
        }
    }
}
@Composable fun Brand(size:Int){
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size*.28f).dp))
        .background(Brush.linearGradient(listOf(Color(0xFFE78B60),Color(0xFFBE492B)))),contentAlignment=Alignment.Center){
        Image(painterResource(R.drawable.icon_light),null,Modifier.fillMaxSize().scale(1.27f))
    }
}
@Composable fun BottomBar(ui:Hub){
    Surface(color=colors.surface){
        Column(Modifier.navigationBarsPadding()){
            Line()
            Row(Modifier.fillMaxWidth().heightIn(min=72.dp),verticalAlignment=Alignment.CenterVertically){
                val names=listOf("概览","节点","自检","照片","设置")
                val icons=listOf(glyph.GridView,glyph.Hub,glyph.FactCheck,glyph.PhotoLibrary,glyph.Tune)
                Page.entries.forEachIndexed{i,p->
                    val selected=p==ui.page
                    val tone=if(selected)colors.primary else colors.onSurfaceVariant
                    Column(Modifier.weight(1f).clickable{ui.nav(p)}.padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.clip(CircleShape).background(if(selected)colors.primaryContainer else Color.Transparent).size(51.dp,31.dp),contentAlignment=Alignment.Center){
                            Glyph(icons[i],color=tone,size=22)
                        }
                        Gap(3);TextLine(names[i],12,selected,tone)
                    }
                }
            }
        }
    }
}

@Composable fun Dial(c:Connection){
    val ink=if(c.protected)colors.secondary else if(c.blocked || c.phase==Phase.LOST) colors.error else colors.primary
    val idle=c.phase==Phase.OFF || c.phase==Phase.LOST
    val busy=c.phase==Phase.VERIFYING || c.phase==Phase.PREPARING
    val icon=when {c.protected->glyph.VerifiedUser;c.blocked->glyph.Shield;busy->glyph.WifiFind;else->glyph.PowerSettingsNew}
    Box(Modifier.size(153.dp),contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxSize()) {
            val r=size.minDimension/2
            drawCircle(ink.copy(.055f),r*.87f)
            drawCircle(ink.copy(.055f),r*.74f)
            for(i in 0 until 64){
                val a=(Math.PI*2*i/64).toFloat()
                val p=Offset(cos(a),sin(a))
                val long=i%4==0
                drawLine(ink.copy(if(long).63f else .25f),center+p*(r*if(long).87f else .92f),center+p*(r*.99f),
                    (if(long)2f else 1.5f).dp.toPx(),StrokeCap.Round)
            }
            drawCircle(ink.copy(.14f),r*.67f,style=Stroke(1.dp.toPx()))
        }
        if(busy)CircularProgressIndicator(Modifier.size(100.dp),color=ink,strokeWidth=2.dp)
        Box(Modifier.size(86.dp).clip(CircleShape).background(Brush.linearGradient(
            if(idle)listOf(Color(0xFFED946B),Color(0xFFBD4524))
            else if(c.protected)listOf(Color(0xFF56A18C),Color(0xFF175F51))
            else listOf(Color(0xFFC05F4E),Color(0xFF96352C)))),contentAlignment=Alignment.Center){
            Glyph(icon,color=Color.White,size=41)
        }
    }
}
fun durationText(start:Long):String {
    val secs=(SystemClock.elapsedRealtime()-start).coerceAtLeast(0)/1000
    return String.format(Locale.ROOT,"%02d:%02d:%02d",secs/3600,secs/60%60,secs%60)
}
fun traffic(bytes:Long):String=when {
    bytes<1024->"$bytes B"
    bytes<1048576->"%.1f KB".format(bytes/1024f)
    else->"%.1f MB".format(bytes/1048576f)
}
@Composable fun Home(ui:Hub,data:VaultData,c:Connection,prefs:Options) {
    val n=data.current
    val work=remember{Devices.managed(ui.host)}
    val abiProblem=remember{Devices.abiProblem(ui.host)}
    val warn=c.blocked || c.phase==Phase.LOST || abiProblem!=null
    val tint=when{c.protected->colors.secondary;warn->colors.error;else->colors.primary}
    val verify=c.phase==Phase.PREPARING || c.phase==Phase.VERIFYING
    val desc=when{
        c.note.isNotBlank() && c.phase!=Phase.OFF -> c.note
        abiProblem!=null -> abiProblem
        n==null -> "请先导入自己的节点，再开启 Claude 保护"
        !ui.mainTarget->"请在当前空间安装 Claude"
        else->"就绪后再打开 Claude"
    }
    val task:()->Unit={
        when{
            c.protected->Devices.openClaude(ui.host)
            c.phase==Phase.BLOCKED->ui.run(GuardService.RESUME)
            c.phase==Phase.WAIT_STOP -> Devices.launch(ui.host,Devices.details(ui.host))
            else->ui.start()
        }
    }
    val action=when{
        c.protected->"打开 Claude"
        c.phase==Phase.WAIT_STOP->"前往强行停止"
        c.phase==Phase.BLOCKED->"重新验证并恢复"
        verify->"正在验证…"
        n==null->"添加节点"
        !ui.mainTarget->"设置使用空间"
        else->"开启保护"
    }
    val symbol=when{ c.protected->glyph.OpenInNew; c.blocked->glyph.RestartAlt; n==null->glyph.Add; else->glyph.PowerSettingsNew}
    val bg=tint.copy(.085f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(27.dp)).background(Brush.verticalGradient(listOf(bg,colors.surface)))
        .border(.9.dp,tint.copy(.16f),RoundedCornerShape(27.dp)).padding(horizontal=18.dp,vertical=16.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Glyph(if(work)glyph.WorkOutline else glyph.PersonOutline,color=colors.onSurfaceVariant,size=17)
            Space(5);Muted(if(work)"工作资料" else "个人空间")
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).background(colors.surface.copy(.78f)).clickable{ui.show(Window.RULES)}
                .padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                Glyph(glyph.AltRoute,color=tint,size=15);Space(5)
                TextLine("8 条分流规则",12,true,tint)
            }
        }
        Box(Modifier.clip(CircleShape).clickable(enabled=!verify,onClick=task)){Dial(c)}
        Gap(9)
        TextLine(c.phase.title,25,true,align=TextAlign.Center)
        Gap(4)
        if(c.protected){
            var elapsed by remember(c.started){mutableStateOf(durationText(c.started))}
            LaunchedEffect(c.started){while(isActive){elapsed=durationText(c.started);delay(1000)}}
            Text("已连接  $elapsed",color=colors.secondary,fontSize=14.sp,fontFamily=FontFamily.Monospace)
        }else TextLine(desc,14,tint=if(warn)colors.error else colors.onSurfaceVariant,align=TextAlign.Center)
        Gap(19)
        Action(action,symbol,Modifier.fillMaxWidth(),enabled=!verify,onClick=task)
        if(c.phase==Phase.BLOCKED || c.phase==Phase.LOST){
            TextButton(onClick={Devices.launch(ui.host,Devices.details(ui.host))},enabled=ui.mainTarget){
                Glyph(glyph.OpenInNew,size=17);Space(6);Text("前往强行停止 Claude")
            }
        }
        if(c.phase==Phase.WAIT_STOP) {
            Hint("请在系统应用信息中点「强行停止」，再返回检查。只有系统报告已停止才会继续。")
            if(c.always && c.pending==Pending.STOP && Devices.stopped(ui.host)==true){
                Action("管理始终开启设置",glyph.VpnKey,Modifier.fillMaxWidth(),secondary=true){
                    if(Devices.stopped(ui.host)==true)Devices.launch(ui.host,Intent(Settings.ACTION_VPN_SETTINGS))
                    else ui.say("请先强行停止 Claude")
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={ui.run(GuardService.CANCEL)}){Text("取消操作")}
                Spacer(Modifier.weight(1f))
                Action("检查停止状态",glyph.FactCheck,secondary=true){ui.run(GuardService.CHECK)}
            }
        } else if(c.active){
            Gap(6)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                if(!c.blocked)TextButton(onClick={ui.run(GuardService.HOLD)}){Glyph(glyph.PauseCircle,size=18,color=colors.error);Space(5);Text("紧急阻断",color=colors.error)}
                else TextButton(onClick={ui.nav(Page.NODES)}){Text("更换节点")}
                TextButton(onClick={ui.show(Window.STOP)}){Text(if(c.always)"管理系统连接" else "关闭连接",color=colors.onSurfaceVariant)}
            }
        }
    }
    Gap(14)
    Panel(pad=0) {
        RowItem(glyph.Hub,n?.title ?: "尚未添加节点",if(n==null)"支持扫码、相册、文件和订阅" else (n.label+"  ·  "+if(n.fixed)"固定出口" else "动态出口"),
            tint=colors.primary){if(n==null)ui.show(Window.ADD) else ui.nav(Page.NODES)}
        Line(63)
        Row(Modifier.fillMaxWidth().clickable{ui.show(Window.METRICS)}.padding(horizontal=17.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1.6f)){
                Muted("出口地址")
                Gap(4); TextLine(if(c.ip.isBlank())"待检测" else if(prefs.mask)c.ip.maskIp() else c.ip,15,true,limit=1)
            }
            Column(Modifier.weight(1f)){
                Muted("探测延迟")
                Gap(4);TextLine(if(c.latency==0)"—" else c.latency.toString()+" ms",15,true)
            }
            Glyph(glyph.ChevronRight,color=colors.outline,size=19)
        }
    }
    Gap(13)
    Panel(pad=0) {
        RowItem(glyph.WorkOutline,"使用空间",if(work)"工作资料内独立连接" else "可将 Claude 与日常应用分开",colors.secondary){ui.show(Window.WORK)}
        Line(63)
        val warnings=ui.checks.count {it.state==CheckState.WARN}
        RowItem(glyph.FactCheck,"环境自检",if(ui.checks.isEmpty())"正在检查系统环境" else "$warnings 项需留意 · 其余可手动核对",colors.secondary){ui.nav(Page.CHECK)}
    }
    Gap(4)
    Hint(if(c.active && !c.lockdown)"系统级阻断未开启。若 VPN 被撤销，Claude 可能直接联网。" else "仅接管 Claude。按原始规则，局域网和部分国内目标会直连。",icon=glyph.PrivacyTip)
}

