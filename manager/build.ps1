$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$env:JAVA_HOME = $jdk
$b = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
$key = "$root\local.jks"
$apk = "$root\dist\LightRoad-Manager-1.1.apk"
$out = "$root\build\manager"
$classes = "classes-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Force "$out\$classes","$root\dist" | Out-Null
function Confirm-ManagerBuild { if ($LASTEXITCODE) { throw "Build failed ($LASTEXITCODE)" } }
Push-Location $out
try {
    & "$b\aapt.exe" package -f -M "$PSScriptRoot\AndroidManifest.xml" -S "$PSScriptRoot\res" -I $api -F base.apk
    Confirm-ManagerBuild
    & "$jdk\bin\javac.exe" --release 8 -g:none -encoding UTF-8 -cp $api -d $classes (Get-ChildItem "$PSScriptRoot\src" -Filter '*.java' -Recurse).FullName
    Confirm-ManagerBuild
    & "$jdk\bin\jar.exe" cf manager.jar -C $classes .
    Confirm-ManagerBuild
    & "$b\d8.bat" --min-api 14 --release --lib $api --output . manager.jar
    Confirm-ManagerBuild
    & "$b\aapt.exe" add base.apk classes.dex
    Confirm-ManagerBuild
    & "$b\zipalign.exe" -f 4 base.apk aligned.apk
    Confirm-ManagerBuild
    if (!(Test-Path -LiteralPath $key)) {
        & "$jdk\bin\keytool.exe" -genkeypair -keystore $key -alias test -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=LightRoad Test"
        Confirm-ManagerBuild
    }
    & "$b\apksigner.bat" sign --v4-signing-enabled false --ks $key --ks-pass pass:android --out $apk aligned.apk
    Confirm-ManagerBuild
    & "$b\apksigner.bat" verify --verbose --min-sdk-version 14 $apk
    Confirm-ManagerBuild
    Get-Item $apk | Select-Object FullName,Length
} finally { Pop-Location }
