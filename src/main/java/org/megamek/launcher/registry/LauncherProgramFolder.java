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

package org.megamek.launcher.registry;

import org.megamek.launcher.internationalization.LocalizedIOException;
import org.megamek.launcher.internationalization.LocalizedText;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The folder that holds the running launcher's own program files. The launcher's installer owns it:
 * updates replace it and uninstalls remove it, and Windows launchers up to 0.14.43 removed it
 * recursively, everything inside included. A game folder must therefore never be inside it, nor
 * contain it.
 */
public final class LauncherProgramFolder {
    private static final String BUNDLE = "org.megamek.launcher.services";

    private LauncherProgramFolder() {
    }

    /**
     * The running native launcher's program folder, or {@code null} when the launcher runs from a
     * portable archive or a development build, which have no installer that removes the folder.
     */
    public static Path current() {
        return fromAppPath(System.getProperty("jpackage.app-path"),
                System.getProperty("os.name", ""));
    }

    /**
     * Maps a jpackage launcher executable to its app image root: the folder holding the
     * executable on Windows, the {@code .app} bundle on macOS and the parent of {@code bin}
     * on Linux.
     */
    static Path fromAppPath(String appPath, String osName) {
        if (appPath == null || appPath.isBlank()) return null;
        try {
            Path executable = Path.of(appPath);
            if (!executable.isAbsolute()) return null;
            Path folder = executable.normalize().getParent();
            if (folder == null || folder.getFileName() == null) return null;
            String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
            String folderName = folder.getFileName().toString();
            if (os.startsWith("mac") && folderName.equals("MacOS")) {
                Path contents = folder.getParent();
                Path bundle = contents == null ? null : contents.getParent();
                if (bundle != null && bundle.getFileName() != null
                        && bundle.getFileName().toString().endsWith(".app")) {
                    return bundle;
                }
            } else if (!os.startsWith("win") && folderName.equals("bin")
                    && folder.getParent() != null && folder.getParent().getFileName() != null) {
                return folder.getParent();
            }
            return folder;
        } catch (InvalidPathException invalid) {
            return null;
        }
    }

    /** Whether {@code folder} is the program folder, inside it, or contains it. */
    public static boolean overlaps(Path folder, Path programFolder) {
        if (folder == null || programFolder == null) return false;
        for (Path candidate : forms(folder)) {
            for (Path program : forms(programFolder)) {
                if (candidate.startsWith(program) || program.startsWith(candidate)) return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code folder} is the program folder or inside it, so that no folder created in it
     * can be a game folder. A folder that only contains the program folder still can hold one.
     */
    public static boolean contains(Path programFolder, Path folder) {
        if (folder == null || programFolder == null) return false;
        for (Path candidate : forms(folder)) {
            for (Path program : forms(programFolder)) {
                if (candidate.startsWith(program)) return true;
            }
        }
        return false;
    }

    /** Refuses a game folder that overlaps the running launcher's program folder. */
    public static void requireOutside(Path folder) throws IOException {
        requireOutside(folder, current());
    }

    /** Refuses a game folder that overlaps {@code programFolder}; {@code null} allows any. */
    public static void requireOutside(Path folder, Path programFolder) throws IOException {
        if (overlaps(folder, programFolder)) {
            throw new LocalizedIOException(LocalizedText.of(BUNDLE,
                    "LauncherProgramFolder.overlaps", programFolder.toString()));
        }
    }

    /**
     * The lexical form and, when it differs, the form with links in its existing part resolved,
     * so a junction or another spelling of the same folder still matches.
     */
    private static List<Path> forms(Path path) {
        List<Path> forms = new ArrayList<>(2);
        Path lexical = path.toAbsolutePath().normalize();
        forms.add(lexical);
        Path existing = lexical;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing == null) return forms;
        try {
            Path resolved = existing.toRealPath().resolve(existing.relativize(lexical)).normalize();
            if (!resolved.equals(lexical)) forms.add(resolved);
        } catch (IOException | RuntimeException unreadable) {
            // The lexical comparison still applies.
        }
        return forms;
    }
}
