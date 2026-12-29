"""Generate an offline Chinese user guide using screenshots of the signed application."""
import os,re,math,hashlib,ssl
from pathlib import Path
from reportlab.pdfgen import canvas
from reportlab.lib.colors import HexColor
from reportlab.lib.pagesizes import A4
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
root=Path(__file__).resolve().parents[1]
os.chdir(root)
fontdir=Path(os.environ.get('WINDIR','C:/Windows'))/'Fonts'
for short,path in (('CN',os.environ.get('DARRIO_CJK_REGULAR',fontdir/'Deng.ttf')),('Bold',os.environ.get('DARRIO_CJK_BOLD',fontdir/'Dengb.ttf'))):
    pdfmetrics.registerFont(TTFont(short,str(path),subfontIndex=0))
version=re.search(r'versionName = "([^"]+)"',Path('app/build.gradle.kts').read_text('utf8'))[1]
digest=hashlib.sha256(Path('app/src/main/assets/routing-v2.json').read_bytes()).hexdigest()
cert=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path('docs/release-public.pem').read_text('ascii'))).hexdigest()
out=Path("output/pdf/Darrio-guide.pdf")
out.parent.mkdir(exist_ok=True,parents=True)
pdf=canvas.Canvas(str(out),pagesize=A4,pageCompression=1,lang='zh-CN')
pdf.setTitle('Darrio 安卓使用手册 · '+version)
pdf.setAuthor('Darrio')
pdf.setSubject('安装、工作资料、节点、分流、连接与照片隐私')
W,H=A4
ink='#27231F'; muted='#625E57'; brand='#AF4121'; line='#DFDACF'; paper='#FBF8F2'; tint='#F7E8DE'; sage='#186752'; mint='#E6F1EA'; white='#FFFEFC'
def color(c): return HexColor(c)
def box(x,y,w,h,r=12,fill=white,stroke=None):
    pdf.setFillColor(color(fill))
    if stroke:pdf.setStrokeColor(color(stroke));pdf.setLineWidth(.75)
    pdf.roundRect(x,H-y-h,w,h,r,fill=1,stroke=int(bool(stroke)))
def text(x,y,txt,sz=13,fg=ink,face="CN",right=False):
    pdf.setFont(face,sz);pdf.setFillColor(color(fg))
    (pdf.drawRightString if right else pdf.drawString)(x,H-y,txt)
def width(s,sz,f="CN"):return pdfmetrics.stringWidth(s,f,sz)
def rule(x1,y,x2,fg=line):
    pdf.setStrokeColor(color(fg));pdf.setLineWidth(.62);pdf.line(x1,H-y,x2,H-y)
def lines(copy,w,sz,f):
    for p in copy.splitlines():
        arr=re.findall(r'[a-zA-Z0-9]+(?:[-._/][a-zA-Z0-9]+)*|.',p)
        buf=''
        for word in arr:
            if buf and width(buf+word,sz,f)>w:
                if word[0] in '，。！？、」）》】”％%·' and width(buf+word,sz,f)<=w+sz:
                    buf+=word;continue
                tail=''
                if buf[-1] in '「（《【“':tail=buf[-1];buf=buf[:-1]
                yield buf.strip()
                buf=tail
                if not buf and word==' ':continue
            buf+=word
        if buf:yield buf.strip()
def para(x,y,w,copy,sz=13,fg=muted,leading=21,face='CN'):
    for row in lines(copy,w,sz,face):
        assert width(row,sz,face)<=w+sz+1,(row,w)
        text(x,y,row,sz,fg,face)
        y+=leading
    return y
def icon(x,y,d):
    box(x,y,d,d,d*.28,'#CB582F')
    text(x+d*.16,y+d*.71,'D',d*.60,'#FFF9EF','Helvetica-Bold')
    pdf.setStrokeColor(color('#FFF9EF'));pdf.setLineWidth(d*.038)
    for i in range(-5,6):
        a=i*math.pi/11
        r=.44 if i%2==0 else .383
        def p(rad):return (x+(.43+rad*math.cos(a))*d,H-y-(.50+rad*math.sin(a))*d)
        pdf.line(*p(.32),*p(r))
def head(n,title,sub,section):
    box(0,0,W,H,0,paper)
    pdf.bookmarkPage('p'+str(n));pdf.addOutlineEntry(str(n)+'  '+title,'p'+str(n),0)
    icon(40,29,25);text(72,49,'Darrio',22,ink,'Times-Bold')
    text(W-40,47,'安卓使用手册   /   '+section,11,muted,'CN',True)
    rule(40,69,W-40)
    text(40,114,title,29,ink,'Bold')
    end=para(41,143,W-84,sub,13,muted,20)
    assert end<=185,(n,'sub',end)
    rule(40,H-58,W-40)
    text(40,H-34,'Darrio  '+version+'    ·    安卓 8.0 及以上',10.5,muted)
    text(W-40,H-34,str(n).zfill(2)+'   /   09',11,brand,'Helvetica-Bold',True)
