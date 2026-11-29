/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 *
 * This file is part of MegaMek Launcher.
 *
 * MegaMek Launcher is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License (GPL),
 * version 3 or (at your option) any later version,
 * as published by the Free Software Foundation.
 *
 * MegaMek Launcher is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty
 * of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * A copy of the GPL should have been included with this project;
 * if not, see <https://www.gnu.org/licenses/>.
 *
 * NOTICE: The MegaMek organization is a non-profit group of volunteers
 * creating free software for the BattleTech community.
 *
 * MechWarrior, BattleMech, `Mech and AeroTech are registered trademarks
 * of The Topps Company, Inc. All Rights Reserved.
 *
 * Catalyst Game Labs and the Catalyst Game Labs logo are trademarks of
 * InMediaRes Productions, LLC.
 *
 * MechWarrior Copyright Microsoft Corporation. MegaMek was created under
 * Microsoft's "Game Content Usage Rules"
 * <https://www.xbox.com/en-US/developers/rules> and it is not endorsed by or
 * affiliated with Microsoft.
 */

package org.megamek.launcher.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.megamek.launcher.registry.InstallationRecord;
import org.megamek.launcher.registry.RegistryData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackageStagingLocationTest {
    // The launcher's metadata folder is on one drive; every other folder is on another.
    private static final PackageStagingLocation.DriveComparison OTHER_DRIVE =
            (a, b) -> !a.endsWith("metadata") && !b.endsWith("metadata");

    @TempDir
    Path temp;

    @Test
    void copyOnAnotherDriveStagesBesideItself() throws IOException {
        Path games = Files.createDirectory(temp.toRealPath().resolve("games"));
        Path root = Files.createDirectory(games.resolve("MekHQ"));
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(games, PackageStagingLocation.parentFor(root, fallback,
                registry(root), OTHER_DRIVE));
    }

    @Test
    void copyThatIsItsOwnVolumeKeepsTheLauncherLocation() throws IOException {
        Path games = Files.createDirectory(temp.toRealPath().resolve("games"));
        Path root = Files.createDirectory(games.resolve("MekHQ"));
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(fallback, PackageStagingLocation.parentFor(root, fallback, registry(root),
                (a, b) -> false));
    }

    @Test
    void copyOnTheLauncherDriveKeepsTheLauncherLocation() throws IOException {
        Path root = Files.createDirectory(temp.toRealPath().resolve("MekHQ"));
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(fallback, PackageStagingLocation.parentFor(root, fallback, registry(root)));
    }

    @Test
    void parentInsideAnotherCopyKeepsTheLauncherLocation() throws IOException {
        Path outer = Files.createDirectory(temp.toRealPath().resolve("outer"));
        Path root = Files.createDirectory(outer.resolve("MekHQ"));
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(fallback, PackageStagingLocation.parentFor(root, fallback,
                registry(root, outer), OTHER_DRIVE));
    }

    @Test
    void missingParentKeepsTheLauncherLocation() throws IOException {
        Path root = temp.toRealPath().resolve("gone").resolve("MekHQ");
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(fallback, PackageStagingLocation.parentFor(root, fallback,
                registry(root), OTHER_DRIVE));
    }

    @Test
    void unreadableDriveKeepsTheLauncherLocation() throws IOException {
        Path root = Files.createDirectory(temp.toRealPath().resolve("MekHQ"));
        Path fallback = Files.createDirectory(temp.toRealPath().resolve("metadata"));

        assertEquals(fallback, PackageStagingLocation.parentFor(root, fallback, registry(root),
                (a, b) -> {
                    throw new IOException("drive unavailable");
                }));
    }

    private static RegistryData registry(Path... roots) {
        List<InstallationRecord> records = java.util.Arrays.stream(roots)
                .map(root -> new InstallationRecord(java.util.UUID.randomUUID().toString(),
                        root.getFileName().toString(), root.toString(), "0.50.0", List.of(),
                        null, false, "2026-01-01T00:00:00Z"))
                .toList();
        return new RegistryData(3, null, records);
    }
}
