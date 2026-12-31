# Local workstation launcher. Uses the existing project AVDs and keeps their data separate.
#Requires -Version 7.0
param([switch]$KitArm, [switch]$Update)
$ErrorActionPreference = 'Stop'
$profileName = if ($KitArm) { 'KitArm' } else { 'KitX86' }
$serial = if ($KitArm) { 'emulator-5576' } else { 'emulator-5578' }
$folder = if ($KitArm) { 'manualKit' } else { 'manualKitX86' }
$starter = Join-Path $PSScriptRoot "build\$folder\start.ps1"
$version = & "$PSScriptRoot\scripts\Get-AppVersion.ps1"
$apk = Join-Path $PSScriptRoot "dist\$($version.Apk)"
$adb = (Get-Command adb.exe -CommandType Application).Source
if (-not ((& $adb devices) -match "^$serial\s")) {
    if (!(Test-Path -LiteralPath $starter)) { throw "缺少项目本地模拟器环境 $starter" }
    # Both project launchers request 2048 MB. Check what the kernel actually mapped below.
    & $starter | Out-Null
}
$ready = $false
for ($i=0; $i -lt 75; $i++) {
    if (((& $adb devices) -match "^$serial\s+device") -and
        ((& $adb -s $serial shell pm path android 2>$null) -match '^package:')) {
        $ready = $true
        break
    }
    Start-Sleep -Seconds 2
}
if (!$ready) { throw "$profileName 未就绪，请检查模拟器的调试连接" }
$name = (& $adb -s $serial emu avd name | Select-Object -First 1)
if (!$name -or $name.Trim() -ne $profileName) { throw "无法确认 $serial 是 $profileName" }
$total = (& $adb -s $serial shell cat /proc/meminfo | Select-String '^MemTotal:\s+(\d+)')
if ($total) {
    $mb = [math]::Round([double]$total.Matches[0].Groups[1].Value / 1024,1)
    Write-Host "$profileName 系统识别内存 $mb MiB"
    if ($mb -lt 1800) { Write-Warning '当前内核未识别全部 2 GB 内存。请用 KitX86 做容量测试。' }
}
$installed = (& $adb -s $serial shell pm path cn.lightroad.home 2>$null) -match '^package:'
if ($Update -or !$installed) {
    if (!(Test-Path -LiteralPath $apk)) { throw '请先执行 ./build.ps1 构建轻途桌面' }
    & $adb -s $serial install -r $apk
    if ($LASTEXITCODE) { throw '轻途安装失败，已保留原有应用和数据' }
}
& $adb -s $serial shell am start -W -n cn.lightroad.home/.Home
if ($LASTEXITCODE) { throw '轻途启动失败' }
