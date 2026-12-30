param([string]$OutputDirectory = (Join-Path $PSScriptRoot '..\..\build\fixture'))
$ErrorActionPreference = 'Stop'
$out = $OutputDirectory
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$HOME\AppData\Local\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$tools = "$sdk\build-tools\34.0.0"
$api = "$sdk\platforms\android-30\android.jar"
$key = "$PSScriptRoot\..\..\local.jks"
if (!(Test-Path -LiteralPath $key)) { throw 'First build the launcher to create local.jks' }
function Invoke-FixtureTool($Tool, [string[]]$Arguments) {
    & $Tool @Arguments
    if ($LASTEXITCODE) { throw "Fixture build failed in $Tool ($LASTEXITCODE)" }
}
New-Item -ItemType Directory -Force $out | Out-Null
$prevJava = $env:JAVA_HOME
$env:JAVA_HOME = $jdk
Push-Location $out
try {
    $src = (Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java').FullName
    Invoke-FixtureTool "$jdk\bin\javac.exe" (@('--release','8','-encoding','UTF-8','-cp',$api,'-d','.') + $src)
    $classes = (Get-ChildItem -LiteralPath cn\lightroad\fixture -Filter '*.class').FullName
    Invoke-FixtureTool "$tools\d8.bat" (@('--min-api','14','--lib',$api,'--output','.') + $classes)
    Invoke-FixtureTool "$tools\aapt.exe" @('package','-f','-M',"$PSScriptRoot\AndroidManifest.xml",'-I',$api,'-F','base.apk')
    Invoke-FixtureTool "$tools\aapt.exe" @('add','base.apk','classes.dex')
    Invoke-FixtureTool "$tools\zipalign.exe" @('-f','4','base.apk','aligned.apk')
    Invoke-FixtureTool "$tools\apksigner.bat" @('sign','--ks',$key,'--ks-pass','pass:android','--out','fixture.apk','aligned.apk')
    Invoke-FixtureTool "$tools\apksigner.bat" @('verify','--min-sdk-version','14','fixture.apk')
    Get-Item fixture.apk | Select-Object FullName,Length
} finally {
    Pop-Location
    $env:JAVA_HOME = $prevJava
}
