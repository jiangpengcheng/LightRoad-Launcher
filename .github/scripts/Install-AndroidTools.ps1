#Requires -Version 7.3
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$sdk = $env:ANDROID_HOME
if (!(Test-Path "$sdk/platforms/android-30/android.jar") -or !(Test-Path "$sdk/build-tools/34.0.0/apksigner.bat")) {
    & "$sdk/cmdline-tools/latest/bin/sdkmanager.bat" 'platforms;android-30' 'build-tools;34.0.0'
}
$archive = Join-Path $env:RUNNER_TEMP 'jadx-gui-1.5.1-with-jre-win.zip'
$jar = Join-Path $env:RUNNER_TEMP 'jadx-gui-1.5.1-all.jar'
Invoke-WebRequest -Uri 'https://github.com/skylot/jadx/releases/download/v1.5.1/jadx-gui-1.5.1-with-jre-win.zip' -OutFile $archive -MaximumRetryCount 2
if ((Get-FileHash $archive).Hash -ne 'D518347334004EC83F21CC42498C9597C3177DD50769ACBE42D8B1DFB32B3D28') {
    throw 'Unexpected JADX archive'
}
$zip = [IO.Compression.ZipFile]::OpenRead($archive)
try {
    [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('lib/jadx-gui-1.5.1-all.jar'), $jar, $true)
} finally {
    $zip.Dispose()
}
"JADX_JAR=$jar" >> $env:GITHUB_ENV
