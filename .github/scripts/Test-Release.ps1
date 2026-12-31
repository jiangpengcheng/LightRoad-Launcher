$ErrorActionPreference = 'Stop'
$version = & "$PSScriptRoot/../../scripts/Get-AppVersion.ps1"
$tag = $version.Tag
$uri = "$env:GITHUB_API_URL/repos/$env:GITHUB_REPOSITORY/releases/tags/$tag"
$release = Invoke-RestMethod -Uri $uri -Headers @{ Authorization = "Bearer $env:GH_TOKEN" } -SkipHttpErrorCheck -StatusCodeVariable status
if ($status -eq 200) {
    if ($release.draft -or $release.assets.name -notcontains $version.Apk -or $release.assets.name -notcontains "$($version.Apk).sha256") {
        throw "$tag is incomplete. Inspect the existing release before retrying."
    }
    Write-Host "$tag is already published."
    return
}
if ($status -ne 404) { throw "Unable to check $tag (HTTP $status)" }
# gh release create will reuse an existing tag even if --target is specified.
$existing = git tag --list $tag
if ($LASTEXITCODE) { throw 'Could not check local tags' }
if ($existing) {
    $tagCommit = git rev-list -n 1 "refs/tags/$tag"
    if ($LASTEXITCODE -or $tagCommit -ne $env:GITHUB_SHA) { throw "$tag already points to another commit." }
}
"publish=true" >> $env:GITHUB_OUTPUT
