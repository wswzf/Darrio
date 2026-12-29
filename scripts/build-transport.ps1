# 单节点协议适配器。只绑定回环地址，网络规则始终由 Xray 读取。
param(
    [string]$Ndk=$env:ANDROID_NDK_HOME,
    [string[]]$Targets=@('x86_64','arm64-v8a','armeabi-v7a','x86')
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work=Join-Path $root '.work'
if(!$Ndk -and (Test-Path "$work\android-ndk-r30")){$Ndk="$work\android-ndk-r30"}
if(!$Ndk){throw '请指定 Android NDK 目录'}
$tools=Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
if(Test-Path "$work\go\bin\go.exe"){$env:PATH="$work\go\bin;$env:PATH"}
$env:GOTOOLCHAIN='local'
$env:GOENV='off'
$env:GOPATH="$work\go-home"
$env:GOCACHE="$work\go-build"
$env:GOTELEMETRY='off'
$env:GOMAXPROCS='5'
$env:GOOS='android'
$env:CGO_ENABLED='1'
$env:CGO_LDFLAGS='-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384'
$bins=@{'arm64-v8a'=@('arm64','aarch64');'x86_64'=@('amd64','x86_64');'armeabi-v7a'=@('arm','armv7a');'x86'=@('386','i686')}
$flags="-s -w -buildid= -linkmode=external -extldflags=-Wl,-z,max-page-size=16384"
Push-Location "$root\transport"
try {
    foreach($abi in $Targets){
        $parts=$bins[$abi]
        if(!$parts){throw '未知架构'}
        $env:GOARCH=$parts[0]
        $prefix=$parts[1]+'-linux-android'
        if($abi -eq 'armeabi-v7a'){$prefix+='eabi';$env:GOARM='7'}
        $prefix+='26'
        $env:CC='"'+$tools+'\clang.exe" --target='+$prefix
        $env:CXX='"'+$tools+'\clang++.exe" --target='+$prefix
        $out="$root\app\src\main\jniLibs\$abi"
        New-Item -ItemType Directory -Force $out |Out-Null
        Write-Output "构建 $abi 单节点协议适配器"
        go.exe build -trimpath -mod=readonly -buildvcs=false -ldflags $flags -o "$work\transport-$abi" .
        if($LASTEXITCODE){throw "协议适配器构建异常 $abi"}
        $segments=& "$tools\llvm-readelf.exe" -lW "$work\transport-$abi" | Select-String '^\s*LOAD'
        if(!$segments -or ($segments |Where-Object{$_ -notmatch '0x4000\s*$|0x10000\s*$'})){throw "未通过 16 KB 校验 $abi"}
        Copy-Item -LiteralPath "$work\transport-$abi" -Destination "$out\libtransport.so" -Force
        Get-FileHash -LiteralPath "$out\libtransport.so" |Format-List
    }
}finally{Pop-Location}

