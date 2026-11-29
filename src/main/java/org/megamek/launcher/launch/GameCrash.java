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
import java.util.UUID;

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
 * <p>Each launch passes Java a unique {@link #launchArgument launch tag}, which Java copies into
 * the crash log's list of arguments. Only a log that carries this launch's tag counts, so a log
 * from another copy of the game running at the same time, or from an unrelated Java program,
 * is never blamed on this launch.</p>
 *
 * @param exitCode   the game's exit code
 * @param crashLog   the crash log Java wrote, or {@code null} when it left none
 * @param logsFolder the folder the game writes its own logs to
 */
public record GameCrash(int exitCode, Path crashLog, Path logsFolder) {
    static final String CRASH_LOG_PATTERN = "hs_err_pid*.log";
    /** The system property that carries a launch's tag into its crash log. */
    static final String LAUNCH_PROPERTY = "megamek.launcher.launch";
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

    /** A new tag that tells one launch's crash log apart from every other. */
    public static String newLaunchTag() {
        return UUID.randomUUID().toString();
    }

    /**
     * The Java argument that gives a launch {@code launchTag}.
     *
     * @throws IllegalArgumentException if {@code launchTag} didn't come from {@link #newLaunchTag}
     */
    public static String launchArgument(String launchTag) {
        return "-D" + LAUNCH_PROPERTY + "=" + UUID.fromString(launchTag);
    }

    /**
     * The crash behind {@code exitCode}, or {@code null} when the game ended normally or with an
     * ordinary error.
     *
     * @param root       the installation folder the game ran in
     * @param launchTag  the tag the game was launched with; {@code null} when it had none, so no
     *                   crash log can be tied to it
     * @param launchedAt when the game was started; older crash logs aren't read
     */
    public static GameCrash detect(Path root, String launchTag, int exitCode, Instant launchedAt) {
        return detect(root, launchTag, exitCode, launchedAt,
                Path.of(System.getProperty("java.io.tmpdir")));
    }

    static GameCrash detect(Path root, String launchTag, int exitCode, Instant launchedAt,
                            Path tempFolder) {
        if (exitCode == 0) return null;
        Path log = null;
        if (launchTag != null) {
            String argument = launchArgument(launchTag);
            Instant since = launchedAt.minus(CLOCK_SLACK);
            log = crashLog(root, argument, since);
            if (log == null && tempFolder != null) log = crashLog(tempFolder, argument, since);
        }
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

    /** The crash log in {@code folder} written since {@code since} by the launch, if any. */
    private static Path crashLog(Path folder, String launchArgument, Instant since) {
        try (DirectoryStream<Path> logs = Files.newDirectoryStream(folder, CRASH_LOG_PATTERN)) {
            for (Path log : logs) {
                try {
                    BasicFileAttributes attributes = Files.readAttributes(log,
                            BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (!attributes.isRegularFile()
                            || attributes.lastModifiedTime().toInstant().isBefore(since)) {
                        continue;
                    }
                } catch (IOException | RuntimeException unreadable) {
                    continue;
                }
                if (fromLaunch(log, launchArgument)) return log;
            }
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
        return null;
    }

    /**
     * Whether {@code log} lists {@code launchArgument}. A log that Java stopped writing before
     * its arguments can't be tied to the launch, so it doesn't count.
     */
    private static boolean fromLaunch(Path log, String launchArgument) {
        // ISO-8859-1 reads any byte, so a log in an unexpected encoding can't fail to decode.
        try (BufferedReader reader = Files.newBufferedReader(log, StandardCharsets.ISO_8859_1)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains(launchArgument)) return true;
            }
        } catch (IOException | RuntimeException unreadable) {
            return false;
        }
        return false;
    }
}
