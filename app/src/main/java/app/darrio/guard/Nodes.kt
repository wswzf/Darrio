package app.darrio.guard

import android.content.ClipboardManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

@Composable fun NodeList(ui:Hub,data:VaultData,c:Connection) {
    var search by remember{mutableStateOf("")}
    var mode by remember{mutableIntStateOf(0)}
    val sorted=remember(data,search,mode){
        data.nodes.filter {n-> (mode!=1 || n.favorite) && listOf(n.title,n.label,n.host,n.region).any{it.contains(search.trim(),true)}}
            .sortedByDescending {if(it.id==data.selected)2 else if(it.favorite)1 else 0}
    }
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=25.dp)) {
        if(data.nodes.isEmpty() && data.feeds.isEmpty()){
            item{
                Panel(pad=16){
                    Empty(glyph.Hub,"添加第一个节点","Darrio 不提供代理节点。导入自己的节点后，选择固定或动态出口。")
                    Action("添加节点",glyph.Add,Modifier.fillMaxWidth()){ui.show(Window.ADD)}
                    Gap(6)
                }
                GroupTitle("常用入口")
                Panel(pad=0){
                    RowItem(glyph.QrCodeScanner,"扫描二维码","相机、相册或截图"){ui.show(Window.SCAN)}
                    Line(62)
                    RowItem(glyph.ContentPaste,"粘贴节点链接","支持批量粘贴"){ui.link="";ui.show(Window.LINK)}
                    Line(62)
                    RowItem(glyph.RssFeed,"添加订阅","只导入节点，忽略订阅中的规则"){ui.feed=null;ui.link="";ui.show(Window.FEED)}
                }
                GroupTitle("分流")
                Panel(pad=0){RowItem(glyph.AltRoute,"内置规则","原始二维码 · 8 条已启用",colors.secondary){ui.show(Window.RULES)}}
            }
        }else{
            item{
                Choice(listOf("全部 "+data.nodes.size,"收藏","订阅 "+data.feeds.size),mode){mode=it}
                if(mode!=2) {
                    Gap(6)
                    FormField(search,{search=it},"搜索名称、地区或协议",hint="输入节点名或地址")
                }
                if(c.active)Hint("保护期间切换节点会先阻断流量，需要你在系统中强行停止 Claude。")
            }
            if(mode==2){
                item{Action("添加订阅",glyph.Add,Modifier.fillMaxWidth()){ui.feed=null;ui.link="";ui.show(Window.FEED)}}
                if(data.feeds.isEmpty())item{Empty(glyph.RssFeed,"暂无订阅","添加 HTTPS 订阅地址，随时手动刷新。")}
                items(data.feeds,key={it.id}){feed->
                    var remove by remember{mutableStateOf(false)}
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Badge(glyph.RssFeed);Space(12)
                            Column(Modifier.weight(1f)){
                                TextLine(feed.name,16,true,limit=1)
                                Muted(SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(Date(feed.time))+" 更新 · "+data.nodes.count{it.source==feed.id}+" 个节点")
                            }
                            IconButton(onClick={remove=true}){Glyph(glyph.DeleteOutline,"删除订阅",colors.error)}
                        }
                        Gap(12)
                        Action("刷新并预览",glyph.Refresh,Modifier.fillMaxWidth(),secondary=true){
                            ui.job("正在读取订阅",{Feeds.get(feed.url,feed.name,feed)}){(f,r)->ui.present(r,f)}
                        }
                    }
                    if(remove)Confirm("取消订阅","将删除订阅地址，已导入的节点继续保留。","取消订阅",{remove=false}){
                        ui.mutate("订阅已移除"){v->v.copy(feeds=v.feeds.filterNot{it.id==feed.id},nodes=v.nodes.map{if(it.source==feed.id)it.copy(source="") else it})}
                    }
                }
            }else{
                if(sorted.isEmpty())item{Empty(glyph.SearchOff,if(search.isNotBlank())"没有匹配的节点" else "还没有收藏","点击节点旁的星标即可收藏。")}
                items(sorted,key={it.id}){n->
                    val current=n.id==data.selected
                    Panel(accent=if(current)colors.primaryContainer.copy(.48f) else colors.surface,pad=0){
                        Row(Modifier.fillMaxWidth().clickable {ui.confirmSwitch(n)}.padding(start=13.dp,end=4.dp,top=13.dp,bottom=13.dp),verticalAlignment=Alignment.CenterVertically){
                            Glyph(if(current)glyph.CheckCircle else glyph.RadioButtonUnchecked,color=if(current)colors.primary else colors.outline)
                            Space()
                            Column(Modifier.weight(1f)){
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    TextLine(n.title,16,true,modifier=Modifier.weight(1f,false),limit=1)
                                    if(current){Space(6);Tag(if(c.protected)"连接中" else "当前")}
                                }
                                Gap(4)
                                Muted(listOf(n.label,if(n.fixed)"固定" else "动态",n.region).filter(String::isNotBlank).joinToString("  ·  "),limit=1)
                            }
                            IconButton(onClick={ui.mutate(if(n.favorite)"已取消收藏" else "已收藏"){v->
                                v.update(v.nodes.first{it.id==n.id}.copy(favorite=!n.favorite))}}){
                                Glyph(if(n.favorite)glyph.Star else glyph.StarBorder,"收藏",if(n.favorite)colors.primary else colors.outline)
                            }
                            IconButton(onClick={ui.selectedNode=n;ui.show(Window.DETAIL)}){Glyph(glyph.MoreHoriz,"节点详情")}
                        }
                    }
                }
                item { Hint("点选节点进行切换，点右侧菜单编辑名称、地区、出口模式或移除节点。") }
            }
        }
    }
}

