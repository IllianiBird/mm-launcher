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

import org.megamek.launcher.onboarding.InstallationInspector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * A game that ended because Java crashed inside it, rather than one that quit with an ordinary
 * error. Such a crash belongs on the game's issue tracker, not the launcher's.
 *
 * <p>Each launch tells Java, through {@link #errorFileArgument}, the exact file to write its
 * crash log to: a name in the installation folder that is unique to that launch. A crash is
 * recognised by that file existing once the game has exited, or by a Windows crash status
 * ({@code 0xC...}) as the exit code. Nothing is searched for or read, so another running copy
 * of the game or another Java program can't be mistaken for this launch.</p>
 *
 * <p>An exit code of 1 with no crash log, or -1 from a forced end, is left as an ordinary error,
 * since a bad launch option causes those too. When Java can't write the named file, it falls back
 * to its usual {@code hs_err_pid*.log}; that log isn't tied to the launch, so only the Windows
 * status can show the crash then. The same applies when the player sets
 * {@code -XX:ErrorFile} in their own Java options, which the launcher leaves alone.</p>
 *
 * @param exitCode    the game's exit code
 * @param crashLog    the crash log Java wrote for this launch, or {@code null} when it left none
 * @param logsFolders the folders the game has written its own logs to, if any
 */
public record GameCrash(int exitCode, Path crashLog, List<Path> logsFolders) {
    /** The Java option that names the crash log file. */
    static final String ERROR_FILE_OPTION = "-XX:ErrorFile=";

    /** Plain meanings for the Windows crash statuses players run into, keyed by the status. */
    private static final Map<Integer, Meaning> WINDOWS_STATUSES = Map.of(
            0xC0000005, Meaning.ACCESS_VIOLATION,
            0xC000041D, Meaning.WINDOW_CALLBACK,
            0xC00000FD, Meaning.STACK_OVERFLOW,
            0xC0000409, Meaning.SECURITY_CHECK,
            0xC0000374, Meaning.HEAP_CORRUPTION,
            0xC000001D, Meaning.ILLEGAL_INSTRUCTION,
            0xC0000017, Meaning.OUT_OF_MEMORY,
            0xC000012D, Meaning.OUT_OF_MEMORY);

    public GameCrash {
        logsFolders = List.copyOf(logsFolders);
    }

    /** What a Windows crash status means, for showing it in plain words. */
    public enum Meaning {
        ACCESS_VIOLATION,
        WINDOW_CALLBACK,
        STACK_OVERFLOW,
        SECURITY_CHECK,
        HEAP_CORRUPTION,
        ILLEGAL_INSTRUCTION,
        OUT_OF_MEMORY,
        /** A Windows crash status without a plainer meaning here. */
        OTHER
    }

    /** A new tag that gives one launch a crash log file of its own. */
    public static String newLaunchTag() {
        return UUID.randomUUID().toString();
    }

    /**
     * The file Java writes the crash log of the launch tagged {@code launchTag} to.
     *
     * @throws IllegalArgumentException if {@code launchTag} didn't come from {@link #newLaunchTag}
     */
    public static Path crashLogFile(Path root, String launchTag) {
        return root.resolve("hs_err_launch_" + UUID.fromString(launchTag) + ".log");
    }

    /** The Java option that makes Java write its crash log to {@code crashLog}. */
    public static String errorFileArgument(Path crashLog) {
        // Java expands %p and %t in the name; %% stands for a literal percent sign.
        return ERROR_FILE_OPTION + crashLog.toString().replace("%", "%%");
    }

    /** Whether {@code command} already names a crash log file, as a player's option can. */
    static boolean namesErrorFile(List<String> command) {
        return command.stream().anyMatch(argument -> argument.startsWith(ERROR_FILE_OPTION));
    }

    /**
     * The crash behind {@code exitCode}, or {@code null} when the game ended normally or with an
     * ordinary error.
     *
     * @param root      the installation folder the game ran in
     * @param launchTag the tag the game was launched with; {@code null} when it had none, so it
     *                  has no crash log of its own
     */
    public static GameCrash detect(Path root, String launchTag, int exitCode) {
        if (exitCode == 0) return null;
        Path log = launchTag == null ? null : crashLogFile(root, launchTag);
        if (log != null && !isRegularFile(log)) log = null;
        if (log == null && !isWindowsCrashStatus(exitCode)) return null;
        return new GameCrash(exitCode, log, logsFolders(root));
    }

    /** The folders below {@code root} that the games have written their logs to. */
    static List<Path> logsFolders(Path root) {
        List<Path> folders = new ArrayList<>();
        for (String folder : InstallationInspector.LOG_FOLDERS) {
            Path path = root.resolve(folder);
            if (isDirectory(path)) folders.add(path);
        }
        return folders;
    }

    /** Whether {@code exitCode} is a Windows error status such as {@code 0xC0000005}. */
    public static boolean isWindowsCrashStatus(int exitCode) {
        return (exitCode >>> 28) == 0xC;
    }

    public boolean windowsCrashStatus() {
        return isWindowsCrashStatus(exitCode);
    }

    /** The exit code as players and Microsoft's documentation write it: hex for a Windows status. */
    public String exitCodeText() {
        return windowsCrashStatus() ? String.format(Locale.ROOT, "0x%08X", exitCode)
                : Integer.toString(exitCode);
    }

    /** What the Windows crash status means, or {@code null} when the exit code isn't one. */
    public Meaning meaning() {
        if (!windowsCrashStatus()) return null;
        return WINDOWS_STATUSES.getOrDefault(exitCode, Meaning.OTHER);
    }

    private static boolean isRegularFile(Path path) {
        BasicFileAttributes attributes = attributes(path);
        return attributes != null && attributes.isRegularFile();
    }

    private static boolean isDirectory(Path path) {
        BasicFileAttributes attributes = attributes(path);
        return attributes != null && attributes.isDirectory();
    }

    private static BasicFileAttributes attributes(Path path) {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }
}