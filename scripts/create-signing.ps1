# 仅创建新发布密钥。已有文件时绝不覆盖。
$ErrorActionPreference='Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dir=Join-Path $root 'private'
if(Test-Path -LiteralPath $dir){throw '密钥目录已存在。请先检查，未覆盖任何文件。'}
New-Item -Path $dir -ItemType Directory |Out-Null
$id=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
icacls.exe $dir /inheritance:r /grant:r "*$($id):(OI)(CI)F" "*S-1-5-18:(OI)(CI)F" |Out-Null
if($LASTEXITCODE){throw '未能限制密钥目录权限'}
$bytes=[byte[]]::new(36)
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$env:DARRIO_STORE_PASSWORD=[Convert]::ToBase64String($bytes)
try{
    $path=Join-Path $dir 'darrio.p12'
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -storetype PKCS12 -keystore $path -alias darrio -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 12000 -dname "CN=Darrio Android Release, O=Darrio" -storepass:env DARRIO_STORE_PASSWORD
    if($LASTEXITCODE){throw '签名密钥创建失败'}
    [IO.File]::WriteAllText((Join-Path $dir 'signing.properties'),"password=$env:DARRIO_STORE_PASSWORD",[Text.Encoding]::ASCII)
    & "$env:JAVA_HOME\bin\keytool.exe" -exportcert -rfc -alias darrio -keystore $path -storepass:env DARRIO_STORE_PASSWORD -file (Join-Path $root 'docs\release-public.pem')
    if($LASTEXITCODE){throw '签名证书导出失败，请保留 private 并重新导出公证书'}
} finally { Remove-Item -LiteralPath Env:DARRIO_STORE_PASSWORD -ErrorAction SilentlyContinue }

