<p align="center">
  <img src="site/darrio.svg" width="96" height="96" alt="Darrio 图标" />
</p>

<h1 align="center">Darrio</h1>

<p align="center">
  <strong>给手机用 Claude（克劳德）打造的安卓专用防封隔离、分流与照片隐私工具</strong>
</p>

<p align="center">
  手机用 Claude（克劳德）防封辅助 · 免费开源 · 无需注册 · 免 Root · Android 8.0–17 · 严格固化 8 条分流规则 · 固定 / 动态 IP · 独立工作资料
</p>

<p align="center">
  <a href="https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-arm64-v8a.apk">
    <img src="docs/assets/btn-download-arm64.svg" alt="一键下载 Darrio v1.0.1 安卓版 (ARM64 推荐)" />
  </a>
  &nbsp;
  <a href="https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-universal.apk">
    <img src="docs/assets/btn-download-universal.svg" alt="下载通用版 APK (全架构/模拟器)" />
  </a>
  <br />
  <a href="https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-guide.pdf">
    <img src="docs/assets/btn-download-pdf.svg" alt="一键下载九页图文 PDF 手册" />
  </a>
  &nbsp;
  <a href="https://github.com/wswzf/Darrio/releases/tag/v1.0.1">
    <img src="docs/assets/btn-all-releases.svg" alt="查看全部安装包与 SHA-256 校验" />
  </a>
</p>

<p align="center">
  <a href="#一手机用-claude克劳德为什么要做专门隔离">产品定位</a> ·
  <a href="#二九页图文使用手册原版-pdf-全景展示">九页图文手册（PDF）</a> ·
  <a href="#三核心功能一览">核心功能</a> ·
  <a href="#四内置-8-条原始分流规则逐字节锁定">8 条原始分流规则</a> ·
  <a href="#五下载安装与安全校验">全版本下载</a> ·
  <a href="#六测试验收结果">测试验收</a> ·
  <a href="#八源码结构与独立重建核对">源码重建</a>
</p>

---

**Darrio**（正式包名 `app.darrio.guard`）是一款专为**手机用 Claude（克劳德）**安卓官方客户端设计的独立防封辅助、网络分流隔离与照片隐私工具。它**只把当前用户空间中包名为 `com.anthropic.claude` 的官方 Claude 应用加入 VPN**，不触碰微信、支付宝等国内应用流量；同时完整固化原始分流规则、提供固定/动态出口监测与异常熔断阻断、独立工作资料隔离、系统环境一键自检，以及发图前的本地照片定位清理。

> **纯粹工具承诺**：应用免费、开源、无需注册，**不捆绑 Claude 客户端，不提供账号、代理服务器或节点订阅**。所有节点与配置均由用户自主导入并加密保存在本机。

---

## 一、手机用 Claude（克劳德）为什么要做专门隔离？

如果你正在找**手机用 Claude（克劳德）怎么防封、安卓手机怎么给 Claude 单独分流隔离**的免 Root 方案，普通日常手机上最容易踩的坑主要有三类：

1. **流量混跑与规则失效**：普通全局代理容易把微信、支付宝等国内应用和 Claude（克劳德）混在一条链路里，或被订阅覆盖自定义路由，导致 UDP 443 / 指定 IPv6 网段或 Claude 分流策略失控。
2. **断网漂移与手误直连**：节点波动、出口 IP 变化、或未先彻底停止 Claude 就直接关 VPN / 切节点，都可能在切换瞬间暴露直连流量或造成异常出口切换。
3. **系统环境疏漏与原图定位泄露**：手机用 Claude（克劳德）时忘记核对时区、语言、定位、SIM 卡和后台保活设置，或直接把手机拍的原图（携带国内 GPS 坐标、设备型号、拍摄时间等 EXIF 元数据）发给 Claude。

**Darrio 围绕“普通未 Root 安卓手机也能把每一道防线落到实处”设计**：底层将 Xray 跑在独立 `:engine` 进程、由主进程独自持有系统 VPN 与本地丢包开关；不可静默修改的系统权限则通过「自动检测 + 一键跳转系统设置 + 强停状态核对」形成闭环。

