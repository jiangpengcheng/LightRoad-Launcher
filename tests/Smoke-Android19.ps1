# Requires PowerShell 7.4+, Android 4.4.2 x86 at 1280 x 720 (160 dpi, hardware keys)
# and cn.lightroad.fixture selected as navigation, two columns and the night theme.
# The stock emulator should have 16 to 30 launchable activities (two app pages).
# No install, permission changes, device file writes or preferences reset.
#Requires -Version 7.4
param([string]$OutputDirectory = (Join-Path $PSScriptRoot '..\build\fixture'))
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$out = $OutputDirectory
New-Item -ItemType Directory -Force $out | Out-Null

function Invoke-TestAdb {
    $result = & adb.exe -s emulator-5582 @args
    if ($LASTEXITCODE) { throw "ADB failed ($LASTEXITCODE)" }
    if ($result -match '^Error:') { throw ($result -match '^Error:') }
    return $result
}
function Assert-TestResult([bool]$Condition,[string]$Check) {
    if (!$Condition) { throw "FAIL $Check" }
    Write-Host "PASS $Check"
}
function Get-LauncherPss {
    $total = (Invoke-TestAdb shell dumpsys meminfo cn.lightroad.home | Select-String '^\s*TOTAL\s+(\d+)\s+')
    if (!$total) { throw 'Could not read process PSS' }
    return [int]$total.Matches[0].Groups[1].Value
}
function Get-FixtureLog([string]$After) {
    # Older entries may roll out of logcat between taps. Anchor on the last
    # timestamped event instead of assuming the buffer only grows.
    $events = @(Invoke-TestAdb logcat -d -v time -s FloatFixture:I | Where-Object { $_ -match 'FloatFixture' })
    if (!$After) { return $events }
    $index = [Array]::LastIndexOf($events,$After)
    if ($index -lt 0) { throw 'Fixture log rotated past the last recorded event.' }
    $events | Select-Object -Skip ($index + 1)
}
function Assert-MapTap([int]$X,[int]$Y) {
    $before = Get-FixtureLog | Select-Object -Last 1
    Invoke-TestAdb shell input tap $X $Y | Out-Null
    $logs = @(Get-FixtureLog -After $before)
    Assert-TestResult ([bool]($logs -match "ACTION_DOWN x=$X y=$Y\b")) "Map consumes tap at $X,$Y"
}
function Save-TestFrame([string]$Name) {
    Start-Sleep -Milliseconds 450
    $file = Join-Path $out "smoke-$Name.png"
    $resumed = Invoke-TestAdb shell dumpsys activity activities | Select-String 'mResumedActivity:.*cn\.lightroad\.home/\.Home'
    if (!$resumed) { throw 'Launcher is not the foreground activity. Skipping screen capture.' }
    # API 19 does not provide exec-out. Its shell can add CR to each LF,
    # including the PNG signature. Decode that fixed shift without using /sdcard.
    & adb.exe -s emulator-5582 shell screencap -p > $file
    if ($LASTEXITCODE) { throw 'Screen capture failed' }
    $bytes = [IO.File]::ReadAllBytes($file)
    $extra = [Array]::IndexOf($bytes,[byte]10) - 5
    if ($extra -lt 0 -or $extra -gt 2) { throw 'Invalid PNG header' }
    if ($extra) {
        $latin = [Text.Encoding]::Latin1
        $png = $latin.GetString($bytes).Replace(("`r" * $extra) + "`n","`n")
        [IO.File]::WriteAllBytes($file, $latin.GetBytes($png))
    }
    $image = [Drawing.Bitmap]::FromFile($file)
    try {
        if ($image.Width -ne 1280 -or $image.Height -ne 720) {throw 'Expected an unscaled 1280x720 screen.'}
        $card = $image.GetPixel(894,88)
        $pin = $image.GetPixel(377,67)
        $house = $image.GetPixel(942,137)
        $office = $image.GetPixel(1069,143)
        $favorite = $image.GetPixel(1187,143)
        $left = $image.GetPixel(950,110)
        $right = $image.GetPixel(912,110)
        $wide = $image.GetPixel(530,48)
        $dock = $image.GetPixel(57,535)
        $expanded = $wide.R -gt 235 -and $wide.G -gt 155 -and $wide.B -lt 130
        # The glyph is white. The river in the fixture must show through its center.
        $stroke = if ($expanded) { $image.GetPixel(150,664) } else { $image.GetPixel(145,641) }
        $center = $image.GetPixel(162,$(if ($expanded) { 671 } else { 649 }))
        $button = Invoke-TestAdb shell dumpsys input | Select-String ': name=.*LightRoad\.MapButton.*visible=true'
        return [pscustomobject]@{
            Places = $house.G -gt 190 -and $house.R -lt 140 -and $office.B -gt 220 -and
                     $office.R -lt 180 -and $favorite.R -gt 220 -and $favorite.B -lt 150
            Guide = $card.G -gt $card.B + 5 -and $card.R -lt 35
            LeftTurn = $left.R -gt 200 -and $right.R -lt 90
            RightTurn = $right.R -gt 200 -and $left.R -lt 90
            Overlay = $pin.R -gt 235 -and $pin.G -gt 155 -and $pin.B -lt 130
            Wide = $expanded
            Dock = $dock.R -lt 80 -and $dock.B -gt 65 -and $dock.B -lt 115
            FullButton = $button -and $stroke.R -gt 240 -and $stroke.G -gt 240 -and $stroke.B -gt 240 -and
                         [Math]::Abs($center.R-154) -lt 5 -and [Math]::Abs($center.G-209) -lt 5 -and [Math]::Abs($center.B-240) -lt 5
            HasButtonWindow = [bool]$button
            Page1 = $image.GetPixel(672,674).R -gt 220 -and $image.GetPixel(700,674).R -lt 140
            Page2 = $image.GetPixel(700,674).R -gt 220 -and $image.GetPixel(672,674).R -lt 140
        }
    } finally { $image.Dispose() }
}
function Send-Guide([int]$Direction) {
    Invoke-TestAdb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10001 --ei TYPE 1 --ei NEW_ICON $Direction --ei ICON $Direction --ei SEG_REMAIN_DIS 320 --es NEXT_ROAD_NAME 湖心街 --ei ROUTE_REMAIN_DIS 8300 --ei ROUTE_ALL_DIS 14500 --ei ROUTE_REMAIN_TIME 1080 cn.lightroad.home | Out-Null
}
function Send-State([int]$State) {
    Invoke-TestAdb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10019 --ei EXTRA_STATE $State cn.lightroad.home | Out-Null
}

