<#
.SYNOPSIS
Creates the Arriva Prihodi Android release signing keystore outside the repository and writes gitignored keystore.properties.

.DESCRIPTION
Generates an RSA-4096 signing key (alias "odhod", validity 10,000 days) at %USERPROFILE%\.odhod\release.jks.
Prompts interactively for the keystore password using Read-Host -AsSecureString; no password is ever
logged, echoed, passed on the command line, or committed to Git.
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path $env:USERPROFILE ".odhod\release.jks"),
    [string]$Alias = "odhod",
    [int]$ValidityDays = 10000,
    [string]$DName = "CN=Odhod, O=Odhod, C=SI"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$propsPath = Join-Path $repoRoot "keystore.properties"

if (Test-Path -LiteralPath $KeystorePath) {
    throw "Keystore already exists at '$KeystorePath'. Refusing to overwrite an existing release signing key."
}

function Find-Keytool {
    $candidates = @()
    if ($env:JAVA_HOME) {
        $candidates += (Join-Path $env:JAVA_HOME "bin\keytool.exe")
    }
    $candidates += "C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot\bin\keytool.exe"
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) {
            return $candidate
        }
    }
    $cmd = Get-Command keytool -ErrorAction SilentlyContinue
    if ($cmd) {
        return $cmd.Source
    }
    throw "Could not locate keytool.exe. Ensure JDK 21 is installed or JAVA_HOME is set."
}

function ConvertFrom-SecureStringPlain {
    param([Parameter(Mandatory)][System.Security.SecureString]$Secure)
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try {
        return [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    } finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

function Escape-JavaPropertyValue {
    param([Parameter(Mandatory)][string]$Value)
    $escaped = $Value.Replace("\", "\\").Replace("`t", "\t").Replace("`r", "").Replace("`n", "")
    # Java Properties.load strips unescaped leading spaces/tabs from property values.
    $escaped = [regex]::Replace($escaped, '^ +', { param($m) ('\ ' * $m.Value.Length) })
    return $escaped
}

$keytool = Find-Keytool
$keystoreDir = Split-Path -Parent $KeystorePath
if (-not (Test-Path -LiteralPath $keystoreDir)) {
    New-Item -ItemType Directory -Path $keystoreDir -Force | Out-Null
}

Write-Host "Creating Arriva Prihodi release keystore at: $KeystorePath"
Write-Host "Algorithm: RSA 4096 | Alias: $Alias | Validity: $ValidityDays days"
Write-Host "Choose a strong password (at least 6 characters). Store it safely in a password manager."

$sec1 = Read-Host -Prompt "Enter new keystore password" -AsSecureString
$sec2 = Read-Host -Prompt "Confirm keystore password" -AsSecureString

$pass1 = $null
$pass2 = $null
try {
    $pass1 = ConvertFrom-SecureStringPlain -Secure $sec1
    $pass2 = ConvertFrom-SecureStringPlain -Secure $sec2

    if ($pass1.Length -lt 6) {
        throw "Keystore password must be at least 6 characters."
    }
    if ($pass1 -cne $pass2) {
        throw "Passwords do not match. Aborting."
    }
    # keytool's PKCS12 keystores reject non-ASCII passwords ("Password is not ASCII"), so fail early
    # with a clear message instead of a keytool stack trace.
    if ($pass1 -cmatch '[^\x20-\x7E]') {
        throw "Use only plain ASCII characters in the password (a-z, A-Z, 0-9, spaces and punctuation; no accented letters or tabs). keytool cannot use other characters."
    }

    # Pass password via child environment variable so it never appears in process arguments.
    $env:ODHOD_KS_PASS = $pass1
    & $keytool `
        -genkeypair `
        -keystore $KeystorePath `
        -alias $Alias `
        -keyalg RSA `
        -keysize 4096 `
        -validity $ValidityDays `
        -dname $DName `
        -storepass:env ODHOD_KS_PASS `
        -keypass:env ODHOD_KS_PASS

    if ($LASTEXITCODE -ne 0) {
        throw "keytool exited with code $LASTEXITCODE."
    }

    $normalizedStorePath = $KeystorePath.Replace("\", "/")
    $escapedPass = Escape-JavaPropertyValue -Value $pass1
    $propsLines = @(
        "# Local release signing configuration (gitignored - NEVER commit or share)"
        "storeFile=$normalizedStorePath"
        "storePassword=$escapedPass"
        "keyAlias=$Alias"
        "keyPassword=$escapedPass"
    )
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllLines($propsPath, $propsLines, $utf8NoBom)
} finally {
    Remove-Item Env:ODHOD_KS_PASS -ErrorAction SilentlyContinue
    $pass1 = $null
    $pass2 = $null
    if ($sec1) { $sec1.Dispose() }
    if ($sec2) { $sec2.Dispose() }
}

Write-Host ""
Write-Host "Release keystore created successfully:"
Write-Host "  Keystore: $KeystorePath"
Write-Host "  Properties (gitignored): $propsPath"
Write-Host ""
Write-Host "IMPORTANT: Back up '$KeystorePath' securely outside this repo. Losing it prevents updating installed copies."
Write-Host "Next steps:"
Write-Host "  1. .\gradlew.bat :app:packageReleaseApk"
Write-Host "  2. Verify with apksigner: & `"`$env:LOCALAPPDATA\Android\Sdk\build-tools\36.1.0\apksigner.bat`" verify --verbose --print-certs app\build\outputs\apk\release\ArrivaPrihodi-v1.3.0.apk"