**典型适用场景**：
- 需要在安卓主力机或备用机上稳定使用官方 Claude 客户端，希望做**手机端 Claude（克劳德）防封与流量隔离**的普通免 Root 用户；
- 希望仅代理官方 Claude、**不影响微信/支付宝等国内软件正常联网**，或想通过独立工作资料彻底分开应用与数据的用户；
- 需要严格执行固定分流规则、锁定固定 IP / 监测动态 IP、异常瞬间黑洞熔断，以及给 Claude 发图前**一键清除照片国内定位与 EXIF 隐私**的用户。

---

## 二、九页图文使用手册（原版 PDF 全景展示）

完整图文指南已随项目提供：
- 📖 **在线阅读原版 PDF**：[docs/Darrio-guide.pdf](docs/Darrio-guide.pdf)
- ⬇️ **一键下载原版 PDF**：[Darrio-guide.pdf（9 页全彩图解 · 1.9 MB）](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-guide.pdf)

以下直接展示《Darrio 安卓使用手册》全部 9 页核心内容，打开仓库即可一目了然：

<table>
  <tr>
    <td width="50%" align="center">
      <strong>01 / 09 · 快速开始：第一次使用 Darrio</strong><br />
      <a href="docs/guide-pages/page-01.png"><img src="docs/guide-pages/page-01.png" alt="Darrio 使用手册第 1 页：快速开始" width="100%" /></a>
    </td>
    <td width="50%" align="center">
      <strong>02 / 09 · 安装与隔离：个人空间或独立工作资料</strong><br />
      <a href="docs/guide-pages/page-02.png"><img src="docs/guide-pages/page-02.png" alt="Darrio 使用手册第 2 页：个人空间或工作资料" width="100%" /></a>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <strong>03 / 09 · 节点管理：单机多入口导入 &amp; 固定/动态 IP</strong><br />
      <a href="docs/guide-pages/page-03.png"><img src="docs/guide-pages/page-03.png" alt="Darrio 使用手册第 3 页：节点管理" width="100%" /></a>
    </td>
    <td width="50%" align="center">
      <strong>04 / 09 · 环境检查：连接前系统设置一键自检</strong><br />
      <a href="docs/guide-pages/page-04.png"><img src="docs/guide-pages/page-04.png" alt="Darrio 使用手册第 4 页：环境检查" width="100%" /></a>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <strong>05 / 09 · 原始分流：查看内置 8 条规则与校验摘要</strong><br />
      <a href="docs/guide-pages/page-05.png"><img src="docs/guide-pages/page-05.png" alt="Darrio 使用手册第 5 页：原始分流" width="100%" /></a>
    </td>
    <td width="50%" align="center">
      <strong>06 / 09 · 连接控制：监测、熔断阻断与安全关闭</strong><br />
      <a href="docs/guide-pages/page-06.png"><img src="docs/guide-pages/page-06.png" alt="Darrio 使用手册第 6 页：连接控制" width="100%" /></a>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <strong>07 / 09 · 照片隐私：本地像素重绘清理 GPS 与元数据</strong><br />
      <a href="docs/guide-pages/page-07.png"><img src="docs/guide-pages/page-07.png" alt="Darrio 使用手册第 7 页：照片隐私" width="100%" /></a>
    </td>
    <td width="50%" align="center">
      <strong>08 / 09 · 应用维护：加密备份、换机恢复与签名更新</strong><br />
      <a href="docs/guide-pages/page-08.png"><img src="docs/guide-pages/page-08.png" alt="Darrio 使用手册第 8 页：应用维护" width="100%" /></a>
    </td>
  </tr>
</table>

<p align="center">
  <strong>09 / 09 · 兼容范围与常见问题排查</strong><br />
  <a href="docs/guide-pages/page-09.png"><img src="docs/guide-pages/page-09.png" alt="Darrio 使用手册第 9 页：兼容范围与排查" width="52%" /></a>
</p>

---

## 三、核心功能一览

