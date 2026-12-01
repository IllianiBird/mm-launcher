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

// Resolves every plugin and dependency from offline-repository/, which the Flathub manifest
// fills from flathub/gradle-sources.json before the sandboxed build starts:
//   gradle --offline -I flathub/offline.init.gradle.kts stageFlathub

beforeSettings {
    val offlineRepository = rootDir.resolve("offline-repository")
    check(offlineRepository.isDirectory) {
        "$offlineRepository does not exist; download flathub/gradle-sources.json into it first."
    }
    pluginManagement.repositories {
        clear()
        maven { url = offlineRepository.toURI() }
    }
    dependencyResolutionManagement {
        // The build's own mavenCentral() is ignored in favour of the offline repository.
        repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
        repositories {
            maven { url = offlineRepository.toURI() }
        }
    }
}
