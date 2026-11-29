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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NotEnoughSpaceExceptionTest {
    @Test
    void shortfallIsWhatMustBeFreed() {
        assertEquals(700, new NotEnoughSpaceException(Path.of("games"), 1_000, 300).shortfall());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void namesTheWindowsDriveOrShare() {
        assertEquals("D:", new NotEnoughSpaceException(Path.of("D:\\Games"), 2, 1).location());
        assertEquals("\\\\nas\\games", new NotEnoughSpaceException(
                Path.of("\\\\nas\\games\\MegaMek"), 2, 1).location());
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void namesTheFolderWhereThereIsNoDrive() {
        assertEquals("/home/player/games", new NotEnoughSpaceException(
                Path.of("/home/player/games"), 2, 1).location());
    }
}
