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

import org.megamek.launcher.onboarding.Inspection;
import org.megamek.launcher.onboarding.InstallationInspector;
import org.megamek.launcher.onboarding.Product;
import org.megamek.launcher.registry.InstallationRecord;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class ApplicationLauncher {
    static final String BASE64_INTRINSICS_MITIGATION = "-XX:-UseBASE64Intrinsics";

    private final ProcessRunner runner;
    private final RootCoordinator coordinator;
    private final LaunchSignals signals;

    public ApplicationLauncher() {
        this(new DirectProcessRunner(), new RootCoordinator(), new LaunchSignals());
    }

    public ApplicationLauncher(ProcessRunner runner) {
        this(runner, RootCoordinator.inMemory());
    }

    public ApplicationLauncher(ProcessRunner runner, RootCoordinator coordinator) {
        this(runner, coordinator, null);
    }

    /** {@code signals} may be null: launches then never wait for a ready file. */
    public ApplicationLauncher(ProcessRunner runner, RootCoordinator coordinator,
                               LaunchSignals signals) {
        this.runner = runner;
        this.coordinator = coordinator;
        this.signals = signals;
    }

    public List<String> command(InstallationRecord record, String productKey,
                                JavaRuntime.CurrentJava gameJava)
            throws IOException, InterruptedException {
        return command(record, productKey, gameJava, LaunchOptions.builtIn());
    }

    public List<String> command(InstallationRecord record, String productKey,
                                JavaRuntime.CurrentJava gameJava, LaunchOptions options)
            throws IOException, InterruptedException {
        if (gameJava == null) {
            throw new IOException("effective Game Java was not resolved");
        }
        Path root = Path.of(record.canonicalRoot());
        Inspection current = new InstallationInspector().inspect(root);
        if (!current.canonicalRoot().equals(record.canonicalRoot())) {
            throw new IOException("registered installation moved or root identity changed");
        }
        if (!current.observedBuild().equals(record.observedBuild())) {
            throw new IOException("registered installation build changed: expected "
                    + record.observedBuild() + ", observed " + current.observedBuild());
        }
        Product product = current.products().stream()
                .filter(item -> item.key().equals(productKey)).findFirst()
                .orElseThrow(() -> new IOException("product is unavailable in current layout: "
                        + productKey));
        Product registered = record.products().stream()
                .filter(item -> item.key().equals(productKey)).findFirst()
                .orElseThrow(() -> new IOException("product was not registered: " + productKey));
        if (!product.equals(registered)) {
            throw new IOException("registered product layout changed; inspect and register again");
        }
        Path java = gameJava.requireUnchanged();
        if (java.startsWith(root)) {
            throw new IOException("Game Java must be external to the application directory");
        }
        LaunchOptions effective = options.over(LaunchOptions.builtIn());
        List<String> extra;
        try {
            effective.validate();
            extra = effective.jvmArguments();
        } catch (IllegalArgumentException error) {
            throw new IOException("launch options are invalid: " + error.getMessage(), error);
        }
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.add("-Xmx" + effective.heapMb(productKey) + "m");
        command.add("--add-opens=java.base/java.util=ALL-UNNAMED");
        command.add("--add-opens=java.base/java.util.concurrent=ALL-UNNAMED");
        command.add("-Dsun.awt.disablegrab=true");
        command.addAll(extra);
        // Java4Shell: the x86-64 AVX-512 Base64 decode intrinsic can write out of bounds on
        // Java builds before 21.0.13.1. Added after the player's options so it always applies.
        command.add(BASE64_INTRINSICS_MITIGATION);
        command.add("-cp");
        List<String> jars = new ArrayList<>();
        jars.add(product.jar());
        jars.addAll(product.classPath());
        command.add(String.join(File.pathSeparator, jars));
        command.add(product.mainClass());
        return List.copyOf(command);
    }

    private static boolean reportsReady(Path root, InstallationRecord record, String productKey) {
        return record.products().stream().filter(item -> item.key().equals(productKey))
                .findFirst()
                .flatMap(product -> new InstallationInspector().manifestAttribute(root,
                        product.jar(), LaunchSignals.READY_MANIFEST_ATTRIBUTE))
                .filter("1"::equals).isPresent();
    }

    /**
     * {@code command} with the option that writes the crash log of the launch tagged
     * {@code launchTag} into {@code root}, just before its class path. A command that already
     * names a crash log file, through the player's own options, is left as it is.
     */
    static List<String> withCrashLog(List<String> command, Path root, String launchTag) {
        int classPath = command.size() - 3;
        if (classPath < 1 || !command.get(classPath).equals("-cp")) {
            throw new IllegalArgumentException("launch command does not end in -cp <path> <main class>");
        }
        if (GameCrash.namesErrorFile(command)) return command;
        List<String> result = new ArrayList<>(command);
        result.add(classPath, GameCrash.errorFileArgument(GameCrash.crashLogFile(root, launchTag)));
        return List.copyOf(result);
    }

    public int launch(InstallationRecord record, String product,
                      JavaRuntime.CurrentJava gameJava)
            throws IOException, InterruptedException {
        return launch(record, product, gameJava, LaunchOptions.builtIn());
    }

    public int launch(InstallationRecord record, String product,
                      JavaRuntime.CurrentJava gameJava, LaunchOptions options)
            throws IOException, InterruptedException {
        return launch(record, product, gameJava, options, LaunchObserver.NONE);
    }

    /**
     * Runs {@code product} until it exits, telling {@code observer} when it is on screen. An
     * application whose jar opts in through {@link LaunchSignals#READY_MANIFEST_ATTRIBUTE} is
     * awaited through its ready file; any other counts as on screen once its process starts.
     */
    public int launch(InstallationRecord record, String product,
                      JavaRuntime.CurrentJava gameJava, LaunchOptions options,
                      LaunchObserver observer)
            throws IOException, InterruptedException {
        return launch(record, product, gameJava, options, observer, null);
    }

    /**
     * Like {@link #launch(InstallationRecord, String, JavaRuntime.CurrentJava, LaunchOptions,
     * LaunchObserver)}, also giving the game {@code launchTag}.
     *
     * @param launchTag a tag from {@link GameCrash#newLaunchTag} that names the file Java writes
     *                  any crash log to, or {@code null} to leave Java's usual crash log
     */
    public int launch(InstallationRecord record, String product,
                      JavaRuntime.CurrentJava gameJava, LaunchOptions options,
                      LaunchObserver observer, String launchTag)
            throws IOException, InterruptedException {
        Path root = Path.of(record.canonicalRoot());
        try (RootCoordinator.Lease lease = coordinator.acquireForLaunch(root)) {
            lease.requireNoPendingUpdate();
            List<String> command = command(record, product, gameJava, options);
            if (launchTag != null) {
                command = withCrashLog(command, root, launchTag);
            }
            Path readyFile = signals != null && reportsReady(root, record, product)
                    ? signals.allocate() : null;
            if (readyFile != null) {
                command = LaunchSignals.withReadyFile(command, readyFile);
            }
            java.util.concurrent.atomic.AtomicReference<LaunchSignals.Watch> watch =
                    new java.util.concurrent.atomic.AtomicReference<>();
            lease.markLaunchStarting();
            command = lease.holdLaunchLock(command);
            boolean childCompleted = false;
            java.util.concurrent.atomic.AtomicReference<IOException> markerFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicBoolean childPublished =
                    new java.util.concurrent.atomic.AtomicBoolean();
            try {
                ProcessRunner.Result result = runner.runTracked(command, root,
                        Duration.ofMillis(Long.MAX_VALUE), true, identity -> {
                            try {
                                lease.markChild(identity);
                                childPublished.set(true);
                                // Publication is durable before the OS gate is released. The
                                // child wait must not serialize subsequent launches.
                                lease.close();
                            } catch (IOException e) {
                                markerFailure.compareAndSet(null, e);
                            }
                            if (readyFile == null) {
                                LaunchSignals.report(observer);
                            } else {
                                watch.set(signals.watch(readyFile, observer));
                            }
                        });
                childCompleted = true;
                if (markerFailure.get() != null) throw markerFailure.get();
                if (!childPublished.get() && coordinator.persistent()) {
                    throw new IOException("child identity was not published; launch state is unknown");
                }
                if (result.timedOut()) {
                    throw new IOException("application exceeded launcher wait limit");
                }
                return result.exitCode();
            } finally {
                LaunchSignals.Watch started = watch.get();
                if (started != null) started.close();
                // Any runner failure after STARTING is ambiguous: ProcessBuilder.start may have
                // returned just before callback publication failed or the launcher was
                // interrupted. Keep STARTING/RUNNING unless the child wait completed.
                if (childCompleted && markerFailure.get() == null
                        && (childPublished.get() || !coordinator.persistent())) {
                    try (RootCoordinator.Lease cleanup = coordinator.acquireForLaunch(root)) {
                        cleanup.clearLaunchMarker(lease.launchId());
                    }
                }
            }
        }
    }
}
