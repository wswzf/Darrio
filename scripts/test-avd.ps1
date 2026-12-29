# 只适用于为本项目准备、无真实用户数据的独立 Android 模拟器。
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]{4,5}$')][string]$Serial,
    [switch]$CheckRelease,
    [switch]$Extended,
    [switch]$NoBuild,
    [switch]$ReuseLab
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $root
$devices=adb.exe devices -l
$devices | Write-Output
if($LASTEXITCODE -or !($devices | Select-String "^$Serial\s+device\s+")){throw '没有找到指定的在线模拟器'}
function Invoke-DarrioDevice {
    & adb.exe -s $Serial @args
    if($LASTEXITCODE){throw '模拟器命令失败'}
}
$name=(Invoke-DarrioDevice emu avd name|Select-Object -First 1).Trim()
if($name -notmatch '^Darrio_[A-Za-z0-9_]+$'){throw '请仅使用名称带 Darrio_ 前缀的独立测试模拟器'}
if((Invoke-DarrioDevice shell getprop ro.kernel.qemu) -ne '1' -and (Invoke-DarrioDevice shell getprop ro.boot.qemu) -ne '1'){
    throw '设备不是模拟器'
}
if(Invoke-DarrioDevice shell pm list packages --user 0 com.anthropic.claude){throw '发现真实客户端，已拒绝设备测试'}
$abi=(Invoke-DarrioDevice shell getprop ro.product.cpu.abi).Trim()
if($abi -notin @('arm64-v8a','armeabi-v7a','x86_64','x86')){throw '不支持的模拟器架构'}
$work=Join-Path $root '.work\lab'
New-Item -ItemType Directory -Force $work | Out-Null
$privateKey=Join-Path $work 'test.key'
$log=Join-Path $work "avd-$abi.log"
$stop=Join-Path $work 'stop'
if(!$ReuseLab -and (Get-NetTCPConnection -State Listen -LocalPort 18480,18481,18483 -ErrorAction SilentlyContinue)){
    throw '测试端口已有服务，请先核对所属进程'
}
if(!$ReuseLab -and !(Test-Path $privateKey)){
    if($NoBuild){throw '首次测试请先生成测试证书并重新构建'}
    python.exe -B scripts/local_lab.py --setup
    if($LASTEXITCODE){throw '证书初始化失败'}
}
if(!$NoBuild){
    .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :fixture:assembleDebug --max-workers 3 --console=plain
    if($LASTEXITCODE){throw '调试版构建失败'}
}
$artifacts=@('fixture/build/outputs/apk/debug/fixture-debug.apk',"app/build/outputs/apk/debug/app-$abi-debug.apk",
    'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')
if($CheckRelease){$artifacts+="app/build/outputs/apk/release/app-$abi-release.apk"}
foreach($item in $artifacts){if(!(Test-Path -LiteralPath $item)){throw "缺少 $item"}}
$process=$null
$reversed=$false
try{
    if(!$ReuseLab){
        if(Test-Path -LiteralPath $stop){Remove-Item -LiteralPath $stop}
        $process=Start-Process -FilePath (Get-Command python.exe).Source -ArgumentList '-B -u scripts/local_lab.py' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$work\server.log" -RedirectStandardError "$work\server.err"
        for($i=0;$i -lt 30;$i++){
            if($process.HasExited){throw '本地测试服务启动失败'}
            if((Get-Content "$work\server.log" -ErrorAction SilentlyContinue) -match 'Local lab running'){break}
            Start-Sleep -Milliseconds 250
        }
        if($i -ge 30){throw '本地测试服务未就绪'}
    }
    foreach($item in $artifacts){
        if($item -match 'release\.apk$'){Invoke-DarrioDevice install --user 0 -r $item}
        else {Invoke-DarrioDevice install --user 0 -r -g $item}
    }
    Invoke-DarrioDevice shell input keyevent KEYCODE_WAKEUP
    Invoke-DarrioDevice shell wm dismiss-keyguard
    if(Invoke-DarrioDevice reverse --list | Select-String 'tcp:18480\s'){throw '该模拟器已有同端口转发'}
    Invoke-DarrioDevice reverse tcp:18480 tcp:18480
    $reversed=$true
    Invoke-DarrioDevice shell appops set --user 0 app.darrio.guard.dev ACTIVATE_VPN allow
    $classes=('MediaLab','ShareLab','RuleLab','ProtocolLab','NetworkLab'|ForEach-Object{"app.darrio.guard.$_"}) -join ','
    $runner='app.darrio.guard.dev.test/androidx.test.runner.AndroidJUnitRunner'
    $result=Invoke-DarrioDevice shell am instrument --user 0 -w -r -e class $classes $runner
    $result|Set-Content -LiteralPath $log -Encoding utf8
    if(($result|Select-String '^INSTRUMENTATION_STATUS_CODE: 0$').Count -ne 17 -or !($result -match '^OK \(17 tests\)')){
        throw "设备测试未全部通过，请检查 $log"
    }
    if($Extended){
        $extra=Invoke-DarrioDevice shell am instrument --user 0 -w -r -e extendedTransport 1 -e class app.darrio.guard.ProtocolLab $runner
        $extra|Add-Content -LiteralPath $log -Encoding utf8
        if(!($extra -match '^OK \(1 test\)')){throw "附加传输测试失败，请检查 $log"}
        $stability=Invoke-DarrioDevice shell am instrument --user 0 -w -r -e class app.darrio.guard.StabilityLab $runner
        $stability|Add-Content -LiteralPath $log -Encoding utf8
        if(!($stability -match '^OK \(1 test\)')){throw "连续请求测试失败，请检查 $log"}
    }
    if($CheckRelease){
        # 请在全新的独立模拟器中进行首次导入测试，无需提供用户照片或真实节点。
        $signed=Invoke-DarrioDevice shell am instrument --user 0 -w -r -e class app.darrio.guard.ReleaseLab $runner
        $signed|Add-Content -LiteralPath $log -Encoding utf8
        if(!($signed -match '^OK \(1 test\)')){throw "正式版导入测试失败，请检查 $log"}
    }
    Write-Output "设备测试通过，架构为 $abi，日志保存在 $log"
}finally{
    if($reversed){Invoke-DarrioDevice reverse --remove tcp:18480}
    if($process -and !$process.HasExited){
        New-Item -ItemType File -Force $stop|Out-Null
        if(!$process.WaitForExit(12000)){Write-Warning '测试服务没有及时退出，请核对服务状态'}
    }
}
