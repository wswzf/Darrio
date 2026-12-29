package app.darrio.guard

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable fun Checks(ui:Hub,c:Connection) {
    val rows=ui.checks
    val icons=listOf(glyph.Apps,glyph.Schedule,glyph.Language,glyph.TextFields,glyph.LocationOn,glyph.WifiFind,glyph.LocationOff,
        glyph.SimCard,glyph.VpnKey,glyph.GppGood,glyph.CameraAlt,glyph.AccessibilityNew,glyph.NotificationsNone,glyph.BatterySaver)
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically){
            Badge(glyph.PhoneAndroid,size=47);Space(12)
            Column(Modifier.weight(1f)){
                TextLine(Build.MANUFACTURER+" "+Build.MODEL,16,true,limit=2)
                Muted("Android "+Build.VERSION.RELEASE+"  ·  "+if(Devices.managed(ui.host))"工作资料" else "个人空间")
            }
        }
        Gap(18)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
            for((state,title)in listOf(CheckState.OK to "已核对",CheckState.WARN to "需留意",CheckState.MANUAL to "手动确认")){
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                    TextLine(rows.count{it.state==state}.toString(),24,true,when(state){CheckState.OK->colors.secondary;CheckState.WARN->colors.primary;else->colors.onSurfaceVariant})
                    Muted(title)
                }
            }
        }
    }
    GroupTitle("系统与应用","使用空间"){ui.show(Window.WORK)}
    Panel(pad=0) {
        rows.forEachIndexed {index,i->
            if(index>0)Line(63)
            val tone=when(i.state){CheckState.OK->colors.secondary;CheckState.WARN->colors.primary;else->colors.onSurfaceVariant}
            val icon=when(i.state){CheckState.OK->glyph.CheckCircleOutline;CheckState.WARN->glyph.ErrorOutline;else->glyph.ChevronRight}
            RowItem(icons.getOrElse(index){glyph.Info},i.label,i.value,tone,tail={Glyph(icon,color=tone,size=20)}){
                ui.checked=i;ui.show(Window.CHECK_ITEM)
            }
        }
    }
    Hint("检查结果仅作参考。权限或设备限制导致的未知状态会单独标明。")
}
@Composable fun SettingsPage(ui:Hub,o:Options,c:Connection) {
    Panel(pad=0){
        RowItem(glyph.Tune,"网络监测","每 "+o.interval+" 秒探测 · 每 "+o.ipInterval+" 秒核对出口"){ui.show(Window.MONITOR)}
        Line(63)
        RowItem(glyph.AltRoute,"分流规则","二维码原文 · 8 条只读",colors.secondary){ui.show(Window.RULES)}
        Line(63)
        RowItem(glyph.WorkOutline,"使用空间","个人空间或独立工作资料"){ui.show(Window.WORK)}
        Line(63)
        RowItem(glyph.Shield,"启动提醒","系统无障碍辅助 · 自愿启用",colors.secondary){
            ui.checked=ui.checks.firstOrNull{it.label=="启动提醒"} ?: CheckItem("启动提醒","手动确认",CheckState.MANUAL,
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),"仅监听 Claude 窗口切换，在网络异常时提醒。不会读取聊天或模拟点击。")
            ui.show(Window.CHECK_ITEM)
        }
    }
    GroupTitle("隐私与数据")
    Panel(pad=0){
        SwitchItem(glyph.VisibilityOff,"隐藏出口地址","在首页遮挡部分 IP",o.mask){Store.save(o.copy(mask=it))}
        Line(63)
        SwitchItem(glyph.FactCheck,"连接前展示自检","每次开启前查看环境摘要",o.checkEnv){Store.save(o.copy(checkEnv=it))}
        Line(63)
        RowItem(glyph.History,"连接记录","仅保留最近 150 条",colors.secondary){ui.show(Window.LOG)}
        Line(63)
        RowItem(glyph.EnhancedEncryption,"加密备份与恢复","节点、订阅和出口绑定"){ui.show(Window.BACKUP)}
    }
    GroupTitle("外观")
    Choice(listOf("跟随系统","浅色","深色"),o.theme){Store.save(o.copy(theme=it))}
    GroupTitle("帮助")
    Panel(pad=0){
        RowItem(glyph.MenuBook,"使用指南"){ui.show(Window.HELP)}
        Line(63)
        RowItem(glyph.PrivacyTip,"隐私说明"){ui.show(Window.PRIVACY)}
        Line(63)
        RowItem(glyph.Info,"关于 Darrio","版本 "+BuildConfig.VERSION_NAME+" · 第三方许可"){ui.show(Window.INFO)}
    }
}
@Composable fun OtherDialogs(ui:Hub,c:Connection,o:Options) {
    val host=ui.host
    val managed=remember{Devices.managed(host)}
    val data by Store.data.collectAsStateWithLifecycle()
    when(ui.dialog){
        Window.STOP->{
            if(c.always)Confirm("由安卓系统管理连接","请先暂停流量并强行停止 Claude。关闭始终开启或撤销 VPN 后，系统可能恢复直连。","阻断并继续",ui::close){
                ui.close();ui.run(GuardService.STOP)
            } else Confirm("关闭当前连接？","Darrio 将先阻断流量。请在系统设置中强行停止 Claude，再返回核对。连接关闭后系统可能恢复直连。","阻断并继续",ui::close){
                ui.close();ui.run(GuardService.STOP)
            }
        }
        Window.PRECHECK->Sheet("连接前确认",ui::close){
            val n=data.current
            RowItem(glyph.Hub,n?.title.orEmpty(),if(n?.fixed==true)"固定出口 · 地址改变时阻断" else "动态出口 · 允许地址变化")
            Line()
            val issues=ui.checks.filter{it.state==CheckState.WARN}
            val manual=ui.checks.count{it.state==CheckState.MANUAL}
            GroupTitle("环境自检","查看全部"){ui.nav(Page.CHECK)}
            if(issues.isNotEmpty())TextLine(issues.joinToString("、"){it.label}+"需留意。",14,true,colors.primary)
            Muted("另有 $manual 项需人工确认。建议先核对当前空间和系统阻断设置。")
            if(ui.otherVpn())Hint("检测到其他 VPN。继续会替换同一空间的现有 VPN，请先确认不会影响其他应用。",true)
            Hint("仅接管当前空间的 Claude。二维码规则中内网与部分国内目标会直连。系统撤销 VPN 或结束服务后，应用内阻断可能失效。",true)
            Muted("连接时会通过节点访问出口和延迟检测服务。Darrio 无需账号，无法保证第三方账号状态。")
            TextButton(onClick={ui.show(Window.PRIVACY)}){Text("查看隐私与检测服务")}
            Action("确认并申请连接",glyph.PowerSettingsNew,Modifier.fillMaxWidth()){
                Store.save(o.copy(onboarded=true))
                ui.close();host.connect()
            }
        }
        Window.CHECK_ITEM->ui.checked?.let {item->
            Sheet(item.label,ui::close){
                Tag(item.value)
                Gap(15)
                TextLine(item.help)
                Gap(20)
                val missing=item.label=="Claude" && !Devices.installed(host)
                Action(if(missing)"安装与查找" else "打开系统设置",glyph.OpenInNew,Modifier.fillMaxWidth()){
                    if(missing)ui.show(Window.WORK) else {ui.close();Devices.launch(host,item.action)}
                }
            }
        }
        Window.WORK->SpaceSetup(ui,managed,c)
        Window.MONITOR->MonitorSetup(ui,o,c)
        Window.METRICS->Sheet("连接详情",ui::close){
            val entries=listOf(
                "当前状态" to c.phase.title, "节点协议" to (data.current?.label ?: "未选择"),
                "网络" to c.underlay.ifBlank {"待连接"},
                "出口策略" to (if(data.current?.fixed!=false)"固定" else "动态"),
                "最近出口" to (if(o.mask)c.ip.maskIp() else c.ip.ifBlank {"待检测"}),
                "最近验证" to if(c.lastIpTime==0L)"尚未验证" else SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(Date(c.lastIpTime)),
                "域名解析" to (if(o.dnsHttps)"加密解析 · " else "隧道解析 · ")+o.dns,
                "上行 / 下行" to (traffic(c.tx)+" / "+traffic(c.rx)),
                "探测失败率" to (if(c.latency>0)""+c.loss+"%" else "—"),
                "延迟" to (if(c.latency>0)c.latency.toString()+" ms" else "—"),
                "阻断耗时" to (if(c.blocked)if(c.blockMicros==0L)"小于 1 微秒或未计时" else c.blockMicros.toString()+" 微秒" else "—"),
                "系统级阻断" to (if(!c.active || Build.VERSION.SDK_INT<29)"待确认" else if(c.lockdown)"已开启" else "未开启")
            )
            entries.forEach{(a,b)->Row(Modifier.fillMaxWidth().padding(vertical=9.dp)){Muted(a,Modifier.weight(1f));TextLine(b,14,true,modifier=Modifier.weight(1.7f))};Line()}
            Hint("阻断耗时只记录本地停止转发的用时，不包括发现故障前的探测间隔和网络超时。统计仅限本次连接。")
            Action("网络监测设置",glyph.Tune,Modifier.fillMaxWidth(),secondary=true){ui.show(Window.MONITOR)}
        }
        Window.LOG->EventLog(ui)
        Window.BACKUP->BackupDialog(ui,c)
        Window.HELP->Sheet("使用指南",ui::close){
            val steps=listOf(
                "选择使用空间" to "Darrio 与 Claude 需在同一空间。优先使用单独工作资料。普通模式下不要随意打开系统全局阻断，否则同空间其他应用也会断网。",
                "导入自己的节点" to "节点页支持扫码、相册、文件、订阅和手动填写。二维码中的分流规则已内置，不需要再扫一次。",
                "选择出口模式" to "固定模式在首次验证时绑定 IP。共享或轮换出口请选动态。动态不会自动切换节点。",
                "先连接，再打开 Claude" to "同一空间只能有一个活动 VPN。检查通知、自检和网络权限，首页显示保护已开启后再使用。",
                "异常、切换或关闭" to "触发异常后保持隧道并停止转发。切换或关闭时，在应用信息中强行停止 Claude，返回 Darrio 检查状态。不要只从最近任务中划掉。",
                "无法连接时" to "核对节点是否到期、证书和传输参数是否正确，检查出口检测网址。节点使用固定模式但出口已变化时，应先完成关闭流程，在节点详情重新绑定。",
                "找不到 Claude 时" to "检查当前安装空间、是否停用及是否为官方安卓客户端。网页版、分身或其他包名不在接管范围。Darrio 不会自行打开或操作已有账号。"
            )
            steps.forEachIndexed{i,(t,h)->GroupTitle((i+1).toString()+"  "+t);Muted(h)}
        }
        Window.PRIVACY->Sheet("隐私说明",ui::close){
            GroupTitle("本机处理")
            Muted("Darrio 免费、无需注册，没有管理后台、广告或统计 SDK。节点、订阅与出口绑定由本机密钥加密保存，连接记录不包含节点密码或聊天内容。")
            GroupTitle("网络请求")
            Muted("VPN 仅接管同一空间 Claude 的流量。节点服务商可见连接目的地。原始分流表允许部分直连。订阅下载及手动更新检查通过本机网络访问你填写的地址。")
            Muted("出口检测与延迟探测通过选中节点发起。当前服务为 "+o.endpoint+" 和 "+o.ping+"。加密解析会向选中的解析商发送 DNS 查询。")
            if(o.compareDirect)Hint("已启用直连对照，检测服务还会收到本机网络的出口 IP。",true)
            GroupTitle("可选权限")
            Muted("相机用于扫码。选中的图片在本机处理，不上传。相册提醒仅在开启后检查可访问的新照片。启用启动提醒后，仅比对窗口状态事件的来源包名，决定是否显示 Claude 遮罩。不记录应用名称、读取窗口内容或模拟点击。")
            GroupTitle("数据删除")
            Muted("可在节点页删除记录，在连接记录页清空日志。卸载应用会移除私有文件和本机密钥。自行导出的照片、备份及日志需在文件管理器中另行处理。")
        }
        Window.INFO->Sheet("关于 Darrio",ui::close){
            Row(verticalAlignment=Alignment.CenterVertically){Brand(64);Space(14);Column{TextLine("Darrio",24,true);Muted("版本 "+BuildConfig.VERSION_NAME+" · 免费使用")}}
            Gap(14)
            TextLine("独立的安卓网络与照片隐私工具。与 Anthropic 无隶属或授权关系。")
            GroupTitle("安装与更新")
            Muted("请从原分发方获取新版签名 APK，核验签名后覆盖安装。Darrio 不会在后台下载安装包。")
            TextButton(onClick={ui.show(Window.UPDATE)}){Text("手动检查更新")}
            GroupTitle("安装签名 · SHA-256")
            SelectionContainer{Muted(remember{runCatching{Updates.certificate(host).sha256()}.getOrDefault("无法获取签名")})}
            GroupTitle("开源组件")
            Muted("AndroidLibXrayLite 26.12.22 · Xray-core · sing-box 1.14.11 · Mihomo 1.19.36 · AndroidX · Kotlin · ZXing · OkHttp · SnakeYAML。")
            Gap()
            TextButton(onClick={ui.show(Window.PROFILE)}){Text("查看许可和来源")}
        }
        Window.UPDATE -> {
            var source by remember{mutableStateOf(Store.prefs.getString("update","").orEmpty())}
            var version by remember{mutableStateOf<NewVersion?>(null)}
            Sheet("手动检查更新",ui::close){
                Muted("当前版本 "+BuildConfig.VERSION_NAME)
                FormField(source,{source=it.trim().take(1024);version=null},"下载站提供的清单地址",type=KeyboardType.Uri,hint="https://…/release.json")
                Hint("点击检查后会通过本机网络访问该网站。仅保存通过当前应用签名验证的清单地址，不会自动下载或安装。")
                Action("检查并验证签名",glyph.Refresh,Modifier.fillMaxWidth(),enabled=source.isNotBlank()){
                    val value=source
                    ui.job("正在检查更新",{Updates.query(host,value)}){
                        version=it
                        Store.prefs.edit().putString("update",value).apply()
                    }
                }
                version?.let{v->
                    GroupTitle(if(v.code>BuildConfig.VERSION_CODE)"发现新版 "+v.name else "没有更新的版本")
                    Muted("清单签名已确认 · "+v.abi+" · "+traffic(v.size))
                    if(v.code>BuildConfig.VERSION_CODE){
                        SelectionContainer{Muted("SHA-256  "+v.hash)}
                        Gap(12)
                        Action("前往下载",glyph.OpenInNew,Modifier.fillMaxWidth()){
                            Devices.launch(host,Intent(Intent.ACTION_VIEW,Uri.parse(v.url)),null)
                        }
                    }
                }
                if(Store.prefs.contains("update"))TextButton(onClick={
                    Store.prefs.edit().remove("update").apply()
                    source="";version=null
                }){Text("清除已保存的地址")}
            }
        }
        Window.PROFILE -> Sheet("开源许可和来源",ui::close){
            val text=remember{runCatching{host.assets.open("notices.txt").bufferedReader().use{it.readText()}}.getOrDefault("请查看随包提供的开源许可清单。")}
            SelectionContainer{Muted(text)}
        }
        else->Unit
    }
}
@Composable fun SpaceSetup(ui:Hub,managed:Boolean,c:Connection) {
    val host=ui.host
    var ask by remember{mutableStateOf(false)}
    var installHelp by remember { mutableStateOf(false) }
    var noHandler by remember { mutableStateOf(false) }
    val support=Devices.supportsWork(host)
    val installed=ui.mainTarget
    Sheet("使用空间",ui::close){
        RowItem(if(managed)glyph.WorkOutline else glyph.PersonOutline,if(managed)"当前为工作资料" else "当前为个人空间",
            if(installed)"已找到 Claude" else "当前空间未安装或未启用 Claude")
        Line()
        if(!installed){
            Hint("若已安装却找不到，请确认 Claude 和 Darrio 的图标是否带有相同的公文包标记。应用分身与网页版不在范围内。")
            Action(if(managed)"在工作资料中安装 Claude" else "前往官方安装页",glyph.Download,Modifier.fillMaxWidth()){
                val ok=if(managed)Devices.installWork(host) else Devices.openStore(host)
                noHandler=!ok
                installHelp=!ok
                ui.refresh()
            }
            if(managed)TextButton(onClick={installHelp=true}){Text("没有应用商店或已在个人空间安装")}
            TextButton(onClick={Devices.launch(host,Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))}){Text("在系统应用列表查找")}
            if(managed)TextButton(onClick={
                ui.mainTarget=Devices.installed(host)
                ui.say(if(ui.mainTarget)"已在工作资料中找到 Claude" else "仍未找到，请确认已启用带公文包标记的 Claude")
            }){Text("重新检查安装状态")}
        }else{
            TextButton(onClick={Devices.launch(host,Devices.details(host))}){Text("打开 Claude 应用信息")}
        }
        GroupTitle("独立工作资料")
        if(managed){
            Muted("工作资料内的 VPN 与个人空间分开。请只在此空间设置始终开启及系统断网保护。若工作资料已有其他管理策略，请先核对网络权限。")
        }else{
            Muted("创建独立资料后，从带公文包标记的 Darrio 中导入节点、安装 Claude，再配置该空间的 VPN。登录和文件相互独立。")
            Gap(12)
            if(support)Action("创建独立工作资料",glyph.WorkOutline,Modifier.fillMaxWidth(),secondary=true,enabled=!c.active){ask=true}
            else Hint("当前设备不允许新建工作资料，可能已经创建、被厂商限制或由组织管理。可继续使用普通模式。",true)
            Hint("个人空间使用系统全局阻断会影响未接入此 VPN 的其他应用。")
        }
        GroupTitle("系统连接")
        Muted("VPN 服务被系统收回后，Darrio 不能继续阻断。若开启系统级阻断，同空间其他未加入 VPN 的应用会无法联网。")
        Gap(10)
        Action("打开 VPN 设置",glyph.VpnKey,Modifier.fillMaxWidth(),secondary=true){Devices.launch(host,Intent(Settings.ACTION_VPN_SETTINGS))}
    }
    if(installHelp)AlertDialog(
        onDismissRequest={installHelp=false},containerColor=colors.surface,
        title={TextLine(if(noHandler)"当前空间无法打开安装页" else "在工作资料中安装",19,true)},
        text={Column(Modifier.verticalScroll(rememberScrollState())){
            if(noHandler){
                TextLine("这里没有可用的商店或浏览器。可复制官方地址，在支持的设备或空间中查看。",14)
                Gap(10)
            }
            if(managed){
                TextLine("有商店时，请打开带公文包标记的商店，查找 Anthropic 发布的 Claude。",14)
                Gap(10)
                TextLine("个人空间已安装时，也可在可信的 Windows 电脑上使用随本版提供的「工作资料助手」。它只向 Darrio 管理的工作资料添加同一应用，登录信息不会迁移。",14)
                Gap(10)
                TextLine("完成后回到这里，点「重新检查安装状态」。若设备不支持，可改在个人空间使用。",14)
                Gap(10)
            }
            SelectionContainer{Text(Devices.STORE_URL,color=colors.primary,style=MaterialTheme.typography.bodySmall)}
        }},
        dismissButton={TextButton(onClick={installHelp=false}){Text("关闭")}},
        confirmButton={TextButton(onClick={
            if(Devices.copyOfficialAddress(host)){installHelp=false;ui.say("已复制官方地址")}
            else ui.say("未能复制，请长按地址手动选择")
        }){Text("复制官方地址")}}
    )
    if(ask)Confirm("创建工作资料","安卓将请求把 Darrio 设置为新工作资料的管理应用。此操作不迁移个人账号，只管理新资料。移除资料将清除其中的数据。","继续到系统",{ask=false}){
        ask=false
        runCatching {host.setup.launch(Devices.provision(host))}.onFailure{ui.say("设备未提供创建入口，可使用普通模式")}
    }
}

