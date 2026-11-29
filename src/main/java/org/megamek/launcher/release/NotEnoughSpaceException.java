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

package org.megamek.launcher.release;

import java.io.IOException;
import java.nio.file.Path;

/** A package was not downloaded because the drive it would be unpacked on is too full. */
public final class NotEnoughSpaceException extends IOException {
    private final String location;
    private final long shortfall;

    public NotEnoughSpaceException(Path folder, long required, long available) {
        super("not enough disk space at " + folder + ": " + required + " bytes needed, "
                + available + " available");
        this.location = location(folder);
        this.shortfall = required - available;
    }

    /** The drive, such as {@code D:}, or the folder where there is no drive letter. */
    public String location() {
        return location;
    }

    /** How many more bytes must be freed. */
    public long shortfall() {
        return shortfall;
    }

    private static String location(Path folder) {
        Path root = folder.getRoot();
        String text = root == null ? "" : root.toString();
        if (text.isEmpty() || text.equals("/")) return folder.toString();
        return text.endsWith("\\") || text.endsWith("/")
                ? text.substring(0, text.length() - 1) : text;
    }
}
