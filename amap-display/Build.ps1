#Requires -Version 7.3
param(
    [switch]$ExtractOnly,
    [string]$InputApk = (Join-Path $PSScriptRoot '..\原包_1.2倍灯_0301高得9.1.87_超精简.apk'),
    [string]$JadxJar = $env:JADX_JAR
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$base = (Resolve-Path "$PSScriptRoot\..").Path
$apk = (Resolve-Path -LiteralPath $InputApk).Path
if ((Get-FileHash -LiteralPath $apk).Hash -ne '6F7250FC91EBD9302CDF35AB6234812C39C4F18ACB8B69AEA3ACD0ABD4ADE191') {
    throw 'This build requires the supplied AMap 9.1.0.600087 APK'
}
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
if (!$JadxJar) { $JadxJar = 'D:\jadx\lib\jadx-gui-1.5.1-all.jar' }
$tool = (Resolve-Path -LiteralPath $JadxJar).Path
$bt = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
$out = "$base\build\amap-display"
$originalHome = $env:JAVA_HOME
New-Item -ItemType Directory -Force $out | Out-Null
Push-Location $out
try {
    $env:JAVA_HOME = $jdk
    $builder = "$PSScriptRoot\OverlayBuild.java"
    if (!(Test-Path OverlayBuild.class) -or (Get-Item OverlayBuild.class).LastWriteTimeUtc -lt (Get-Item $builder).LastWriteTimeUtc) {
        & "$jdk\bin\javac.exe" -proc:none --release 17 -encoding UTF-8 -cp $tool -d . $builder
    }
    & "$jdk\bin\java.exe" -cp ".;$tool" OverlayBuild extract $apk
    if ($ExtractOnly) { return }
    if (!(Test-Path -LiteralPath "$base\local.jks")) { throw 'Build the launcher first to generate local.jks' }
    New-Item -ItemType Directory -Force work,helpers | Out-Null
    Copy-Item -Path 'stock\*' -Destination work -Recurse -Force
    & "$PSScriptRoot\Adjust.ps1" -Dir "$out\work"
    $sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot\src" -Filter '*.java' -File -ErrorAction SilentlyContinue)
    if ($sources.Count) {
        $classes = Join-Path $out ("java-" + [guid]::NewGuid().ToString("N"))
        New-Item -ItemType Directory -Path $classes | Out-Null
        & "$jdk\bin\javac.exe" -proc:none --release 8 -encoding UTF-8 -g:none -cp $api -d $classes $sources.FullName
        $helpers = (Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse -File).FullName
        & "$jdk\bin\java.exe" -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --min-api 19 --release --lib $api --output helpers $helpers
    }
    & "$jdk\bin\java.exe" -cp ".;$tool" OverlayBuild build $apk ($sources.Count -gt 0).ToString()
    & "$bt\zipalign.exe" -f 4 unsigned.apk aligned.apk
    & "$bt\apksigner.bat" sign --v4-signing-enabled false --ks "$base\local.jks" --ks-pass pass:android --out Display.apk aligned.apk
    & "$bt\apksigner.bat" verify --min-sdk-version 19 --verbose Display.apk
    & "$bt\zipalign.exe" -c 4 Display.apk
    Get-FileHash -LiteralPath "$out\Display.apk"
} finally {
    Pop-Location
    $env:JAVA_HOME = $originalHome
}
