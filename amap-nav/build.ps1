# PowerShell 7.4+, Android SDK Build Tools 34.0.0, JDK 17. Builds the local profile editor only.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$root = (Resolve-Path "$PSScriptRoot\..").Path
$sdk = $env:ANDROID_HOME ?? "$HOME\AppData\Local\Android\Sdk"
$jdk = $env:JAVA_HOME ?? "$HOME\.jdks\corretto-17.0.13"
$bt = "$sdk\build-tools\34.0.0"
$jar = "$sdk\platforms\android-30\android.jar"
$work = "$root\build\navprofile"
$src = "$PSScriptRoot\helper"
$dir = "$work\run-$([guid]::NewGuid().ToString('N'))"
$output = "$root\dist\LightRoad-NavProfile-1.0.apk"
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"
New-Item -ItemType Directory -Force "$dir\res\drawable-nodpi","$dir\classes","$dir\assets","$root\dist" | Out-Null
Copy-Item -LiteralPath "$PSScriptRoot\device\sm_channels.xml" -Destination "$dir\assets"
& "$jdk\bin\java.exe" '-Djava.awt.headless=true' "$src\Icon.java" "$dir\res\drawable-nodpi\navprofile.png"
& "$bt\aapt.exe" package -f -M "$src\AndroidManifest.xml" -S "$dir\res" -A "$dir\assets" -I $jar -F "$dir\app.apk"
& "$jdk\bin\javac.exe" --release 8 -proc:none -g:none -encoding UTF-8 -classpath $jar -d "$dir\classes" (Get-ChildItem "$src\src" -File -Filter *.java -Recurse).FullName
& "$jdk\bin\jar.exe" cf "$dir\app.jar" -C "$dir\classes" .
& "$bt\d8.bat" --release --min-api 19 --lib $jar --output $dir "$dir\app.jar"
Push-Location $dir
try { & "$bt\aapt.exe" add app.apk classes.dex } finally { Pop-Location }
& "$bt\zipalign.exe" -f 4 "$dir\app.apk" "$dir\aligned.apk"
$key = "$work\profile.jks"
$pass = "$work\profile.pass"
if (!(Test-Path -LiteralPath $key)) {
    if (Test-Path -LiteralPath $output) { throw 'Missing local key. Preserve the old build and its backups first.' }
    [IO.File]::WriteAllText($pass, [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)))
    & "$jdk\bin\keytool.exe" -genkeypair -keystore $key -alias profile -storepass:file $pass -keypass:file $pass -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=LightRoad Local Profile'
}
& "$bt\apksigner.bat" sign --ks $key --ks-pass "file:$pass" --v4-signing-enabled false --out "$dir\signed.apk" "$dir\aligned.apk"
& "$bt\zipalign.exe" -c 4 "$dir\signed.apk"
& "$bt\apksigner.bat" verify --verbose --min-sdk-version 19 "$dir\signed.apk"
Copy-Item -LiteralPath "$dir\signed.apk" -Destination $output
Get-FileHash -LiteralPath $output | Format-List
