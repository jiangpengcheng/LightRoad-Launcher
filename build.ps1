$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
if (!$env:JAVA_HOME) { $env:JAVA_HOME="$HOME\.jdks\corretto-17.0.13" }
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$sdk=$env:ANDROID_HOME
if (!$sdk) { $sdk="$HOME\AppData\Local\Android\Sdk" }
$b="$sdk\build-tools\34.0.0"
$jar="$sdk\platforms\android-30\android.jar"
function Confirm-ToolSuccess { if ($LASTEXITCODE) { throw "Tool failed ($LASTEXITCODE)" } }
New-Item -ItemType Directory -Force build,dist | Out-Null
$classes="build\classes-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory $classes | Out-Null
& "$PSScriptRoot\integrated\prepare.ps1"
Set-Location $PSScriptRoot
& "$b\aapt.exe" package -f -M AndroidManifest.xml -S res -S manager/res -S integrated/build/res -I $jar -F build\base.apk
Confirm-ToolSuccess
javac -encoding UTF-8 --release 8 -g:none -classpath "$jar;integrated/build/api" -d $classes (Get-ChildItem src,manager/src -Recurse -Filter *.java).FullName
Confirm-ToolSuccess
jar cf build\code.jar -C $classes .
Confirm-ToolSuccess
& "$b\d8.bat" --min-api 19 --release --lib $jar --output build build\code.jar integrated/build/yuntu.dex
Confirm-ToolSuccess
Push-Location build
try { & "$b\aapt.exe" add base.apk classes.dex; Confirm-ToolSuccess } finally { Pop-Location }
& "$b\zipalign.exe" -f 4 build\base.apk build\aligned.apk
Confirm-ToolSuccess
if (!(Test-Path local.jks)) {
 keytool -genkeypair -keystore local.jks -alias test -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=LightRoad Test"
 Confirm-ToolSuccess
}
$apk = 'build\LightRoad-0.8.5.apk'
& "$b\apksigner.bat" sign --v4-signing-enabled false --ks local.jks --ks-pass pass:android --out $apk build\aligned.apk
Confirm-ToolSuccess
& "$b\apksigner.bat" verify --verbose --min-sdk-version 19 $apk
Confirm-ToolSuccess
Copy-Item -LiteralPath $apk -Destination dist -Force -PassThru | Select-Object Name,Length
