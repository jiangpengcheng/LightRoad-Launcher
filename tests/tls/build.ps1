$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$base = (Resolve-Path "$PSScriptRoot\..\..").Path
$out = Join-Path $base 'build\tlstest'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
New-Item -ItemType Directory -Force $out | Out-Null
$prev = $env:JAVA_HOME
$env:JAVA_HOME = $jdk
Push-Location $out
try {
    & "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp $api -d . "$PSScriptRoot\TlsCheck.java"
    $classes = (Get-ChildItem cn\lightroad\tlstest\TlsCheck*.class).FullName
    # Keep the same resource IDs and socket factory as the launcher, in our own UID.
    & "$tools\d8.bat" --min-api 19 --lib $api --output . $classes "$base\build\classes.dex"
    & "$tools\aapt.exe" package -f -M "$PSScriptRoot\AndroidManifest.xml" -S "$base\res" -S "$base\manager\res" -S "$base\integrated\build\res" -I $api -F base.apk
    & "$tools\aapt.exe" add base.apk classes.dex
    & "$tools\zipalign.exe" -f 4 base.apk aligned.apk
    & "$tools\apksigner.bat" sign --v4-signing-enabled false --ks "$base\local.jks" --ks-pass pass:android --out tls-test.apk aligned.apk
    & "$tools\apksigner.bat" verify --min-sdk-version 19 tls-test.apk
} finally {
    Pop-Location
    $env:JAVA_HOME = $prev
}
