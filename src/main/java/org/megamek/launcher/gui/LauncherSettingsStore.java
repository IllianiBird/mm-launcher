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

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.megamek.launcher.internationalization.I18n;
import org.megamek.launcher.update.StrictPathSafety;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.function.UnaryOperator;

/**
 * Launcher-level settings which are unrelated to a managed installation's fixed channel.
 * Per-copy automatic-check choices live solely in ChannelPreferenceStore.
 */
final class LauncherSettingsStore {
    static final int SCHEMA = 9;
    private static final int LAUNCHER_CHANNEL_FREE_SCHEMA = 8;
    private static final int LANGUAGE_FREE_SCHEMA = 7;
    private static final int INTRO_FREE_SCHEMA = 6;
    private static final int INSTALL_PARENT_FREE_SCHEMA = 5;
    private static final int RELEASE_CHOICE_FREE_SCHEMA = 4;
    private static final int APPEARANCE_FREE_SCHEMA = 3;
    private static final int MAX_PATH_LENGTH = 2048;
    private static final int MAX_BYTES = 16384;
    private final Path registry;
    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    LauncherSettingsStore(Path registry) {
        this.registry = registry.toAbsolutePath().normalize();
        this.mapper.findAndRegisterModules();
    }

    Settings read() throws IOException {
        Path file = path();
        try {
            StrictPathSafety.requireFile(file, "launcher settings");
        } catch (NoSuchFileException missing) {
            verifyAbsent(file);
            return Settings.DEFAULT;
        }
        long size = Files.size(file);
        if (size <= 0 || size > MAX_BYTES) {
            throw new IOException("launcher settings size is invalid (not reset)");
        }
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length != size) {
            throw new IOException("launcher settings changed while being read (not reset)");
        }
        try {
            com.fasterxml.jackson.databind.JsonNode tree = mapper.readTree(bytes);
            com.fasterxml.jackson.databind.JsonNode version = tree.get("schemaVersion");
            if (version == null || !version.canConvertToInt()) {
                throw new IOException("unsupported launcher settings schema");
            }
            if (version.intValue() < APPEARANCE_FREE_SCHEMA || version.intValue() > SCHEMA) {
                throw new IOException("unsupported launcher settings schema");
            }
            com.fasterxml.jackson.databind.JsonNode java =
                    tree.get("defaultJavaExecutable");
            com.fasterxml.jackson.databind.JsonNode feature =
                    tree.get("defaultJavaFeature");
            if (java == null || feature == null
                    || !(java.isNull() || java.isTextual())
                    || !(feature.isNull() || feature.isIntegralNumber())) {
                throw new IOException("default Java settings have invalid types");
            }
            Settings settings;
            if (version.intValue() == APPEARANCE_FREE_SCHEMA) {
                // Schema 3 predates appearance; it reads as the default look and is rewritten as
                // the current schema on the next change.
                AppearanceFreeSettings previous =
                        mapper.treeToValue(tree, AppearanceFreeSettings.class);
                settings = new Settings(SCHEMA, previous.defaultJavaExecutable(),
                        previous.defaultJavaFeature(), Appearance.DEFAULT, false, null, true, null, false);
            } else {
                com.fasterxml.jackson.databind.JsonNode appearance = tree.get("appearance");
                if (appearance == null || !appearance.isObject()
                        || !appearance.path("theme").isTextual()) {
                    throw new IOException("appearance settings have invalid types");
                }
                com.fasterxml.jackson.databind.node.ObjectNode object =
                        (com.fasterxml.jackson.databind.node.ObjectNode) tree;
                if (version.intValue() == RELEASE_CHOICE_FREE_SCHEMA) {
                    // Schema 4 predates the Experimental opt-in; it reads as Core only.
                    if (tree.has("showExperimental")) {
                        throw new IOException("unsupported launcher settings schema");
                    }
                    object.put("showExperimental", false);
                } else if (!tree.path("showExperimental").isBoolean()) {
                    throw new IOException("release settings have invalid types");
                }
                if (version.intValue() <= INSTALL_PARENT_FREE_SCHEMA) {
                    // Schemas 4 and 5 predate the remembered install folder.
                    if (tree.has("installParent")) {
                        throw new IOException("unsupported launcher settings schema");
                    }
                    object.putNull("installParent");
                } else {
                    com.fasterxml.jackson.databind.JsonNode parent = tree.get("installParent");
                    if (parent == null || !(parent.isNull() || parent.isTextual())) {
                        throw new IOException("install folder setting has invalid types");
                    }
                }
                if (version.intValue() <= INTRO_FREE_SCHEMA) {
                    // Schemas 4 to 6 predate the intro setting; they read as playing it.
                    if (tree.has("playIntro")) {
                        throw new IOException("unsupported launcher settings schema");
                    }
                    object.put("playIntro", true);
                } else if (!tree.path("playIntro").isBoolean()) {
                    throw new IOException("intro setting has invalid types");
                }
                if (version.intValue() <= LANGUAGE_FREE_SCHEMA) {
                    // Schemas 4 to 7 predate the language setting; they read as the system language.
                    if (tree.has("language")) {
                        throw new IOException("unsupported launcher settings schema");
                    }
                    object.putNull("language");
                } else {
                    com.fasterxml.jackson.databind.JsonNode language = tree.get("language");
                    if (language == null || !(language.isNull() || language.isTextual())) {
                        throw new IOException("language setting has invalid types");
                    }
                }
                if (version.intValue() <= LAUNCHER_CHANNEL_FREE_SCHEMA) {
                    // Schemas 4 to 8 predate Experimental launcher updates; they read as Core only.
                    if (tree.has("experimentalLauncherUpdates")) {
                        throw new IOException("unsupported launcher settings schema");
                    }
                    object.put("schemaVersion", SCHEMA).put("experimentalLauncherUpdates", false);
                } else if (!tree.path("experimentalLauncherUpdates").isBoolean()) {
                    throw new IOException("launcher update setting has invalid types");
                }
                settings = mapper.treeToValue(tree, Settings.class);
            }
            validate(settings);
            return settings;
        } catch (IOException error) {
            throw new IOException("launcher settings are invalid or unreadable (not reset): "
                    + error.getMessage(), error);
        }
    }

    Settings writeDefaultJava(Path executable, int feature) throws IOException {
        if (executable == null || feature < 21) {
            throw new IOException("validated Java 21+ is required");
        }
        Path canonical = executable.toAbsolutePath().normalize();
        if (!canonical.toString().equals(executable.toString())) {
            throw new IOException("default Java executable must be canonical");
        }
        return update(settings -> new Settings(SCHEMA, canonical.toString(), feature,
                settings.appearance(), settings.showExperimental(), settings.installParent(),
                settings.playIntro(), settings.language(), settings.experimentalLauncherUpdates()));
    }

    Settings writeAppearance(LauncherAppearance appearance) throws IOException {
        Appearance stored = Appearance.of(appearance);
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), stored, settings.showExperimental(),
                settings.installParent(), settings.playIntro(), settings.language(),
                settings.experimentalLauncherUpdates()));
    }

    Settings writeShowExperimental(boolean showExperimental) throws IOException {
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), settings.appearance(), showExperimental,
                settings.installParent(), settings.playIntro(), settings.language(),
                settings.experimentalLauncherUpdates()));
    }

    Settings writeExperimentalLauncherUpdates(boolean experimentalLauncherUpdates) throws IOException {
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), settings.appearance(), settings.showExperimental(),
                settings.installParent(), settings.playIntro(), settings.language(),
                experimentalLauncherUpdates));
    }

    Settings writePlayIntro(boolean playIntro) throws IOException {
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), settings.appearance(),
                settings.showExperimental(), settings.installParent(), playIntro,
                settings.language(), settings.experimentalLauncherUpdates()));
    }

    /** Saves the launcher's language; {@code null} follows the operating system's language. */
    Settings writeLanguage(String language) throws IOException {
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), settings.appearance(),
                settings.showExperimental(), settings.installParent(), settings.playIntro(), language,
                settings.experimentalLauncherUpdates()));
    }

    /** Remembers where new installs are suggested; {@code null} returns to the platform default. */
    Settings writeInstallParent(Path parent) throws IOException {
        String stored = parent == null ? null : parent.normalize().toString();
        return update(settings -> new Settings(SCHEMA, settings.defaultJavaExecutable(),
                settings.defaultJavaFeature(), settings.appearance(),
                settings.showExperimental(), stored, settings.playIntro(), settings.language(),
                settings.experimentalLauncherUpdates()));
    }

    /**
     * The file lock only excludes other processes; within this JVM it rejects overlapping holders, so
     * concurrent setting saves (each with its own background worker) must queue here first.
     */
    private static final Object UPDATE_LOCK = new Object();

    private Settings update(UnaryOperator<Settings> change) throws IOException {
        synchronized (UPDATE_LOCK) {
            return lockedUpdate(change);
        }
    }

    private Settings lockedUpdate(UnaryOperator<Settings> change) throws IOException {
        Path file = path();
        Path parent = file.getParent();
        StrictPathSafety.requireDirectory(parent, "launcher settings parent");
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) read();
        Path lockPath = file.resolveSibling(file.getFileName() + ".lock");
        rejectUnexpected(lockPath, "launcher settings lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); FileLock ignored = lock(channel, lockPath)) {
            Settings current = Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                    ? read() : Settings.DEFAULT;
            Settings settings = change.apply(current);
            validate(settings);
            byte[] bytes = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(settings);
            if (bytes.length <= 0 || bytes.length > MAX_BYTES) {
                throw new IOException("launcher settings exceed size limit");
            }
            Path staging = file.resolveSibling(file.getFileName() + ".new");
            if (Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("interrupted launcher settings publication requires review");
            }
            try (FileChannel output = FileChannel.open(staging, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) output.write(buffer);
                output.force(true);
            }
            try {
                Files.move(staging, file, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.deleteIfExists(staging);
                throw new IOException("atomic launcher settings publication is unsupported",
                        error);
            } catch (IOException error) {
                Files.deleteIfExists(staging);
                throw error;
            }
            return settings;
        }
    }

    private static void validate(Settings settings) throws IOException {
        if (settings == null || settings.schemaVersion() != SCHEMA
                || (settings.defaultJavaExecutable() == null)
                != (settings.defaultJavaFeature() == null)) {
            throw new IOException("unsupported launcher settings schema");
        }
        if (settings.appearance() == null) {
            throw new IOException("appearance settings are missing");
        }
        try {
            settings.appearance().launcherAppearance();
        } catch (RuntimeException error) {
            throw new IOException("invalid appearance setting", error);
        }
        if (settings.installParent() != null
                && !isCanonicalAbsolutePath(settings.installParent())) {
            throw new IOException("invalid install folder setting");
        }
        if (settings.language() != null && !I18n.LOCALE_CHOICES.contains(settings.language())) {
            throw new IOException("invalid language setting");
        }

        if (settings.defaultJavaExecutable() == null) return;
        if (settings.defaultJavaExecutable().isBlank()
                || settings.defaultJavaExecutable().length() > MAX_PATH_LENGTH
                || settings.defaultJavaExecutable().chars().anyMatch(Character::isISOControl)
                || settings.defaultJavaFeature() < 21) {
            throw new IOException("invalid default Java setting");
        }
        try {
            Path path = Path.of(settings.defaultJavaExecutable());
            if (!path.isAbsolute()
                    || !path.normalize().toString().equals(settings.defaultJavaExecutable())) {
                throw new IOException("default Java setting is not canonical");
            }
        } catch (RuntimeException error) {
            throw new IOException("invalid default Java setting", error);
        }
    }

    private static boolean isCanonicalAbsolutePath(String value) {
        if (value.isBlank() || value.length() > MAX_PATH_LENGTH
                || value.chars().anyMatch(Character::isISOControl)) {
            return false;
        }
        try {
            Path path = Path.of(value);
            return path.isAbsolute() && path.normalize().toString().equals(value);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    Path path() {
        return registry.resolveSibling(registry.getFileName() + ".settings.json");
    }

    private static FileLock lock(FileChannel channel, Path file) throws IOException {
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("launcher settings are locked: " + file);
            return lock;
        } catch (OverlappingFileLockException error) {
            throw new IOException("launcher settings are locked by this process: " + file, error);
        }
    }

    private static void rejectUnexpected(Path file, String label) throws IOException {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(file)) {
            throw new IOException(label + " is not an ordinary file: " + file);
        }
    }

    private static void verifyAbsent(Path file) throws IOException {
        Path parent = file.getParent();
        if (parent == null) throw new IOException("launcher settings have no parent");
        Path cursor = parent.getRoot();
        for (Path part : parent) {
            cursor = cursor == null ? part : cursor.resolve(part);
            if (!Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) return;
            var attributes = Files.readAttributes(cursor,
                    java.nio.file.attribute.BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther()
                    || !attributes.isDirectory()) {
                throw new IOException("launcher settings path traverses an unsafe object: "
                        + cursor);
            }
        }
    }

    /**
     * {@code showExperimental} only widens what is offered; installed channels never change.
     * {@code installParent} is the folder that holds the last new install, or {@code null} for the
     * platform default. {@code playIntro} plays the greeting, opening and scan when the launcher
     * opens and comes back. {@code language} is one of {@link I18n#LOCALE_CHOICES}, or {@code null} for the
     * operating system's language. {@code experimentalLauncherUpdates} also offers this launcher's own
     * Experimental (prerelease) builds; turning it off never downgrades, it waits for Core to catch up.
     */
    record Settings(int schemaVersion, String defaultJavaExecutable,
                    Integer defaultJavaFeature, Appearance appearance,
                    boolean showExperimental, String installParent, boolean playIntro,
                    String language, boolean experimentalLauncherUpdates) {
        static final Settings DEFAULT =
                new Settings(SCHEMA, null, null, Appearance.DEFAULT, false, null, true, null, false);
    }

    /**
     * The stored form of {@link LauncherAppearance}, with stable lower-case identifiers. Development builds also
     * stored a palette and reduce motion; those fields are ignored.
     */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties({"palette", "reduceMotion"})
    record Appearance(String theme) {
        static final Appearance DEFAULT = of(LauncherAppearance.DEFAULT);

        static Appearance of(LauncherAppearance appearance) {
            return new Appearance(appearance.theme().id());
        }

        LauncherAppearance launcherAppearance() {
            return new LauncherAppearance(LauncherAppearance.Theme.fromId(theme));
        }
    }

    private record AppearanceFreeSettings(int schemaVersion, String defaultJavaExecutable,
                                          Integer defaultJavaFeature) {
    }
}