Assert-TestResult ((Invoke-TestAdb shell getprop ro.build.version.sdk | Out-String).Trim() -eq '19') 'Android API 19'
Assert-TestResult ([bool](Invoke-TestAdb shell wm size | Select-String 'Physical size: 1280x720')) '1280x720'
foreach ($pkg in 'cn.lightroad.home','cn.lightroad.fixture') {
    Assert-TestResult ([bool](Invoke-TestAdb shell pm path $pkg | Select-String '^package:')) "$pkg installed"
}
Assert-TestResult ([bool](Invoke-TestAdb shell dumpsys package cn.lightroad.home | Select-String 'android.permission.SYSTEM_ALERT_WINDOW')) 'Map overlay permission declared'
# Close a previous test window and force a cold start without clearing app data.
Invoke-TestAdb shell am start -n cn.lightroad.fixture/.Start | Out-Null
Invoke-TestAdb shell am force-stop cn.lightroad.home | Out-Null
Invoke-TestAdb shell am broadcast -a com.autonavi.plus.closemap cn.lightroad.fixture | Out-Null
Invoke-TestAdb shell am start -W -n cn.lightroad.home/.Home | Select-String 'Status:|TotalTime:'
Start-Sleep -Milliseconds 1800
$idlePss = Get-LauncherPss
$screen = Save-TestFrame 'idle'
Assert-TestResult ($screen.Places -and $screen.Overlay -and $screen.FullButton) 'Destinations, test map and lower-left button'
Write-Host "Idle PSS = $idlePss KiB"

