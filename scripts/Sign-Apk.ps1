param(
    [Parameter(Mandatory)][string]$KeyStore,
    [string]$ExpectedCertificate
)
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '..'
$version = & "$PSScriptRoot/Get-AppVersion.ps1"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$tools = "$sdk\build-tools\34.0.0"
$apk = Join-Path $root "build/$($version.Apk)"
if (!(Test-Path -LiteralPath $KeyStore -PathType Leaf)) { throw 'Signing key not found' }
& "$tools\apksigner.bat" sign --v4-signing-enabled false --ks $KeyStore --ks-pass pass:android --out $apk "$root\build\aligned.apk"
if ($LASTEXITCODE) { throw 'APK signing failed' }
$report = & "$tools\apksigner.bat" verify --verbose --print-certs --min-sdk-version 19 $apk
if ($LASTEXITCODE) { throw 'APK signature verification failed' }
if ($ExpectedCertificate -and $report -notcontains "Signer #1 certificate SHA-256 digest: $ExpectedCertificate") {
    throw 'Signing certificate differs from the previous LightRoad releases.'
}
$badging = & "$tools\aapt.exe" dump badging $apk
$expected = "package: name='cn.lightroad.home' versionCode='$($version.Code)' versionName='$($version.Name)'"
if ($LASTEXITCODE -or !$badging[0].StartsWith($expected)) { throw 'APK package or version does not match AndroidManifest.xml' }
$report
Copy-Item -LiteralPath $apk -Destination "$root/dist" -Force -PassThru | Select-Object Name,Length
