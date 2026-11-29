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
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameCrashTest {
    private static final String MAIN = "mekhq.MekHQ";
    /** Exit code -1073740771, the window-callback crash from MegaMek/mekhq#11378. */
    private static final int WINDOW_CALLBACK = 0xC000041D;

    @TempDir Path temp;
    private Path root;
    private Path tempFolder;
    private Instant launchedAt;

    @BeforeEach
    void folders() throws IOException {
        root = Files.createDirectories(temp.resolve("install"));
        tempFolder = Files.createDirectories(temp.resolve("tmp"));
        launchedAt = Instant.now().minusSeconds(60);
    }

    @Test
    void crashLogInTheInstallationFolderIsACrash() throws IOException {
        Path log = crashLog(root, 22568, MAIN, launchedAt.plusSeconds(30));
        GameCrash crash = GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder);
        assertEquals(log, crash.crashLog());
        assertEquals(root.resolve("logs"), crash.logsFolder());
        assertEquals("1", crash.exitCodeText());
        assertNull(crash.meaning(), "exit code 1 is not a Windows status");
    }

    @Test
    void temporaryFolderIsSearchedOnlyWhenTheInstallationFolderHasNoCrashLog() throws IOException {
        Path inTemp = crashLog(tempFolder, 2, MAIN, launchedAt.plusSeconds(40));
        assertEquals(inTemp, GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder).crashLog());

        Path inRoot = crashLog(root, 1, MAIN, launchedAt.plusSeconds(10));
        assertEquals(inRoot, GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder).crashLog(),
                "the installation folder wins even over a newer log in the temporary folder");
    }

    @Test
    void newestOfSeveralCrashLogsIsChosen() throws IOException {
        crashLog(root, 1, MAIN, launchedAt.plusSeconds(10));
        Path newest = crashLog(root, 2, MAIN, launchedAt.plusSeconds(20));
        crashLog(root, 3, MAIN, launchedAt.plusSeconds(15));
        assertEquals(newest, GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder).crashLog());
    }

    @Test
    void crashLogsFromBeforeTheLaunchAreIgnored() throws IOException {
        crashLog(root, 1, MAIN, launchedAt.minusSeconds(3600));
        crashLog(tempFolder, 2, MAIN, launchedAt.minusSeconds(60));
        assertNull(GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder),
                "an old crash log must not turn an ordinary error into a crash");
    }

    @Test
    void crashLogsOfOtherJavaProgramsAreIgnored() throws IOException {
        crashLog(tempFolder, 1, "org.example.OtherApp --flag", launchedAt.plusSeconds(5));
        crashLog(tempFolder, 2, "mekhq.MekHQExtra", launchedAt.plusSeconds(6));
        assertNull(GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder));

        Path withArguments = crashLog(tempFolder, 3, MAIN + " --campaign x.cpnx",
                launchedAt.plusSeconds(4));
        assertEquals(withArguments,
                GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder).crashLog());
    }

    @Test
    void crashLogThatJavaStoppedWritingBeforeItsCommandStillCounts() throws IOException {
        Path log = root.resolve("hs_err_pid7.log");
        Files.writeString(log, "#\n# A fatal error has been detected by the Java Runtime Environment:\n");
        Files.setLastModifiedTime(log, FileTime.from(launchedAt.plusSeconds(1)));
        assertEquals(log, GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder).crashLog());
    }

    @Test
    void otherFilesAndFoldersAreNotCrashLogs() throws IOException {
        Files.createDirectories(root.resolve("hs_err_pid1.log"));
        Path replay = root.resolve("replay_pid2.log");
        Files.writeString(replay, "java_command: " + MAIN + "\n");
        assertNull(GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder));
    }

    @Test
    void windowsCrashStatusWithoutACrashLogIsStillACrash() {
        GameCrash crash = GameCrash.detect(root, MAIN, WINDOW_CALLBACK, launchedAt, tempFolder);
        assertNull(crash.crashLog());
        assertEquals(-1073740771, crash.exitCode());
        assertEquals("0xC000041D", crash.exitCodeText());
        assertEquals(GameCrash.Meaning.WINDOW_CALLBACK, crash.meaning());
    }

    @Test
    void ordinaryErrorExitsAreNotCrashes() {
        assertNull(GameCrash.detect(root, MAIN, 0, launchedAt, tempFolder));
        assertNull(GameCrash.detect(root, MAIN, 1, launchedAt, tempFolder),
                "exit code 1 without a crash log can come from a bad launch option");
        assertNull(GameCrash.detect(root, MAIN, -1, launchedAt, tempFolder),
                "-1 comes from a forced end");
        assertNull(GameCrash.detect(root, MAIN, 134, launchedAt, tempFolder));
    }

    @Test
    void missingFoldersAreSearchedWithoutFailing() {
        Path absent = temp.resolve("absent");
        assertNull(GameCrash.detect(absent, MAIN, 1, launchedAt, absent.resolve("tmp")));
        assertNull(GameCrash.detect(root, MAIN, 1, launchedAt, null));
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
        assertEquals("0xC0000005", new GameCrash(0xC0000005, null, root).exitCodeText());
    }

    private GameCrash.Meaning meaning(int exitCode) {
        return new GameCrash(exitCode, null, root.resolve("logs")).meaning();
    }

    private static Path crashLog(Path folder, long pid, String command, Instant modified)
            throws IOException {
        Path log = folder.resolve("hs_err_pid" + pid + ".log");
        Files.writeString(log, """
                #
                # A fatal error has been detected by the Java Runtime Environment:
                #
                #  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffd, pid=%d, tid=1
                #
                ---------------  P R O C E S S  ---------------

                VM Arguments:
                jvm_args: -Xmx4096m -XX:-UseBASE64Intrinsics
                java_command: %s
                java_class_path (initial): MekHQ.jar
                """.formatted(pid, command));
        Files.setLastModifiedTime(log, FileTime.from(modified));
        return log;
    }
}