def shot(name,x=40,y=184,w=190):
    path=Path('site/screens/'+name+'.png')
    if not path.is_file(): path=Path('docs/screens/'+name+'.png')
    h=w*20/9
    box(x-2,y-2,w+4,h+4,22,white,line)
    pdf.saveState()
    p=pdf.beginPath();p.roundRect(x,H-y-h,w,h,20)
    pdf.clipPath(p,stroke=0,fill=0)
    pdf.drawImage(str(path),x,H-y-h,width=w,height=h)
    pdf.restoreState()
def blocks(pairs,x=258,y=202,w=294,limit=635):
    for i,(title,body) in enumerate(pairs,1):
        box(x,y-16,23,21,7,tint);text(x+6,y,'0'+str(i),9.7,brand,'Helvetica-Bold')
        text(x+32,y,title,16,ink,'Bold')
        y=para(x,y+27,w,body,13,muted,20.7)+22
    assert y-40<limit,(pairs[0][0],y)
def note(title,body,green=False,y=642,h=117):
    box(40,y,W-80,h,17,mint if green else tint)
    text(58,y+28,title,15,sage if green else brand,'Bold')
    end=para(58,y+52,W-118,body,12.6,ink,19.2)
    assert end-17<y+h-6,(title,end)
def page(n,title,sub,section,pic,rows,t,b,g=False):
    head(n,title,sub,section);shot(pic);blocks(rows)
    note(t,b,g)
    if n==8:text(58,726,cert,10.9,ink,'Courier')
    pdf.showPage()
page(1,'第一次使用 Darrio','你需要一部支持安卓 APK 的手机、官方 Claude 客户端，以及自己可用的代理节点。Darrio 免费使用，无需注册。','快速开始','home',[
 ('选择安装包','近年的安卓手机优先下载 ARM64。无法确定处理器类型时选择通用版。先核验下载来源和签名，再按系统提示安装。'),
 ('让两个应用在同一空间','打开「使用空间」。可以留在个人空间，也可以按第 2 页创建独立工作资料。'),
 ('添加自己的节点','点「添加节点」，选择扫码、截图、文件、粘贴链接、订阅或手动填写。确认导入时选择固定或动态出口。'),
 ('先验证，再打开 Claude','回到「概览」，点「开启保护」。核对环境并同意系统 VPN 请求。等到显示「保护已开启」，再点「打开 Claude」。')
],'先看清连接范围','仅接管同一空间中官方 Claude 安卓应用的流量。二维码规则允许局域网和部分国内目标直连。服务商决定账号的使用条件，Darrio 无法保证账号一直可用。')
page(2,'选择个人空间或工作资料','个人空间适合直接使用。希望把应用、登录数据和 VPN 设置分开时，可在支持的手机上使用独立工作资料。','安装与隔离','work',[
 ('找到设置入口','在首页点「使用空间」，或在「设置」中找到同名选项。已经安装 Claude 却找不到时，先检查应用是否被停用。'),
 ('创建工作资料','选择「创建独立工作资料」并阅读系统提示。确认后，Darrio 将成为新工作资料的管理应用。它不会迁移个人账号。'),
 ('认准公文包标记','打开带公文包的 Darrio，在该空间安装 Claude。没有商店且个人空间已有官方客户端时，可选用随附的 Windows 工作资料助手。'),
 ('设备不支持时','若系统已由组织管理、已有工作资料或未提供创建入口，可以继续用个人空间。移除资料会删除其中的应用和数据。')
],'谨慎开启系统级阻断','同一空间只能使用一个活动 VPN。把 Darrio 设为「始终开启」并打开「阻止未通过 VPN 的连接」可能使同空间其他应用无法上网。建议在独立资料中操作，先安装所需应用。')
page(3,'导入节点并选择出口模式','内置分流规则已随应用安装。这里需要的是节点或订阅信息，无需重新扫描分流规则的二维码。','节点管理','add',[
 ('用同一部手机也能导入','在「节点」页点加号。没有相机权限时，选「相册与截图」或「从文件导入」。也可以从相册分享给 Darrio，再选「识别节点二维码」。'),
 ('确认预览内容','核对名称、协议和服务器。批量粘贴时每行一条。订阅使用 HTTPS，手动刷新后先预览，订阅中的路由不会覆盖内置规则。'),
 ('固定 IP','首次验证通过后绑定探测到的出口。后续发现地址改变会阻断流量。适合稳定的固定出口。'),
 ('动态 IP','允许同一节点使用不同出口地址。连接异常仍会阻断，不会自动改选其他节点。模式可在关闭连接后的节点详情中修改。')
],'更新固定出口绑定','确认服务商确实更换了固定出口后，先按第 6 页关闭连接。在节点右侧菜单选择「解除原绑定」，确认后点「保存修改」。下次验证成功时才会绑定新地址。',True)

