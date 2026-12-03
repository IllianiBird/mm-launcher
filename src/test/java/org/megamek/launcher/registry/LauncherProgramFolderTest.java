/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.megamek.launcher.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.megamek.launcher.internationalization.LocalizedIOException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A player installed MekHQ inside the launcher's own folder, and the next launcher update
 * deleted it with the folder. Game folders must stay out of the launcher's program folder.
 */
class LauncherProgramFolderTest {
    @TempDir Path temp;

    @Test
    void programFolderIsTheNativeAppImageRoot() {
        Path windows = temp.resolve("Games").resolve("MegaMek Launcher");
        assertEquals(windows, LauncherProgramFolder.fromAppPath(
                windows.resolve("MegaMek Launcher.exe").toString(), "Windows 11"));

        Path linux = temp.resolve("opt").resolve("megamek-launcher");
        assertEquals(linux, LauncherProgramFolder.fromAppPath(
                linux.resolve("bin").resolve("MegaMek Launcher").toString(), "Linux"));

        Path mac = temp.resolve("Applications").resolve("MegaMek Launcher.app");
        assertEquals(mac, LauncherProgramFolder.fromAppPath(mac.resolve("Contents")
                .resolve("MacOS").resolve("MegaMek Launcher").toString(), "Mac OS X"));
    }

    @Test
    void portableAndDevelopmentRunsHaveNoProgramFolder() {
        assertNull(LauncherProgramFolder.fromAppPath(null, "Windows 11"));
        assertNull(LauncherProgramFolder.fromAppPath(" ", "Linux"));
        assertNull(LauncherProgramFolder.fromAppPath("MegaMek Launcher.exe", "Windows 11"),
                "a relative path cannot be trusted");
        String previous = System.getProperty("jpackage.app-path");
        System.clearProperty("jpackage.app-path");
        try {
            assertNull(LauncherProgramFolder.current());
        } finally {
            if (previous != null) System.setProperty("jpackage.app-path", previous);
        }
    }

    @Test
    void foldersInsideOrAroundTheProgramFolderOverlapIt() {
        Path program = temp.resolve("Games").resolve("MegaMek Launcher");
        assertTrue(LauncherProgramFolder.overlaps(program, program));
        assertTrue(LauncherProgramFolder.overlaps(program.resolve("MekHQ Core"), program));
        assertTrue(LauncherProgramFolder.overlaps(program.resolve("a").resolve("b"), program));
        assertTrue(LauncherProgramFolder.overlaps(program.getParent(), program),
                "a game folder holding the launcher would be overwritten by game updates");
        assertTrue(LauncherProgramFolder.overlaps(
                program.resolve("x").resolve("..").resolve("MekHQ Core"), program));
        assertFalse(LauncherProgramFolder.overlaps(
                program.resolveSibling("MekHQ Core"), program));
        assertFalse(LauncherProgramFolder.overlaps(
                program.resolveSibling("MegaMek Launcher games"), program),
                "a shared name prefix is not containment");
        assertFalse(LauncherProgramFolder.overlaps(program, null));
    }

    @Test
    void refusalNamesTheProgramFolderAndExplainsTheRisk() throws Exception {
        Path program = Files.createDirectories(temp.resolve("MegaMek Launcher"));
        LauncherProgramFolder.requireOutside(temp.resolve("MekHQ Core"), program);
        LauncherProgramFolder.requireOutside(program.resolve("MekHQ Core"), null);

        IOException error = assertThrows(LocalizedIOException.class,
                () -> LauncherProgramFolder.requireOutside(program.resolve("MekHQ Core"),
                        program));
        assertTrue(error.getMessage().contains(program.toString()), error.getMessage());
        assertTrue(error.getMessage().contains("can't be inside MegaMek Launcher's own folder"),
                error.getMessage());
    }

    @Test
    void currentFollowsTheRunningNativeLauncher() throws Exception {
        Path program = Files.createDirectories(temp.resolve("MegaMek Launcher"));
        try (ProgramFolderProperty ignored = ProgramFolderProperty.set(program)) {
            assertEquals(program, LauncherProgramFolder.current());
            assertThrows(LocalizedIOException.class,
                    () -> LauncherProgramFolder.requireOutside(program.resolve("MekHQ Core")));
        }
    }

    @Test
    void aLinkToTheProgramFolderStillOverlapsIt() throws Exception {
        Path program = Files.createDirectories(temp.resolve("MegaMek Launcher"));
        Path link = temp.resolve("linked");
        try {
            Files.createSymbolicLink(link, program);
        } catch (IOException | UnsupportedOperationException unsupported) {
            org.junit.jupiter.api.Assumptions.abort("symbolic links are unavailable");
        }
        assertTrue(LauncherProgramFolder.overlaps(link.resolve("MekHQ Core"), program));
    }
}