### 1. Claude 专属分应用 VPN & 独立工作资料隔离
- **白名单专管 Claude**：仅把同一空间中官方 `com.anthropic.claude` 加入 VPN，微信、支付宝等日常应用完全绕过 VPN，互不干扰。
- **可选独立工作资料（Work Profile）**：支持的安卓手机可在「使用空间」一键申请创建独立工作资料，由 Darrio 担任管理应用，将应用、登录数据与 VPN 与个人空间彻底分开（认准**公文包标记**图标）；已有企业管理、厂商限制或缺少组件的机型可继续直接使用个人空间。
- **附带开源 Windows 工作资料助手**：如果新建的工作资料里没有应用商店，而个人空间已安装官方 Claude，可选用随附的 [Darrio-Work.zip](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-Work.zip)（含便携程序、中文说明与完整 C# 源码，详阅 [docs/work-profile.txt](docs/work-profile.txt)），借助已授权 ADB 调用系统自身添加已有应用能力，不携带客户端安装包、不迁移登录数据。

### 2. 固定 IP / 动态 IP 双模式 + 节点锁定
- **固定 IP 模式**：首次验证通过后自动绑定探测到的出口 IP；后续巡检只要发现出口地址发生变化即刻阻断流量，防止静默串 IP。服务商确有更换时，需先安全关闭连接并在节点详情手动「解除原绑定」。
- **动态 IP 模式**：允许同一节点使用不同出口地址，但依然全程执行健康探测，连接异常立即阻断且**绝不自动改选其他节点**。

### 3. 全协议广泛支持 & 单台手机多入口导入
- **单机无障碍导入（无相机权限也能用）**：支持相机扫码、**相册与截图选图**、**系统文件选择器导入**、**从相册/其他应用直接分享给 Darrio**、单条或批量粘贴链接 / Base64、HTTPS 订阅以及手动填写；导入前均提供预览确认，订阅中的路由绝不会覆盖内置分流规则。
- **广泛协议兼容**（详阅 [docs/protocols.txt](docs/protocols.txt)）：
  - **常用代理**：VLESS（含 REALITY / flow）、VMess（AEAD）、Trojan、Shadowsocks / Shadowsocks 2022、ShadowsocksR、SOCKS 4 / 4a / 5、HTTP / HTTPS
  - **安全传输与隧道**：Hysteria 1 / 2、TUIC 4 / 5、AnyTLS、ShadowTLS 组合、WireGuard（单 Peer 用户态隧道）、MASQUE、SSH（主机公钥校验）、Snell 1–6、Naïve（HTTPS & QUIC，独立 Go 客户端，不依赖原生 Cronet）
  - **扩展与企业隧道**：Mieru、TrustTunnel、ShadowQUIC、Sudoku、GOST Relay、OpenVPN（单服务器内嵌证书）、OpenConnect
  - **传输层支持**：TCP/raw、WebSocket、HTTPUpgrade、gRPC、mKCP、XHTTP、HTTP/H2、QUIC

### 4. 后台持续监测 + 异常黑洞阻断（Kill Switch）+ 先强停再切换/关闭
- **进程隔离防泄露**：主进程独自持有系统 VPN 接口与本地丢包开关（`PacketGate`），Xray 运行在独立 `:engine` 进程中。当线路异常、出口变更、延迟/丢包超限或内核意外退出时，**保持 VPN 隧道不断开并瞬间关闭转发**（本地开关耗时中位数 7 微秒），避免直接断 VPN 导致瞬间直连。
- **安全切换与关闭状态机**：更换节点或关闭连接时，必须先确认「阻断并继续」，跳转到 Claude 系统应用信息页点**「强行停止」**，返回 Darrio 核对 Android `FLAG_STOPPED` 标记确认后再继续（从最近任务划掉不能代替强停）。
- **自定义监测节奏**：支持配置连通性探测间隔（1 / 3 / 5 / 10 秒，默认 5 秒）、出口 IP 复查间隔（15 / 30 / 60 / 180 秒，默认 60 秒）、延迟上限与失败率阈值，以及一键「紧急阻断」。
- **可选无障碍启动提醒**：仅核对前台窗口来源包名，在未通过保护验证时提醒离开 Claude 或跳转系统设置，不读取任何聊天内容，也不越权替用户操作。

