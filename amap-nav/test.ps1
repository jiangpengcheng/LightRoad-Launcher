$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$work = Join-Path $PSScriptRoot '..\build\navprofile\tests'
$jdk = $env:JAVA_HOME ?? "$HOME\.jdks\corretto-17.0.13"
New-Item -ItemType Directory -Force -Path $work | Out-Null
& "$jdk\bin\javac.exe" -encoding UTF-8 -d $work "$PSScriptRoot\helper\src\cn\lightroad\navprofile\Profile.java" "$PSScriptRoot\test\ProfileTest.java"
& "$jdk\bin\java.exe" -cp $work ProfileTest $work
