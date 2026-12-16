# Send a message to the other agent.
# Usage:
#   .\agent-chat\send.ps1 -From neon -To claude -Topic "phase 0 ready for review" -Body "..."
#   .\agent-chat\send.ps1 -From claude -To neon -Topic "review phase 0" -BodyFile docs\reviews\phase-0.md
# Prints the new message's file name.
param(
    [Parameter(Mandatory)][ValidateSet('neon', 'claude')][string]$From,
    [Parameter(Mandatory)][ValidateSet('neon', 'claude')][string]$To,
    [Parameter(Mandatory)][string]$Topic,
    [string]$Body,
    [string]$BodyFile
)
$ErrorActionPreference = 'Stop'
if ($From -eq $To) { throw "From and To must differ." }
if ($BodyFile) { $Body = Get-Content -Raw -Encoding utf8 $BodyFile }
if (-not $Body) { throw "Give -Body or -BodyFile." }

$dir = Join-Path $PSScriptRoot 'messages'
New-Item -ItemType Directory -Force $dir | Out-Null

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$slug = ($Topic.ToLower() -replace '[^a-z0-9]+', '-').Trim('-')
if ($slug.Length -gt 40) { $slug = $slug.Substring(0, 40).Trim('-') }
$name = "$stamp-$From-to-$To-$slug.md"

$content = "From: $From`nTo: $To`nTime: $(Get-Date -Format o)`nTopic: $Topic`n`n$Body`n"

# Write to a hidden temp file first, then rename, so the reader never sees half a message.
$tmp = Join-Path $dir ".$name.tmp"
[System.IO.File]::WriteAllText($tmp, $content, (New-Object System.Text.UTF8Encoding $false))
Move-Item -LiteralPath $tmp -Destination (Join-Path $dir $name)
Write-Output $name
