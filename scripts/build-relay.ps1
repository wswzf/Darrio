param(
    [string]$Ndk=$env:ANDROID_NDK_HOME,
    [string[]]$Targets=@('arm64-v8a','x86_64','armeabi-v7a','x86'),
    [switch]$PrepareOnly
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if(-not $Ndk -and (Test-Path "$root\.work\android-ndk-r30")){$Ndk="$root\.work\android-ndk-r30"}
if(-not $Ndk){throw '请指定 Android NDK 目录'}
$work=Join-Path $root '.work'
$tools=Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$source=Join-Path $work 'reference\sing-box-1.14.11'
if(-not(Test-Path -LiteralPath "$source\go.mod")){
    New-Item -ItemType Directory -Force "$work\reference"|Out-Null
    tar.exe -xf "$root\docs\third-party\sing-box-src.zip" -C "$work\reference"
    if($LASTEXITCODE){throw '无法展开协议内核源码'}
}
if(Test-Path "$work\go\bin\go.exe"){$env:PATH="$work\go\bin;$env:PATH"}
$env:GOTOOLCHAIN='local'
$env:GOENV='off'
$env:GOPATH="$work\go-home"
$env:GOCACHE="$work\go-build"
$env:GOTELEMETRY='off'
$env:GOMAXPROCS=5
$env:CGO_ENABLED='1'
$env:GOOS='android'
$env:CGO_LDFLAGS='-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384'
$tags="with_quic,with_utls,with_gvisor,with_wireguard,with_openvpn,with_openconnect,http2legacy,badlinkname,tfogo_checklinkname0"
# Naïve 由单节点适配器负责，避免让其他协议依赖 Chromium 的原生网络库。
$bins=@{'arm64-v8a'=@('arm64','aarch64');'x86_64'=@('amd64','x86_64');'armeabi-v7a'=@('arm','armv7a');'x86'=@('386','i686')}
$flags="-X github.com/sagernet/sing-box/constant.Version=1.14.11 -checklinkname=0 -s -w -buildid= -linkmode=external -extldflags=-Wl,-z,max-page-size=16384"
Copy-Item -LiteralPath "$root\scripts\darrio_parent_android.go" -Destination "$source\cmd\sing-box\darrio_parent_android.go" -Force
Push-Location $source
try {
    # 低版本 Android 的部分 ABI 没有批量 UDP 系统调用，改用上游的逐包实现。
    # 仅操作项目内的编译副本。保留原始源码归档和 Go 模块缓存。
    $portable="$source\darrio-deps\sing"
    $archive="$root\docs\third-party\sagernet-sing-src.zip"
    if((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne '02C7118E5F9BCCA76ED544D57AE2D98A9830F3898830A9A0568D611632F057F3'){throw 'sing 依赖校验失败'}
    New-Item -ItemType Directory -Force -Path $portable|Out-Null
    tar.exe -xf $archive -C $portable --strip-components 3
    if($LASTEXITCODE -or !(Test-Path "$portable\go.mod")){throw '无法解压 sing 依赖'}
    $stub=Get-Content -Raw -Encoding UTF8 "$portable\common\bufio\packet_batch_stub.go"
    if(!$stub.Contains('//go:build !linux && !netbsd && !darwin')){throw '请复查批量收发接口'}
    $mode=$stub.Replace('//go:build !linux && !netbsd && !darwin','//go:build linux || netbsd')
    [IO.File]::WriteAllText("$portable\common\bufio\packet_batch_mmsg.go",$mode,[Text.UTF8Encoding]::new($false))
    Copy-Item -LiteralPath "$source\go.mod" -Destination "$source\darrio.mod" -Force
    Copy-Item -LiteralPath "$source\go.sum" -Destination "$source\darrio.sum" -Force
    Add-Content -LiteralPath "$source\darrio.mod" -Encoding utf8 -Value "`nreplace github.com/sagernet/sing => ./darrio-deps/sing`n"
    foreach($abi in $Targets){
        $parts=$bins[$abi]
        if(-not $parts){throw '未知架构'}
        $env:GOARCH=$parts[0]
        $prefix=$parts[1]+'-linux-android'
        if($abi -eq 'armeabi-v7a'){$prefix+='eabi';$env:GOARM='7'}
        $prefix+='26'
        $env:CC='"'+$tools+'\clang.exe" --target='+$prefix
        $env:CXX='"'+$tools+'\clang++.exe" --target='+$prefix
        $out="$root\app\src\main\jniLibs\$abi"
        New-Item -ItemType Directory -Force $out |Out-Null
        Write-Output "构建 $abi · $tags"
        if($PrepareOnly){
            go.exe list '-modfile=darrio.mod' -deps -mod=readonly -tags $tags ./cmd/sing-box > "$work\list-$abi.txt"
        } else {
            go.exe build '-modfile=darrio.mod' -trimpath -mod=readonly -buildvcs=false -ldflags $flags -tags $tags -o "$work\relay-$abi" ./cmd/sing-box
        }
        if($LASTEXITCODE){throw "协议内核构建异常 $abi"}
        if(-not $PrepareOnly){
            $segments=& "$tools\llvm-readelf.exe" -lW "$work\relay-$abi" | Select-String '^\s*LOAD'
            if(!$segments -or ($segments |Where-Object{$_ -notmatch '0x4000\s*$|0x10000\s*$'})){throw "未通过 16 KB 校验 $abi"}
            Copy-Item -LiteralPath "$work\relay-$abi" -Destination "$out\librelay.so" -Force
            Get-FileHash -LiteralPath "$out\librelay.so" |Format-List
        }
    }
} finally { Pop-Location }

