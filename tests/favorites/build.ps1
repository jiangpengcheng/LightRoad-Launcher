$ErrorActionPreference='Stop'
$base=Join-Path $PSScriptRoot '..\..'
$out=Join-Path $PSScriptRoot 'build\ui'
$sdk=if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk=if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools="$sdk\build-tools\34.0.0"
$api="$sdk\platforms\android-30\android.jar"
$jar="$base\build\code.jar"
$key="$base\local.jks"
if (!(Test-Path $jar) -or !(Test-Path $key)) { throw 'Use a current launcher build and its local test key' }
function Confirm-FavoritesTool { if ($LASTEXITCODE) { throw "Favorites UI build failed ($LASTEXITCODE)" } }
New-Item -ItemType Directory -Force $out | Out-Null
$prev=$env:JAVA_HOME
$env:JAVA_HOME=$jdk
Push-Location $out
try {
    & "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp "$api;$jar" -d . "$PSScriptRoot\FavoritesCheck.java"
    Confirm-FavoritesTool
    $classes=(Get-ChildItem cn\lightroad\home\FavoritesCheck*.class).FullName
    & "$tools\d8.bat" --min-api 14 --lib $api --classpath $jar --output . $classes
    Confirm-FavoritesTool
    & "$tools\aapt.exe" package -f -M "$PSScriptRoot\AndroidManifest.xml" -I $api -F base.apk
    Confirm-FavoritesTool
    & "$tools\aapt.exe" add base.apk classes.dex
    Confirm-FavoritesTool
    & "$tools\zipalign.exe" -f 4 base.apk aligned.apk
    Confirm-FavoritesTool
    & "$tools\apksigner.bat" sign --v4-signing-enabled false --ks $key --ks-pass pass:android --out favorites-test.apk aligned.apk
    Confirm-FavoritesTool
    & "$tools\apksigner.bat" verify --min-sdk-version 14 favorites-test.apk
    Confirm-FavoritesTool
    Get-Item favorites-test.apk | Select-Object FullName,Length
} finally {
    Pop-Location
    $env:JAVA_HOME=$prev
}
