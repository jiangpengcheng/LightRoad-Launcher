#Requires -Version 5.1
<#
  请先停车并退出导航。改变组件状态可能使 Android 停止高德进程。
  默认只读检查唯一 USB 设备的 Android 用户 0。双击同名 cmd 可选精简或恢复。
  恢复需要保留本脚本旁的 backups 目录。不会安装或修改 APK，也不会清除应用数据。
#>
param(
    [ValidateSet('Status','Apply','Restore','Menu')][string]$Action = 'Status',
    [ValidatePattern('^[a-zA-Z0-9_.:-]+$')][string]$Serial
)
$ErrorActionPreference = 'Stop'
$package = 'com.autonavi.amapauto'
$version = '9.1.0.600087.公众号.罢罢的车机'
$hash = '6F7250FC91EBD9302CDF35AB6234812C39C4F18ACB8B69AEA3ACD0ABD4ADE191'
$components = @(
    'com.autonavi.amapauto.adapter.internal.CarTeamService'
    'com.autonavi.amapauto.bootstrap.UpdateSevices'
    'com.autonavi.amapauto.adapter.internal.widget.AutoSimilarWidgetService'
    'com.autonavi.mqtt.service.PushService'
    'com.autonavi.amapauto.user.PushServiceReceiver'
    'com.autonavi.amapauto.framework.AutoAppStateReceiver'
    'com.autonavi.amapauto.widget.framework.AutoWidgetReceiver'
    'com.autonavi.autowidget.AutoWidgetProvider'
    'com.autonavi.autowidget.AutoWidgetProviderTwoXThree'
    'com.autonavi.amapauto.socol.SocolParamsProvider'
)

function Invoke-AmapAdb {
    # Windows PowerShell treats diagnostic output from native programs as errors.
    $ErrorActionPreference = 'Continue'
    $PSNativeCommandUseErrorActionPreference = $false
    $result = & $adb @target @args 2>&1
    $output = ($result | ForEach-Object { "$_" }) -join "`n"
    if ($output -match 'Security\s*Exception|Permission Denial|Permission denied|not allowed to|Shell cannot') {
        throw "车机不允许 ADB 执行此操作。不会尝试提权。原始提示如下。`n$output"
    }
    if ($LASTEXITCODE -or $output -match '(?m)^\s*(Error:|Exception occurred|Failure \[)') {
        throw "ADB 操作失败。请检查设备和 USB 调试授权。`n$output"
    }
    return $output.TrimEnd()
}

function Get-AmapState {
    $dump = Invoke-AmapAdb shell dumpsys package $package
    if ($dump -cnotmatch '(?m)^\s*versionCode=25000001(?:\s|$)' -or
        $dump -cnotmatch ('(?m)^\s*versionName=' + [regex]::Escape($version) + '\s*$')) {
        throw "仅适用于已安装的 $package $version (25000001)。未匹配该版本。"
    }
    if ($dump -notmatch '(?m)^\s*firstInstallTime=(.+)$') { throw '未能确认安装时间，已停止。' }
    $installed = $Matches[1].Trim()
    $states = @{}
    foreach ($name in $components) { $states[$name] = 'default' }
    $userIndent = -1
    $section = ''
    foreach ($line in $dump -split "`n") {
        if ($userIndent -lt 0) {
            if ($line -match '^(\s*)User 0:.*\binstalled=true\b') { $userIndent = $Matches[1].Length }
            continue
        }
        $item = $line.Trim()
        if (!$item) { continue }
        $indent = $line.Length - $line.TrimStart().Length
        if ($indent -le $userIndent) { break }
        if ($item -cmatch '^(enabled|disabled)Components:$') {
            $section = $Matches[1]
            $sectionIndent = $indent
        } elseif ($section -and $indent -ge $sectionIndent -and !$item.EndsWith(':')) {
            # KitKat prints component names at the same indentation as the section itself.
            if ($item.StartsWith('.')) { $item = $package + $item }
            if ($components -ccontains $item) { $states[$item] = $section }
        } else { $section = '' }
    }
    if ($userIndent -lt 0) { throw '无法读取 Android 用户 0 的组件状态，已停止。' }
    return @{ installed = $installed; states = $states }
}

function Set-AmapState($before, $after) {
    foreach ($name in $components) {
        if ($before[$name] -eq $after[$name]) { continue }
        $command = @{ disabled = 'disable'; enabled = 'enable'; default = 'default-state' }[$after[$name]]
        if (!$command) { throw '无效的组件状态。' }
        Write-Host "$command  $name"
        $reply = Invoke-AmapAdb shell pm $command --user 0 "$package/$name"
        $verify = Get-AmapState
        if ($verify.installed -ne $initial.installed -or $verify.states[$name] -ne $after[$name]) {
            throw "未能确认 $name 的状态。车机可能限制了组件修改。`n$reply"
        }
    }
}