page(4,'连接前先做一次自检','「自检」列出自动读取的结果和需要人工确认的设置。点任意一项可查看说明，并跳转到对应的系统页面。','环境检查','check',[
 ('核对应用与设备','检查是否找到官方 Claude、两个应用所在的空间及当前安卓版本。分身、浏览器和其他包名不会自动加入 VPN。'),
 ('核对日期和语言','节点详情可填写两位地区代码，供本地时区和首选语言比对。系统字体主要显示缩放比例，具体字体需在显示设置中确认。'),
 ('查看位置相关设置','按需要检查系统定位、无线网络与蓝牙扫描、Claude 定位权限以及相机保存位置信息的选项。系统定位开关也会影响导航。'),
 ('查看后台权限','允许通知可及时收到连接异常提醒。若网络经常在锁屏后中断，点「后台运行」查看适合该品牌的电池和自启动设置。')
],'「手动确认」表示系统未提供完整信息','Darrio 不会修改系统语言、时区、电话卡或定位设置。仅检查系统可见的主卡信息。双卡和电子卡需自行核对。变更电话卡或飞行模式前，请先考虑通话和短信。',True)
head(5,'查看二维码里的 8 条规则','在「概览」点「8 条分流规则」，再点任一行展开具体条件。原文件可直接导出，节点和订阅不能替换规则。','原始分流')
shot('rules')
text(255,202,'从上到下，首次命中即执行',16,ink,'Bold')
for idx,(label,tag) in enumerate([
    ('UDP 目的端口 443','阻断'),('Claude、Google 等 31 项','代理'),('160.79.104.0/21','代理'),('两个指定的 IPv6 网段','阻断'),
    ('内网、100.64.0.0/10','直连'),('内网域名和国内域名','直连'),('国内 IP 地址','直连'),('其余端口 0 至 65535','代理')],1):
    y=238+(idx-1)*39
    text(255,y,'0'+str(idx),10.5,muted,'Helvetica-Bold')
    text(278,y,label,12.2,ink)
    bg,fg={'阻断':(tint,brand),'代理':(mint,sage),'直连':('#ECE8DF','#514F44')}[tag]
    box(503,y-16,49,23,7,bg)
    text(515,y,tag,12,fg,'Bold')
    rule(255,y+14,552)
