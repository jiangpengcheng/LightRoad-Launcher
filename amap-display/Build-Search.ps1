#Requires -Version 7.3
# Build a separate, locally signed copy. No adb or connected devices required.
param(
    [string]$InputApk = (Join-Path $PSScriptRoot '..\原包_1.2倍灯_0301高得9.1.87_超精简.apk')
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$base = (Resolve-Path "$PSScriptRoot\..").Path
$apk = (Resolve-Path -LiteralPath $InputApk).Path
if ((Get-FileHash -LiteralPath $apk).Hash -ne '6F7250FC91EBD9302CDF35AB6234812C39C4F18ACB8B69AEA3ACD0ABD4ADE191') {
    throw 'Expected the supplied ARMv7 AMap 9.1.0.600087 APK'
}
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$bt = "$sdk\build-tools\34.0.0"
$keystore = Join-Path $base 'local.jks'
if (!(Test-Path -LiteralPath $keystore -PathType Leaf)) { throw 'Build LightRoad once to create local.jks' }
$out = Join-Path $base 'build\amap-search'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$jadx = if ($env:JADX_JAR) { $env:JADX_JAR } else { 'D:\jadx\lib\jadx-gui-1.5.1-all.jar' }
$jar = (Resolve-Path -LiteralPath $jadx).Path
$originalHome = $env:JAVA_HOME
$work = Join-Path $out ([guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
try {
    if (!$env:JAVA_HOME) { $env:JAVA_HOME = "$HOME\.jdks\corretto-17.0.13" }
    $api = "$sdk\platforms\android-30\android.jar"
    $java = "$env:JAVA_HOME\bin\java.exe"
    $javac = "$env:JAVA_HOME\bin\javac.exe"
    & $javac -proc:none --release 17 -encoding UTF-8 -cp $jar -d $out "$PSScriptRoot\SearchBuild.java" "$PSScriptRoot\OverlayBuild.java"
    Push-Location $out
    try {
        & $java -cp "$out;$jar" OverlayBuild extract-search $apk
        New-Item -ItemType Directory -Force -Path work,helpers,input | Out-Null
        Copy-Item -Path 'stock\*' -Destination work -Recurse -Force
        & "$PSScriptRoot\Adjust-Input.ps1" -Dir "$out\work"
        & $javac -proc:none --release 8 -encoding UTF-8 -g:none -cp $api -d input "$PSScriptRoot\input\MapInput.java"
        & $java -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --min-api 19 --release --lib $api --output helpers input/floatapp/MapInput.class
        & $java -cp "$out;$jar" OverlayBuild merge-search $apk
        & $java -cp "$out;$jar" SearchBuild $apk "$work\unsigned.apk" "$out\classes.dex"
    } finally {
        Pop-Location
    }
    & "$bt\zipalign.exe" -f 4 "$work\unsigned.apk" "$work\aligned.apk"
    & "$bt\apksigner.bat" sign --v4-signing-enabled false --ks $keystore --ks-pass pass:android --out "$work\search.apk" "$work\aligned.apk"
    & "$bt\apksigner.bat" verify --min-sdk-version 19 --verbose "$work\search.apk"
    & "$bt\zipalign.exe" -c 4 "$work\search.apk"
    Copy-Item -LiteralPath "$work\search.apk" -Destination "$out\AMap-9.1-Search.apk" -Force
    Get-FileHash -LiteralPath "$out\AMap-9.1-Search.apk"
} finally {
    $env:JAVA_HOME = $originalHome
    foreach ($file in 'unsigned.apk','aligned.apk','search.apk') {
        $path = Join-Path $work $file
        if (Test-Path -LiteralPath $path -PathType Leaf) { Remove-Item -LiteralPath $path }
    }
    if (!(Get-ChildItem -LiteralPath $work -Force)) { Remove-Item -LiteralPath $work }
}