@Composable fun NodeDialogs(ui:Hub,data:VaultData,c:Connection) {
    val host=ui.host
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){it?.let(ui::qr)}
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            val type=runCatching{host.contentResolver.getType(uri)}.getOrNull().orEmpty()
            if(type.startsWith("image/")) ui.qr(uri) else ui.readFile(uri)
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){u->
        if(u!=null)ui.job("正在导出规则",{
            val original=host.assets.open("routing-v2.json").use{it.readBytes()}
            CoreSpec.verified(original)
            val dest=host.contentResolver.openOutputStream(u) ?:issue("无法写入")
            dest.use{it.write(original)}
        }){ui.say("原始规则已导出")}
    }
    val pick:()->Unit={picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}
    when(ui.dialog) {
        Window.OVPN -> {
            var login by remember{mutableStateOf("")}
            var pass by remember{mutableStateOf("")}
            Sheet("OpenVPN 登录信息",ui::close){
                Hint("配置文件要求提供用户名和密码。仅支持单个服务器与内嵌证书，忽略文件中的路由和 DNS。")
                FormField(login,{login=it},"用户名")
                FormField(pass,{pass=it},"密码",true)
                Action("预览节点",glyph.ArrowForward,Modifier.fillMaxWidth(),enabled=login.isNotBlank() && pass.isNotEmpty()){
                    val raw=ui.link
                    ui.job("核对 OpenVPN 配置",{Tunnels.openVpn(raw,login,pass)}){ui.present(ImportResult(listOf(it)))}
                }
            }
        }
        Window.FILE_IN -> Sheet("收到分享文件",ui::close){
            TextLine("请选择如何处理这份文件。导入前会先显示预览。")
            Gap(12)
            Action("读取节点配置",glyph.FolderOpen,Modifier.fillMaxWidth()){ui.sharedFile?.let(ui::readFile)}
            Gap(8)
            Action("识别二维码图片",glyph.QrCodeScanner,Modifier.fillMaxWidth(),secondary=true){ui.sharedFile?.let(ui::qr)}
        }
        Window.OFFLINE_SWITCH -> {
            val n=ui.selectedNode ?:return
            Sheet("先停止 Claude",ui::close){
                TextLine("当前尚未建立 VPN。请在应用信息中点「强行停止」，然后返回检查。")
                Gap(14)
                Action("前往应用信息",glyph.OpenInNew,Modifier.fillMaxWidth()){Devices.launch(host,Devices.details(host))}
                Gap(8)
                Action("检查并切换节点",glyph.FactCheck,Modifier.fillMaxWidth(),secondary=true){
                    ui.mutate("已选中节点"){v->
                        demand(!Store.state.value.active,"连接状态已发生变化，请重新选择")
                        demand(Devices.stopped(host)==true,"仍未确认 Claude 已强行停止")
                        v.copy(selected=n.id)
                    }
                }
            }
        }
        Window.ADD -> Sheet("添加节点",ui::close) {
            RowItem(glyph.QrCodeScanner,"相机扫码","识别节点或订阅二维码"){ui.show(Window.SCAN)}
            RowItem(glyph.Image,"相册与截图","直接在当前手机识别图片",colors.secondary){pick()}
            RowItem(glyph.ContentPaste,"粘贴链接","单条、批量或编码订阅内容"){ui.link="";ui.show(Window.LINK)}
            RowItem(glyph.FolderOpen,"从文件导入","支持图片、文本、JSON、YAML、WireGuard 和 OpenVPN",colors.secondary){file.launch(arrayOf("*/*"))}
            RowItem(glyph.RssFeed,"添加订阅","通过 HTTPS 下载，更新前先预览"){ui.link="";ui.feed=null;ui.show(Window.FEED)}
            RowItem(glyph.EditNote,"手动填写","适用于基础节点参数",colors.secondary){ui.show(Window.MANUAL)}
            Hint("也可以在相册、文件管理器或其他应用中，使用系统分享功能发送给 Darrio。")
        }
        Window.SCAN ->Sheet("扫描节点",ui::close){CameraPanel(ui,pick)}
        Window.LINK,Window.FEED -> {
            val feed=ui.dialog==Window.FEED
            var label by remember{mutableStateOf("")}
            var content by remember(ui.dialog){mutableStateOf(ui.link)}
            Sheet(if(feed)"添加订阅" else "粘贴节点",ui::close) {
                if(feed)FormField(label,{label=it.take(64)},"订阅名称（选填）")
                FormField(content,{content=it.take(MAX_IMPORT)},if(feed)"HTTPS 订阅地址" else "节点链接或配置文本",
                    secret=feed,lines=if(feed)1 else 4,hint=if(feed)"https://…" else "每行一个节点")
                TextButton(onClick={
                    val clip=host.getSystemService(ClipboardManager::class.java).primaryClip
                    val pasted=clip?.takeIf{it.itemCount>0}?.getItemAt(0)?.text?.toString()
                    if(pasted.isNullOrBlank())ui.say("剪贴板中没有文本") else content=pasted.take(MAX_IMPORT)
                }){Glyph(glyph.ContentPaste,size=17);Space(5);Text("从剪贴板粘贴")}
                if(feed) Hint("将直接访问此订阅地址，服务商可见当前网络出口。凭据仅加密保存在本机。")
                else Hint("外部路由、入站及控制接口不会导入。HTTPS 代理请填写明确的端口。")
                Action(if(feed)"下载并预览" else "解析并预览",modifier=Modifier.fillMaxWidth(),enabled=content.isNotBlank()){
                    if(feed)ui.job("正在读取订阅",{Feeds.get(content.trim(),label)}){(f,r)->ui.present(r,f)}
                    else ui.importText(content)
                }
            }
        }
        Window.MANUAL -> Manual(ui)
        Window.IMPORT -> {
            val result=ui.preview ?: return
            val nodes=result.nodes
            var fixed by remember{mutableStateOf(true)}
            var all by remember{mutableStateOf(true)}
            var choices by remember{mutableStateOf(setOf<String>())}
            Sheet("确认导入",ui::close) {
                TextLine("识别到 "+nodes.size+" 个节点",17,true)
                if(result.skipped>0)Hint("另有 "+result.skipped+" 条记录未导入。"+result.reason,true)
                if(ui.feed!=null)Hint("刷新仅更新节点。当前节点与收藏项会保留，新地址不能覆盖已锁定的配置。")
                if(result.nodes.size>1 && ui.feed==null)Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(all,{all=it;choices=emptySet()});TextLine("全部选择")
                }
                Box(Modifier.fillMaxWidth().heightIn(max=215.dp)){
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(nodes,key={it.id}){n->
                            val chosen=all || n.id in choices
                            Row(Modifier.fillMaxWidth().clickable(enabled=ui.feed==null && nodes.size>1){
                                val set=if(all)nodes.map{it.id}.toSet()else choices
                                all=false
                                choices=if(chosen)set-n.id else set+n.id
                            }.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){
                                if(ui.feed==null && nodes.size>1){
                                    Checkbox(chosen,null);Space()
                                }
                                Column(Modifier.weight(1f)){
                                    TextLine(n.title,15,true,limit=1)
                                    Muted(n.endpoint,limit=1)
                                }
                                Space(4)
                                Tag(if(data.nodes.any{it.id==n.id})"已存在" else n.label)
                            }
                        }
                    }
                }
                Gap(12)
                GroupTitle("新节点的出口模式")
                Choice(listOf("固定 IP","动态 IP"),if(fixed)0 else 1){fixed=it==0}
                Hint(if(fixed)"首次验证成功后绑定出口，之后发现地址变化会自动阻断。" else "允许出口地址变化，断网、超时或节点失联仍会触发阻断。")
                Action("确认导入",glyph.Check,Modifier.fillMaxWidth(),enabled=all || choices.isNotEmpty()){
                    val batch=nodes.filter{all || it.id in choices}.map{it.copy(fixed=fixed)}
                    val source=ui.feed
                    val count=batch.count{n->data.nodes.none{it.id==n.id}}
                    ui.job("正在加密保存",{
                        batch.forEach(CoreSpec::validate)
                        Store.change {v->v.merge(batch,source)}
                    }){
                        ui.preview=null;ui.link="";ui.feed=null;ui.nav(Page.NODES)
                        ui.say(if(count==0)"列表已更新，没有重复添加" else "已添加 $count 个节点")
                    }
                }
            }
        }
        Window.DETAIL -> {
            val n=data.nodes.firstOrNull {it.id==ui.selectedNode?.id} ?:return
            Detail(ui,n,c,data.selected==n.id)
        }
        Window.CHANGE -> {
            val n=ui.selectedNode ?:return
            val risks=ui.switchChecks.filter{it.state==CheckState.WARN}.joinToString("、"){it.label}
            val manual=ui.switchChecks.count{it.state==CheckState.MANUAL}
            val check=buildString {
                append(if(c.active)"将立即阻断流量。请先在系统设置中强行停止 Claude，核对通过后才会加载新节点。" else
                    "节点选择会保存在本机。请确保 Claude 已停止，开启保护后再使用。")
                append("\n\n目标节点使用").append(if(n.fixed)"固定出口" else "动态出口")
                if(n.region.isNotBlank())append("，地区为 ").append(n.region)
                append("。")
                if(risks.isNotEmpty())append("\n请留意").append(risks).append("。")
                if(manual>0)append("\n另有 ").append(manual).append(" 项需要手动核对，可到「自检」页查看。")
            }
            Confirm("切换到「"+n.title+"」？",check,
                if(c.active)"阻断并继续" else "选中节点",ui::close){
                if(Store.state.value.active){ui.nav(Page.HOME);ui.run(GuardService.SWITCH,n.id)}
                else if(Devices.installed(host) && Devices.stopped(host)!=true)ui.show(Window.OFFLINE_SWITCH)
                else ui.mutate("已选中节点"){v->
                    demand(!Store.state.value.active,"连接状态已发生变化，请重新选择")
                    demand(!Devices.installed(host) || Devices.stopped(host)==true,"请先在应用信息中强行停止 Claude")
                    v.copy(selected=n.id)
                }
            }
        }
        Window.RULES -> Sheet("原始分流规则",ui::close) {
            val text=remember{CoreSpec.verified(host.assets.open("routing-v2.json").use{it.readBytes()})}
            val rows=remember{JSONArray(text).objects()}
            val labels=listOf("UDP 443","Claude 与 Google","Anthropic IPv4","指定 IPv6 网段","局域网地址","内网与国内域名","国内 IP","其余端口")
            Row(verticalAlignment=Alignment.CenterVertically){Tag("原文一致",colors.secondary);Space();Muted("8 条启用 · 按顺序首次命中")}
            Gap(8)
            rows.forEachIndexed {i,r->
                var expanded by remember{mutableStateOf(false)}
                val dest=r.str("outboundTag")
                Row(Modifier.fillMaxWidth().clickable{expanded=!expanded}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                    TextLine("0"+(i+1),13,true,colors.outline);Space(12)
                    TextLine(labels[i],15,true,modifier=Modifier.weight(1f))
                    when(dest){"direct"->Tag("直连",colors.onSurfaceVariant);"proxy"->Tag("代理",colors.secondary);else->Tag("阻断",colors.error)}
                    Space(4);Glyph(if(expanded)glyph.ExpandLess else glyph.ExpandMore,size=18,color=colors.outline)
                }
                if(expanded)SelectionContainer{Muted(r.toString(2))}
                Line()
            }
            Gap(9)
            Hint("第 5 至 7 条明确允许直连。系统阻断设置无法把这些出口改成代理。规则为内置只读，节点与订阅不能覆盖。",true)
            Muted("原始文件 · 1486 字节 · SHA-256")
            SelectionContainer{Muted(RULE_HASH)}
            Gap()
            Action("导出原始 JSON",glyph.Download,Modifier.fillMaxWidth()){export.launch("routing-v2.json")}
        }
        else ->Unit
    }
}