### 5. 连接前系统环境一键自检
进入「自检」即可逐项核对，点击任意项可查看说明并一键跳转对应系统设置（Darrio 不会擅自修改任何系统参数）：
- 应用与空间：核对官方 Claude 是否已安装/未停用、是否与 Darrio 同处个人空间或工作资料、当前安卓版本
- 地区与显示：支持为节点填写两位地区代码，对照本机时区、首选语言与字体缩放
- 位置防护：核对系统总定位、Wi-Fi 与蓝牙扫描、Claude 自身定位权限、系统相机“保存位置信息”提示
- 运营商与网络：查看系统可见主卡信息、通知权限、各主流品牌后台省电与自启动引导、系统级「始终开启 VPN」提示

### 6. 发图前照片定位检测与像素重绘洗白
- 可在「照片」页选择，也可直接从系统相册**分享给 Darrio → 选择「检查照片隐私」**，单次最多批量处理 **20 张**。
- 本地检测照片位置信息、设备名称与拍摄时间，按原图方向**重新解码纯像素并重绘编码生成干净副本**，彻底剥离 EXIF、GPS、XMP 等常见元数据并自动复检；原图完整保留。
- 网络验证通过后可直接点「将副本发给 Claude」或另存副本；支持按需开启「新照片定位提醒」。

### 7. 本机加密存储、加密备份与签名更新
- 节点、订阅与固定出口绑定全部使用 **Android Keystore + AES-GCM** 加密保存在本机；日志仅保留最近 150 条且随时可清空。
- 支持使用独立口令（至少 10 位）导出加密 `.darrio` 备份文件以便换机恢复（遗忘口令无法找回）。
- 更新清单采用与正式 APK 相同的发布私钥（`SHA256withRSA`）签名，应用内用自身安装证书校验签名与包名。

### 应用界面预览

<table>
  <tr>
    <td width="25%" align="center"><img src="site/screens/home.png" alt="连接概览" width="100%" /><br /><sub>连接概览</sub></td>
    <td width="25%" align="center"><img src="site/screens/rules.png" alt="8 条分流规则" width="100%" /><br /><sub>8 条分流规则</sub></td>
    <td width="25%" align="center"><img src="site/screens/nodes.png" alt="节点导入与管理" width="100%" /><br /><sub>节点导入与管理</sub></td>
    <td width="25%" align="center"><img src="site/screens/photo.png" alt="照片隐私检查与清理" width="100%" /><br /><sub>照片隐私清理</sub></td>
  </tr>
</table>

---

## 四、内置 8 条原始分流规则（逐字节锁定）

`app/src/main/assets/routing-v2.json` 严格保留原始二维码的 8 条规则，**共 1486 字节**，构建阶段、运行前与分发校验均核对其 SHA-256：

```text
be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57
```

规则写入 Xray 的 `routing.rules`，采用**从上到下、首次命中即执行**（域名策略 `AsIs`），任何节点订阅和备份均不可覆盖或追加：

| 顺序 | 匹配目标 | 执行动作 | 说明 |
| :---: | --- | :---: | --- |
| 01 | `UDP` 目的端口 `443` | **阻断** | 优先于后续代理和直连规则，拦截 QUIC 旁路 |
| 02 | Claude、Google 等 31 项域名 / 关键词 | **代理** | 核心服务与相关域名强制走节点 |
| 03 | `160.79.104.0/21` | **代理** | Anthropic 相关网段走节点 |
| 04 | 两个指定 IPv6 网段 | **阻断** | 拦截指定 IPv6 目标 |
| 05 | 内网地址、`100.64.0.0/10` | **直连** | 按原二维码明确直连 |
| 06 | 内网域名与国内域名 | **直连** | 按原二维码明确直连 |
| 07 | 国内 IP 地址 | **直连** | 按原二维码明确直连 |
| 08 | 其余端口 `0–65535` | **代理** | 兜底走节点 |

