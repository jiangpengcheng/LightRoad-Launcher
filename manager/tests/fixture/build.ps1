$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..\..").Path
$out = Join-Path $root 'build\procfixture'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
$key = "$root\local.jks"
if (!(Test-Path -LiteralPath $key)) { throw 'Missing local.jks at the project root' }
function Invoke-LoadTestTool($Tool, [string[]]$Arguments) {
    & $Tool @Arguments
    if ($LASTEXITCODE) { throw "Build failed in $Tool ($LASTEXITCODE)" }
}
New-Item -ItemType Directory -Force $out | Out-Null
$prevJava = $env:JAVA_HOME
$env:JAVA_HOME = $jdk
Push-Location $out
try {
    Invoke-LoadTestTool "$jdk\bin\javac.exe" @('--release','8','-g:none','-encoding','UTF-8','-cp',$api,'-d','.',"$PSScriptRoot\Start.java","$PSScriptRoot\Worker.java")
    Invoke-LoadTestTool "$tools\d8.bat" @('--release','--min-api','14','--lib',$api,'--output','.','cn\lightroad\loadtest\Start.class','cn\lightroad\loadtest\Worker.class')
    Invoke-LoadTestTool "$tools\aapt.exe" @('package','-f','-M',"$PSScriptRoot\AndroidManifest.xml",'-I',$api,'-F','base.apk')
    Invoke-LoadTestTool "$tools\aapt.exe" @('add','base.apk','classes.dex')
    Invoke-LoadTestTool "$tools\zipalign.exe" @('-f','4','base.apk','aligned.apk')
    Invoke-LoadTestTool "$tools\apksigner.bat" @('sign','--v4-signing-enabled','false','--ks',$key,'--ks-pass','pass:android','--out','fixture.apk','aligned.apk')
    Invoke-LoadTestTool "$tools\apksigner.bat" @('verify','--min-sdk-version','14','fixture.apk')
    Get-Item fixture.apk | Select-Object FullName,Length
} finally {
    Pop-Location
    $env:JAVA_HOME = $prevJava
}
