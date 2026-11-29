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

package org.megamek.launcher.release;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.megamek.launcher.operation.OperationCancelledException;
import org.megamek.launcher.operation.OperationContext;
import org.megamek.launcher.operation.OperationOutcome;
import org.megamek.launcher.operation.OperationPhase;
import org.megamek.launcher.operation.OperationProgress;
import org.megamek.launcher.operation.OperationType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OperationCancellationTest {
    @TempDir Path temp;

    @Test
    void blockedPackageReadCancellationClosesOwnedStreamAndWorkspacePromptlyOffEdt()
            throws Exception {
        byte[] archive = packageArchive();
        BlockingInputStream blocked = new BlockingInputStream();
        QueueTransport transport = new QueueTransport(
                response(metadata(archive)),
                () -> new ReleaseTransport.Response(200,
                        Map.of("content-length", List.of(Integer.toString(archive.length))),
                        blocked));
        OperationContext context = new OperationContext(OperationType.UPDATE_PREVIEW);
        var executor = Executors.newSingleThreadExecutor(runnable ->
                new Thread(runnable, "fixture-package-worker"));
        try {
            var result = executor.submit(() -> {
                try {
                    new VerifiedPackageFetcher(transport).fetch(OfficialRepository.MEGAMEK,
                            "v2", temp, ".blocked-", quiet(), null, context);
                    return null;
                } catch (Exception error) {
                    return error;
                }
            });
            assertTrue(blocked.entered.await(5, TimeUnit.SECONDS));
            assertTrue(context.requestCancellation().accepted());
            Throwable failure = result.get(5, TimeUnit.SECONDS);
            assertInstanceOf(OperationCancelledException.class, failure);
            assertTrue(blocked.closed.await(5, TimeUnit.SECONDS));
            assertFalse(blocked.closeThread.getName().startsWith("AWT-EventQueue"),
                    "owned network close must stay off the Swing EDT");
            try (var entries = Files.list(temp)) {
                assertTrue(entries.noneMatch(path ->
                        path.getFileName().toString().startsWith(".blocked-")));
            }
            assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void successfulFetchReportsMonotonicBytesVerificationAndIndeterminateEntryCounts()
            throws Exception {
        byte[] archive = packageArchive();
        QueueTransport transport = new QueueTransport(
                response(metadata(archive)), binary(archive));
        List<OperationProgress> events = new ArrayList<>();
        OperationContext context = new OperationContext(OperationType.UPDATE_PREVIEW, events::add);

        try (VerifiedPackageFetcher.Workspace ignored =
                     new VerifiedPackageFetcher(transport).fetch(OfficialRepository.MEGAMEK,
                             "v2", temp, ".progress-", quiet(), null, context)) {
            context.finish(OperationOutcome.SUCCEEDED, "done");
        }

        long previous = -1;
        for (OperationProgress event : events) {
            if (event.phase() == OperationPhase.DOWNLOAD && event.completed() >= 0) {
                assertTrue(event.completed() >= previous);
                assertEquals(archive.length, event.total());
                previous = event.completed();
            }
        }
        assertEquals(archive.length, previous);
        assertTrue(events.stream().anyMatch(event ->
                event.phase() == OperationPhase.VERIFY && event.determinate()));
        assertTrue(events.stream().anyMatch(event ->
                event.phase() == OperationPhase.EXTRACT
                        && event.completed() > 0 && !event.determinate()));
        assertEquals(OperationPhase.FINAL, events.getLast().phase());
    }

    @Test
    void freshCancellationAtExtractionCheckpointPublishesNoDestinationOrRegistry()
            throws Exception {
        byte[] archive = packageArchive();
        QueueTransport transport = new QueueTransport(
                response(metadata(archive)), binary(archive));
        AtomicReference<OperationContext> reference = new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.FRESH_INSTALL, event -> {
            if (event.phase() == OperationPhase.EXTRACT && event.cancellationAllowed()) {
                reference.get().requestCancellation();
            }
        });
        reference.set(context);
        Path destination = temp.resolve("installed");
        Path registry = temp.resolve("registry.json");

        Throwable failure;
        try {
            new FreshInstaller(transport).install(OfficialRepository.MEGAMEK, "v2",
                    destination, registry, "Cancelled", quiet(), context);
            failure = null;
        } catch (Throwable error) {
            failure = error;
        }

        assertNotNull(failure);
        assertInstanceOf(OperationCancelledException.class, failure);
        assertFalse(Files.exists(destination));
        assertFalse(Files.exists(registry));
        assertFalse(Files.exists(registry.resolveSibling("registry.json.metadata")));
        try (var entries = Files.list(temp)) {
            assertTrue(entries.noneMatch(path -> path.getFileName().toString()
                    .startsWith(".mm-launcher-install-")));
        }
    }

    @Test
    void freshCancellationDuringOwnershipPlanningPublishesNoDestinationOrRegistry()
            throws Exception {
        byte[] archive = packageArchive();
        QueueTransport transport = new QueueTransport(
                response(metadata(archive)), binary(archive));
        AtomicReference<OperationContext> reference = new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.FRESH_INSTALL, event -> {
            if (event.phase() == OperationPhase.PLAN
                    && event.detail().startsWith("Inventoried")
                    && event.cancellationAllowed()) {
                reference.get().requestCancellation();
            }
        });
        reference.set(context);
        Path destination = temp.resolve("planned-install");
        Path registry = temp.resolve("planned-registry.json");

        Throwable failure;
        try {
            new FreshInstaller(transport).install(OfficialRepository.MEGAMEK, "v2",
                    destination, registry, "Cancelled plan", quiet(), context);
            failure = null;
        } catch (Throwable error) {
            failure = error;
        }

        assertInstanceOf(OperationCancelledException.class, failure);
        assertFalse(Files.exists(destination));
        assertFalse(Files.exists(registry));
    }

    @Test
    void lateFreshCancellationIsDeniedAndCannotTurnPublishedInstallIntoCancelled()
            throws Exception {
        byte[] archive = packageArchive();
        QueueTransport transport = new QueueTransport(
                response(metadata(archive)), binary(archive));
        AtomicReference<OperationContext> reference = new AtomicReference<>();
        AtomicReference<OperationContext.CancellationRequest> request =
                new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.FRESH_INSTALL, event -> {
            if (event.phase() == OperationPhase.PREPARE_INSTALL
                    && !event.cancellationAllowed() && request.get() == null) {
                request.set(reference.get().requestCancellation());
            }
        });
        reference.set(context);
        Path destination = temp.resolve("completed-install");
        Path registry = temp.resolve("completed-registry.json");

        FreshInstaller.Result result = new FreshInstaller(transport).install(
                OfficialRepository.MEGAMEK, "v2", destination, registry,
                "Completed", quiet(), context);

        assertFalse(request.get().accepted());
        assertTrue(request.get().reason().contains("publication"));
        assertTrue(Files.isRegularFile(destination.resolve("MegaMek.jar")));
        assertTrue(Files.isRegularFile(registry));
        assertEquals(result.record().id(),
                new org.megamek.launcher.registry.RegistryStore().read(registry)
                        .defaultInstallationId());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void finalChecksThroughTheSharedCacheSeeChangedOrWithdrawnReleases() throws Exception {
        byte[] archive = packageArchive();
        String changed = metadata(archive).replace(sha(archive), sha(new byte[] {1}));
        CachingReleaseTransport cache = new CachingReleaseTransport(new QueueTransport(
                response(metadata(archive)), binary(archive), response(changed)), null);
        VerifiedPackageFetcher fetcher = new VerifiedPackageFetcher(cache);
        try (VerifiedPackageFetcher.Workspace workspace = fetcher.fetch(OfficialRepository.MEGAMEK,
                "v2", temp, ".drift-", quiet())) {
            IOException drift = assertThrows(IOException.class, () -> fetcher.revalidateAndExtract(
                    OfficialRepository.MEGAMEK, "v2", workspace, null, quiet()));
            assertTrue(drift.getMessage().contains("metadata changed"), drift.getMessage());
        }

        CachingReleaseTransport discovered = new CachingReleaseTransport(new QueueTransport(
                response(metadata(archive)),
                () -> new ReleaseTransport.Response(404, Map.of(),
                        new ByteArrayInputStream(new byte[0]))), null);
        URI exact = ReleaseCatalog.exactMetadataUri(OfficialRepository.MEGAMEK, "v2");
        discovered.get(exact, "application/vnd.github+json").close();
        assertThrows(IOException.class, () -> new VerifiedPackageFetcher(discovered).fetch(
                OfficialRepository.MEGAMEK, "v2", temp, ".withdrawn-", quiet()),
                "a release withdrawn after discovery is not downloaded from the cached copy");
    }

    @Test
    void applyExtractionReplacesTheInspectionCopy() throws Exception {
        byte[] archive = packageArchive();
        VerifiedPackageFetcher fetcher = new VerifiedPackageFetcher(new CachingReleaseTransport(
                new QueueTransport(response(metadata(archive)), binary(archive),
                        response(metadata(archive))), null));
        try (VerifiedPackageFetcher.Workspace workspace = fetcher.fetch(OfficialRepository.MEGAMEK,
                "v2", temp, ".reextract-", quiet())) {
            Path applied = fetcher.revalidateAndExtract(OfficialRepository.MEGAMEK, "v2",
                    workspace, null, quiet());

            assertFalse(Files.exists(workspace.extracted()),
                    "only one unpacked copy is kept while applying");
            assertTrue(Files.isRegularFile(applied.resolve("MegaMek.jar")));
        }
    }

    @Test
    void lowDiskSpaceStopsBeforeDownloading() throws Exception {
        byte[] archive = packageArchive();
        List<Path> probed = new ArrayList<>();
        VerifiedPackageFetcher fetcher = new VerifiedPackageFetcher(new CachingReleaseTransport(
                new QueueTransport(response(metadata(archive))), null), new SafeTarExtractor(),
                folder -> {
                    probed.add(folder);
                    return archive.length;
                });

        NotEnoughSpaceException error = assertThrows(NotEnoughSpaceException.class,
                () -> fetcher.fetch(OfficialRepository.MEGAMEK, "v2", temp, ".no-space-", quiet()));

        assertEquals(List.of(temp), probed);
        assertEquals(2L * archive.length, error.shortfall());
        assertNotNull(error.location());
        try (var entries = Files.list(temp)) {
            assertEquals(0, entries.count(), "nothing is staged when space is short");
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void inspectionCopyReplacedByAJunctionLeavesItsTargetAlone() throws Exception {
        byte[] archive = packageArchive();
        Path outside = Files.createDirectory(temp.resolve("replaced-target"));
        Files.writeString(outside.resolve("marker"), "untouched");
        VerifiedPackageFetcher fetcher = new VerifiedPackageFetcher(new CachingReleaseTransport(
                new QueueTransport(response(metadata(archive)), binary(archive),
                        response(metadata(archive))), null));
        VerifiedPackageFetcher.Workspace workspace = fetcher.fetch(OfficialRepository.MEGAMEK,
                "v2", temp, ".replaced-", quiet());
        Path expanded = workspace.staging().resolve("expanded");
        VerifiedPackageFetcher.deleteOwnedTree(expanded);
        Process mklink = new ProcessBuilder(System.getenv("ComSpec"), "/d", "/c", "mklink", "/J",
                expanded.toString(), outside.toString()).redirectErrorStream(true).start();
        assertEquals(0, mklink.waitFor(),
                new String(mklink.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        try {
            Path applied = fetcher.revalidateAndExtract(OfficialRepository.MEGAMEK, "v2",
                    workspace, null, quiet());

            assertTrue(Files.isRegularFile(applied.resolve("MegaMek.jar")));
            assertEquals("untouched", Files.readString(outside.resolve("marker")));
            assertThrows(IOException.class, workspace::close,
                    "cleanup still reports the replaced folder");
            assertEquals("untouched", Files.readString(outside.resolve("marker")));
        } finally {
            Files.deleteIfExists(expanded);
        }
    }

    private static byte[] packageArchive() throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("MegaMek.jar", jar());
        files.put("lib/runtime.txt", "runtime".getBytes(StandardCharsets.UTF_8));
        files.put("data/default.txt", "data".getBytes(StandardCharsets.UTF_8));
        files.put("mmconf/clientsettings.xml", "config".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(output);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            tar.putArchiveEntry(new TarArchiveEntry("MegaMek-v2/"));
            tar.closeArchiveEntry();
            for (Map.Entry<String, byte[]> item : files.entrySet()) {
                TarArchiveEntry entry = new TarArchiveEntry("MegaMek-v2/" + item.getKey());
                entry.setSize(item.getValue().length);
                tar.putArchiveEntry(entry);
                tar.write(item.getValue());
                tar.closeArchiveEntry();
            }
        }
        return output.toByteArray();
    }

    private static byte[] jar() throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "megamek.MegaMek");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output, manifest)) {
            jar.putNextEntry(new JarEntry("megamek/Version.properties"));
            jar.write("major=2\nminor=0\npatch=0\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return output.toByteArray();
    }

    private static String metadata(byte[] archive) throws Exception {
        return """
                {"tag_name":"v2","name":"v2","draft":false,"prerelease":false,
                "html_url":"https://github.com/MegaMek/megamek/releases/tag/v2",
                "assets":[{"name":"MegaMek-v2.tar.gz","size":%d,"digest":"sha256:%s",
                "browser_download_url":"https://github.com/MegaMek/megamek/releases/download/v2/MegaMek-v2.tar.gz"}]}
                """.formatted(archive.length, sha(archive));
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static Supplier<ReleaseTransport.Response> response(String body) {
        return () -> new ReleaseTransport.Response(200, Map.of(),
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static Supplier<ReleaseTransport.Response> binary(byte[] archive) {
        return () -> new ReleaseTransport.Response(200,
                Map.of("content-length", List.of(Integer.toString(archive.length))),
                new ByteArrayInputStream(archive));
    }

    private static PrintStream quiet() {
        return new PrintStream(new ByteArrayOutputStream());
    }

    private static final class QueueTransport implements ReleaseTransport {
        private final ArrayDeque<Supplier<Response>> responses;

        @SafeVarargs
        private QueueTransport(Supplier<Response>... responses) {
            this.responses = new ArrayDeque<>(List.of(responses));
        }

        @Override
        public Response get(URI uri, String accept) throws IOException {
            Supplier<Response> response = responses.poll();
            if (response == null) throw new IOException("unexpected fixture request");
            return response.get();
        }
    }

    private static final class BlockingInputStream extends InputStream {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch closed = new CountDownLatch(1);
        private volatile Thread closeThread;
        private boolean isClosed;

        @Override
        public synchronized int read(byte[] bytes, int offset, int length) throws IOException {
            entered.countDown();
            while (!isClosed) {
                try {
                    wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("fixture read interrupted", interrupted);
                }
            }
            throw new IOException("fixture stream closed");
        }

        @Override
        public int read() throws IOException {
            return read(new byte[1], 0, 1);
        }

        @Override
        public synchronized void close() {
            closeThread = Thread.currentThread();
            isClosed = true;
            closed.countDown();
            notifyAll();
        }
    }
}
