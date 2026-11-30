# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Installs the pinned signing tools for Azure Artifact Signing into
# .tools/windows-signing: signtool.exe (with the SIP DLLs it loads for MSI and
# PE files) from the Windows SDK Build Tools, and the Artifact Signing client
# library that signtool loads with /dlib. Both come from nuget.org and are
# verified against the SHA-256 pins below before extraction. The client needs
# a .NET 10 runtime (CI installs it with actions/setup-dotnet); nothing is
# installed globally.

param([string]$Destination = (Join-Path $PSScriptRoot '..\.tools\windows-signing'))

$ErrorActionPreference = 'Stop'
$packages = @(
    # Microsoft requires signtool 10.0.22621.755 or later for the client library.
    @{ Id = 'microsoft.windows.sdk.buildtools'; Version = '10.0.28000.2957'
       Sha256 = 'b7163fc6f636172726d0985963e4f7f11c41afe1c7fdfe78f8051877360ed696'
       Entries = 'bin/10.0.28000.0/x64/'; Target = 'signtool' },
    @{ Id = 'microsoft.artifactsigning.client'; Version = '1.0.151'
       Sha256 = '35375a4bc4e1102da729fc3d8d9925f774c3baae6b8b7ff6398d948ca9ab0d8a'
       Entries = 'bin/x64/'; Target = 'dlib' }
)

Add-Type -AssemblyName System.IO.Compression.FileSystem
$Destination = [IO.Path]::GetFullPath($Destination)
if (Test-Path -LiteralPath $Destination) {
    Remove-Item -LiteralPath $Destination -Recurse -Force
}
New-Item -ItemType Directory -Force $Destination | Out-Null
$download = Join-Path ([IO.Path]::GetTempPath()) 'mm-launcher-windows-signing'
New-Item -ItemType Directory -Force $download | Out-Null

foreach ($package in $packages) {
    $name = "$($package.Id).$($package.Version).nupkg"
    $file = Join-Path $download $name
    Invoke-WebRequest -Uri "https://api.nuget.org/v3-flatcontainer/$($package.Id)/$($package.Version)/$name" -OutFile $file
    $actual = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -cne $package.Sha256) { throw "Signing package SHA-256 mismatch for ${name}: $actual" }

    $root = Join-Path $Destination $package.Target
    $archive = [IO.Compression.ZipFile]::OpenRead($file)
    try {
        foreach ($entry in $archive.Entries) {
            if (!$entry.FullName.StartsWith($package.Entries) -or $entry.Name -eq '') { continue }
            $target = [IO.Path]::GetFullPath((Join-Path $root $entry.FullName.Substring($package.Entries.Length)))
            if (!$target.StartsWith($Destination + [IO.Path]::DirectorySeparatorChar)) {
                throw "Refusing to extract outside ${Destination}: $($entry.FullName)"
            }
            New-Item -ItemType Directory -Force (Split-Path $target) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
        }
    } finally {
        $archive.Dispose()
    }
}

foreach ($required in 'signtool\signtool.exe', 'signtool\msisip.dll', 'signtool\mssign32.dll',
        'dlib\Azure.CodeSigning.Dlib.dll') {
    if (!(Test-Path -LiteralPath (Join-Path $Destination $required))) {
        throw "Signing tools are incomplete after extraction: $required is missing."
    }
}
Write-Host "Windows signing tools installed in $Destination"
