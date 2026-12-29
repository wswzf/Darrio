/* ==========================================================================
   Darrio Official Website — Interactive Motion & Functional Engine
   纯原生 ES 脚本：0 外部依赖、60fps GPU 动效、九页 PDF 阅览器、分流模拟器
   ========================================================================== */
(() => {
  'use strict';

  const REPO_RELEASE_URL = 'https://github.com/wswzf/Darrio/releases/tag/v1.0.1';

  /* -------------------- 1. 九页图文 PDF 手册结构化数据 -------------------- */
  const GUIDE_PAGES = [
    {
      num: '01 / 09',
      cat: '快速开始',
      title: '第一次使用 Darrio',
      img: 'assets/guide/page-01.webp',
      lead: '你需要一部支持安卓 APK 的手机、官方 Claude 客户端，以及自己可用的代理节点。Darrio 免费使用，无需注册。',
      points: [
        ['选择安装包', '近年的安卓手机优先下载 ARM64；无法确定处理器类型时选择通用版。先核验下载来源和签名，再按系统提示安装。'],
        ['让两个应用在同一空间', '打开「使用空间」。可以直接留在个人空间，也可以按第 2 页创建独立工作资料。'],
        ['添加自己的节点', '点「添加节点」，支持扫码、截图、文件、粘贴链接、订阅或手动填写，导入时选择固定或动态出口。'],
        ['先验证，再打开 Claude', '回到「概览」点「开启保护」，核对环境并同意系统 VPN 请求，等到显示「保护已开启」再进入 Claude。']
      ],
      noteTitle: '先看清连接范围',
      noteBody: '仅接管同一空间中官方 Claude 安卓应用的流量。二维码规则允许局域网和部分国内目标直连。服务商决定账号的使用条件，Darrio 无法保证账号一直可用。'
    },
    {
      num: '02 / 09',
      cat: '安装与隔离',
      title: '选择个人空间或工作资料',
      img: 'assets/guide/page-02.webp',
      lead: '个人空间适合直接使用；希望把应用、登录数据和 VPN 设置分开时，可在支持的手机上使用独立工作资料。',
      points: [
        ['找到设置入口', '在首页点「使用空间」，或在「设置」中找到同名选项。已安装 Claude 却找不到时，先检查是否被停用。'],
        ['创建工作资料', '选择「创建独立工作资料」并阅读系统提示。确认后 Darrio 将成为管理应用，不会迁移个人账号。'],
        ['认准公文包标记', '打开带公文包的 Darrio 并在该空间安装 Claude；若无商店且个人空间已有客户端，可用 Windows 工作资料助手。'],
        ['设备不支持时', '若系统已由组织管理、已有工作资料或无创建入口，可继续用个人空间。移除工作资料会删除其中全部数据。']
      ],
      noteTitle: '谨慎开启系统级阻断',
      noteBody: '同一空间只能使用一个活动 VPN。开启「始终开启」与「阻止未通过 VPN 的连接」可能使同空间其他应用无法上网，建议在独立工作资料中操作。'
    },
    {
      num: '03 / 09',
      cat: '节点管理',
      title: '导入节点并选择出口模式',
      img: 'assets/guide/page-03.webp',
      lead: '内置 8 条分流规则已随应用固化。这里导入的是你自己的代理节点或订阅，无需重新扫描分流规则二维码。',
      points: [
        ['用同一部手机也能导入', '在「节点」页点加号。无相机权限时选「相册与截图」或「从文件导入」，也可直接从相册分享给 Darrio。'],
        ['确认预览内容', '核对名称、协议和服务器。批量粘贴每行一条；HTTPS 订阅刷新后先预览，订阅路由不会覆盖内置规则。'],
        ['固定 IP 模式', '首次验证通过后自动绑定探测出口，后续发现出口变化会立即阻断流量，适合稳定的固定出口节点。'],
        ['动态 IP 模式', '允许同一节点变更出口地址，但连接异常仍会阻断，绝不会自动改选其他节点。模式可在关连后修改。']
      ],
      noteTitle: '更新固定出口绑定',
      noteBody: '确认服务商更换固定出口后，先按第 6 页安全关闭连接，在节点右侧菜单点「解除原绑定」并保存修改，下次验证成功时绑定新地址。'
    },
    {
      num: '04 / 09',
      cat: '环境检查',
      title: '连接前先做一次自检',
      img: 'assets/guide/page-04.webp',
      lead: '「自检」列出自动读取的结果与需人工确认的系统设置。点任意一项可查看说明，并一键跳转对应系统页面。',
      points: [
        ['核对应用与设备', '检查是否找到官方 Claude、两应用所在空间及当前安卓版本。分身、浏览器及其他包名不会自动加入 VPN。'],
        ['核对日期和语言', '节点详情可填两位地区代码，供本地时区与首选语言比对；系统字体缩放可检测，具体字体需去显示设置确认。'],
        ['查看位置相关设置', '按需核对系统定位、Wi-Fi 与蓝牙扫描、Claude 定位权限及相机保存位置选项（系统总开关会影响导航）。'],
        ['查看后台权限', '允许通知以及时获知异常提醒。若锁屏后频繁断连，点「后台运行」按品牌指引配置省电与自启动。']
      ],
      noteTitle: '「手动确认」表示系统未提供完整信息',
      noteBody: 'Darrio 不会擅自修改系统语言、时区、电话卡或定位设置。仅检查系统可见的主卡信息，双卡和 eSIM 需自行核对。'
    },
    {
      num: '05 / 09',
      cat: '原始分流',
      title: '查看二维码里的 8 条规则',
      img: 'assets/guide/page-05.webp',
      lead: '在「概览」点「8 条分流规则」可逐条展开详情。原文件支持直接导出，节点和订阅不能替换规则。',
      points: [
        ['01–02：阻断 QUIC & 代理核心域名', '第 1 条阻断 UDP 443 拦截 QUIC 旁路；第 2 条将 Claude、Google 等 31 项域名与关键词强制走代理。'],
        ['03–04：Anthropic IPv4 代理 & IPv6 阻断', '第 3 条将 160.79.104.0/21 走代理；第 4 条阻断两个指定的 Anthropic IPv6 网段。'],
        ['05–07：按原码允许直连', '内网、100.64.0.0/10、内网与国内域名以及国内 IP 严格按原始二维码明确直连，系统级阻断不会改为代理。'],
        ['08：全端口代理兜底', '其余端口 0–65535 统一走代理兜底，从上到下首次命中即执行。']
      ],
      noteTitle: '原文件校验（1486 字节 · SHA-256）',
      noteBody: 'be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57'
    },
    {
      num: '06 / 09',
      cat: '连接控制',
      title: '连接、暂停和安全关闭',
      img: 'assets/guide/page-06.webp',
      lead: '在「设置 → 网络监测」可调整探测间隔。默认每次探测结束等 5 秒，约每 60 秒重新核对出口。',
      points: [
        ['正常使用', '看到「保护已开启」即可打开 Claude。点首页出口或延迟查看详情；缩短间隔会增加耗用并可能触发探测限流。'],
        ['遇到异常立即阻断', '「已阻断流量」表示 VPN 隧道仍在但转发已暂停。先修复网络或节点，再点「重新验证并恢复」，也支持「紧急阻断」。'],
        ['安全切换或关闭', '切换节点或关闭前须确认「阻断并继续」，进入 Claude 应用信息页点「强行停止」，返回点「检查停止状态」。'],
        ['等待系统停止标记', '划掉最近任务不能代替强停。无法确认强停时继续阻断；取消切换也不会立刻放行。']
      ],
      noteTitle: '「保护已中断」表示系统隧道不可用',
      noteBody: '此时应用无法继续阻断，请立即停止使用 Claude，检查 VPN 是否被其他应用接管后再重新授权。本地丢包耗时不含探测等待时间。'
    },
    {
      num: '07 / 09',
      cat: '照片隐私',
      title: '分享前先清理照片',
      img: 'assets/guide/page-07.webp',
      lead: '可从「照片」页选图，也可从系统相册直接分享给 Darrio 并选「检查照片隐私」，每次最多处理 20 张。',
      points: [
        ['先看原图信息', '检查原图 GPS 位置、设备型号与拍摄时间。即使系统隐藏位置提示「无法确认」，依然可生成干净副本。'],
        ['本地重绘清理并复检', '按原图方向重新解码像素并编码生成新图，自动复检常见元数据。原图保留，动图保留静态帧，大图可能缩小。'],
        ['只分享处理后的副本', '通过网络验证后可点「将副本发给 Claude」；若客户端不接收可先保存再选（Android 8/9 用「另存此副本」）。'],
        ['按需开启定位提醒', '「新照片定位提醒」需另行授权，仅在进程运行时检查新增可访问照片，休眠或权限受限可能漏报。']
      ],
      noteTitle: '仔细查看图片画面本身',
      noteBody: '清理只移除文件元数据，不会遮盖画面中的人脸、证件、文字或地标。直接在 Claude 中选择的图片不会经过 Darrio 处理。'
    },
    {
      num: '08 / 09',
      cat: '应用维护',
      title: '备份、换机和更新',
      img: 'assets/guide/page-08.webp',
      lead: '节点和订阅使用本机密钥加密保存在当前空间。卸载应用或移除工作资料前，请务必先导出加密备份。',
      points: [
        ['创建加密备份', '在「设置 → 加密备份与恢复」设置至少 10 位密码导出 .darrio 文件（含节点、订阅、出口绑定），遗忘密码无法找回。'],
        ['换机恢复数据', '先关闭连接并备份现有数据，选「恢复备份」输入密码打开 .darrio 文件。系统 VPN 等权限需在新机重新授权。'],
        ['签名验证检查更新', '在「设置 → 关于 Darrio → 手动检查更新」粘贴可信下载站的 HTTPS 清单地址，应用会用当前安装签名验签。'],
        ['核对摘要后再覆盖安装', '发现新版后核对文件 SHA-256，先安全关闭连接再覆盖安装。若签名不一致请立刻停止安装并核实。']
      ],
      noteTitle: '本版安装证书 SHA-256 指纹',
      noteBody: '1a666ed3b2376c0996b035b8da57aeac9656bc0a680fcaa5eda9aa5ef907bc87'
    },
    {
      num: '09 / 09',
      cat: '兼容与排查',
      title: '遇到问题时如何排查',
      img: 'assets/guide/page-09.webp',
      lead: '排查时先核对安装包架构、所在空间与节点本身。寻求协助时切勿发送节点原文、订阅地址、备份或密码。',
      points: [
        ['无法安装', '确认设备支持 APK 且至少 Android 8.0。32 位 ARM 选 ARMv7，x86 架构不匹配时直接覆盖安装通用版。'],
        ['导入与配置不兼容', '优先使用完整链接或原配置；SSH 需主机公钥，OpenVPN 限单服务器内嵌证书，WireGuard 限单对端。'],
        ['出口验证失败', '核对节点有效期、密码与证书。默认经节点访问 ipify 与 Google 探测服务，限流也会触发阻断。'],
        ['后台断连与记录导出', '在「自检」中核对品牌省电设置。可在「设置 → 连接记录」导出最近 150 条状态，导出前请自行脱敏检查。']
      ],
      noteTitle: '独立开源声明',
      noteBody: 'Darrio 是独立工具，与 Anthropic 无隶属或授权关系。文档中界面截图均来自专用安卓模拟器。'
    }
  ];

  /* -------------------- 2. 内置 8 条原始分流规则数据 -------------------- */
  const RULES = [
    {
      idx: '01',
      title: 'UDP 目的端口 443（拦截 QUIC 旁路）',
      action: 'block',
      label: '阻断',
      desc: '最先执行，防止浏览器或客户端绕过 TCP 代理通过 QUIC / HTTP3 直连或泄漏。',
      json: '{"remarks":"Block QUIC","network":"udp","port":"443","outboundTag":"block","enabled":true}'
    },
    {
      idx: '02',
      title: 'Claude、Anthropic、Google 等 31 项域名 / 关键词',
      action: 'proxy',
      label: '代理',
      desc: '覆盖 claude.ai、anthropic.com、clau.de、modelcontextprotocol.io、Cloudflare/hCaptcha/Stripe/Persona 与 geosite:google 等。',
      json: '{"remarks":"Claude+Google","domain":["domain:claude.ai","domain:claude.com","domain:clau.de","domain:anthropic.com","domain:claudeusercontent.com","domain:modelcontextprotocol.io","keyword:browser-intake","domain:challenges.cloudflare.com","domain:stripe.com","geosite:google","...共31项"],"outboundTag":"proxy","enabled":true}'
    },
    {
      idx: '03',
      title: 'Anthropic IPv4 网段 160.79.104.0/21',
      action: 'proxy',
      label: '代理',
      desc: '对直连 IP 访问的 Anthropic 官方网段强制走所选代理节点。',
      json: '{"remarks":"Anthropic v4","ip":["160.79.104.0/21"],"outboundTag":"proxy","enabled":true}'
    },
    {
      idx: '04',
      title: '两个指定 Anthropic IPv6 网段',
      action: 'block',
      label: '阻断',
      desc: '拦截指定的两个 IPv6 地址块，避免 IPv6 链路逃逸或不一致出口。',
      json: '{"remarks":"Anthropic v6","ip":["2607:6bc0::/48","2607:6bc0:11::/48"],"outboundTag":"block","enabled":true}'
    },
    {
      idx: '05',
      title: '局域网私网地址 & 100.64.0.0/10 共享地址段',
      action: 'direct',
      label: '直连',
      desc: '严格遵循原始二维码，允许本地局域网与运营商 CGNAT 共享网段直连。',
      json: '{"remarks":"LAN IP","ip":["geoip:private","100.64.0.0/10"],"outboundTag":"direct","enabled":true}'
    },
    {
      idx: '06',
      title: '内网域名与国内域名（geosite:private / cn）',
      action: 'direct',
      label: '直连',
      desc: '按原始二维码允许内网域名与国内域名直连，仅作用于 VPN 内的匹配请求。',
      json: '{"remarks":"LAN+CN Domain","domain":["geosite:private","geosite:cn"],"outboundTag":"direct","enabled":true}'
    },
    {
      idx: '07',
      title: '国内 IP 地址（geoip:cn）',
      action: 'direct',
      label: '直连',
      desc: '按原始二维码允许命中内置国内地址表的 IP 直连。',
      json: '{"remarks":"CN IP","ip":["geoip:cn"],"outboundTag":"direct","enabled":true}'
    },
    {
      idx: '08',
      title: '其余全部端口 0–65535 兜底',
      action: 'proxy',
      label: '代理',
      desc: '凡未命中上述规则的其余所有流量，统一兜底走所选代理节点。',
      json: '{"remarks":"Proxy Fallback","port":"0-65535","outboundTag":"proxy","enabled":true}'
    }
  ];

  const SIM_CASES = [
    { target: 'claude.ai (UDP 443)', matchIdx: 0, explain: '命中第 01 条（UDP 443 阻断），优先于后续代理与直连规则，彻底阻止 QUIC 旁路。' },
    { target: 'claude.ai (TCP 443)', matchIdx: 1, explain: '跳过第 01 条，命中第 02 条（31 项核心域名列表），强制经所选加密节点代理。' },
    { target: '160.79.104.1 (TCP 443)', matchIdx: 2, explain: '前 2 条未命中，在第 03 条命中 Anthropic IPv4 网段，强制走代理。' },
    { target: '2607:6bc0::50 (TCP 443)', matchIdx: 3, explain: '在第 04 条命中指定 IPv6 拦截段，直接阻断。' },
    { target: '192.168.1.1 (TCP 443)', matchIdx: 4, explain: '按原二维码在第 05 条命中私网地址段，执行本地直连。' },
    { target: 'www.baidu.com (TCP 443)', matchIdx: 5, explain: '按原二维码在第 06 条命中 geosite:cn，执行直连。' },
    { target: 'example.org (TCP 8080)', matchIdx: 7, explain: '顺序扫描前 7 条均未命中，最终由第 08 条（0–65535）代理兜底转发。' }
  ];

  /* -------------------- 3. 15 组模拟器测试矩阵 -------------------- */
  const MATRIX = [
    ['8.0.0', '26', 'x86', '720 × 1280 · 320 dpi', '4 KB', '17 / 17', '已通过'],
    ['8.0.0', '26', 'x86_64', '720 × 1280 · 320 dpi', '4 KB', '17 / 17', '已通过'],
    ['8.0.0', '26', 'arm64-v8a', '576 × 1024 · 220 dpi', '4 KB', '17 / 17', '已通过'],
    ['8.1.0', '27', 'x86_64', '720 × 1440 · 320 dpi', '4 KB', '17 / 17', '已通过'],
    ['9 (AOSP r04)', '28', 'x86_64', '720 × 1404 · 360 dpi', '4 KB', '17 / 17', '已通过'],
    ['9 (Google APIs r11)', '28', 'x86_64', '720 × 1404 · 360 dpi', '4 KB', '17 / 17', '已通过'],
    ['10', '29', 'x86_64', '864 × 1872 · 384 dpi', '4 KB', '17 / 17', '已通过'],
    ['11', '30', 'x86_64', '864 × 1920 · 360 dpi', '4 KB', '17 / 17', '已通过'],
    ['12', '31', 'x86_64', '900 × 1920 · 360 dpi', '4 KB', '17 / 17', '已通过'],
    ['12L', '32', 'x86_64', '1200 × 1920 · 300 dpi', '4 KB', '17 / 17', '已通过'],
    ['13', '33', 'x86_64', '1080 × 2400 · 440 dpi', '4 KB', '17 / 17', '已通过'],
    ['14', '34', 'x86_64', '1080 × 2340 · 420 dpi', '4 KB', '17 / 17', '已通过'],
    ['15 (16 KB 兼容)', '35', 'x86_64', '1080 × 2400 · 420 dpi', '16 KB', '17 / 17', '通用包已通过'],
    ['16', '36', 'x86_64', '1080 × 2400 · 420 dpi', '4 KB', '17 / 17', '已通过'],
    ['17', '37', 'x86_64', '864 × 1920 · 336 dpi', '4 KB', '17 / 17', '已通过']
  ];

  /* -------------------- 工具函数：Toast & 剪贴板 -------------------- */
  const toastStack = document.getElementById('toast-stack');

  function showToast({ title, body, actions = [], duration = 5200 }) {
    if (!toastStack) return;
    const el = document.createElement('div');
    el.className = 'toast';
    el.innerHTML = `<strong>${escapeHtml(title)}</strong>${body ? `<div class="toast-sub">${escapeHtml(body)}</div>` : ''}`;
    if (actions.length) {
      const bar = document.createElement('div');
      bar.className = 'toast-actions';
      actions.forEach(a => {
        const btn = a.href ? document.createElement('a') : document.createElement('button');
        btn.className = 'toast-btn';
        btn.textContent = a.label;
        if (a.href) {
          btn.href = a.href;
          btn.target = '_blank';
          btn.rel = 'noopener noreferrer';
        } else {
          btn.type = 'button';
          btn.addEventListener('click', a.onClick);
        }
        bar.appendChild(btn);
      });
      el.appendChild(bar);
    }
    toastStack.appendChild(el);
    setTimeout(() => {
      el.style.transition = 'opacity .3s ease, transform .3s ease';
      el.style.opacity = '0';
      el.style.transform = 'translateY(10px)';
      setTimeout(() => el.remove(), 320);
    }, duration);
  }

  function escapeHtml(s) {
    return String(s).replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));
  }

  async function copyText(text, label = '已复制到剪贴板') {
    try {
      if (navigator.clipboard && window.isSecureContext) {
        await navigator.clipboard.writeText(text);
      } else {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        ta.remove();
      }
      showToast({ title: label, body: text.length > 64 ? text.slice(0, 64) + '…' : text, duration: 3200 });
    } catch {
      showToast({ title: '无法自动复制', body: '请长按或手动选中内容复制：' + text, duration: 5000 });
    }
  }

  /* -------------------- 微信 / QQ 内置浏览器检测 -------------------- */
  const ua = navigator.userAgent || '';
  if (/MicroMessenger|QQ\/|MQQBrowser/i.test(ua)) {
    const banner = document.getElementById('inapp-banner');
    if (banner) banner.hidden = false;
  }
  document.getElementById('inapp-close')?.addEventListener('click', () => {
    const banner = document.getElementById('inapp-banner');
    if (banner) banner.hidden = true;
  });

  if (/Android/i.test(ua)) {
    const sub = document.getElementById('hero-dl-sub');
    if (sub) sub.textContent = '检测到安卓设备 · ARM64 推荐 · 50.8 MB';
  }

  /* -------------------- 明暗主题切换 -------------------- */
  const themeBtn = document.getElementById('theme-toggle');
  const metaTheme = document.getElementById('meta-theme-color');
  function applyTheme(theme) {
    document.documentElement.setAttribute('data-theme', theme);
    if (metaTheme) metaTheme.setAttribute('content', theme === 'dark' ? '#12110f' : '#faf7f0');
    try { localStorage.setItem('darrio-theme', theme); } catch {}
  }
  themeBtn?.addEventListener('click', () => {
    const cur = document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
    applyTheme(cur === 'dark' ? 'light' : 'dark');
  });

  /* -------------------- 移动端导航抽屉 -------------------- */
  const menuBtn = document.getElementById('mobile-menu-btn');
  const drawer = document.getElementById('mobile-drawer');
  menuBtn?.addEventListener('click', () => {
    const next = drawer.hidden;
    drawer.hidden = !next;
    menuBtn.setAttribute('aria-expanded', String(next));
  });
  drawer?.querySelectorAll('a').forEach(a => a.addEventListener('click', () => {
    drawer.hidden = true;
    menuBtn?.setAttribute('aria-expanded', 'false');
  }));

  /* -------------------- 顶部进度条 & 导航高亮 -------------------- */
  const scrollBar = document.getElementById('scroll-bar');
  const siteHeader = document.getElementById('site-header');
  const navLinks = Array.from(document.querySelectorAll('#nav-links a'));
  const sections = navLinks.map(a => document.querySelector(a.getAttribute('href'))).filter(Boolean);

  function onScroll() {
    const y = window.scrollY || 0;
    const h = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
    if (scrollBar) scrollBar.style.width = `${Math.min(100, (y / h) * 100)}%`;
    siteHeader?.classList.toggle('is-scrolled', y > 24);

    let activeId = '';
    for (const sec of sections) {
      if (sec.getBoundingClientRect().top <= 140) activeId = '#' + sec.id;
    }
    navLinks.forEach(a => a.classList.toggle('is-active', a.getAttribute('href') === activeId));
  }
  window.addEventListener('scroll', onScroll, { passive: true });
  onScroll();

  /* -------------------- 滚动显现 & 数字递增计数器 -------------------- */
  const revealObs = new IntersectionObserver((entries) => {
    entries.forEach(entry => {
      if (entry.isIntersecting) {
        entry.target.classList.add('is-in');
        revealObs.unobserve(entry.target);
      }
    });
  }, { threshold: 0.08, rootMargin: '0px 0px -30px 0px' });
  document.querySelectorAll('.reveal').forEach(el => revealObs.observe(el));

  const counterObs = new IntersectionObserver((entries) => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      const el = entry.target;
      const target = Number(el.dataset.target || 0);
      const start = performance.now();
      const dur = target === 0 ? 400 : 1100;
      function tick(now) {
        const p = Math.min(1, (now - start) / dur);
        const eased = 1 - Math.pow(1 - p, 3);
        el.textContent = String(Math.round(target * eased));
        if (p < 1) requestAnimationFrame(tick);
      }
      requestAnimationFrame(tick);
      counterObs.unobserve(el);
    });
  }, { threshold: 0.4 });
  document.querySelectorAll('.counter').forEach(el => counterObs.observe(el));

  /* -------------------- 聚光灯卡片跟随鼠标 & 磁吸按钮 -------------------- */
  const prefersReduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (!prefersReduced && window.matchMedia('(hover: hover)').matches) {
    document.querySelectorAll('.spotlight').forEach(card => {
      card.addEventListener('pointermove', (e) => {
        const r = card.getBoundingClientRect();
        card.style.setProperty('--mx', `${e.clientX - r.left}px`);
        card.style.setProperty('--my', `${e.clientY - r.top}px`);
      });
    });

    document.querySelectorAll('.magnetic').forEach(btn => {
      btn.addEventListener('pointermove', (e) => {
        const r = btn.getBoundingClientRect();
        const dx = (e.clientX - (r.left + r.width / 2)) * 0.14;
        const dy = (e.clientY - (r.top + r.height / 2)) * 0.18;
        btn.style.transform = `translate(${dx.toFixed(1)}px, ${dy.toFixed(1)}px)`;
      });
      btn.addEventListener('pointerleave', () => { btn.style.transform = ''; });
    });

    /* Hero 3D 倾斜手机 + 浮动徽章微视差 */
    const stage = document.querySelector('.hero-stage');
    const phone = document.querySelector('.phone-frame');
    const glare = document.getElementById('phone-glare');
    const chips = document.querySelectorAll('.float-chip');
    stage?.addEventListener('pointermove', (e) => {
      const r = stage.getBoundingClientRect();
      const nx = (e.clientX - r.left) / r.width - 0.5;
      const ny = (e.clientY - r.top) / r.height - 0.5;
      if (phone) {
        phone.style.transform = `rotateY(${(nx * 14).toFixed(2)}deg) rotateX(${(-ny * 12).toFixed(2)}deg)`;
      }
      if (glare) {
        glare.style.background = `radial-gradient(circle at ${((nx + 0.5) * 100).toFixed(1)}% ${((ny + 0.5) * 100).toFixed(1)}%, rgba(255,255,255,0.26), transparent 56%)`;
      }
      chips.forEach(c => {
        const k = Number(c.dataset.parallax || 12);
        c.style.transform = `translate(${(nx * k).toFixed(1)}px, ${(ny * k).toFixed(1)}px)`;
      });
    });
    stage?.addEventListener('pointerleave', () => {
      if (phone) phone.style.transform = '';
      chips.forEach(c => { c.style.transform = ''; });
    });
  }

  /* -------------------- Hero 手机截图丝滑交叉切换 -------------------- */
  const imgA = document.getElementById('hero-screen-a');
  const imgB = document.getElementById('hero-screen-b');
  const captionEl = document.getElementById('screen-caption');
  const pulseEl = document.getElementById('corona-pulse');
  const screenTabs = Array.from(document.querySelectorAll('.screen-tab'));
  let frontIsA = true;
  let autoCycleIdx = 0;
  let autoTimer = null;

  function firePulse() {
    if (!pulseEl) return;
    pulseEl.classList.remove('is-firing');
    void pulseEl.offsetWidth;
    pulseEl.classList.add('is-firing');
  }

  function showScreen(tab, triggerPulse = true) {
    const key = tab.dataset.screen;
    const cap = tab.dataset.caption || '';
    screenTabs.forEach(t => {
      const active = t === tab;
      t.classList.toggle('is-active', active);
      t.setAttribute('aria-selected', String(active));
    });
    const nextImg = frontIsA ? imgB : imgA;
    const curImg = frontIsA ? imgA : imgB;
    const src = `assets/screens/${key}.webp`;
    if (nextImg && curImg) {
      nextImg.src = src;
      nextImg.alt = cap;
      nextImg.classList.add('is-visible');
      curImg.classList.remove('is-visible');
      frontIsA = !frontIsA;
    }
    if (captionEl) captionEl.textContent = cap;
    if (triggerPulse) firePulse();
  }

  screenTabs.forEach((tab, idx) => {
    tab.addEventListener('click', () => {
      autoCycleIdx = idx;
      showScreen(tab, true);
      resetAutoCycle();
    });
  });

  function resetAutoCycle() {
    if (autoTimer) clearInterval(autoTimer);
    if (prefersReduced) return;
    autoTimer = setInterval(() => {
      autoCycleIdx = (autoCycleIdx + 1) % screenTabs.length;
      showScreen(screenTabs[autoCycleIdx], false);
    }, 5200);
  }
  resetAutoCycle();

  /* -------------------- 交互状态机 Widget -------------------- */
  const FSM_DATA = {
    protected: {
      title: '保护已开启',
      desc: '出口 IP 已锁定 · 延迟 142ms · 每 5s 探测'
    },
    blocked: {
      title: '已阻断流量（PacketGate 7µs 关闸）',
      desc: '检测到出口变动 · VPN 隧道保持不断开 · 等待人工修复并重新验证'
    },
    stopping: {
      title: '等待强行停止 Claude',
      desc: '已阻断转发 · 请在系统应用信息页强停 Claude 后核对 FLAG_STOPPED'
    }
  };
  const fsmDisplay = document.getElementById('fsm-display');
  const fsmTitle = document.getElementById('fsm-title');
  const fsmDesc = document.getElementById('fsm-desc');
  document.querySelectorAll('.fsm-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      const state = btn.dataset.fsm;
      const d = FSM_DATA[state];
      if (!d || !fsmDisplay) return;
      fsmDisplay.setAttribute('data-state', state);
      if (fsmTitle) fsmTitle.textContent = d.title;
      if (fsmDesc) fsmDesc.textContent = d.desc;
      document.querySelectorAll('.fsm-btn').forEach(b => b.classList.toggle('is-active', b === btn));
    });
  });

  /* -------------------- 照片隐私洗白扫描演示 -------------------- */
  const exifCleaner = document.getElementById('exif-cleaner');
  const cleanTrigger = document.getElementById('clean-trigger');
  let isCleaned = false;
  cleanTrigger?.addEventListener('click', () => {
    if (!exifCleaner) return;
    isCleaned = !isCleaned;
    exifCleaner.classList.remove('is-scanning');
    void exifCleaner.offsetWidth;
    if (isCleaned) {
      exifCleaner.classList.add('is-scanning', 'is-cleaned');
      cleanTrigger.querySelector('span').textContent = '已重绘洗白 · 点击对比原图';
    } else {
      exifCleaner.classList.remove('is-cleaned');
      cleanTrigger.querySelector('span').textContent = '点击演示一键洗白';
    }
  });

  /* -------------------- 九页 PDF 图文手册交互阅览器 + 灯箱 -------------------- */
  let guideIdx = 0;
  const guideImg = document.getElementById('guide-img');
  const guideSheet = document.getElementById('guide-sheet');
  const guidePageNum = document.getElementById('guide-page-num');
  const guidePageCat = document.getElementById('guide-page-cat');
  const guideSideKicker = document.getElementById('guide-side-kicker');
  const guideSideTitle = document.getElementById('guide-side-title');
  const guideSideLead = document.getElementById('guide-side-lead');
  const guidePoints = document.getElementById('guide-points');
  const guideNoteTitle = document.getElementById('guide-note-title');
  const guideNoteBody = document.getElementById('guide-note-body');
  const thumbRail = document.getElementById('guide-thumbs');

  const lightbox = document.getElementById('lightbox');
  const lbImg = document.getElementById('lightbox-img');
  const lbCaption = document.getElementById('lightbox-caption');

  // 渲染缩略图胶片条
  if (thumbRail) {
    GUIDE_PAGES.forEach((p, idx) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'thumb-btn' + (idx === 0 ? ' is-active' : '');
      btn.setAttribute('role', 'tab');
      btn.setAttribute('aria-selected', String(idx === 0));
      btn.innerHTML = `<img src="${p.img}" alt="第 ${idx + 1} 页：${p.cat}" loading="lazy"><span>${String(idx + 1).padStart(2, '0')} · ${p.cat}</span>`;
      btn.addEventListener('click', () => setGuidePage(idx, idx > guideIdx ? 1 : -1));
      thumbRail.appendChild(btn);
    });
  }

  function renderGuideContent(p) {
    if (guidePageNum) guidePageNum.textContent = p.num;
    if (guidePageCat) guidePageCat.textContent = p.cat;
    if (guideSideKicker) guideSideKicker.textContent = `第 ${p.num.slice(0, 2)} 页 · ${p.cat}`;
    if (guideSideTitle) guideSideTitle.textContent = p.title;
    if (guideSideLead) guideSideLead.textContent = p.lead;
    if (guideNoteTitle) guideNoteTitle.textContent = p.noteTitle;
    if (guideNoteBody) guideNoteBody.textContent = p.noteBody;
    if (guidePoints) {
      guidePoints.innerHTML = p.points.map((pt, i) => `
        <li>
          <span class="pt-idx">0${i + 1}</span>
          <div><h4>${escapeHtml(pt[0])}</h4><p>${escapeHtml(pt[1])}</p></div>
        </li>
      `).join('');
    }
    thumbRail?.querySelectorAll('.thumb-btn').forEach((b, i) => {
      b.classList.toggle('is-active', i === guideIdx);
      b.setAttribute('aria-selected', String(i === guideIdx));
    });
    if (lightbox && !lightbox.hidden) {
      lbImg.src = p.img;
      lbCaption.textContent = `${p.num} · ${p.title}`;
    }
  }

  function setGuidePage(nextIdx, dir = 1) {
    const wrapped = (nextIdx + GUIDE_PAGES.length) % GUIDE_PAGES.length;
    const p = GUIDE_PAGES[wrapped];
    guideIdx = wrapped;
    if (guideSheet && guideImg && !prefersReduced) {
      const cls = dir >= 0 ? 'flip-out-left' : 'flip-out-right';
      guideSheet.classList.add(cls);
      setTimeout(() => {
        guideImg.src = p.img;
        guideImg.alt = `Darrio 安卓使用手册 ${p.num}：${p.title}`;
        guideSheet.classList.remove(cls);
      }, 150);
    } else if (guideImg) {
      guideImg.src = p.img;
      guideImg.alt = `Darrio 安卓使用手册 ${p.num}：${p.title}`;
    }
    renderGuideContent(p);
  }
  renderGuideContent(GUIDE_PAGES[0]);

  document.getElementById('guide-prev')?.addEventListener('click', () => setGuidePage(guideIdx - 1, -1));
  document.getElementById('guide-next')?.addEventListener('click', () => setGuidePage(guideIdx + 1, 1));
  document.getElementById('canvas-prev')?.addEventListener('click', () => setGuidePage(guideIdx - 1, -1));
  document.getElementById('canvas-next')?.addEventListener('click', () => setGuidePage(guideIdx + 1, 1));

  function openLightbox() {
    if (!lightbox || !lbImg) return;
    const p = GUIDE_PAGES[guideIdx];
    lbImg.src = p.img;
    lbCaption.textContent = `${p.num} · ${p.title}`;
    lightbox.hidden = false;
    document.body.style.overflow = 'hidden';
  }
  function closeLightbox() {
    if (!lightbox) return;
    lightbox.hidden = true;
    document.body.style.overflow = '';
  }
  guideSheet?.addEventListener('click', openLightbox);
  document.getElementById('guide-zoom')?.addEventListener('click', openLightbox);
  document.getElementById('lb-close')?.addEventListener('click', closeLightbox);
  document.getElementById('lightbox-backdrop')?.addEventListener('click', closeLightbox);
  document.getElementById('lb-prev')?.addEventListener('click', () => setGuidePage(guideIdx - 1, -1));
  document.getElementById('lb-next')?.addEventListener('click', () => setGuidePage(guideIdx + 1, 1));

  document.addEventListener('keydown', (e) => {
    if (lightbox && !lightbox.hidden) {
      if (e.key === 'Escape') closeLightbox();
      if (e.key === 'ArrowLeft') setGuidePage(guideIdx - 1, -1);
      if (e.key === 'ArrowRight') setGuidePage(guideIdx + 1, 1);
    }
  });

  /* -------------------- 8 条分流规则渲染 + 实时模拟扫描器 -------------------- */
  const rulesListEl = document.getElementById('rules-list');
  const simResultEl = document.getElementById('sim-result');
  let simTimer = null;

  if (rulesListEl) {
    RULES.forEach((r, i) => {
      const item = document.createElement('div');
      item.className = 'rule-item';
      item.dataset.action = r.action;
      item.dataset.idx = String(i);
      item.innerHTML = `
        <button class="rule-btn" type="button" aria-expanded="false">
          <span class="rule-idx">${r.idx}</span>
          <span class="rule-title">${escapeHtml(r.title)}</span>
          <span class="rule-action ${r.action}">${r.label}</span>
        </button>
        <div class="rule-detail">
          <div>${escapeHtml(r.desc)}</div>
          <pre>${escapeHtml(r.json)}</pre>
        </div>
      `;
      item.querySelector('.rule-btn').addEventListener('click', () => {
        const open = item.classList.toggle('is-open');
        item.querySelector('.rule-btn').setAttribute('aria-expanded', String(open));
      });
      rulesListEl.appendChild(item);
    });
  }

  const ruleItems = Array.from(document.querySelectorAll('.rule-item'));
  document.querySelectorAll('.sim-chip').forEach(chip => {
    chip.addEventListener('click', () => {
      if (simTimer) clearInterval(simTimer);
      const c = SIM_CASES[Number(chip.dataset.sim)];
      if (!c) return;
      document.querySelectorAll('.sim-chip').forEach(x => x.classList.toggle('is-active', x === chip));
      ruleItems.forEach(el => el.classList.remove('is-scanning', 'is-matched'));

      let step = 0;
      if (simResultEl) simResultEl.innerHTML = `正在按顺序匹配 <strong>${escapeHtml(c.target)}</strong> …`;
      simTimer = setInterval(() => {
        ruleItems.forEach(el => el.classList.remove('is-scanning'));
        if (step < c.matchIdx) {
          ruleItems[step]?.classList.add('is-scanning');
          step++;
        } else {
          clearInterval(simTimer);
          const matched = ruleItems[c.matchIdx];
          if (matched) {
            matched.classList.add('is-matched', 'is-open');
            matched.querySelector('.rule-btn')?.setAttribute('aria-expanded', 'true');
          }
          if (simResultEl) {
            const rule = RULES[c.matchIdx];
            simResultEl.innerHTML = `<strong>${escapeHtml(c.target)}</strong> → 命中第 ${rule.idx} 条【<strong>${rule.label}</strong>】：${escapeHtml(c.explain)}`;
          }
        }
      }, prefersReduced ? 10 : 120);
    });
  });

  /* -------------------- 15 组验收矩阵填充 -------------------- */
  const matrixTbody = document.getElementById('matrix-tbody');
  if (matrixTbody) {
    matrixTbody.innerHTML = MATRIX.map(row => `
      <tr>
        <td><strong>Android ${escapeHtml(row[0])}</strong></td>
        <td>${escapeHtml(row[1])}</td>
        <td><code>${escapeHtml(row[2])}</code></td>
        <td>${escapeHtml(row[3])}</td>
        <td>${escapeHtml(row[4])}</td>
        <td>${escapeHtml(row[5])}</td>
        <td><span class="pass-pill">${escapeHtml(row[6])}</span></td>
      </tr>
    `).join('');
  }

  /* -------------------- 一键复制 & 下载启动优雅反馈 -------------------- */
  document.querySelectorAll('[data-copy]').forEach(btn => {
    btn.addEventListener('click', () => copyText(btn.dataset.copy, '校验值已复制'));
  });

  document.getElementById('copy-manifest-btn')?.addEventListener('click', () => {
    const manifestUrl = new URL('files/release.json', window.location.href).href;
    copyText(manifestUrl, '更新清单地址已复制');
  });

  document.querySelectorAll('[data-download-file]').forEach(link => {
    link.addEventListener('click', () => {
      firePulse();
      const file = link.dataset.downloadFile;
      const size = link.dataset.downloadSize || '';
      const sha = link.dataset.downloadSha || '';
      const actions = [];
      if (sha) {
        actions.push({ label: '复制 SHA-256 校验值', onClick: () => copyText(sha, `${file} 摘要已复制`) });
      }
      actions.push({ label: '下载慢？打开 Release 页', href: REPO_RELEASE_URL });
      showToast({
        title: `已开始下载 ${file}${size ? ` (${size})` : ''}`,
        body: '浏览器将原地自动开始下载。安装前可点击下方按钮复制 SHA-256 核验完整性。',
        actions,
        duration: 7200
      });
    });
  });
})();