> **透明提示**：第 5 至 7 条明确允许指定范围的局域网、共享地址段、内网及国内目标直连，这严格遵循原始二维码规则。域名可见性与离线地址数据会影响实际匹配；前往外部浏览器登录等跨应用流量不在接管范围。

### 公开分流核对二维码

<table>
  <tr>
    <td width="180" align="center">
      <a href="docs/Darrio-rules.png"><img src="docs/Darrio-rules.png" width="160" alt="Darrio 分流核对二维码" /></a>
    </td>
    <td>
      <p>左图 <a href="docs/Darrio-rules.png"><code>docs/Darrio-rules.png</code></a> 由 1486 字节规则原文直接生成，<strong>不含任何代理节点、个人资料或照片背景</strong>，可公开分享核验。</p>
      <p>保存图片后在 Darrio「节点」页从相册或文件打开，看到<strong>「原文一致」</strong>即表示核对通过；也可在 App 内直接导出原始 JSON 逐字节比对，或用 JDK 21 运行 <code>java -cp &lt;ZXing核心库3.5.3路径&gt; scripts/RulesQr.java --check</code> 复核。</p>
    </td>
  </tr>
</table>

---

## 五、下载安装与安全校验

### 全版本一键下载（v1.0.1 正式签名版）

> **怎么选版本？** 近年绝大多数主流安卓手机直接选 **ARM64（推荐）**；不确定处理器架构或使用模拟器请选 **通用版**；老款 32 位安卓机选 **ARMv7**。最低要求 **Android 8.0（API 26）**，目标 API 36。

