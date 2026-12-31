param([xml]$Manifest = (Get-Content -LiteralPath "$PSScriptRoot/../AndroidManifest.xml" -Raw))
$ErrorActionPreference = 'Stop'
$namespace = 'http://schemas.android.com/apk/res/android'
$name = $Manifest.manifest.GetAttribute('versionName', $namespace)
$code = $Manifest.manifest.GetAttribute('versionCode', $namespace)
if ($name -notmatch '^\d+\.\d+\.\d+$' -or $code -notmatch '^[1-9]\d*$') {
    throw 'Expected a numeric major.minor.patch versionName and a positive versionCode.'
}
[pscustomobject]@{
    Name = $name
    Code = [int]$code
    Tag = "v$name"
    Apk = "LightRoad-$name.apk"
}
