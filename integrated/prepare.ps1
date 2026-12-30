param([string]$JadxJar = $env:JADX_JAR,
      [string]$InputApk = (Join-Path $PSScriptRoot '..\云途音乐·QQ_0.1.0-rc.4.apk'),
      [switch]$Force)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$inputFile = (Resolve-Path -LiteralPath $InputApk).Path
$expected = '29F5C69B2DAF74525F2D51881BBFC6DA0BEE797BEE387F3FE3D444E6DF234849'
if ((Get-FileHash -LiteralPath $inputFile).Hash -ne $expected) { throw 'Requires the supplied original QQ rc.4 APK' }
$g2 = 'CB3CCBB76031E5E0138F8DD39A23F9DE47FFC35E43C1144CEA27D46A5AB1CB5F'
if ((Get-FileHash -LiteralPath "$PSScriptRoot\res\raw\digicert_global_root_g2.der").Hash -ne $g2) {
    throw 'Unexpected DigiCert Global Root G2 certificate'
}
$out = Join-Path $PSScriptRoot 'build'
$stamp = Join-Path $out 'inputs.sha256'
$api = Join-Path $out 'api\io\github\yuntumusic\qq'
$sources = (Get-ChildItem "$PSScriptRoot\src","$PSScriptRoot\res","$PSScriptRoot\stubs" -File -Recurse).FullName
$sources += @("$PSScriptRoot\Integrate.java", "$PSScriptRoot\music.pro", "$PSScriptRoot\netease\native_notices.txt", $PSCommandPath)
$key = ((Get-FileHash -LiteralPath $sources).Hash + $expected) -join '-'
if (!$Force -and (Test-Path $stamp) -and (Test-Path "$out\yuntu.dex") -and
    (Test-Path "$api\MusicAccount.class") -and
    (Test-Path "$out\res\raw\digicert_global_root_g2.der") -and
    ((Get-FileHash -LiteralPath "$out\res\raw\digicert_global_root_g2.der").Hash -eq $g2) -and
    (Test-Path "$out\res\raw\isrg_root_x1.pem") -and (Test-Path "$out\res\drawable-mdpi-v4\ic_launcher.png") -and
    (Test-Path "$out\res\values\yuntu.xml") -and (Test-Path "$out\res\layout\seek.xml") -and
    ((Get-Content -LiteralPath $stamp -Raw).Trim() -eq $key)) { return }
if (!$JadxJar) { $JadxJar = 'D:\jadx\lib\jadx-gui-1.5.1-all.jar' }
# Same Maven artifacts and SHA-256 pins as yuntu-music 36b8c5b, android/libs/SHA256SUMS.
$deps = Join-Path $out 'deps'
New-Item -ItemType Directory -Force -Path $deps | Out-Null
function Get-MusicDependency([string]$Path, [string]$Digest) {
    $local = Join-Path $deps ([IO.Path]::GetFileName($Path))
    if (!(Test-Path -LiteralPath $local)) {
        $tmp = $local + '.' + [guid]::NewGuid().ToString('N')
        try {
            Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/$Path" -OutFile $tmp -TimeoutSec 90
            if ((Get-FileHash $tmp).Hash -ne $Digest) { throw "Digest mismatch: $Path" }
            Move-Item -LiteralPath $tmp -Destination $local
        } finally {
            if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp }
        }
    }
    if ((Get-FileHash $local).Hash -ne $Digest) { throw "Invalid local dependency: $local" }
    return $local
}
$bc = Get-MusicDependency 'org/bouncycastle/bcprov-jdk15to18/1.83/bcprov-jdk15to18-1.83.jar' '048f19e51557d7c08ae9de683cf5ce2b32fda49304afa968ec3737850e228c54'
$qr = Get-MusicDependency 'io/nayuki/qrcodegen/1.8.0/qrcodegen-1.8.0.jar' '1d1aef3caea19387e7dd8034835054bab83db57a02b69cfc6dbc849746f0be21'
$tool = (Resolve-Path -LiteralPath $JadxJar).Path
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$bt = "$sdk\build-tools\34.0.0"
$jar = "$sdk\platforms\android-30\android.jar"
$work = Join-Path $out ("tmp-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force "$work\bridge","$work\smali","$out\res" | Out-Null
Copy-Item -Path "$PSScriptRoot\res\*" -Destination "$out\res" -Recurse -Force
Push-Location $work
try {
    $javaSources = (Get-ChildItem "$PSScriptRoot\src","$PSScriptRoot\stubs" -File -Filter '*.java').FullName
    & "$jdk\bin\javac.exe" -proc:none --release 8 -g:none -encoding UTF-8 -classpath "$jar;$bc;$qr" -d . $javaSources
    $compiled = (Get-ChildItem 'io\github\yuntumusic\qq\Music*.class').FullName
    & "$jdk\bin\java.exe" -cp "$bt\lib\d8.jar" com.android.tools.r8.R8 --min-api 19 --release --lib $jar --classpath . --pg-conf "$PSScriptRoot\music.pro" --output bridge $compiled $bc $qr
    & "$jdk\bin\javac.exe" -proc:none --release 17 -encoding UTF-8 -cp $tool -d . "$PSScriptRoot\Integrate.java"
    & "$jdk\bin\java.exe" -cp ".;$tool" Integrate $inputFile $out
    $notices = Join-Path $out 'res\raw\native_notices.txt'
    $original = [IO.File]::ReadAllText($notices) -replace '(?m)^- No NetEase API implementation[^\n]*\n?', ''
    [IO.File]::WriteAllText($notices, $original + [Environment]::NewLine + [IO.File]::ReadAllText("$PSScriptRoot\netease\native_notices.txt"))
    New-Item -ItemType Directory -Force $api | Out-Null
    Copy-Item -LiteralPath $compiled -Destination $api -Force
    Set-Content -LiteralPath $stamp -Value $key -Encoding ascii
} finally { Pop-Location }