| 文件 | 大小 | 适用对象 / 用途 | 一键下载 |
| --- | ---: | --- | :---: |
| **Darrio-1.0.1-arm64-v8a.apk** | 50.8 MB | **绝大多数新款安卓手机（推荐）** | [**一键下载**](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-arm64-v8a.apk) |
| **Darrio-1.0.1-universal.apk** | 182.3 MB | 不确定处理器架构 / 模拟器通用 | [**一键下载**](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-universal.apk) |
| Darrio-1.0.1-armeabi-v7a.apk | 52.3 MB | 老款 32 位 ARM 安卓手机 | [下载](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-armeabi-v7a.apk) |
| Darrio-1.0.1-x86_64.apk | 54.1 MB | x86_64 安卓模拟器 / 设备 | [下载](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-x86_64.apk) |
| Darrio-1.0.1-x86.apk | 55.7 MB | x86（32 位）模拟器 / 设备 | [下载](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-x86.apk) |
| **Darrio-guide.pdf** | 1.9 MB | 九页全彩图文使用手册（PDF） | [**一键下载**](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-guide.pdf) · [在线看](docs/Darrio-guide.pdf) |
| Darrio-Work.zip | 13.0 KB | Windows 工作资料助手（可选，含源码与说明） | [下载](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-Work.zip) |
| Darrio-1.0.1-source.zip | 199.3 MB | 完整可复现源码包（含预编译 AAR/原生库） | [下载](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-source.zip) |
| SHA256SUMS.txt & 公开证书 | — | 全部发行文件校验清单、公开签名证书与测试记录 | [查看 Release v1.0.1](https://github.com/wswzf/Darrio/releases/tag/v1.0.1) |

### 核验签名指纹与文件摘要

五个架构的正式 APK 共用同一发布签名证书，证书 **SHA-256 指纹** 为：

```text
1a666ed3b2376c0996b035b8da57aeac9656bc0a680fcaa5eda9aa5ef907bc87
```

下载后可使用 PowerShell 核对文件摘要与签名证书（完整摘要见 [SHA256SUMS.txt](https://github.com/wswzf/Darrio/releases/download/v1.0.1/SHA256SUMS.txt)）：

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Darrio-1.0.1-arm64-v8a.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs .\Darrio-1.0.1-arm64-v8a.apk
```

---

## 六、测试验收结果

Darrio 1.0.1（版本码 `10001`）已完成全面自动化与模拟器实机验收（详见 [完整测试报告 docs/TESTING.md](docs/TESTING.md) 与 [协议说明 docs/protocols.txt](docs/protocols.txt)）：

| 验收维度 | 实测结果 |
| --- | --- |
| **系统与架构矩阵** | **Android 8.0 至 17 共 15 组模拟器环境全部通过**（含 Android 15 16 KB 页大小兼容镜像、Android 8 ARM64、双 Android 9 镜像与 Android 17） |
| **单元测试与静态检查** | 39 项单元测试全部通过；Android Lint 0 错误 |
| **分流规则验证** | 46 个实际路由决策用例全部命中预期，8 条规则逐字节一致 |
| **协议双端收发** | 29 组传输与协议组合本地双端收发全部通过，含 20 次长响应与 100 次连续加密请求 |
| **异常阻断与冷启动** | 内核意外退出模拟 15 轮全通；Android 15 双空间不可达节点冷启动连续 12 次正确保持 VPN 并阻断 |
| **独立源码复核** | 脱离私钥在独立环境复现编译，5 个正式包共 **2,183 个非签名文件全部 0 差异** |

---

## 七、数据隐私、权限边界与免责声明

- **无集中式后台**：节点、订阅和绑定记录采用 Android Keystore 与 AES-GCM 加密保存在本机，日志最多保留 150 条且可手动清空。
- **外部探测说明**：默认出口 IP 探测为 `https://api.ipify.org/`，延迟探测为 `https://www.gstatic.com/generate_204`，默认通过选定节点将标准 UDP DNS 查询以 HTTPS 发往 `1.1.1.1`（探测服务可在设置中调整）。直连对照默认关闭；主动开启直连对照、刷新 HTTPS 订阅或手动检查更新会经本机网络访问对应服务端。
- **按需授权**：相机仅用于扫码，相册/文件选择器/系统分享均可独立使用；新照片定位提醒、工作资料和无障碍启动提醒均为可选功能。
- **使用边界**：
  - 系统撤销 VPN、停止服务或强杀持有 VPN 的主进程后，应用无法单独继续阻断；开启系统级「阻止未通过 VPN 的连接」可能让同一空间其他应用无法联网，建议在独立工作资料中使用。
  - 免 Root 应用无法替用户静默强停其他应用，切换/关闭前核对的是当前空间的 `FLAG_STOPPED` 标记。
  - 照片元数据清理不会遮盖画面中本身可见的人脸、证件、文字、水印或地标；直接在 Claude 内选择的图片不会经过 Darrio。
  - 当前测试均在专用模拟器环境完成，国内各品牌真机的后台省电策略、真实账号与商业节点仍建议小范围实测核对（ARMv7 仅完成静态校验）。
  - **Darrio 与 Anthropic 无任何隶属或授权关系。** 请从可信渠道安装官方客户端并遵守服务商使用条款；网络状态不能预测账号风控结果，不提供任何账号可用性或全机型兼容保证。

---

## 八、源码结构与独立重建核对

### 源码结构

| 路径 | 内容 |
| --- | --- |
| `app/src/main/java/app/darrio/guard` | Kotlin、Compose 界面、VPN 服务、设备自检、多入口导入与照片隐私清理 |
| `app/src/main/aidl` | 连接主进程与独立私有网络内核进程的 AIDL 接口 |
| `app/src/main/assets` | 原始分流规则（`routing-v2.json`）、离线地址表、组件版本和许可 |
| `transport`、`scripts` | 单节点协议适配器、编译、模拟器测试、手册生成、签名分发与复核脚本 |
| `fixture`、`app/src/androidTest`、`app/src/test` | 合成流量测试应用、设备测试与单元测试 |
| `docs`、`docs/third-party`、`site` | 九页图文 PDF 手册、测试报告、协议清单、分发说明、第三方源码快照及许可、静态下载页模板 |

> **关于大体积预编译原生库**：按照 `.gitignore` 规范，本 Git 仓库不含 `app/libs/libv2ray.aar` 及 `app/src/main/jniLibs/*/*.so` 等大体积预编译二进制。你可以：
> 1. 直接下载 [Release 中的完整可复现源码包 `Darrio-1.0.1-source.zip`](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-source.zip)（内含全部预编译 AAR、原生库与数据，常规编译无需 Go 与 NDK）；或
> 2. 在克隆本仓库后，按下方说明使用随附的 `docs/third-party` 源码快照与构建脚本自行编译。

### Windows 重建

准备 JDK 21、Android SDK Platform 36、Build Tools 36.0.0、Platform Tools，配置 `JAVA_HOME`、`ANDROID_HOME` 与相应 `PATH`。Gradle 包装器为 8.14.3，AGP 为 8.11.1，Kotlin 为 2.2.10。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :fixture:assembleDebug -Pquick
.\gradlew.bat :app:assembleRelease --max-workers 3
```

`-Pquick` 限定 x86_64 调试环境；生成全架构包时省略此参数。没有发布者私钥时正式构建生成未签名包，调试版（`.dev`）可独立安装。不要在个人日常设备上运行设备测试。

### 独立核对签名版与源码（无需私钥）

准备 Python 3.11+、上述 Windows 构建环境、原样解压的 [Darrio-1.0.1-source.zip](https://github.com/wswzf/Darrio/releases/download/v1.0.1/Darrio-1.0.1-source.zip) 和同版本五个正式安装包（示例放在项目旁的 `apks` 目录），在解压出的项目根目录执行：

```powershell
python -B -X utf8 scripts/reproduce-release.py ..\apks
```

若本机已有依赖缓存，末尾可加 `--offline`。脚本会在临时目录制作无私钥源码副本，按发布时 Compose 增量编译分组重建未签名包，并逐个比对全部非签名文件的名称与内容（不比对 APK 签名块、JAR 签名和 ZIP 容器元数据）。

### 重建原生补充组件与上游开源许可

如需自行重建原生补充组件，安装 Go 1.26.12、Android NDK r30 并设置 `ANDROID_NDK_HOME`，在 PowerShell 7 中运行：

```powershell
.\scripts\build-relay.ps1 -Ndk $env:ANDROID_NDK_HOME
.\scripts\build-transport.ps1 -Ndk $env:ANDROID_NDK_HOME
```

- `libv2ray.aar` 基于 [AndroidLibXrayLite 26.12.22](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.12.22)（上游 SHA-256 `6dd2e2a0d7a07713790b96109020667594db920153c5a0e924a7dbfa166330e0`），保留 Java 绑定及 ARM64 / ARMv7 / x86 原文件，针对 Android 15 16 KB 兼容镜像重建 x86_64 的 `libgojni.so`（交付 AAR SHA-256 `a5cc78b4908f2a8685cbc9d23d0ecc1433e64028d64a281fab83c852e64531e5`）。复现脚本见 `scripts/rebuild-xray.py`；对应 AndroidLibXrayLite 与 [Xray-core](https://github.com/XTLS/Xray-core/tree/cb0b20ee851d) 源码快照保存在 `docs/third-party`。
- [sing-box 1.14.11](https://github.com/SagerNet/sing-box/releases/tag/v1.14.11) 加入 `scripts/darrio_parent_android.go` 以便主进程退出时清理子进程，并在构建副本中兼容旧系统 UDP 收发（源码见 `docs/third-party/sagernet-sing-src.zip`）。
- Go 单节点适配器使用 [Mihomo 1.19.36](https://github.com/MetaCubeX/mihomo/tree/v1.19.36)、[MetaCubeX/sing 0.5.11](https://github.com/MetaCubeX/sing/tree/v0.5.11) 及 [MetaCubeX/naiveproxy-go](https://github.com/MetaCubeX/naiveproxy-go/tree/b6ff08cb6b1f)（模块快照见 `docs/third-party/naiveproxy-go-src.zip`），采用 **GPLv3** 许可。
- 各上游组件版权及完整开源许可均保留于 `docs/third-party`、`app/src/main/assets/licenses` 与 `app/src/main/assets/notices.txt`，分发或二次发布时请一并保留。详细部署与维护说明另见 [docs/DEPLOY.md](docs/DEPLOY.md)。