para(255,553,295,'第 5 至 7 条明确直连。系统级阻断不会把这些命中改为代理。加密流量不一定能识别域名，实际结果取决于内核可见的目标。',12.6)
box(40,642,W-80,117,17,tint)
text(58,671,'原文件校验',15,brand,'Bold')
text(58,695,'routing-v2.json   ·   1486 字节   ·   SHA-256',12.7,ink,'Bold')
text(58,723,digest,10.9,ink,'Courier')
pdf.showPage()
page(6,'连接、暂停和安全关闭','在「设置 → 网络监测」中调整探测间隔。默认每次探测结束后等待 5 秒，约每 60 秒重新核对出口。','连接控制','setting',[
 ('正常使用','看到「保护已开启」即可打开 Claude。点首页的出口或延迟可查看连接详情。缩短间隔会增加网络耗用，也可能触发检测服务限流。'),
 ('遇到异常','「已阻断流量」表示隧道仍在，转发已暂停。先修复网络或节点，再点「重新验证并恢复」。也可用「紧急阻断」手动暂停。'),
 ('更换节点或关闭连接','选中其他节点或点「关闭连接」，确认「阻断并继续」。进入 Claude 应用信息，按系统提示「强行停止」，返回点「检查停止状态」。'),
 ('等待检查结果','划掉最近任务不能代替强停。无法确认时继续阻断。取消切换也不会立刻放行。系统管理连接时，按提示管理「始终开启」设置。')
],'「保护已中断」表示系统隧道已经不可用','这时应用无法继续阻断。请停止使用 Claude，检查 VPN 是否被其他应用接管，再重新授权。详情中的阻断耗时只计本机停止转发的时间，发现异常还需要探测和等待网络响应。')
page(7,'分享前先清理照片','可从「照片」页选择图片，也可以从系统相册分享给 Darrio，选择「检查照片隐私」。每次最多处理 20 张。','照片隐私','photo',[
 ('先看原图信息','检查位置、设备名称和拍摄时间。系统可能隐藏位置。提示「无法确认原图定位」时，仍然可以生成新副本。'),
 ('清理并复检','应用在本机按原图方向重新编码，再检查新文件的常见元数据。保留原图，动图只保留静态帧，大图可能缩小。'),
 ('只分享处理后的副本','通过网络验证后可尝试「将副本发给 Claude」。若客户端不接收，请保存副本后再选择。安卓 8、9 使用「另存此副本」。'),
 ('按需开启定位提醒','「新照片定位提醒」需另行授权。仅在进程运行时检查可访问的新照片。系统休眠、权限受限或位置被隐藏都可能导致漏报。')
],'仔细查看图片本身','清理不会遮盖画面中的人脸、证件、文字或地标。位置提醒采用经纬度矩形粗略判断，无法准确识别国界。在 Claude 中直接选择的图片不会经 Darrio 处理。')
page(8,'备份、换机和更新','节点和订阅加密保存在当前空间。卸载应用或移除工作资料之前，请先导出备份。','应用维护','about',[
 ('创建加密备份','在「设置 → 加密备份与恢复」创建备份。密码至少 10 个字符，遗忘无法找回。备份含节点、订阅、出口绑定和当前选择。'),
 ('换机恢复','关闭连接并备份当前数据。选「恢复备份」，输入密码并打开 .darrio 文件。确认后会替换节点库。系统权限需要重新申请。'),
 ('检查是否有新版','在「设置 → 关于 Darrio」点「手动检查更新」，粘贴可信下载站提供的 HTTPS 清单地址。应用会用当前安装签名验证清单。'),
 ('安装新版','如有新版，前往下载并核对文件摘要，先安全关闭连接再覆盖安装。若签名不一致，请停止安装，向原分发方核实。')
],'本版安装证书的 SHA-256 指纹','请与可信分发渠道独立核对。安装包的文件摘要和安装证书指纹不同。',True)
head(9,'遇到问题时','先核对所用的安装包、手机空间和节点。若需要别人协助，请勿发送节点原文、订阅地址、备份文件或密码。','兼容范围与排查')
topics=[
 ('无法安装','请确认系统可安装 APK 且至少为安卓 8.0。32 位 ARM 系统选 ARMv7。x86 设备如提示架构不匹配，覆盖安装通用版。受管理的设备请遵守组织策略。'),
 ('导入失败','优先使用完整链接或原始配置文件。可导入 VLESS、VMess、Trojan、Shadowsocks 与 2022、ShadowsocksR、SOCKS 4/4a/5、HTTP(S)、Hysteria 1/2、TUIC 4/5、AnyTLS、ShadowTLS 组合、WireGuard、MASQUE、SSH、Snell 1–6、Naïve、OpenVPN、OpenConnect、Mieru、TrustTunnel、ShadowQUIC、Sudoku 和 GOST Relay 的常见配置。'),
 ('配置不兼容','SSH 需要指定主机公钥。OpenVPN 限单服务器与内嵌证书，WireGuard 限单对端。订阅与文件里自定义的路由不会替换内置规则。特殊传输和插件可能不兼容，请查看下载站的协议说明。'),
 ('出口验证失败','检查节点有效期、密码和证书。出口与延迟探测默认通过节点访问 ipify 与 Google 探测服务。服务限流也会触发阻断。开启直连对照会额外向检测方暴露本机出口。'),
 ('后台经常断开','在「自检」中查看后台运行、通知和 VPN 设置。「启动提醒」属于可选无障碍功能，只比对窗口来源包名以显示遮罩，不读取聊天内容。'),
 ('如何导出记录','进入「设置 → 连接记录」，导出后先自行检查。应用仅保留最近 150 条状态记录。自行保存的副本、备份和导出记录需单独管理。')
]
y=194
for i,(title,copy) in enumerate(topics,1):
    text(40,y,title,15.5,ink,'Bold')
    y=para(40,y+23,W-82,copy,12.9,muted,19.3)+19
    if i<len(topics):rule(40,y-20,W-40)
assert y-34<740,y
text(40,758,'Darrio 是独立工具，与 Anthropic 无隶属或授权关系。截图来自安卓模拟器。',11.5,sage,'Bold')
pdf.showPage()
pdf.save()
print(out, out.stat().st_size)