$oldEncoding = [Console]::OutputEncoding
try {
    [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
    $adb = (Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source
    if (!$adb) { $adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
    if (!(Test-Path -LiteralPath $adb)) { throw '找不到 adb.exe，请将 Android Platform Tools 加入 PATH。' }
    if (!$Serial) {
        $target = @('-d')
        # A fresh ADB server may print a startup message before the serial.
        $Serial = ((Invoke-AmapAdb get-serialno) -split "`n")[-1].Trim()
    }
    if ($Serial -notmatch '^[a-zA-Z0-9_.:-]+$' -or $Serial -eq 'unknown') {
        throw '没有唯一可用的 USB 设备。请检查数据线和调试授权。'
    }
    $target = @('-s', $Serial)
    Write-Host "已选择设备 $Serial 的 Android 用户 0。正在校验安装包。"
    $initial = Get-AmapState
    $path = Invoke-AmapAdb shell pm path $package
    if ($path -notmatch '^package:(/[^\r\n]+\.apk)$') { throw '未找到唯一可读取的 APK。' }
    $remote = $Matches[1]
    $temp = Join-Path ([IO.Path]::GetTempPath()) ("amap-" + [guid]::NewGuid().ToString('N') + '.apk')
    try {
        Invoke-AmapAdb pull $remote $temp | Out-Null
        if ((Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash -ne $hash) {
            throw '已安装 APK 与指定原包的 SHA-256 不符，未改动任何组件。'
        }
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Force }
    }
    Write-Host "已核对版本和 SHA-256。$version"
    foreach ($name in $components) { Write-Host ('{0,-9} {1}' -f $initial.states[$name], $name) }
    $directory = Join-Path $PSScriptRoot 'backups'
    $backup = Join-Path $directory ('components-' + ($Serial -replace ':','_') + '.json')
    if (Test-Path -LiteralPath $backup) { Write-Host "已有备份 $backup" }
    if ($Action -eq 'Status') { return }
    Write-Host '请先停车并退出导航。修改可能使高德停止运行，完成后需重新打开。' -ForegroundColor Yellow
    if ($Action -eq 'Menu') {
        Write-Host '精简会禁用组队、推送、自更新服务、原生桌面小组件、应用变更接收器和 Socol 接口。'
        switch (Read-Host '输入 1 备份并精简，输入 2 恢复，直接回车退出') {
            '1' { $Action = 'Apply' }
            '2' { $Action = 'Restore' }
            default { return }
        }
    }
    $current = Get-AmapState
    if ($initial.installed -ne $current.installed) { throw '应用安装记录发生变化，请重新检查。' }
    if (!(Test-Path -LiteralPath $backup)) {
        if ($Action -eq 'Restore') { throw "找不到本机备份 $backup" }
        [IO.Directory]::CreateDirectory($directory) | Out-Null
        $saved = @{ serial = $Serial; installed = $current.installed; sha256 = $hash; states = $current.states }
        $saved | ConvertTo-Json | Out-File -LiteralPath $backup -Encoding utf8 -NoClobber
    }
    $saved = Get-Content -LiteralPath $backup -Raw -Encoding utf8 | ConvertFrom-Json
    if ($saved.serial -cne $Serial -or $saved.sha256 -ne $hash -or $saved.installed -ne $current.installed) {
        throw '备份不属于当前设备上的本次安装。请先核对并另存旧备份。'
    }
    $wanted = @{}
    foreach ($name in $components) {
        $original = $saved.states.$name
        if ($original -cnotin 'default','enabled','disabled') { throw "备份缺失或损坏，无法确认 $name 的状态。" }
        if ($Action -eq 'Apply') { $wanted[$name] = 'disabled' }
        else { $wanted[$name] = $original }
    }
    Write-Host "初始状态备份保存在 $backup"
    if ($Action -eq 'Restore') {
        $hasDefault = $false
        try { $hasDefault = (Invoke-AmapAdb shell pm help) -match '\bdefault-state\b' }
        catch { Write-Warning '无法从 pm 帮助确认 default-state 支持情况。' }
        if (!$hasDefault) {
            Write-Warning '系统不支持 default-state，原先默认启用的组件将以显式启用方式恢复。'
            foreach ($name in $components) {
                if ($wanted[$name] -eq 'default' -and $current.states[$name] -ne 'default') { $wanted[$name] = 'enabled' }
            }
        }
    }
    try { Set-AmapState $current.states $wanted }
    catch {
        Write-Warning "操作未全部完成。已保留备份，请检查设备后选择恢复。"
        throw
    }
    if ($Action -eq 'Restore') {
        $archive = $backup + '.' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + '.restored'
        Move-Item -LiteralPath $backup -Destination $archive
        Write-Host "组件已恢复。原始备份已存档到 $archive" -ForegroundColor Green
    } else {
        Write-Host '已禁用 10 个组件。请保留 backups 文件夹以便恢复。' -ForegroundColor Green
    }
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
} finally {
    [Console]::OutputEncoding = $oldEncoding
}
