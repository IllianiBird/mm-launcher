/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.megamek.launcher.registry;

import java.nio.file.Path;

/**
 * Pretends the launcher runs from a native install in {@code programFolder} until closed, by
 * setting {@code jpackage.app-path} the way the jpackage launcher does.
 */
public final class ProgramFolderProperty implements AutoCloseable {
    private static final String PROPERTY = "jpackage.app-path";
    private final String previous;

    private ProgramFolderProperty(Path programFolder) {
        previous = System.getProperty(PROPERTY);
        System.setProperty(PROPERTY,
                programFolder.toAbsolutePath().resolve("MegaMek Launcher.exe").toString());
    }

    public static ProgramFolderProperty set(Path programFolder) {
        return new ProgramFolderProperty(programFolder);
    }

    @Override
    public void close() {
        if (previous == null) {
            System.clearProperty(PROPERTY);
        } else {
            System.setProperty(PROPERTY, previous);
        }
    }
}
