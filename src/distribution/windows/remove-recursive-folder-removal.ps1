# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# jpackage adds a WiX RemoveFolderEx row that deletes INSTALLDIR recursively when the
# launcher is uninstalled, which an upgrade also does to the previous version. That
# removes everything a player put in the launcher's folder, including installed games.
# Windows Installer already removes the files it installed, so the recursive removal is
# dropped. Launchers up to 0.14.43 still carry it in their own cached uninstall; the
# DisableOldRecursiveRemoval custom action (ui.wxf) defuses it, and it must run before
# RemoveExistingProducts, so run this after schedule-upgrade-removal.ps1.
param([Parameter(Mandatory = $true)][string]$Msi)

$ErrorActionPreference = 'Stop'
$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.OpenDatabase($Msi, 1)
try {
    function Invoke-MsiStatement([string]$sql) {
        $view = $database.OpenView($sql)
        [void]$view.Execute($null)
        [void]$view.Close()
    }
    function Invoke-MsiQuery([string]$sql) {
        $view = $database.OpenView($sql)
        [void]$view.Execute($null)
        $rows = @()
        while ($record = $view.Fetch()) { $rows += , @($record.StringData(1), $record.IntegerData(2)) }
        [void]$view.Close()
        return , $rows
    }
    function Test-MsiTable([string]$table) {
        $view = $database.OpenView("SELECT ``Name`` FROM ``_Tables`` WHERE ``Name``='$table'")
        [void]$view.Execute($null)
        $found = $null -ne $view.Fetch()
        [void]$view.Close()
        return $found
    }
    function Get-ActionSequence([string]$action) {
        $rows = Invoke-MsiQuery "SELECT ``Action``, ``Sequence`` FROM ``InstallExecuteSequence`` WHERE ``Action``='$action'"
        if ($rows.Count -ne 1) { throw "InstallExecuteSequence has no single $action action." }
        return $rows[0][1]
    }

    $removed = 0
    if (Test-MsiTable 'WixRemoveFolderEx') {
        $removed = (Invoke-MsiQuery "SELECT ``WixRemoveFolderEx``, ``InstallMode`` FROM ``WixRemoveFolderEx``").Count
        Invoke-MsiStatement "DELETE FROM ``WixRemoveFolderEx``"
        $database.Commit()
        $left = (Invoke-MsiQuery "SELECT ``WixRemoveFolderEx``, ``InstallMode`` FROM ``WixRemoveFolderEx``").Count
        if ($left -ne 0) { throw "WixRemoveFolderEx still has $left rows." }
    }

    $disable = Get-ActionSequence 'DisableOldRecursiveRemoval'
    $removal = Get-ActionSequence 'RemoveExistingProducts'
    if ($disable -ge $removal) {
        throw "DisableOldRecursiveRemoval ($disable) must run before RemoveExistingProducts ($removal)."
    }
    # msidbCustomActionTypeContinue (0x40) would let the old uninstall run after a failure.
    $type = (Invoke-MsiQuery "SELECT ``Action``, ``Type`` FROM ``CustomAction`` WHERE ``Action``='DisableOldRecursiveRemoval'")
    if ($type.Count -ne 1 -or ($type[0][1] -band 0x40) -ne 0) {
        throw 'DisableOldRecursiveRemoval must stop setup when it fails.'
    }
    Write-Output ("Removed $removed recursive folder removal rows; DisableOldRecursiveRemoval runs at " +
        "$disable, before RemoveExistingProducts ($removal).")
} finally {
    [void][Runtime.InteropServices.Marshal]::ReleaseComObject($database)
}
