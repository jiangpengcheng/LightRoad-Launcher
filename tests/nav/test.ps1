$ErrorActionPreference = 'Stop'
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$out = Join-Path $PSScriptRoot '..\..\build\navtest'
$src = Join-Path $PSScriptRoot '..\..\src\cn\lightroad\home'
$tests = (Get-ChildItem $PSScriptRoot -Recurse -File -Filter '*.java').FullName
New-Item -ItemType Directory -Force $out | Out-Null
& "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp $out -d $out "$src\AmapLink.java" "$src\Turn.java" "$PSScriptRoot\..\TurnTest.java" $tests
if ($LASTEXITCODE) { throw 'Navigation host test compilation failed' }
foreach ($test in 'TurnTest','NavTest') {
    & "$jdk\bin\java.exe" -ea -cp $out "cn.lightroad.home.$test"
    if ($LASTEXITCODE) { throw "$test failed" }
}
