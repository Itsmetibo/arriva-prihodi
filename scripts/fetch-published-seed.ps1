<#
.SYNOPSIS
Downloads the published data-latest timetable seed from GitHub Releases and verifies its SHA-256 checksum.

.DESCRIPTION
Fetches manifest.json and odhod.db.gz from https://github.com/Itsmetibo/arriva-prihodi/releases/download/data-latest/
into gitignored data-cache/published-seed/ and verifies sizeBytes and sha256 against manifest.json so
:app:copyBundledSeed packages the exact published data-latest database into the APK.
#>
[CmdletBinding()]
param(
    [string]$BaseUrl = "https://github.com/Itsmetibo/arriva-prihodi/releases/download/data-latest",
    [string]$OutputDir = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $OutputDir = Join-Path $repoRoot "data-cache\published-seed"
}
New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null

$manifestPath = Join-Path $OutputDir "manifest.json"
$dbGzPath = Join-Path $OutputDir "odhod.db.gz"
$manifestUrl = "$BaseUrl/manifest.json"
$dbGzUrl = "$BaseUrl/odhod.db.gz"

[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

Write-Host "Downloading $manifestUrl ..."
Invoke-WebRequest -Uri $manifestUrl -OutFile $manifestPath -UseBasicParsing

$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ([string]::IsNullOrWhiteSpace($manifest.sha256)) {
    throw "manifest.json is missing required field 'sha256'."
}

Write-Host "Downloading $dbGzUrl ..."
Invoke-WebRequest -Uri $dbGzUrl -OutFile $dbGzPath -UseBasicParsing

$actualSize = (Get-Item -LiteralPath $dbGzPath).Length
$actualSha = (Get-FileHash -LiteralPath $dbGzPath -Algorithm SHA256).Hash.ToLowerInvariant()
$expectedSha = ([string]$manifest.sha256).ToLowerInvariant()

if ($manifest.sizeBytes -and ($actualSize -ne [long]$manifest.sizeBytes)) {
    throw "Size mismatch for odhod.db.gz: expected $($manifest.sizeBytes) B, got $actualSize B."
}
if ($actualSha -ne $expectedSha) {
    throw "SHA-256 mismatch for odhod.db.gz: expected $expectedSha, got $actualSha."
}

Write-Host "Verified published data-latest seed:"
Write-Host "  feedVersion : $($manifest.feedVersion)"
Write-Host "  builtAtUtc  : $($manifest.builtAtUtc)"
Write-Host "  feedStart   : $($manifest.feedStart) .. $($manifest.feedEnd)"
Write-Host "  sizeBytes   : $actualSize"
Write-Host "  sha256      : $actualSha"
Write-Host "  savedTo     : $OutputDir"
