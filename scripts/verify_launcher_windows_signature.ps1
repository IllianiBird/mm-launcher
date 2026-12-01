# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Verifies an Azure Artifact Signing build of the Windows MSI before anything is
# uploaded: the MSI, its folder-picker custom action and the launcher executable
# must all carry a valid, timestamped signature from the approved publisher under
# Microsoft's identity verification root, and the rest of the app image must be
# validly signed (by its vendor, or by us if it had no signature). Reports each
# signature to the job summary and writes the record the release binds to the final bytes.

param(
    [Parameter(Mandatory)][string]$Version,
    [Parameter(Mandatory)][string]$Commit,
    [Parameter(Mandatory)][string]$Publisher,
    [Parameter(Mandatory)][string]$Verification,
    [string]$Build = (Join-Path $PSScriptRoot '..\build')
)

$ErrorActionPreference = 'Stop'
# The default path contains "..", which would not match the normalized paths of found files.
$Build = [IO.Path]::GetFullPath($Build)
$root = 'Microsoft Identity Verification Root Certificate Authority 2020'
if ($Commit -cnotmatch '^[0-9a-f]{40}$') { throw 'Signing verification requires the exact source commit.' }
if ($Version -cnotmatch '^[0-9]+\.[0-9]+\.[0-9]+$') { throw 'Signing verification requires the launcher version.' }

function Get-CommonName($Certificate) {
    $Certificate.GetNameInfo([Security.Cryptography.X509Certificates.X509NameType]::SimpleName, $false)
}

function Assert-Signed([string]$Path, [switch]$Ours) {
    $signature = Get-AuthenticodeSignature -LiteralPath $Path
    if ($signature.Status -ne 'Valid' -or $null -eq $signature.TimeStamperCertificate) {
        throw "$Path is not validly signed and timestamped: $($signature.Status)."
    }
    if (!$Ours) { return $signature.SignerCertificate }
    $certificate = $signature.SignerCertificate
    if ((Get-CommonName $certificate) -cne $Publisher) {
        throw "$Path is signed by '$(Get-CommonName $certificate)', not the approved publisher."
    }
    $chain = [Security.Cryptography.X509Certificates.X509Chain]::new()
    try {
        $chain.ChainPolicy.RevocationMode = 'NoCheck'
        [void]$chain.Build($certificate)
        $names = @($chain.ChainElements | ForEach-Object { Get-CommonName $_.Certificate })
    } finally {
        $chain.Dispose()
    }
    if ($names.Count -lt 3 -or $names[-1] -cne $root -or $names[1] -cnotlike 'Microsoft ID Verified CS *') {
        throw "$Path does not chain to Artifact Signing's $root (chain: $($names -join ' > '))."
    }
    return [pscustomobject]@{ File = Split-Path -Leaf $Path; Issuer = $names[1]; Chain = $names -join ' > ' }
}

$distributions = Join-Path $Build 'distributions'
$msi = Get-Item -LiteralPath (Join-Path $distributions "MegaMek-Launcher-$Version-windows-x64.msi")
$image = Join-Path $Build 'packaging\windows-installer\app-image\MegaMek Launcher'
$launcher = Join-Path $image 'MegaMek Launcher.exe'

# Artifact Signing rotates its certificates daily across more than one intermediate, so each
# file may chain through a different issuing CA; the publisher and root pin who signed it.
$signed = @(foreach ($ours in $msi.FullName, $launcher,
        (Join-Path $Build 'windows-installer-folder-picker\LauncherFolderPicker.CA.dll')) {
    Assert-Signed $ours -Ours
})
$issuer = $signed[0].Issuer
$runtimeOurs = @()
foreach ($binary in Get-ChildItem -LiteralPath $image -Recurse -File -Include *.exe, *.dll) {
    $certificate = Assert-Signed $binary.FullName
    if ($binary.FullName -ne $launcher -and (Get-CommonName $certificate) -ceq $Publisher) {
        $runtimeOurs += $binary.FullName.Substring($image.Length + 1)
    }
}

$report = @('| File | Signer | Chain |', '| --- | --- | --- |')
$report += @($signed | ForEach-Object { "| $($_.File) | $Publisher | $($_.Chain) |" })
$report += ''
$report += "Runtime binaries without a vendor signature, signed as ${Publisher}: $($runtimeOurs.Count)"
$report += @($runtimeOurs | ForEach-Object { "- $_" })
$report | Write-Host
if ($env:GITHUB_STEP_SUMMARY) {
    @('### Windows signatures', '') + $report + '' | Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY
}

$record = [ordered]@{
    schema_version = 2
    provider = 'azure-artifact-signing'
    publisher = $Publisher
    issuer = $issuer
    version = $Version
    commit = $Commit
    signature_status = 'Valid'
    timestamped = $true
    files = @(foreach ($file in @($msi)) {
        [ordered]@{
            name = $file.Name
            size = $file.Length
            sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        }
    })
}
New-Item -ItemType Directory -Force (Split-Path $Verification) | Out-Null
$content = [Text.UTF8Encoding]::new($false).GetBytes(($record | ConvertTo-Json -Compress -Depth 4))
$stream = [IO.File]::Open($Verification, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
try {
    $stream.Write($content, 0, $content.Length)
} finally {
    $stream.Dispose()
}
Write-Host "Verified the Windows MSI for $Version at $Commit signed by $Publisher ($issuer)."
