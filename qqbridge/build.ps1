param([string]$JadxJar="D:\jadx\lib\jadx-gui-1.5.1-all.jar",
      [string]$InputApk=(Join-Path $PSScriptRoot '..\云途音乐·QQ_0.1.0-rc.4.apk'))
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$base=(Resolve-Path "$PSScriptRoot\..").Path
$inputFile=(Resolve-Path -LiteralPath $InputApk).Path
if((Get-FileHash -LiteralPath $inputFile).Hash -ne '29F5C69B2DAF74525F2D51881BBFC6DA0BEE797BEE387F3FE3D444E6DF234849'){throw 'Requires the original QQ rc.4 APK'}
if(!(Test-Path "$base\local.jks")){throw 'Run the launcher build first'}
$tool=(Resolve-Path -LiteralPath $JadxJar).Path
$sdk=if($env:ANDROID_HOME){$env:ANDROID_HOME}else{"$HOME\AppData\Local\Android\Sdk"}
if(!$env:JAVA_HOME){$env:JAVA_HOME="$HOME\.jdks\corretto-17.0.13"}
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$bt="$sdk\build-tools\34.0.0"
$jar="$sdk\platforms\android-30\android.jar"
$out="$base\dist\Yuntu-QQ-LightRoad-0.1.0-lr.1.apk"
$work="$base\build\qq-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Force "$work\bridge","$work\smali","$base\dist"|Out-Null
Push-Location $work
try {
    javac -proc:none --release 8 -g:none -encoding UTF-8 -classpath $jar -d . "$PSScriptRoot\Stubs.java" "$PSScriptRoot\LyricBridge.java"
    & "$bt\d8.bat" --min-api 19 --release --lib $jar --output bridge io\github\yuntumusic\lr\LyricBridge.class
    javac -proc:none --release 17 -encoding UTF-8 -cp $tool -d . "$PSScriptRoot\BuildBridge.java"
    java -cp ".;$tool" BuildBridge $inputFile
    & "$bt\zipalign.exe" -f 4 unsigned.apk aligned.apk
    & "$bt\apksigner.bat" sign --v4-signing-enabled false --ks "$base\local.jks" --ks-pass pass:android --out $out aligned.apk
    & "$bt\apksigner.bat" verify --verbose --min-sdk-version 19 $out
    & "$bt\aapt.exe" dump badging $out|Select-String 'package:|application:|sdkVersion:|launchable-activity:'
    Get-FileHash $out
} finally { Pop-Location }