Send-Guide 3
$screen = Save-TestFrame 'right'
Assert-TestResult ($screen.Guide -and $screen.RightTurn -and $screen.Overlay) 'Simulated right turn with route'
$navPss = Get-LauncherPss
Write-Host "Guidance PSS = $navPss KiB"
Send-State 37
Assert-TestResult (Save-TestFrame 'day').RightTurn 'Unrelated day mode update keeps guidance'
Send-State 9
Assert-TestResult (Save-TestFrame 'stop').Places '10019/9 clears card'
Send-Guide 2
$screen = Save-TestFrame 'left'
Assert-TestResult ($screen.Guide -and $screen.LeftTurn) 'Left turn'
Invoke-TestAdb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10001 --ei TYPE 2 --ei ICON 0 cn.lightroad.home | Out-Null
Assert-TestResult (Save-TestFrame 'cruise').Places '10001 TYPE 2 clears card'
Send-Guide 3
Assert-TestResult (Save-TestFrame 'pending').Guide 'Guidance active before timeout'
Start-Sleep -Seconds 11
$screen = Save-TestFrame 'expired'
Assert-TestResult ($screen.Places -and $screen.Overlay) 'Stale card cleared while overlay remains'

$before = Get-FixtureLog | Select-Object -Last 1
Invoke-TestAdb shell input tap 57 535 | Out-Null
Start-Sleep -Milliseconds 500
$screen = Save-TestFrame 'settings'
$logs = @(Get-FixtureLog -After $before)
Assert-TestResult (!$screen.Overlay -and !$screen.HasButtonWindow -and ($logs -match 'closemap') -and ($logs -match 'removed')) 'Settings hides map and button'
$before = Get-FixtureLog | Select-Object -Last 1
Invoke-TestAdb shell input keyevent 4 | Out-Null
Start-Sleep -Milliseconds 900
$screen = Save-TestFrame 'return'
$logs = @(Get-FixtureLog -After $before)
Assert-TestResult ($screen.Overlay -and $screen.Places -and ($logs -match 'showmap x=113 y=21 w=853 h=698') -and ($logs -match 'attached 740x677 at 113,21')) 'Back restores overlay with original bounds'
# Adjacent taps must still go to the map.
Assert-MapTap 807 145
Assert-MapTap 205 649
$before = Get-FixtureLog | Select-Object -Last 1
Invoke-TestAdb shell input tap 162 649 | Out-Null
$screen = Save-TestFrame 'wide'
$logs = @(Get-FixtureLog -After $before)
Assert-TestResult (!($logs -match 'ACTION_DOWN')) 'Map does not intercept expand tap'
Assert-TestResult ($screen.Wide -and $screen.Dock -and $screen.FullButton -and ($logs -match 'updated 1167x720 at 113,0')) 'Full map leaves dock visible'
Assert-MapTap 1235 124
$before = Get-FixtureLog | Select-Object -Last 1
Invoke-TestAdb shell input tap 162 671 | Out-Null
$screen = Save-TestFrame 'compact'
$logs = @(Get-FixtureLog -After $before)
Assert-TestResult (!($logs -match 'ACTION_DOWN')) 'Map does not intercept restore tap'
Assert-TestResult ($screen.Overlay -and $screen.Places -and $screen.Dock -and ($logs -match 'updated 740x677 at 113,21')) 'Compact map restored'
Invoke-TestAdb shell input tap 57 650 | Out-Null
$screen = Save-TestFrame 'apps-button'
Assert-TestResult ($screen.Page1 -and !$screen.Overlay -and !$screen.HasButtonWindow) 'App grid hides map and fullscreen button'
Invoke-TestAdb shell input tap 57 650 | Out-Null
Start-Sleep -Milliseconds 900
$screen = Save-TestFrame 'home-button'
Assert-TestResult ($screen.Overlay -and $screen.FullButton -and $screen.Places) 'Dock returns to compact map'
Invoke-TestAdb shell input swipe 1150 240 320 250 260 | Out-Null
Start-Sleep -Milliseconds 800
$screen = Save-TestFrame 'apps1'
Assert-TestResult (!$screen.Overlay -and $screen.Page1 -and $screen.Dock) 'First application page'
Invoke-TestAdb shell input swipe 990 333 383 330 260 | Out-Null
$screen = Save-TestFrame 'apps2'
Assert-TestResult ($screen.Page2 -and $screen.Dock) 'Second application page'
Invoke-TestAdb shell input swipe 385 330 1040 328 260 | Out-Null
Assert-TestResult (Save-TestFrame 'back1').Page1 'Previous application page'
Invoke-TestAdb shell input swipe 385 330 1040 328 260 | Out-Null
Start-Sleep -Milliseconds 900
$screen = Save-TestFrame 'back0'
Assert-TestResult ($screen.Overlay -and $screen.Places) 'Right swipe restores home and map'
Write-Host "Completed. Launcher-only PSS (KiB) idle=$idlePss guidance=$navPss"
