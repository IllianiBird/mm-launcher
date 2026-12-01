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

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Detects the Flatpak build, which Flatpak itself installs and isolates. */
public final class FlatpakSandbox {
    /** The Flathub app, which players update through Flathub rather than from a release page. */
    public static final String FLATHUB_ID = "org.megamek.MegaMek";

    private FlatpakSandbox() {
    }

    public static boolean flathub() {
        return flathub(System.getenv("FLATPAK_ID"));
    }

    static boolean flathub(String applicationId) {
        return FLATHUB_ID.equals(applicationId);
    }

    public static boolean active() {
        return active(System.getenv("FLATPAK_ID"), Path.of("/.flatpak-info"));
    }

    static boolean active(String applicationId, Path information) {
        return applicationId != null && !applicationId.isBlank()
                || Files.isRegularFile(information, LinkOption.NOFOLLOW_LINKS);
    }
}
