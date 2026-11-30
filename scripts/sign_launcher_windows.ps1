# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Signs Windows launcher files with Azure Artifact Signing and RFC 3161
# timestamps them. Authentication comes only from the current Azure CLI session
# (azure/login in CI, or `az login` locally). The account comes from
# AZURE_SIGNING_ENDPOINT, AZURE_SIGNING_ACCOUNT and AZURE_SIGNING_PROFILE, so
# swapping certificates never needs a code change. Tools come from
# scripts/install_windows_signing.ps1.

# Gradle passes the files positionally, so only Path may take positional values.
[CmdletBinding(PositionalBinding = $false)]
param(
    # Sign only files with no signature at all, leaving vendor-signed runtime files untouched.
    [switch]$UnsignedOnly,
    [string]$Tools,
    [Parameter(Mandatory = $true, ValueFromRemainingArguments = $true)][string[]]$Path
)

$ErrorActionPreference = 'Stop'
# Windows PowerShell leaves $PSScriptRoot empty in param defaults.
if (-not $Tools) { $Tools = Join-Path $PSScriptRoot '..\.tools\windows-signing' }
$Tools = [IO.Path]::GetFullPath($Tools)
$signtool = Join-Path $Tools 'signtool\signtool.exe'
$dlib = Join-Path $Tools 'dlib\Azure.CodeSigning.Dlib.dll'
foreach ($tool in $signtool, $dlib) {
    if (!(Test-Path -LiteralPath $tool -PathType Leaf)) {
        throw "Signing tool $tool is missing. Run scripts/install_windows_signing.ps1 first."
    }
}

$settings = [ordered]@{}
foreach ($name in 'AZURE_SIGNING_ENDPOINT', 'AZURE_SIGNING_ACCOUNT', 'AZURE_SIGNING_PROFILE') {
    $value = [Environment]::GetEnvironmentVariable($name)
    if ([string]::IsNullOrWhiteSpace($value)) { throw "$name must be set to sign Windows launcher files." }
    $settings[$name] = $value.Trim()
}
if ($settings.AZURE_SIGNING_ENDPOINT -notmatch '^https://[a-z0-9]+\.codesigning\.azure\.net/?$') {
    throw 'AZURE_SIGNING_ENDPOINT must be a regional https://<region>.codesigning.azure.net endpoint.'
}

$files = @()
$skipped = 0
foreach ($item in $Path) {
    $file = (Resolve-Path -LiteralPath $item).ProviderPath
    if ($UnsignedOnly -and (Get-AuthenticodeSignature -LiteralPath $file).Status -ne 'NotSigned') {
        $skipped++
        continue
    }
    $files += $file
}
if ($UnsignedOnly) {
    Write-Host "Signing $($files.Count) unsigned file(s); left $skipped already-signed file(s) untouched."
}
if ($files.Count -eq 0) {
    exit 0
}

$metadata = Join-Path ([IO.Path]::GetTempPath()) "mm-launcher-signing-$PID.json"
$json = [ordered]@{
    Endpoint = $settings.AZURE_SIGNING_ENDPOINT
    CodeSigningAccountName = $settings.AZURE_SIGNING_ACCOUNT
    CertificateProfileName = $settings.AZURE_SIGNING_PROFILE
    ExcludeCredentials = @(
        'ManagedIdentityCredential', 'WorkloadIdentityCredential', 'SharedTokenCacheCredential',
        'VisualStudioCredential', 'VisualStudioCodeCredential', 'AzurePowerShellCredential',
        'AzureDeveloperCliCredential', 'InteractiveBrowserCredential'
    )
} | ConvertTo-Json
[IO.File]::WriteAllText($metadata, $json, [Text.UTF8Encoding]::new($false))
try {
    & $signtool sign /v /fd SHA256 /tr 'http://timestamp.acs.microsoft.com' /td SHA256 `
        /dlib $dlib /dmdf $metadata $files
    if ($LASTEXITCODE -ne 0) { throw "signtool failed with exit code $LASTEXITCODE." }
} finally {
    Remove-Item -LiteralPath $metadata -Force -ErrorAction SilentlyContinue
}

foreach ($file in $files) {
    $signature = Get-AuthenticodeSignature -LiteralPath $file
    if ($signature.Status -ne 'Valid' -or $null -eq $signature.TimeStamperCertificate) {
        throw "$file is not validly signed and timestamped after signing: $($signature.Status)."
    }
    Write-Host "Signed $file ($($signature.SignerCertificate.Subject))"
}
