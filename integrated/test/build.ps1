$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$base = (Resolve-Path "$PSScriptRoot\..\..").Path
$out = Join-Path $base 'integrated\build\test'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
New-Item -ItemType Directory -Force $out | Out-Null
$prev = $env:JAVA_HOME
$env:JAVA_HOME = $jdk
Push-Location $out
try {
    $library = "$base\integrated\build\api"
    # Compile with the same binary signatures as our production bridge.
    # The instrumentation APK must never package these stubs.
    & "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp "$api;$library" -d signatures "$PSScriptRoot\..\stubs\Stubs.java"
    & "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp "$api;$library;signatures" -d . (Get-ChildItem "$PSScriptRoot\*.java").FullName
    $classes = (Get-ChildItem cn\lightroad\integratedtest\MusicCheck*.class).FullName
    $classes += (Get-ChildItem io\github\yuntumusic\qq\*Check*.class).FullName
    & "$tools\d8.bat" --min-api 19 --lib $api --classpath $library --classpath signatures --output . $classes
    & "$tools\aapt.exe" package -f -M "$PSScriptRoot\AndroidManifest.xml" -I $api -F base.apk
    & "$tools\aapt.exe" add base.apk classes.dex
    & "$tools\zipalign.exe" -f 4 base.apk aligned.apk
    & "$tools\apksigner.bat" sign --v4-signing-enabled false --ks "$base\local.jks" --ks-pass pass:android --out music-test.apk aligned.apk
    & "$tools\apksigner.bat" verify --min-sdk-version 19 music-test.apk
} finally {
    Pop-Location
    $env:JAVA_HOME = $prev
}