@Composable fun Detail(ui:Hub,n:Node,c:Connection,current:Boolean) {
    var name by remember{mutableStateOf(n.title)}
    var region by remember{mutableStateOf(n.region)}
    var fixed by remember{mutableStateOf(n.fixed)}
    var reset by remember{mutableStateOf(false)}
    var ask by remember{mutableStateOf("")}
    val locked=current && c.active
    Sheet("节点详情",ui::close){
        Row(verticalAlignment=Alignment.CenterVertically){Tag(n.label);Space();Muted(if(n.relay)"补充协议内核" else "Xray 内核")}
        Gap(8)
        SelectionContainer{TextLine(n.endpoint,16,true)}
        Gap(4)
        FormField(name,{name=it.take(64)},"显示名称")
        FormField(region,{region=it.uppercase(Locale.ROOT).filter(Char::isLetter).take(2)},"地区代码（选填）",hint="例如 US、JP，仅用于本地比对")
        GroupTitle("出口模式")
        Choice(listOf("固定 IP","动态 IP"),if(fixed)0 else 1){
            if(locked)ui.say("请在停止保护后修改出口设置") else fixed=it==0
        }
        if(fixed){
            Hint(if(reset || n.pinned.isBlank())"首次通过验证后绑定出口 IP。" else "已绑定 "+n.pinned.maskIp()+"，地址变化时自动阻断。")
            if(!locked && n.pinned.isNotBlank() && !reset)TextButton(onClick={ask="pin"}){Text("解除原绑定")}
        }else Hint("接受 IP 变化，同时保留节点锁定，不自动切换到其他节点。")
        if(locked)Hint("此节点正在使用，出口模式已锁定。需通过关闭流程后再修改。",true)
        Action("保存修改",glyph.Check,Modifier.fillMaxWidth(),enabled=name.isNotBlank()){
            if(region.isNotBlank() && region !in Locale.getISOCountries())ui.say("请输入两个字母的有效地区代码")
            else ui.mutate{v->
                val existing=v.nodes.first{it.id==n.id}
                demand(!Store.state.value.active || v.selected!=n.id || (!reset && fixed==existing.fixed),"请先关闭保护")
                v.update(existing.copy(title=name.cleanTitle(),region=region,fixed=fixed,pinned=if(reset||!fixed)"" else existing.pinned))
            }
        }
        Gap(8)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(!current)Action("切换至此",glyph.SwapHoriz,Modifier.weight(1f),secondary=true){ui.confirmSwitch(n)}
            Action("删除节点",glyph.DeleteOutline,Modifier.weight(1f),enabled=!locked,secondary=true,danger=true){ask="remove"}
        }
    }
    if(ask=="pin")Confirm("重新绑定出口？","保存后，下一次通过验证的 IP 将成为新的固定出口。","解除",{ask=""}){reset=true;ask=""}
    if(ask=="remove")Confirm("删除这个节点？","此操作只移除本地记录。订阅中的节点可能在刷新后再次出现。","删除",{ask=""}){
        ui.mutate("已删除节点"){v->
            demand(!(Store.state.value.active && v.selected==n.id),"当前节点仍在使用")
            val remain=v.nodes.filterNot{it.id==n.id}
            v.copy(nodes=remain,selected=if(v.selected==n.id)remain.firstOrNull()?.id.orEmpty()else v.selected)
        }
    }
}
@Composable fun Manual(ui:Hub){
    val protocols=listOf("socks5","http","https","socks4","socks4a","vless","vmess","trojan","ss","hysteria2","hysteria","anytls","tuic","tuic4","snell","naive","openconnect","mieru","trusttunnel","shadowquic","sudoku","gost-relay")
    var kind by remember{mutableStateOf("socks5")}
    var more by remember{mutableStateOf(false)}
    var title by remember{mutableStateOf("")}
    var host by remember{mutableStateOf("")}
    var port by remember{mutableStateOf("")}
    var user by remember{mutableStateOf("")}
    var pass by remember{mutableStateOf("")}
    var tls by remember{mutableStateOf(false)}
    var sni by remember{mutableStateOf("")}
    val useTls=kind in listOf("https","trojan","anytls","tuic","hysteria","hysteria2","naive","openconnect","tuic4","shadowquic","trusttunnel")
    val isV=kind in listOf("vless","vmess")
    Sheet("手动添加",ui::close){
        Box {
            RowItem(glyph.Language,"代理协议",kind.uppercase(),tail={Glyph(glyph.ExpandMore)}){more=true}
            DropdownMenu(expanded=more,onDismissRequest={more=false},modifier=Modifier.heightIn(max=300.dp)){
                protocols.forEach{k->DropdownMenuItem(text={Text(k.uppercase())},onClick={kind=k;more=false;user="";pass="";tls=false})}
            }
        }
        FormField(title,{title=it.take(64)},"名称（选填）")
        FormField(host,{host=it.trim()},"服务器地址",type=KeyboardType.Uri)
        FormField(port,{port=it.filter(Char::isDigit).take(5)},"端口",type=KeyboardType.Number)
        if(kind !in listOf("anytls","trojan","hysteria","hysteria2","snell","tuic4","sudoku"))FormField(user,{user=it},
            when{kind=="ss"->"加密方法";isV || kind=="tuic"->"用户标识 UUID";kind in setOf("naive","openconnect","mieru","shadowquic","trusttunnel")->"用户名";else->"用户名（选填）"},secret=isV)
        if(!isV)FormField(pass,{pass=it},when{kind=="tuic4"->"令牌";kind=="sudoku"->"密钥";kind.startsWith("socks")||kind.startsWith("http")->"密码（选填）";else->"密码"},true)
        if(isV || kind=="gost-relay")SwitchItem(glyph.Lock,"使用 TLS","校验服务器证书",tls){tls=it}
        if(useTls || tls)FormField(sni,{sni=it.trim()},"服务器名称（选填）")
        Hint("高级传输和其他协议请导入完整分享链接或配置文件。")
        Action("预览节点",glyph.ArrowForward,Modifier.fillMaxWidth(),enabled=host.isNotBlank() && port.isNotBlank()){
            ui.job("正在检查配置",{Importer.manual(kind,title,host,port.toInt(),user,pass,tls||useTls,sni)}){ui.present(ImportResult(listOf(it)))}
        }
    }
}

