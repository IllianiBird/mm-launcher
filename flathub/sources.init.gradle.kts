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

// Regenerates flathub/gradle-sources.json, the Maven artifacts that the Flathub manifest
// downloads before its offline build. Run after changing a plugin or dependency:
//   ./gradlew -I flathub/sources.init.gradle.kts flatpakGradleGenerator --no-configuration-cache

initscript {
    repositories {
        gradlePluginPortal()
    }
    dependencies {
        classpath(
            "io.github.jwharm.flatpak-gradle-generator:" +
                "io.github.jwharm.flatpak-gradle-generator.gradle.plugin:1.9.0"
        )
    }
}

rootProject {
    apply<io.github.jwharm.flatpakgradlegenerator.FlatpakGradleGeneratorPlugin>()
    tasks.named<io.github.jwharm.flatpakgradlegenerator.FlatpakGradleGeneratorTask>(
        "flatpakGradleGenerator"
    ) {
        outputFile.set(rootProject.file("flathub/gradle-sources.json"))
        downloadDirectory.set("offline-repository")
        // Only the configurations that stageFlathub resolves; tests and the Windows
        // launch4j tooling never run in the Flathub build.
        includeConfigurations.set(listOf("compileClasspath", "runtimeClasspath", "classpath"))
    }
}
