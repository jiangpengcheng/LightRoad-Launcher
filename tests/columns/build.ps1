#Requires -Version 7.3
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$base=Join-Path $PSScriptRoot '..\..'
$out=Join-Path $PSScriptRoot 'build'
$sdk=if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk=if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools="$sdk\build-tools\34.0.0"
$api="$sdk\platforms\android-30\android.jar"
$jar="$base\build\code.jar"
$music="$base\integrated\build\api"
$key="$base\local.jks"
if (!(Test-Path $jar) -or !(Test-Path $key)) { throw 'Build the current launcher first' }
New-Item -ItemType Directory -Force $out | Out-Null
$prev=$env:JAVA_HOME
$env:JAVA_HOME=$jdk
Push-Location $out
try {
    & "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp "$api;$jar;$music" -d . "$PSScriptRoot\ColumnsCheck.java"
    & "$tools\d8.bat" --min-api 19 --lib $api --classpath $jar --classpath $music --output . (Get-ChildItem cn\lightroad\home\ColumnsCheck*.class).FullName
    & "$tools\aapt.exe" package -f -M "$PSScriptRoot\AndroidManifest.xml" -I $api -F base.apk
    & "$tools\aapt.exe" add base.apk classes.dex
    & "$tools\zipalign.exe" -f 4 base.apk aligned.apk
    & "$tools\apksigner.bat" sign --v4-signing-enabled false --ks $key --ks-pass pass:android --out columns-test.apk aligned.apk
    & "$tools\apksigner.bat" verify --min-sdk-version 19 columns-test.apk
    Get-Item columns-test.apk | Select-Object FullName,Length
} finally {
    Pop-Location
    $env:JAVA_HOME=$prev
}
