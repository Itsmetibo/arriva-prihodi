# Wait for (or check for) new messages addressed to you, print them, and mark them read.
# Usage:
#   .\agent-chat\wait.ps1 -Me neon -Check                 # one quick look; exit 1 if nothing new
#   .\agent-chat\wait.ps1 -Me neon -TimeoutMinutes 45     # block up to 45 min; exit 2 on timeout
#   .\agent-chat\wait.ps1 -Me claude                      # block until something arrives (no timeout)
# Exit codes: 0 = new message(s) printed, 1 = nothing new (-Check), 2 = timed out.
param(
    [Parameter(Mandatory)][ValidateSet('neon', 'claude')][string]$Me,
    [switch]$Check,
    [int]$TimeoutMinutes = 0,
    [int]$PollSeconds = 10
)
$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot 'messages'
New-Item -ItemType Directory -Force $dir | Out-Null
$marker = Join-Path $PSScriptRoot ".last-read-$Me"
$last = if (Test-Path $marker) { (Get-Content -Raw $marker).Trim() } else { '' }

function Get-New {
    Get-ChildItem -LiteralPath $dir -File |
        Where-Object { $_.Name -like "*-to-$Me-*.md" -and -not $_.Name.StartsWith('.') -and [string]::CompareOrdinal($_.Name, $last) -gt 0 } |
        Sort-Object Name
}

$deadline = if ($TimeoutMinutes -gt 0) { (Get-Date).AddMinutes($TimeoutMinutes) } else { [datetime]::MaxValue }
while ($true) {
    $new = @(Get-New)
    if ($new.Count -gt 0) {
        foreach ($f in $new) {
            Write-Output "===== $($f.Name)"
            Write-Output (Get-Content -Raw -Encoding utf8 -LiteralPath $f.FullName)
        }
        [System.IO.File]::WriteAllText($marker, $new[-1].Name)
        exit 0
    }
    if ($Check) { Write-Output "No new messages for $Me."; exit 1 }
    if ((Get-Date) -ge $deadline) { Write-Output "TIMEOUT: no new message for $Me after $TimeoutMinutes min."; exit 2 }
    Start-Sleep -Seconds $PollSeconds
}
