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

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/**
 * A game that ended because Java crashed inside it, rather than one that quit with an ordinary
 * error. Such a crash belongs on the game's issue tracker, not the launcher's.
 *
 * <p>A crash is recognised by a crash log ({@code hs_err_pid*.log}) that Java wrote while the
 * game ran, or by a Windows crash status ({@code 0xC...}) as the exit code. Java writes the log
 * to the game's working folder, which is the installation folder, or to the temporary folder when
 * it can't write there. An exit code of 1 with no crash log, or -1 from a forced end, is left as
 * an ordinary error, since a bad launch option causes those too.</p>
 *
 * @param exitCode   the game's exit code
 * @param crashLog   the crash log Java wrote, or {@code null} when it left none
 * @param logsFolder the folder the game writes its own logs to
 */
public record GameCrash(int exitCode, Path crashLog, Path logsFolder) {
    static final String CRASH_LOG_PATTERN = "hs_err_pid*.log";
    /** The line of a crash log that names the main class and arguments the game ran with. */
    static final String JAVA_COMMAND = "java_command:";
    /** Allows for file systems that keep modification times only to the second or two. */
    static final Duration CLOCK_SLACK = Duration.ofSeconds(2);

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

    /**
     * The crash behind {@code exitCode}, or {@code null} when the game ended normally or with an
     * ordinary error.
     *
     * @param root       the installation folder the game ran in
     * @param mainClass  the game's main class, used to skip crash logs of other Java programs;
     *                   {@code null} accepts any
     * @param launchedAt when the game was started; older crash logs are ignored
     */
    public static GameCrash detect(Path root, String mainClass, int exitCode, Instant launchedAt) {
        return detect(root, mainClass, exitCode, launchedAt,
                Path.of(System.getProperty("java.io.tmpdir")));
    }

    static GameCrash detect(Path root, String mainClass, int exitCode, Instant launchedAt,
                            Path tempFolder) {
        if (exitCode == 0) return null;
        Instant since = launchedAt.minus(CLOCK_SLACK);
        Path log = newestCrashLog(root, mainClass, since);
        if (log == null && tempFolder != null) log = newestCrashLog(tempFolder, mainClass, since);
        if (log == null && !isWindowsCrashStatus(exitCode)) return null;
        return new GameCrash(exitCode, log, root.resolve("logs"));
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

    private static Path newestCrashLog(Path folder, String mainClass, Instant since) {
        Path newest = null;
        Instant newestTime = null;
        try (DirectoryStream<Path> logs = Files.newDirectoryStream(folder, CRASH_LOG_PATTERN)) {
            for (Path log : logs) {
                Instant modified;
                try {
                    BasicFileAttributes attributes = Files.readAttributes(log,
                            BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (!attributes.isRegularFile()) continue;
                    modified = attributes.lastModifiedTime().toInstant();
                } catch (IOException | RuntimeException unreadable) {
                    continue;
                }
                if (modified.isBefore(since)) continue;
                if (newestTime != null && !modified.isAfter(newestTime)) continue;
                if (!fromGame(log, mainClass)) continue;
                newest = log;
                newestTime = modified;
            }
        } catch (IOException | RuntimeException unreadable) {
            return newest;
        }
        return newest;
    }

    /**
     * Whether {@code log} came from the game. A log that doesn't name its command, because Java
     * stopped writing it partway, still counts.
     */
    private static boolean fromGame(Path log, String mainClass) {
        if (mainClass == null) return true;
        // ISO-8859-1 reads any byte, so a log in an unexpected encoding can't fail to decode.
        try (BufferedReader reader = Files.newBufferedReader(log, StandardCharsets.ISO_8859_1)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith(JAVA_COMMAND)) continue;
                String command = line.substring(JAVA_COMMAND.length()).strip();
                return command.equals(mainClass) || command.startsWith(mainClass + " ");
            }
        } catch (IOException | RuntimeException unreadable) {
            return false;
        }
        return true;
    }
}
