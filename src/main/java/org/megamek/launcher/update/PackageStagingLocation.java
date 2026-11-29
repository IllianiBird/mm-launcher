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

import org.megamek.launcher.registry.InstallationRecord;
import org.megamek.launcher.registry.RegistryData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Chooses where a package for an existing copy is downloaded and unpacked. A copy on another
 * drive than the launcher's data stages beside itself, as a fresh install does, so a small system
 * drive is not filled by a copy that lives elsewhere. Otherwise, or when the copy's parent folder
 * is unusable, the launcher's own location is kept.
 */
final class PackageStagingLocation {
    @FunctionalInterface
    interface DriveComparison {
        boolean sameDrive(Path first, Path second) throws IOException;
    }

    private PackageStagingLocation() {
    }

    static Path parentFor(Path root, Path fallback, RegistryData data) {
        return parentFor(root, fallback, data, PackageStagingLocation::sameDrive);
    }

    static Path parentFor(Path root, Path fallback, RegistryData data,
                          DriveComparison drives) {
        Path parent = root.toAbsolutePath().normalize().getParent();
        if (parent == null) return fallback;
        try {
            Path candidate = StrictPathSafety.requireDirectory(parent, "package staging parent");
            // A copy that is itself a mounted volume would otherwise stage on an unrelated drive.
            if (!drives.sameDrive(candidate, root) || drives.sameDrive(candidate, fallback)
                    || !Files.isWritable(candidate)) {
                return fallback;
            }
            for (InstallationRecord item : data.installations()) {
                Path other = Path.of(item.canonicalRoot()).toAbsolutePath().normalize();
                if (candidate.startsWith(other)) return fallback;
            }
            return candidate;
        } catch (IOException | RuntimeException unusable) {
            return fallback;
        }
    }

    private static boolean sameDrive(Path first, Path second) throws IOException {
        return Files.getFileStore(first).equals(Files.getFileStore(second));
    }
}
