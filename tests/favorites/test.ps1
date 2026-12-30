$ErrorActionPreference='Stop'
$jdk=if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$HOME\.jdks\corretto-17.0.13" }
$out=Join-Path $PSScriptRoot 'build\host'
$source=Join-Path $PSScriptRoot '..\..\src\cn\lightroad\home\Favorites.java'
$mocks=(Get-ChildItem (Join-Path $PSScriptRoot 'mock') -Recurse -Filter '*.java').FullName
New-Item -ItemType Directory -Force $out | Out-Null
& "$jdk\bin\javac.exe" --release 8 -encoding UTF-8 -cp $out -d $out $source $mocks
if ($LASTEXITCODE) { throw 'Favorites host test compilation failed' }
& "$jdk\bin\java.exe" -ea -cp $out cn.lightroad.home.FavoritesTest
if ($LASTEXITCODE) { throw 'Favorites host test failed' }