@Composable fun MonitorSetup(ui:Hub,o:Options,c:Connection){
    var step by remember{mutableIntStateOf(o.interval)}
    var period by remember{mutableIntStateOf(o.ipInterval)}
    var threshold by remember{mutableStateOf(o.maxDelay.toString())}
    var loss by remember{mutableStateOf(o.lossLimit.toString())}
    var endpoint by remember{mutableStateOf(o.endpoint)}
    var ping by remember{mutableStateOf(o.ping)}
    var direct by remember{mutableStateOf(o.compareDirect)}
    var dns by remember{mutableStateOf(o.dns)}
    var https by remember{mutableStateOf(o.dnsHttps)}
    Sheet("网络监测",ui::close){
        if(c.active)Hint("当前连接使用原参数。请先安全关闭连接，再修改监测设置。",true)
        GroupTitle("连通性探测间隔")
        val steps=listOf(1,3,5,10)
        Choice(steps.map{"$it 秒"},steps.indexOf(step)){step=steps[it]}
        GroupTitle("出口 IP 复查间隔")
        val periods=listOf(15,30,60,180)
        Choice(periods.map{"$it 秒"},periods.indexOf(period)){period=periods[it]}
        Hint("间隔越短越耗电，也可能触发检测服务限流。间隔从上次请求结束后开始计时。")
        FormField(threshold,{threshold=it.filter(Char::isDigit).take(5)},"延迟上限（毫秒）",type=KeyboardType.Number)
        FormField(loss,{loss=it.filter(Char::isDigit).take(3)},"探测失败率上限（%）",type=KeyboardType.Number)
        Muted("探测连接中断会立即阻断。失败率按最近 10 次探测的首轮请求统计，单次可恢复的错误也会计入。")
        GroupTitle("域名解析")
        Choice(listOf("Cloudflare","Google","Quad9"),listOf("1.1.1.1","8.8.8.8","9.9.9.9").indexOf(dns)){
            dns=listOf("1.1.1.1","8.8.8.8","9.9.9.9")[it]
        }
        SwitchItem(glyph.Lock,"加密解析","将系统指定的 UDP 域名查询通过代理转成 HTTPS 请求",https){https=it}
        GroupTitle("探测服务")
        FormField(endpoint,{endpoint=it.trim()},"出口检测网址",type=KeyboardType.Uri)
        FormField(ping,{ping=it.trim()},"连通性检测网址",type=KeyboardType.Uri)
        Hint("使用 HTTPS。出口接口可返回纯 IP、含 ip 字段的 JSON 或含 ip= 的文本。请勿填写含密钥的地址。")
        SwitchItem(glyph.CompareArrows,"额外对照直连出口","开启后会通过本机原网络访问出口检测服务，暴露本机出口 IP。两者相同将阻断。",direct){direct=it}
        Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={
                step=5;period=60;threshold="3500";loss="40";endpoint=DEFAULT_CHECK;ping=DEFAULT_PING;dns="1.1.1.1";direct=false;https=true
            }){Text("恢复默认")}
            Spacer(Modifier.weight(1f))
            Action("保存设置",glyph.Done,enabled=!c.active){
                val d=threshold.toIntOrNull() ?: 0
                val l=loss.toIntOrNull() ?: 0
                if(d !in 200..10000 || l !in 1..100)ui.say("延迟范围 200 至 10000，失败率范围 1 至 100")
                else if(runCatching{checkHttps(ping);checkHttps(endpoint)}.isFailure)ui.say("请输入有效的 HTTPS 地址")
                else{
                    Store.save(o.copy(interval=step,ipInterval=period,maxDelay=d,lossLimit=l,endpoint=endpoint,ping=ping,dns=dns,
                        compareDirect=direct,dnsHttps=https))
                    ui.say("已保存网络设置");ui.close()
                }
            }
        }
    }
}
@Composable fun EventLog(ui:Hub){
    val events by Store.events.collectAsStateWithLifecycle()
    var clear by remember{mutableStateOf(false)}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->
        if(uri!=null) ui.job("导出脱敏日志",{
            val dest=ui.host.contentResolver.openOutputStream(uri) ?:issue("无法写入文件")
            dest.bufferedWriter().use{
                it.write("Darrio "+BuildConfig.VERSION_NAME+" · Android "+Build.VERSION.SDK_INT+"\n")
                it.write("分流规则 SHA-256  "+RULE_HASH+"\n")
                it.write(events.joinToString("\n"))
            }
        }){ui.say("已导出日志")}
    }
    Sheet("连接记录",ui::close){
        if(events.isEmpty())Empty(glyph.History,"暂无连接记录","开启保护后，这里会记录连接状态和阻断原因。")
        else {
            Muted("仅在本机保存，不包含完整 IP、订阅地址、密码或聊天内容。")
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={clear=true}){Text("清空记录",color=colors.error)}
                Spacer(Modifier.weight(1f))
                TextButton(onClick={export.launch("Darrio-log.txt")}){Text("导出日志")}
            }
            events.forEach {s->
                Line();Gap(10);Muted(s.take(14));TextLine(s.drop(14).trim(),14);Gap(10)
            }
        }
    }
    if(clear)Confirm("清空连接记录？","仅删除本机日志，不会影响节点和连接。","清空",{clear=false}){clear=false;Store.clearLog()}
}
@Composable fun BackupDialog(ui:Hub,c:Connection){
    val storeFault by Store.fault.collectAsStateWithLifecycle()
    var mode by remember{mutableIntStateOf(if(storeFault.isEmpty())0 else 1)}
    var password by remember{mutableStateOf("")}
    var repeat by remember{mutableStateOf("")}
    var incoming by remember{mutableStateOf<VaultData?>(null)}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null){
            val key=password.toCharArray()
            ui.job("生成加密备份",{
                val raw=Backup.encode(Store.data.value,key)
                val dest=ui.host.contentResolver.openOutputStream(uri) ?:issue("无法写入备份")
                dest.use{it.write(raw)}
            }){ui.say("备份已保存");ui.close()}
        }
    }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) {
            val key=password.toCharArray()
            ui.job("校验备份",{
                val raw=Photos.input(ui.host,uri).use{it.bounded(9*1024*1024)}
                Backup.decode(raw,key)
            }){incoming=it}
        }
    }
    Sheet("加密备份与恢复",ui::close){
        Choice(listOf("创建备份","恢复备份"),mode){mode=it;password="";repeat=""}
        Gap(10)
        if(mode==0)Hint("仅包含节点、固定出口绑定、订阅地址和当前选择。备份密码不保存在应用中，遗忘后无法找回。")
        else Hint("恢复会替换本机节点和订阅。请先关闭保护并保存原数据。",true)
        FormField(password,{password=it.take(256)},"备份密码（至少 10 个字符）",true)
        if(mode==0)FormField(repeat,{repeat=it.take(256)},"再次输入密码",true)
        Gap(12)
        if(mode==0)Action("选择保存位置",glyph.Save,Modifier.fillMaxWidth(),enabled=password.length>=10 && repeat==password && storeFault.isEmpty()){
            export.launch("Darrio-backup.darrio")
        }else Action("打开备份文件",glyph.FolderOpen,Modifier.fillMaxWidth(),enabled=!c.active && password.length>=10){restore.launch(arrayOf("*/*"))}
    }
    incoming?.let {backup->
        Confirm("替换当前节点库？","备份包含 "+backup.nodes.size+" 个节点和 "+backup.feeds.size+" 条订阅。不会替换应用内置规则。","确认恢复",{incoming=null}){
            incoming=null
            ui.job("正在恢复",{
                Store.change(recover=true){demand(!Store.state.value.active,"请先关闭保护");backup}
            }){ui.nav(Page.NODES);ui.say("已恢复节点和订阅")}
        }
    }
}

