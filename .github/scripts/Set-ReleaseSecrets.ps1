#Requires -Version 7.3
# One-time setup on the signing workstation. Never run this from a workflow.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$repo = 'github.com/jiangpengcheng/LightRoad-Launcher'
$root = Join-Path $PSScriptRoot '../..'
$music = Join-Path $root '云途音乐·QQ_0.1.0-rc.4.apk'
$key = Join-Path $root 'local.jks'
if (!(Test-Path -LiteralPath $key -PathType Leaf)) { throw 'Missing local.jks' }
if ((Get-FileHash -LiteralPath $music).Hash -ne '29F5C69B2DAF74525F2D51881BBFC6DA0BEE797BEE387F3FE3D444E6DF234849') {
    throw 'Unexpected QQ rc.4 APK'
}
if ((gh repo view $repo --json visibility --jq .visibility) -ne 'PRIVATE') {
    throw 'Expected a private repository'
}

# 30,000 ASCII characters fit both GitHub Secrets and Windows environment variables.
# Use stdin so the values are never part of a command line.
$encoded = [Convert]::ToBase64String([IO.File]::ReadAllBytes($music))
for ($i = 0; $i -lt 6; $i++) {
    $start = $i * 30000
    $encoded.Substring($start, [Math]::Min(30000, $encoded.Length - $start)) |
        gh secret set "YUNTU_APK_$($i + 1)" --app actions --repo $repo
}
[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) |
    gh secret set LIGHTROAD_KEYSTORE --app actions --repo $repo
