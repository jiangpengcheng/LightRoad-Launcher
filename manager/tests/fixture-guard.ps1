param([Parameter(Mandatory)][ValidateSet('5588','5582')][string]$Port)
$ErrorActionPreference = 'Stop'
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$out = Join-Path $root "build\manager\procguard\host-$Port"
New-Item -ItemType Directory -Force $out | Out-Null
Push-Location $root
try {
    & "$jdk\bin\javac.exe" -encoding UTF-8 -d $out manager/src/cn/lightroad/manager/Action.java manager/tests/FixtureGuard.java
    if ($LASTEXITCODE) { throw 'Host test compilation failed' }
    & "$jdk\bin\java.exe" -cp $out cn.lightroad.manager.FixtureGuard $Port
    if ($LASTEXITCODE) { throw 'Fixture guard checks failed' }
} finally {
    Pop-Location
}
