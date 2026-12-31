$ErrorActionPreference = 'Stop'
if (!$env:LIGHTROAD_KEYSTORE) { throw 'Missing Actions secret LIGHTROAD_KEYSTORE' }
$root = Join-Path $PSScriptRoot '../..'
$key = Join-Path $env:RUNNER_TEMP "lightroad-$([guid]::NewGuid()).jks"
try {
    [IO.File]::WriteAllBytes($key, [Convert]::FromBase64String($env:LIGHTROAD_KEYSTORE))
    $env:LIGHTROAD_KEYSTORE = $null
    & "$root/scripts/Sign-Apk.ps1" -KeyStore $key -ExpectedCertificate '5c98b149a0ef8bbbde93e3bff87529ce80ed252dff57e99136dc7431b779aee1'
} finally {
    if (Test-Path -LiteralPath $key) { Remove-Item -LiteralPath $key }
}
$file = (& "$root/scripts/Get-AppVersion.ps1").Apk
$apk = Join-Path $root "dist/$file"
$hash = (Get-FileHash -LiteralPath $apk).Hash.ToLowerInvariant()
Set-Content -LiteralPath "$apk.sha256" -Value "$hash  $file" -Encoding ascii
