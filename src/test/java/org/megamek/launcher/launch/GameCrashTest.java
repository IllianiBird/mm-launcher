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

package org.megamek.launcher.launch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameCrashTest {
    /** Exit code -1073740771, the window-callback crash from MegaMek/mekhq#11378. */
    private static final int WINDOW_CALLBACK = 0xC000041D;

    @TempDir Path temp;
    private Path root;
    private String tag;

    @BeforeEach
    void folders() throws IOException {
        root = Files.createDirectories(temp.resolve("install"));
        tag = GameCrash.newLaunchTag();
    }

    @Test
    void crashLogTheLaunchNamedIsACrash() throws IOException {
        Path log = Files.writeString(GameCrash.crashLogFile(root, tag), "# A fatal error\n");
        GameCrash crash = GameCrash.detect(root, tag, 1);
        assertEquals(log, crash.crashLog());
        assertEquals("1", crash.exitCodeText());
        assertNull(crash.meaning(), "exit code 1 is not a Windows status");
    }

    @Test
    void eachLaunchHasItsOwnCrashLogInTheInstallationFolder() {
        String other = GameCrash.newLaunchTag();
        assertNotEquals(tag, other);
        Path log = GameCrash.crashLogFile(root, tag);
        assertEquals(root, log.getParent());
        assertNotEquals(log, GameCrash.crashLogFile(root, other));
        assertThrows(IllegalArgumentException.class,
                () -> GameCrash.crashLogFile(root, "../elsewhere"));
    }

    @Test
    void crashLogsOfOtherLaunchesAndOtherJavaProgramsAreIgnored() throws IOException {
        Files.writeString(GameCrash.crashLogFile(root, GameCrash.newLaunchTag()), "other copy\n");
        Files.writeString(root.resolve("hs_err_pid22568.log"), "another Java program\n");
        assertNull(GameCrash.detect(root, tag, 1),
                "only this launch's own crash log turns an ordinary error into a crash");
    }

    @Test
    void crashLogThatIsNotAFileDoesNotCount() throws IOException {
        Files.createDirectories(GameCrash.crashLogFile(root, tag));
        assertNull(GameCrash.detect(root, tag, 1));
    }

    @Test
    void launchWithoutATagIsACrashOnlyByItsWindowsStatus() {
        assertNull(GameCrash.detect(root, null, 1));
        assertNull(GameCrash.detect(root, null, WINDOW_CALLBACK).crashLog());
    }

    @Test
    void windowsCrashStatusWithoutACrashLogIsStillACrash() {
        GameCrash crash = GameCrash.detect(root, tag, WINDOW_CALLBACK);
        assertNull(crash.crashLog());
        assertEquals(-1073740771, crash.exitCode());
        assertEquals("0xC000041D", crash.exitCodeText());
        assertEquals(GameCrash.Meaning.WINDOW_CALLBACK, crash.meaning());
    }

    @Test
    void ordinaryErrorExitsAreNotCrashes() {
        assertNull(GameCrash.detect(root, tag, 0));
        assertNull(GameCrash.detect(root, tag, 1),
                "exit code 1 without a crash log can come from a bad launch option");
        assertNull(GameCrash.detect(root, tag, -1), "-1 comes from a forced end");
        assertNull(GameCrash.detect(root, tag, 134));
    }

    @Test
    void logsFoldersAreTheOnesTheGameWroteTo() throws IOException {
        assertEquals(List.of(), GameCrash.detect(root, tag, WINDOW_CALLBACK).logsFolders(),
                "a game that crashed before logging has no logs folder to point to");

        Path dataLogs = Files.createDirectories(root.resolve("data").resolve("logs"));
        assertEquals(List.of(dataLogs), GameCrash.detect(root, tag, WINDOW_CALLBACK).logsFolders());

        Path logs = Files.createDirectories(root.resolve("logs"));
        assertEquals(List.of(logs, dataLogs),
                GameCrash.detect(root, tag, WINDOW_CALLBACK).logsFolders());
    }

    @Test
    void missingInstallationFolderIsCheckedWithoutFailing() {
        Path absent = temp.resolve("absent");
        assertNull(GameCrash.detect(absent, tag, 1));
        assertEquals(List.of(), GameCrash.detect(absent, tag, WINDOW_CALLBACK).logsFolders());
    }

    @Test
    void errorFileArgumentKeepsPercentSignsInThePathLiteral() {
        Path log = temp.resolve("100% games").resolve("hs_err.log");
        assertEquals("-XX:ErrorFile=" + log.toString().replace("%", "%%"),
                GameCrash.errorFileArgument(log));
        assertTrue(GameCrash.namesErrorFile(List.of("java", "-XX:ErrorFile=mine.log")));
        assertFalse(GameCrash.namesErrorFile(List.of("java", "-Xmx1g")));
    }

    @Test
    void windowsCrashStatusesAreTheErrorSeverityCodes() {
        assertTrue(GameCrash.isWindowsCrashStatus(0xC0000005));
        assertTrue(GameCrash.isWindowsCrashStatus(WINDOW_CALLBACK));
        assertFalse(GameCrash.isWindowsCrashStatus(1));
        assertFalse(GameCrash.isWindowsCrashStatus(-1));
        assertFalse(GameCrash.isWindowsCrashStatus(0x80000003));
        assertFalse(GameCrash.isWindowsCrashStatus(0xE06D7363));
    }

    @Test
    void knownWindowsStatusesHavePlainMeanings() {
        assertEquals(GameCrash.Meaning.ACCESS_VIOLATION, meaning(0xC0000005));
        assertEquals(GameCrash.Meaning.STACK_OVERFLOW, meaning(0xC00000FD));
        assertEquals(GameCrash.Meaning.SECURITY_CHECK, meaning(0xC0000409));
        assertEquals(GameCrash.Meaning.HEAP_CORRUPTION, meaning(0xC0000374));
        assertEquals(GameCrash.Meaning.ILLEGAL_INSTRUCTION, meaning(0xC000001D));
        assertEquals(GameCrash.Meaning.OUT_OF_MEMORY, meaning(0xC0000017));
        assertEquals(GameCrash.Meaning.OUT_OF_MEMORY, meaning(0xC000012D));
        assertEquals(GameCrash.Meaning.OTHER, meaning(0xC0000135));
        assertEquals("0xC0000005", new GameCrash(0xC0000005, null, List.of()).exitCodeText());
    }

    private static GameCrash.Meaning meaning(int exitCode) {
        return new GameCrash(exitCode, null, List.of()).meaning();
    }
}