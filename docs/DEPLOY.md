# Darrio 分发与维护

## 初次分发

1. 直接发给用户时，主流新款安卓机可发送 ARM64 安装包和使用手册。不确定系统架构的用户可选择通用版。没有安卓 APK 兼容层的系统无法运行。分发时请同时提供相应版本的源码下载及开源声明。
2. 建站时，先在电脑上解压网站包。压缩包根目录有 index.html、资源和 files 目录。将解压后的内容整体放到支持 HTTPS 的静态网站根目录或同一子目录。站点没有后端、数据库和统计脚本。无需上传整个开发工程。
3. 托管服务必须允许 APK 和较大 ZIP 下载。核对单文件限制、站点总量与流量额度。通用 APK 接近 200 MB，部分平台限制单文件大小。不要将缺失文件返回成网页或强制跳到登录页。
4. HTML 和清单建议使用 `Cache-Control: no-cache`。给 APK 设置 `application/vnd.android.package-archive`，给 ZIP 设置 `application/zip`，给 PDF 设置 `application/pdf`，给 JSON 设置 `application/json`。中文页面、文本和脚本按 UTF-8 提供。
5. 在手机浏览器打开站点，下载后将文件 SHA-256 与 files/SHA256SUMS.txt 中相应文件名的摘要核对。在可信独立渠道另行核对发布证书指纹。首次安装确认来源后，按系统提示授权浏览器或文件管理器安装。安装完可恢复原权限。

[安卓管理接口说明](https://developer.android.com/reference/android/app/admin/DevicePolicyManager#installExistingPackage(android.content.ComponentName,%20java.lang.String))指出，跨用户直接添加已有应用的接口对工作资料的关联状态有要求。个人手机创建的普通工作资料可能无法直接使用该接口。

工作资料助手是可选分发件。Darrio-Work.zip 内有 Windows 便携程序、说明和本次构建的完整 C# 代码。它只接受本版五个 APK 对应的 SHA-256，不能用于其他版本。程序没有 Windows 代码签名，请在可信渠道核对 ZIP 和 verification.json 中的摘要。安卓安装包签名及 release.json 只涵盖安卓安装包信息。没有商店且个人空间已有官方应用的用户才需考虑该工具。它不包含 ADB 或 Claude 客户端。

静态站可以直接在本地预览。页面内嵌了规则图、规则原文、公开证书、摘要清单、测试报告和验证记录的离线副本。请使用同一版生成的完整目录，更新时不要单独替换文件。只有通过 HTTPS 打开时才显示复制更新地址的入口。本包没有预置线上域名。

## 手动更新

部署后在网站复制清单地址。在 Darrio 的「设置 → 关于 Darrio → 手动检查更新」粘贴，例如 `https://example.org/darrio/files/release.json`。该地址仅演示路径结构。请使用自己的站点地址，无查询参数、片段、重定向或身份验证页面。APK 放在清单所在目录。

更新清单由本地发布者使用 APK 的同一私钥签署。应用用自身安装证书验证签名和包名，按手机支持的 ABI 选择安装包，比较版本号并展示大小、摘要和同站下载入口。用户通过浏览器下载并在系统安装器确认。应用不会自动安装，也不会替用户校验浏览器下载完成后的实际文件内容。覆盖安装前，先完成安全关闭并备份节点。请在有需要时独立核验 APK 签名。

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Darrio-1.0.1-arm64-v8a.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs .\Darrio-1.0.1-arm64-v8a.apk
```

本版发布者公证书 SHA-256 为 `1a666ed3b2376c0996b035b8da57aeac9656bc0a680fcaa5eda9aa5ef907bc87`。这是证书指纹，APK 文件的摘要会随版本和架构变化。验证发布来源时以独立取得的可信指纹为准。

## 发布者须知

**private 目录只留在签名环境中。** 其中 darrio.p12 和 signing.properties 一起决定发布身份。将密钥库和密码凭据分别做好离线加密备份，严格限制访问。不要上传签名目录、构建缓存、原始照片或个人节点。分发目录只有公证书。请在原工程保留用于诊断崩溃的 app/build/outputs/mapping/release/mapping.txt，不对外公开。

后续更新须使用同一签名，增加 app/build.gradle.kts 中的 versionCode 和 versionName，同时更新版本说明、测试报告、截图和许可清单。保留及核验相应的第三方源码。请勿为已有发布重新生成密钥。独立开发者第一次创建自己的新发行身份时，才可在无 private 目录的独立源码副本执行 scripts/create-signing.ps1。新身份需重新生成公证书、手册、清单和安装包，并建立自己的信任基线，无法覆盖原版。

## 本地生成分发目录

需有项目 README 所列的构建环境、PowerShell 7、Python 3.11 或更高版本和用于编译可选助手的 Windows .NET Framework 4.8。文档默认使用 Windows 等线字体，可用 DARRIO_CJK_REGULAR 和 DARRIO_CJK_BOLD 指定可嵌入的中文 TTF 文件。浏览器检查使用独立、无头的 Chromium 测试环境。

```powershell
python -m pip install cryptography reportlab pypdf pymupdf playwright
python -m playwright install chromium
.\gradlew.bat :app:assembleRelease --max-workers 3
python -B -X utf8 scripts/verify-release.py
python -B -X utf8 scripts/make-guide.py
python -B -X utf8 scripts/release.py
python -B -X utf8 scripts/check-delivery.py
python -B -X utf8 scripts/check-site.py
```

先完成测试与记录，确认报告对应本版。签名清单的载荷包含包名、版本码、版本名及各架构的文件名、长度和 SHA-256，签名算法为 SHA256withRSA。脚本依据明确的公开文件列表生成源码包，并核验正式包的签名、架构、校验和及规则原文。清单、源码、安装包、助手与手册均在同一个网站包内。脚本只写本地输出，部署时保留旧版回退副本，先上传安装包和附属文件，最后替换清单及页面。
