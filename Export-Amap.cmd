@echo off
setlocal
chcp 65001 >nul
pushd "%~dp0" || exit /b 1
powershell.exe -NoLogo -NoProfile -Command ^
 "$ErrorActionPreference='Stop'; try {" ^
 "$adb=(Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source;" ^
 "if(!$adb){$adb=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'};" ^
 "if(!(Test-Path -LiteralPath $adb)){throw '找不到 adb.exe，请先安装 Android Platform Tools 并加入 Path。'};" ^
 "function Get-DeviceText { $lines= & $adb -d shell @args; if($LASTEXITCODE){throw 'ADB 读取失败，请检查 USB 连接。'}; return @($lines | ForEach-Object {$_.Trim()} | Where-Object {$_}) };" ^
 "Write-Host '请让高德车机版保持在屏幕前台。只连接一台 USB 调试设备。' -ForegroundColor Cyan;" ^
 "& $adb devices -l; if($LASTEXITCODE){throw '无法启动 ADB。'};" ^
 "$state= & $adb -d get-state; if($LASTEXITCODE -ne 0 -or $state -ne 'device'){throw '没有唯一可用的 USB 设备。请检查数据线、USB 调试开关、车机授权及 Windows 驱动。'};" ^
 "$model=Get-DeviceText getprop ro.product.model; $os=Get-DeviceText getprop ro.build.version.release;" ^
 "Write-Host ('已连接 '+$model+' / Android '+$os);" ^
 "$packages=@(Get-DeviceText pm list packages | Where-Object {$_ -match '^package:[A-Za-z0-9_.]+$'} | ForEach-Object {$_.Substring(8)});" ^
 "$focus=Get-DeviceText dumpsys window windows | Where-Object {$_ -match 'mCurrentFocus=|mFocusedApp='} | Select-Object -First 1;" ^
 "$front=''; if($focus -match '([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+'){$front=$Matches[1]};" ^
 "$items=@($packages | Where-Object {$_ -match 'autonavi|amap|gaode' -or $_ -eq $front} | Sort-Object -Unique);" ^
 "for($i=0;$i -lt $items.Count;$i++){ $tag=''; if($items[$i] -eq $front){$tag='  [当前前台]'}; Write-Host ('['+($i+1)+'] '+$items[$i]+$tag) };" ^
 "if(!$items.Count){Write-Host '未匹配到高德，请打开高德后重试，或手动输入准确包名。'};" ^
 "$answer=(Read-Host '确认是车机后，输入高德对应的数字或完整包名，回车取消').Trim();" ^
 "if(!$answer){exit 0}; if($answer -match '^[0-9]{1,4}$' -and [int]$answer -ge 1 -and [int]$answer -le $items.Count){$pkg=$items[([int]$answer-1)]}else{$pkg=$answer};" ^
 "if($pkg -notmatch '^[A-Za-z0-9_.]+$' -or $packages -cnotcontains $pkg){throw '包名或序号无效。'};" ^
 "$paths=@(Get-DeviceText pm path $pkg | Where-Object {$_ -match '^package:/[^:]+\.apk$'} | ForEach-Object {$_.Substring(8)});" ^
 "if(!$paths.Count){throw '未找到可读取的 APK 文件。'};" ^
 "Add-Type -AssemblyName System.IO.Compression.FileSystem;" ^
 "$outDir=Join-Path (Get-Location).Path ('imports\'+$pkg+'-'+(Get-Date -Format 'yyyyMMdd-HHmmss'));" ^
 "New-Item -ItemType Directory -Path $outDir | Out-Null; $i=0;" ^
 "foreach($remote in $paths){$i++; $name='AmapAuto.apk'; if($paths.Count -gt 1){$name='part-'+$i+'.apk'}; $dest=Join-Path $outDir $name;" ^
 "& $adb -d pull $remote ($dest+'.part'); if($LASTEXITCODE){throw '提取失败。如提示 Permission denied，请保留错误信息。'};" ^
 "$apk=[IO.Compression.ZipFile]::OpenRead($dest+'.part'); try{if(!$apk.GetEntry('AndroidManifest.xml')){throw '文件缺少 APK 清单。'}}finally{$apk.Dispose()};" ^
 "Rename-Item -LiteralPath ($dest+'.part') -NewName $name; Write-Host ('已保存 '+$dest) };" ^
 "Write-Host '完成。安装包已保存在本机 imports 文件夹中，未上传。' -ForegroundColor Green;" ^
 "} catch { Write-Host $_.Exception.Message -ForegroundColor Red; exit 1 }"
set "rc=%errorlevel%"
popd
pause
exit /b %rc%
