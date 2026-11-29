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

package org.megamek.launcher.gui;

import org.junit.jupiter.api.Test;
import org.megamek.launcher.launch.GameCrash;
import org.megamek.launcher.release.OfficialRepository;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameCrashMessageTest {
    private static final Path ROOT = Path.of("games", "MekHQ-0.51.01");
    private static final Path CRASH_LOG = ROOT.resolve("hs_err_launch_0.log");
    private static final Path LOGS = ROOT.resolve("logs");

    @Test
    void crashWithALogNamesItTheLogsFolderAndTheGamesForm() {
        String details = LauncherFrame.gameCrashDetails("MekHQ",
                new GameCrash(1, CRASH_LOG, List.of(LOGS))).english();

        assertTrue(details.startsWith("Java crashed inside MekHQ, so it closed. This is a problem "
                + "in the game or on this computer, not in the launcher."), details);
        assertTrue(details.contains("Exit code: 1\n"), details);
        assertTrue(details.contains("Crash log: " + CRASH_LOG + "\nGame logs folder: " + LOGS),
                details);
        assertTrue(details.endsWith("open the MekHQ bug report form, and attach the crash log and "
                + "the files in the game logs folder."), details);
    }

    @Test
    void windowsCrashStatusIsShownInHexWithItsMeaning() {
        String details = LauncherFrame.gameCrashDetails("MegaMek",
                new GameCrash(-1073740771, null, List.of(LOGS))).english();

        assertTrue(details.contains("Exit code: 0xC000041D, a crash in a window callback, often "
                + "caused by a graphics driver or by overlay software"), details);
        assertFalse(details.contains("-1073740771"), details);
        assertTrue(details.contains("Java left no crash log."), details);
        assertTrue(details.endsWith("attach the files in the game logs folder."), details);
        assertFalse(details.contains("attach the crash log"), details);
    }

    @Test
    void onlyTheFilesThatExistAreAskedFor() {
        String both = LauncherFrame.gameCrashDetails("MekHQ", new GameCrash(1, CRASH_LOG,
                List.of(LOGS, ROOT.resolve("data").resolve("logs")))).english();
        assertTrue(both.contains("Game logs folder: " + LOGS + "\nGame logs folder: "
                + ROOT.resolve("data").resolve("logs")), both);

        String logOnly = LauncherFrame.gameCrashDetails("MekHQ",
                new GameCrash(1, CRASH_LOG, List.of())).english();
        assertFalse(logOnly.contains("Game logs folder"), logOnly);
        assertTrue(logOnly.endsWith("open the MekHQ bug report form, and attach the crash log."),
                logOnly);

        String neither = LauncherFrame.gameCrashDetails("MekHQ",
                new GameCrash(0xC0000005, null, List.of())).english();
        assertTrue(neither.endsWith("use Report this problem to open the MekHQ bug report form."),
                neither);
    }

    @Test
    void summaryForTheGamesFormNamesTheCrashLogWithoutItsFolder() {
        String summary = LauncherFrame.gameCrashSummary("MekHQ",
                new GameCrash(0xC0000005, CRASH_LOG, List.of(LOGS)));

        assertEquals("Java crashed inside MekHQ, so it closed.\n"
                + "Exit code: 0xC0000005, an invalid memory access in native code, such as Java "
                + "itself or a graphics driver.\n"
                + "Crash log: hs_err_launch_0.log", summary);
    }

    @Test
    void everyGameHasAnIssueTracker() {
        assertEquals(OfficialRepository.MEKHQ, OfficialRepository.forProduct("mekhq"));
        assertEquals(OfficialRepository.MEGAMEK, OfficialRepository.forProduct("megamek"));
        assertEquals(OfficialRepository.LAB, OfficialRepository.forProduct("lab"));
        assertNull(OfficialRepository.forProduct("launcher"));
    }
}