#Requires -Version 7.3
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$root = Join-Path $PSScriptRoot '../..'
$music = Join-Path $env:RUNNER_TEMP "yuntu-$([guid]::NewGuid()).apk"
$parts = foreach ($i in 1..6) {
    $name = "YUNTU_APK_$i"
    $part = [Environment]::GetEnvironmentVariable($name)
    if (!$part) { throw "Missing Actions secret $name" }
    [Environment]::SetEnvironmentVariable($name, $null)
    $part
}
try {
    [IO.File]::WriteAllBytes($music, [Convert]::FromBase64String($parts -join ''))
    # integrated/prepare.ps1 verifies the SHA-256 before opening the input APK.
    & "$root/build.ps1" -Unsigned -InputApk $music
} finally {
    if (Test-Path -LiteralPath $music) { Remove-Item -LiteralPath $music }
}
