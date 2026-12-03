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

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.megamek.launcher.channel.ChannelPreference;
import org.megamek.launcher.channel.ChannelPreferenceStore;
import org.megamek.launcher.channel.FollowChannel;
import org.megamek.launcher.channel.QuickInstallOption;
import org.megamek.launcher.channel.QuickInstallSnapshot;
import org.megamek.launcher.channel.SuiteTestData;
import org.megamek.launcher.launch.GameCrash;
import org.megamek.launcher.launch.LaunchObserver;
import org.megamek.launcher.launch.LaunchOptions;
import org.megamek.launcher.launch.LaunchOptionsStore;
import org.megamek.launcher.onboarding.Inspection;
import org.megamek.launcher.onboarding.NormalInstallService;
import org.megamek.launcher.onboarding.Product;
import org.megamek.launcher.operation.OperationCancelledException;
import org.megamek.launcher.operation.OperationContext;
import org.megamek.launcher.operation.OperationPhase;
import org.megamek.launcher.operation.OperationType;
import org.megamek.launcher.operation.ProgressUnit;
import org.megamek.launcher.registry.InstallationRecord;
import org.megamek.launcher.registry.RegistryData;
import org.megamek.launcher.registry.RegistryStore;
import org.megamek.launcher.release.OfficialRepository;
import org.megamek.launcher.release.ReleaseCatalog;
import org.megamek.launcher.release.ReleaseTransport;
import org.megamek.launcher.update.UpdatePreviewService;
import org.megamek.launcher.update.ImportedCopyAdoptionService;
import org.megamek.launcher.update.CurrentUpdateState;
import org.megamek.launcher.update.InstallationRepairService;
import org.megamek.launcher.update.RealUpdateService;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JPopupMenu;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.JTextArea;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintStream;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimpleHomeSwingTest {
    @TempDir Path temp;

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void firstLaunchMetadataLoadingIsNonBlockingDisabledAndSessionDeduplicated()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("loading-metadata.json"));
        services.snapshotStarted = new CountDownLatch(1);
        services.releaseSnapshot = new CountDownLatch(1);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertTrue(services.snapshotStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            JButton options = waitButton(frame, "downloadOptionsButton");
            JButton existing = waitButton(frame, "useExistingCopyButton");
            assertFalse(primary.isEnabled());
            assertFalse(primary.isFocusable());
            assertFalse(options.isEnabled());
            assertFalse(options.isFocusable());
            assertTrue(existing.isEnabled());
            onEdt(() -> {
                Component links = find(frame, "communityLinks");
                assertTrue(SwingUtilities.isDescendingFrom(links, find(frame, "firstLaunchPanel")),
                        "first-run Home also offers the community links");
                assertInstanceOf(LauncherLink.class, find(frame, "openDiscordButton"));
                assertInstanceOf(LauncherLink.class, find(frame, "playOnlineButton"));
                assertInstanceOf(LauncherLink.class, find(frame, "reportBugButton"));
                assertNull(find(frame, "open-mekbay-button"),
                        "MekBay joins Home only once a program is installed");
                return null;
            });
            SwingUtilities.invokeAndWait(() -> {
                primary.doClick();
                options.doClick();
                frame.showWindow();
            });
            invokeKeyBinding(primary, KeyStroke.getKeyStroke(
                    KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK));
            waitButton(frame, "downloadAndInstallButton");
            assertEquals(1, services.catalogRequests.get());
            assertEquals(0, services.plans.get());
            FirstLaunchSplitButton loadingSplit =
                    find(frame, "firstLaunchSplitButton");
            assertFalse(loadingSplit.popupMenu().isVisible());

            services.releaseSnapshot.countDown();
            JButton ready = waitFor(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && button.isEnabled()
                        && SwingTestSupport.spoken(button).endsWith("(1.2.3)") ? button : null;
            });
            assertTrue(ready.isFocusable());
            assertEquals(1, services.catalogRequests.get());
            SwingUtilities.invokeAndWait(frame::showWindow);
            waitFor(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && button.isEnabled()
                        && SwingTestSupport.spoken(button).endsWith("(1.2.3)") ? button : null;
            });
            assertEquals(1, services.catalogRequests.get(),
                    "READY is rebound without another snapshot");
        } finally {
            services.releaseSnapshot.countDown();
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void failedMetadataRequiresOneExplicitDeduplicatedRetry() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("retry-metadata.json"));
        services.snapshotFailures.set(1);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitFor(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && SwingTestSupport.spoken(button).endsWith("(Unavailable)")
                        ? button : null;
            });
            JButton options = waitButton(frame, "downloadOptionsButton");
            assertFalse(primary.isEnabled());
            assertTrue(options.isEnabled());
            assertEquals(1, services.catalogRequests.get());
            JLabel failedStatus = onEdt(() -> find(frame, "homeStatusLabel"));
            assertTrue(failedStatus.getText().contains("Couldn't check for install versions"),
                    failedStatus.getText());
            assertTrue(failedStatus.getToolTipText().contains("fixture metadata unavailable"));
            // The message arrives after the first layout; the deck must grow without a resize.
            waitUntil(() -> {
                javax.swing.JScrollPane scroller = find(frame, "firstLaunchControlsScroller");
                return scroller != null && scroller.getViewport().getHeight()
                        >= scroller.getViewport().getView().getPreferredSize().height;
            });
            // At the narrowest window long guidance wraps instead of clipping.
            String original = failedStatus.getText();
            SwingUtilities.invokeAndWait(() -> {
                failedStatus.setText(original.replace("</div>",
                        " " + "Long translated guidance keeps going past one line. ".repeat(4)
                                + "</div>"));
                frame.setSize(frame.getMinimumSize());
                frame.validate();
            });
            waitUntil(() -> {
                javax.swing.JScrollPane scroller = find(frame, "firstLaunchControlsScroller");
                if (scroller == null) return false;
                // Measure with a separate view so the check doesn't resize the label's own.
                javax.swing.text.View view = javax.swing.plaf.basic.BasicHTML.createHTMLView(
                        failedStatus, failedStatus.getText());
                java.awt.Insets insets = failedStatus.getInsets();
                int width = failedStatus.getWidth() - insets.left - insets.right;
                if (width <= 0) return false;
                view.setSize(width, 0);
                int line = failedStatus.getFontMetrics(failedStatus.getFont()).getHeight();
                return Math.ceil(view.getPreferredSpan(javax.swing.text.View.Y_AXIS)) > 2 * line
                        && Math.ceil(view.getPreferredSpan(javax.swing.text.View.Y_AXIS))
                        <= failedStatus.getHeight() - insets.top - insets.bottom
                        && scroller.getViewport().getHeight()
                        >= scroller.getViewport().getView().getPreferredSize().height;
            });

            FirstLaunchSplitButton split = waitFor(
                    () -> find(frame, "firstLaunchSplitButton"));
            SwingUtilities.invokeAndWait(options::doClick);
            waitUntil(() -> split.popupMenu().isVisible());
            JMenuItem retry = java.util.Arrays.stream(split.popupMenu().getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "retryQuickInstallMetadataMenuItem".equals(item.getName()))
                    .findFirst().orElseThrow();
            SwingUtilities.invokeAndWait(() -> {
                retry.doClick();
                retry.doClick();
            });

            waitUntil(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && button.isEnabled()
                        && SwingTestSupport.spoken(button).endsWith("(1.2.3)");
            });
            assertEquals(2, services.catalogRequests.get());
            assertEquals(0, services.plans.get());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void nothingReleasedStaysQuietAndStillOffersSettings() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("nothing-released.json"));
        services.snapshotError = new org.megamek.launcher.channel.ChannelCatalog
                .UnpublishedChannelException(FollowChannel.CORE);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            waitFor(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && SwingTestSupport.spoken(button).endsWith("(Unavailable)")
                        ? button : null;
            });
            JLabel status = onEdt(() -> find(frame, "homeStatusLabel"));
            assertEquals("", status.getText());
            assertNull(status.getToolTipText());
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(1180, 800);
                frame.validate();
            });
            onEdt(() -> {
                Component panel = find(frame, "firstLaunchPanel");
                JButton settings = find(frame, "settingsButton");
                assertTrue(SwingUtilities.isDescendingFrom(settings, panel),
                        "Settings is reachable before anything is installed");
                Component links = find(frame, "communityLinks");
                Rectangle settingsBounds = SwingUtilities.convertRectangle(settings.getParent(),
                        settings.getBounds(), panel);
                Rectangle linkBounds = SwingUtilities.convertRectangle(links.getParent(),
                        links.getBounds(), panel);
                assertTrue(linkBounds.x >= settingsBounds.x + settingsBounds.width,
                        "community links sit to the right of Settings: " + linkBounds);
                assertTrue(Math.abs(settingsBounds.getCenterX() - panel.getWidth() / 2.0) <= 2,
                        "Settings stays centered");
                return null;
            });
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            assertNotNull(waitFor(() -> find(frame, "showExperimentalReleasesCheckbox")));
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void firstHomeSplitRoutesExplicitChoicesWithoutOpeningNetworkOrChangingDefault()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("registry.json"));
        services.showExperimental = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            JButton options = waitButton(frame, "downloadOptionsButton");
            FirstLaunchSplitButton split = waitFor(
                    () -> find(frame, "firstLaunchSplitButton"));
            assertNotNull(primary);
            assertNotNull(options);
            assertNotNull(find(frame, "useExistingCopyButton"));
            assertNull(find(frame, "downloadProductCombo"));
            assertNull(find(frame, "manageDownloadMegaMekButton"),
                    "the exact picker is deferred to Installations");
            waitUntil(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null
                        && SwingTestSupport.spoken(button).endsWith("(1.2.3)");
            });
            assertEquals("Install latest MekHQ Core (1.2.3)", SwingTestSupport.spoken(primary));
            assertEquals(QuickInstallSnapshot.DEFAULT_KEY,
                    new QuickInstallOption.Key(OfficialRepository.MEKHQ, FollowChannel.CORE));
            assertEquals(List.of(
                            new QuickInstallOption.Key(OfficialRepository.MEGAMEK, FollowChannel.CORE),
                            new QuickInstallOption.Key(OfficialRepository.LAB, FollowChannel.CORE)),
                    QuickInstallSnapshot.menuKeys(true).subList(0, 2));
            int catalogRequests = services.catalogRequests.get();

            invokeKeyBinding(primary, KeyStroke.getKeyStroke(
                    KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK));
            waitUntil(() -> split.popupMenu().isVisible());
            JPopupMenu popup = split.popupMenu();
            waitUntil(() -> popup.getComponent(0).isEnabled());
            assertEquals(5, popup.getComponentCount());
            List<String> menuLabels = java.util.Arrays.stream(popup.getComponents())
                    .map(JMenuItem.class::cast).map(JMenuItem::getText).toList();
            assertEquals(List.of(
                            "Install latest MegaMek Core (1.2.3)",
                            "Install latest MegaMekLab Core (1.2.3)",
                            "Install latest MekHQ Experimental (1.2.4)",
                            "Install latest MegaMek Experimental (1.2.4)",
                            "Install latest MegaMekLab Experimental (1.2.4)"),
                    menuLabels);
            assertFalse(menuLabels.contains("Choose another version or application…"));
            assertTrue(menuLabels.stream().noneMatch(label -> label.contains("Advanced")));
            assertEquals(0, services.plans.get());
            assertEquals(0, services.releaseFetches.get());
            assertEquals(catalogRequests, services.catalogRequests.get(),
                    "opening the menu must start zero new metadata requests");
            invokePopupEscape(popup);
            waitUntil(() -> !popup.isVisible());

            for (int index = 0; index < QuickInstallSnapshot.menuKeys(true).size(); index++) {
                QuickInstallOption.Key key = QuickInstallSnapshot.menuKeys(true).get(index);
                int itemIndex = index;
                waitUntil(() -> popup.getComponent(itemIndex).isEnabled());
                SwingUtilities.invokeAndWait(options::doClick);
                invokeMenuSelection((JMenuItem) popup.getComponent(index));
                String version = key.channel() == FollowChannel.CORE
                        ? "1.2.3" : "1.2.4";
                JDialog alternate = waitDialog(frame, VersionDisplay.installLatest(
                        display(key.repository()), key.channel().toString(), version));
                assertEquals("", ((JLabel) find(frame, "homeStatusLabel")).getText(),
                        "a visible quote must not retain a checking status");
                assertEquals(key, services.plannedChoices.get(index));
                assertEquals(index + 1, services.plans.get());
                assertEquals(0, services.installs.get());
                ReleaseCatalog.Asset plannedAsset =
                        services.quickInstallSnapshot.option(key).asset();
                assertNormalInstallQuote(alternate, key.repository(), key.channel(), version,
                        plannedAsset, services.destination);
                if (index == 0) {
                    assertComponentsWithin(alternate, List.of(
                            "normalInstallSummary", "normalInstallDestination",
                            "changeNormalLocationButton",
                            "cancelNormalInstallButton", "confirmNormalInstallButton"));
                    invokeDialogEscape(alternate);
                } else if (index == 1) {
                    JButton staleInstall = find(alternate, "confirmNormalInstallButton");
                    SwingUtilities.invokeAndWait(() -> {
                        alternate.dispatchEvent(new WindowEvent(
                                alternate, WindowEvent.WINDOW_CLOSING));
                        staleInstall.doClick();
                    });
                    assertEquals(index + 1, services.plans.get(),
                            "a closed quote cannot invoke a retained action");
                    assertEquals(0, services.installs.get());
                } else {
                    SwingUtilities.invokeAndWait(
                            () -> ((JButton) find(alternate,
                                    "cancelNormalInstallButton")).doClick());
                }
                waitUntil(() -> !alternate.isDisplayable());
            }
            assertEquals(catalogRequests, services.catalogRequests.get(),
                    "quote cancellation and reopening reuse the one session snapshot");
            assertEquals("", ((JLabel) find(frame, "homeStatusLabel")).getText());
            waitUntil(() -> {
                JButton button = find(frame, "downloadAndInstallButton");
                return button != null && SwingTestSupport.spoken(button).endsWith("(1.2.3)");
            });
            assertEquals(0, services.releaseFetches.get());
            assertFalse(Files.exists(temp.resolve("registry.json")));

            services.planStarted = new CountDownLatch(1);
            services.releasePlan = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(primary::doClick);
            assertTrue(services.planStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(onEdt(primary::isEnabled));
            assertFalse(onEdt(options::isEnabled));
            services.releasePlan.countDown();
            JDialog confirmation =
                    waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            assertEquals(FollowChannel.CORE, services.lastPlannedChannel);
            assertEquals(OfficialRepository.MEKHQ, services.lastPlannedRepository);
            assertEquals(QuickInstallSnapshot.menuKeys(true).size() + 1, services.plans.get());
            assertTrue(onEdt(primary::isEnabled));
            assertTrue(onEdt(options::isEnabled));
            assertNull(find(confirmation, "downloadProductCombo"));
            assertNull(find(confirmation, "downloadChannelCombo"));
            assertNull(find(confirmation, "changeNormalJavaButton"));
            assertNormalInstallQuote(confirmation, OfficialRepository.MEKHQ,
                    FollowChannel.CORE, "1.2.3",
                    services.quickInstallSnapshot.option(new QuickInstallOption.Key(
                            OfficialRepository.MEKHQ, FollowChannel.CORE)).asset(),
                    services.destination);

            services.installStarted = new CountDownLatch(1);
            services.releaseInstall = new CountDownLatch(1);
            JButton install = find(confirmation, "confirmNormalInstallButton");
            SwingUtilities.invokeAndWait(() -> {
                install.doClick();
                install.doClick();
                confirmation.dispose();
            });
            assertTrue(services.installStarted.await(
                    5, java.util.concurrent.TimeUnit.SECONDS));
            JDialog progress =
                    waitDialog(frame, "Installing MekHQ Core (1.2.3)");
            assertEquals("", ((JLabel) find(frame, "homeStatusLabel")).getText(),
                    "the progress dialog is the only active-operation status surface");
            assertEquals("Cancel",
                    ((JButton) find(progress, "operationCancelButton")).getText());
            assertTrue(find(progress, "operationCancelButton").isVisible());
            assertFalse(find(progress, "repairNormalInstallButton").isVisible());
            assertFalse(find(progress, "operationViewDetailsButton").isVisible());
            assertNull(find(progress, "operationViewLogsButton"));
            assertNull(find(progress, "copyOperationDetailsButton"));
            assertNull(find(progress, "normalInstallProgressLog"));
            saveReviewImage("install-progress.png", progress);
            services.releaseInstall.countDown();
            assertNotNull(waitButton(frame, "launch-megamek-button"));
            assertNull(find(frame, "installationReadyNotice"));
            assertNoShowingDialog(frame, "Install complete");
            assertNoDisplayableProgress(frame);
            assertNotNull(waitButton(frame, "launch-mekhq-button"));
            assertNotNull(waitButton(frame, "launch-lab-button"));
            HomeLaunchSplitButton megamekSplit =
                    find(frame, "launch-megamek-split-button");
            HomeLaunchSplitButton mekhqSplit = find(frame, "launch-mekhq-split-button");
            HomeLaunchSplitButton labSplit = find(frame, "launch-lab-split-button");
            assertNotNull(megamekSplit);
            assertNotNull(mekhqSplit);
            assertNotNull(labSplit);
            assertTrue(megamekSplit.hasOptions());
            assertTrue(mekhqSplit.hasOptions());
            assertTrue(labSplit.hasOptions());
            List<HomeLaunchSplitButton> launchControls =
                    List.of(megamekSplit, mekhqSplit, labSplit);
            List<String> productNames = List.of("MegaMek", "MekHQ", "MegaMekLab");
            for (int index = 0; index < launchControls.size(); index++) {
                assertEquals(List.of("Other copy · " + productNames.get(index)
                                + " (1.2.3)"),
                        launchControls.get(index).menuItems().stream().map(JMenuItem::getText).toList(),
                        "every actual Main product gets its matching alternate menu");
            }
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(680, 470);
                frame.validate();
            });
            assertTrue(labSplit.getY() > megamekSplit.getY(),
                    "three launch controls wrap when the compact deck cannot fit one row");
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(900, 600);
                frame.validate();
            });
            assertEquals(megamekSplit.getWidth(), mekhqSplit.getWidth());
            assertEquals(mekhqSplit.getWidth(), labSplit.getWidth());
            assertFalse(megamekSplit.primaryButton().isContentAreaFilled(),
                    "managed launch controls use vector painting rather than OS white buttons");
            assertNull(find(frame, "installationUpdateSummary"));
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(1180, 760);
                frame.validate();
            });
            saveReviewImage("managed-home.png", frame);

            int selections = services.selections.get();
            SwingTestSupport.awaitSettled(frame);
            services.launchExit = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(megamekSplit.optionsButton()::doClick);
            waitUntil(() -> megamekSplit.popupMenu().isVisible());
            invokeMenuSelection(megamekSplit.menuItems().get(0));
            waitUntil(() -> services.launched);
            assertEquals(services.second, services.launchedRecord);
            assertEquals("megamek", services.launchedProduct);
            assertNull(services.previewedRecord,
                    "direct alternate launch does not build a visible command preview");
            assertEquals(selections, services.selections.get(),
                    "alternate launch performs no preference mutation");
            assertEquals(services.first.id(), services.main.id());
            assertTrue(onEdt(() -> frame.getGlassPane().isVisible()),
                    "the launcher shows the launching card while the game starts");
            SwingTestSupport.awaitCondition("launcher minimised once the game is up", () ->
                    (onEdt(frame::getExtendedState) & javax.swing.JFrame.ICONIFIED) != 0);
            services.launchExit.countDown();
            assertNoShowingDialog(frame, "Confirm launch");
            assertNoShowingDialog(frame, "Game finished");
            JButton launchedButton = megamekSplit.primaryButton();
            waitUntil(() -> services.launchAttempts.get() == 1
                    && find(frame, "launch-megamek-button") != launchedButton
                    && find(frame, "launch-megamek-button") != null
                    && ((JButton) find(frame, "launch-megamek-button")).isEnabled());
            SwingUtilities.invokeAndWait(() ->
                    frame.setExtendedState(javax.swing.JFrame.NORMAL));

            assertEquals(1, services.installs.get());
            assertEquals(FollowChannel.CORE, services.installedChannel);
            assertTrue(services.launched);

            JButton installations = waitButton(frame, "manageInstallationsButton");
            SwingUtilities.invokeAndWait(installations::doClick);
            assertNotNull(waitButton(frame, "manageAddExistingButton"));
            JButton exactPicker = waitButton(frame, "installAnotherVersionButton");
            assertNotNull(exactPicker);
            SwingUtilities.invokeAndWait(exactPicker::doClick);
            JDialog picker = waitDialog(frame, "Install another version");
            assertEquals(0, services.releaseFetches.get(),
                    "the deferred picker waits for an explicit fetch or browse action");
            saveReviewImage("release-picker.png", picker);
            SwingUtilities.invokeAndWait(picker::dispose);
            assertNotNull(find(frame, "installationCardsScrollPane"));
            saveReviewImage("installations.png", frame);
            JPanel cards = find(frame, "installationCards");
            assertEquals(FirstLaunchPanel.BACKGROUND, cards.getBackground());
            JPanel firstCard = find(frame, "installationCard-" + services.first.id());
            assertEquals(FirstLaunchPanel.PANEL, firstCard.getBackground());
            assertNotNull(firstCard.getAccessibleContext().getAccessibleName());
            JCheckBox automatic = find(frame,
                    "checkOnOpenCheckbox-" + services.first.id());
            assertNotNull(automatic);
            assertTrue(automatic.isSelected());
            assertNotNull(automatic.getAccessibleContext().getAccessibleName());
            assertNotNull(automatic.getAccessibleContext().getAccessibleDescription());
            assertEquals(KeyEvent.VK_C, automatic.getMnemonic());
            JButton firstMenu = waitButton(frame,
                    "installationMenuButton-" + services.first.id());
            assertNotNull(firstMenu);
            JButton manualCheck = waitButton(frame, "checkUpdatesButton");
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(680, 470);
                frame.validate();
            });
            Rectangle automaticBounds = SwingUtilities.convertRectangle(
                    automatic.getParent(), automatic.getBounds(), firstCard);
            Rectangle menuBounds = SwingUtilities.convertRectangle(
                    firstMenu.getParent(), firstMenu.getBounds(), firstCard);
            Rectangle manualBounds = SwingUtilities.convertRectangle(
                    manualCheck.getParent(), manualCheck.getBounds(), firstCard);
            assertTrue(Math.abs(menuBounds.y * 2 + menuBounds.height - firstCard.getHeight()) <= 1,
                    "More is vertically centered in the managed card");
            assertTrue(Math.abs(manualBounds.y * 2 + manualBounds.height - firstCard.getHeight()) <= 1,
                    "Check is vertically centered in the managed card");
            assertFalse(automaticBounds.intersects(menuBounds));
            assertFalse(automaticBounds.intersects(manualBounds));
            assertNotNull(waitButton(frame,
                    "installationMenuButton-" + services.second.id()));
            assertNull(find(frame, "checkOnOpenCheckbox-" + services.second.id()),
                    "managed-incomplete cards must not expose automatic checks");
            JPopupMenu cardMenu = SwingTestSupport.installationMenu(frame, services.first.id());
            List<String> topLevelPreferences = java.util.Arrays.stream(cardMenu.getComponents())
                    .filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
                    .map(JMenuItem::getText)
                    .filter(text -> text.startsWith("Use as preferred for")).toList();
            assertEquals(List.of("Use as preferred for all applications",
                    "Use as preferred for"), topLevelPreferences,
                    "a suite copy offers one all-applications action and a per-application submenu");
            javax.swing.JMenu perApplication = find(cardMenu,
                    "preferForSubmenu-" + services.first.id());
            assertNotNull(perApplication);
            assertEquals(List.of("MegaMek", "MekHQ", "MegaMekLab"),
                    java.util.Arrays.stream(perApplication.getMenuComponents())
                            .map(JMenuItem.class::cast).map(JMenuItem::getText).toList());
            SwingUtilities.invokeAndWait(() ->
                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
            assertNull(find(frame, "updateAllButton"), "there is no bulk update action");
            JButton settings = waitButton(frame, "settingsButton");
            SwingUtilities.invokeAndWait(settings::doClick);
            assertNotNull(waitButton(frame, "viewOperationLogsButton"));
            saveReviewImage("settings.png", frame);
            JButton home = waitButton(frame, "homeButton");
            waitUntil(home::isEnabled);
            SwingUtilities.invokeAndWait(home::doClick);
            assertNull(find(frame, "installationReadyNotice"));
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void browsedChangeLocationRetainsCapturedRecordWhenANewerRecordReusesTheTag() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("browsed-location.json"));
        services.capturedTargetKind = NormalInstallService.TargetKind.BROWSED_EXACT;
        Path changed = temp.resolve("browsed-new-location").toAbsolutePath().normalize();
        String capturedSource = services.quickInstallSnapshot.option(QuickInstallSnapshot.DEFAULT_KEY)
                .target().source();
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, (parent, suggested, name) -> changed));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog firstQuote = waitDialog(frame, "Install MekHQ Core (1.2.3)");
            services.currentBrowsedSource = SuiteTestData.recordUri("1.02.04").toString();
            assertFalse(capturedSource.equals(services.currentBrowsedSource));
            JButton change = find(firstQuote, "changeNormalLocationButton");
            SwingUtilities.invokeAndWait(change::doClick);
            waitUntil(() -> !firstQuote.isDisplayable());
            JDialog changedQuote = waitDialog(frame, "Install MekHQ Core (1.2.3)");
            assertEquals(List.of(capturedSource, capturedSource), services.plannedSources);
            assertEquals(List.of(services.destination, changed), services.plannedDestinations);
            assertEquals(0, services.installs.get());
            JButton cancel = find(changedQuote, "cancelNormalInstallButton");
            SwingUtilities.invokeAndWait(cancel::doClick);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void unplannableSuggestedFolderOffersChangeLocationAndReplans() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("unplannable-location.json"));
        services.unplannableDestination = services.destination;
        Path changed = temp.resolve("writable-parent").resolve("MekHQ Core")
                .toAbsolutePath().normalize();
        AtomicReference<Path> suggestedParent = new AtomicReference<>();
        AtomicReference<String> suggestedName = new AtomicReference<>();
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, (parent, suggested, name) -> {
            suggestedParent.set(suggested);
            suggestedName.set(name);
            return changed;
        }));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog failure = waitDialog(frame, "Could not prepare download");
            assertEquals("Change location", SwingTestSupport.label(
                    find(failure, "launcherAlertButton1")));
            SwingTestSupport.click(failure, "launcherAlertButton1");
            JDialog quote = waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            assertEquals(services.destination.getParent(), suggestedParent.get());
            assertEquals("MekHQ Core", suggestedName.get(),
                    "folder names carry no version because updates keep the folder");
            assertEquals(List.of(services.destination, changed), services.plannedDestinations);
            assertEquals(changed.toString(), ((javax.swing.text.JTextComponent)
                    find(quote, "normalInstallDestination")).getText());
            assertEquals(0, services.installs.get());
            JButton cancel = find(quote, "cancelNormalInstallButton");
            SwingUtilities.invokeAndWait(cancel::doClick);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void changeLocationDisposesTheOldQuoteAndReplansBeforeReconfirmation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("change-location.json"));
        Path changed = temp.resolve("chosen-parent").resolve("MekHQ Core")
                .toAbsolutePath().normalize();
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services,
                (parent, suggested, name) -> changed));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog firstQuote =
                    waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            int catalogBeforeChange = services.catalogRequests.get();
            assertEquals(services.destination.toString(),
                    ((javax.swing.text.JTextComponent) find(firstQuote, "normalInstallDestination")).getText());

            JButton change = find(firstQuote, "changeNormalLocationButton");
            SwingUtilities.invokeAndWait(() -> {
                change.doClick();
                change.doClick();
            });
            waitUntil(() -> !firstQuote.isDisplayable());
            JDialog changedQuote =
                    waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            assertEquals("", ((JLabel) find(frame, "homeStatusLabel")).getText());
            assertEquals(2, services.plans.get(), "Change location prepares one fresh plan");
            assertEquals(List.of(services.destination, changed),
                    services.plannedDestinations);
            assertEquals(changed.toString(),
                    ((javax.swing.text.JTextComponent) find(changedQuote, "normalInstallDestination")).getText());
            assertEquals(0, services.installs.get());
            assertEquals(catalogBeforeChange, services.catalogRequests.get(),
                    "replanning does not briefly resume or reload first-launch choices");

            JButton cancel = find(changedQuote, "cancelNormalInstallButton");
            SwingUtilities.invokeAndWait(() -> {
                cancel.doClick();
                cancel.doClick();
                changedQuote.dispose();
            });
            waitUntil(() -> !changedQuote.isDisplayable());
            assertEquals(catalogBeforeChange, services.catalogRequests.get(),
                    "cancelling the changed quote retains the session snapshot");
            assertEquals("", ((JLabel) find(frame, "homeStatusLabel")).getText());
            assertEquals(0, services.installs.get());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void quoteFolderNameIsValidatedInlineAndInstallsIntoTheRenamedFolder() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("rename-folder.json"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services,
                (parent, suggested, name) -> {
                    throw new AssertionError("renaming the folder needs no folder picker");
                }));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog quote = waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            javax.swing.text.JTextComponent name = find(quote, "normalInstallFolderName");
            javax.swing.text.JTextComponent location = find(quote, "normalInstallDestination");
            JLabel problem = find(quote, "normalInstallFolderNameProblem");
            JButton install = find(quote, "confirmNormalInstallButton");
            assertTrue(name.isEditable());
            assertEquals(services.destination.getFileName().toString(), name.getText());
            assertTrue(install.isEnabled());

            SwingUtilities.invokeAndWait(() -> name.setText("../escape"));
            assertFalse(install.isEnabled(), "an unsafe name cannot be installed");
            assertFalse(problem.getText().isBlank());

            Files.createDirectories(services.destination.resolveSibling("Existing"));
            SwingUtilities.invokeAndWait(() -> name.setText("Existing"));
            assertFalse(install.isEnabled(), "an existing folder cannot be installed into");
            assertFalse(problem.getText().isBlank());

            Path renamed = services.destination.resolveSibling("MekHQ-E");
            SwingUtilities.invokeAndWait(() -> name.setText(" MekHQ-E "));
            assertTrue(install.isEnabled());
            assertTrue(problem.getText().isBlank());
            assertEquals(renamed.toString(), location.getText(),
                    "the full location previews the renamed folder");

            JButton change = find(quote, "changeNormalLocationButton");
            CountDownLatch gate = new CountDownLatch(1);
            services.retargetGate = gate;
            services.retargetFailure = new IOException("install parent is not writable");
            SwingUtilities.invokeAndWait(install::doClick);
            waitUntil(() -> services.retargetedDestinations.size() == 1);
            onEdt(() -> {
                assertFalse(install.isEnabled(), "the quote stays locked while rechecking");
                assertFalse(change.isEnabled());
                assertFalse(name.isEditable());
                return null;
            });
            gate.countDown();
            services.retargetGate = null;
            waitUntil(install::isEnabled);
            assertTrue(quote.isDisplayable(), "a failed recheck keeps the quote open");
            assertFalse(problem.getText().isBlank());
            assertTrue(name.isEditable(), "the player can retry after a failed recheck");
            assertEquals(0, services.installs.get());

            services.retargetFailure = null;
            SwingUtilities.invokeAndWait(install::doClick);
            waitUntil(() -> services.installs.get() == 1);
            assertFalse(services.retargetedOnEdt, "the recheck runs off the event thread");
            assertEquals(List.of(renamed, renamed), services.retargetedDestinations);
            assertEquals(List.of(renamed), services.installedDestinations);
            assertEquals(1, services.plans.get(),
                    "renaming the folder does not refetch release metadata");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void changeLocationKeepsTheTypedFolderNameAndAnUnchangedNameSkipsTheRecheck()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("keep-folder-name.json"));
        Path changed = temp.resolve("other-parent").resolve("MekHQ-E")
                .toAbsolutePath().normalize();
        AtomicReference<String> suggestedName = new AtomicReference<>();
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, (parent, suggested, name) -> {
            suggestedName.set(name);
            return changed;
        }));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog firstQuote = waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            javax.swing.text.JTextComponent name = find(firstQuote, "normalInstallFolderName");
            SwingUtilities.invokeAndWait(() -> name.setText("MekHQ-E"));
            JButton change = find(firstQuote, "changeNormalLocationButton");
            SwingUtilities.invokeAndWait(change::doClick);
            waitUntil(() -> !firstQuote.isDisplayable());
            assertEquals("MekHQ-E", suggestedName.get());

            JDialog changedQuote = waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            assertEquals("MekHQ-E", ((javax.swing.text.JTextComponent)
                    find(changedQuote, "normalInstallFolderName")).getText());
            JButton install = find(changedQuote, "confirmNormalInstallButton");
            SwingUtilities.invokeAndWait(install::doClick);
            waitUntil(() -> services.installs.get() == 1);
            assertEquals(List.of(), services.retargetedDestinations,
                    "the planned folder installs as reviewed");
            assertEquals(List.of(changed), services.installedDestinations);
        } finally {
            dispose(frame);
        }
    }

    @Test
    void humanDownloadSizesUseStableBinaryUnitsWithoutOverflow() {
        assertEquals("0 bytes", NormalInstallConfirmationDialog.formatBinaryBytes(0));
        assertEquals("1 byte", NormalInstallConfirmationDialog.formatBinaryBytes(1));
        assertEquals("1.0 KB", NormalInstallConfirmationDialog.formatBinaryBytes(1L << 10));
        assertEquals("657.7 MB",
                NormalInstallConfirmationDialog.formatBinaryBytes(689_648_435L));
        assertEquals("1.0 GB",
                NormalInstallConfirmationDialog.formatBinaryBytes(1L << 30));
        assertTrue(NormalInstallConfirmationDialog.formatBinaryBytes(Long.MAX_VALUE)
                .endsWith(" GB"));
        assertThrows(IllegalArgumentException.class,
                () -> NormalInstallConfirmationDialog.formatBinaryBytes(-1));
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void latestMekHQExperimentalCompletesThroughSharedInstallerAndShowsExperimental()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("experimental.json"));
        services.showExperimental = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton options = waitButton(frame, "downloadOptionsButton");
            FirstLaunchSplitButton split = waitFor(
                    () -> find(frame, "firstLaunchSplitButton"));
            waitUntil(options::isEnabled);
            SwingUtilities.invokeAndWait(options::doClick);
            waitUntil(() -> split.popupMenu().isVisible());
            waitUntil(() -> split.popupMenu().getComponent(2).isEnabled());
            invokeMenuSelection((JMenuItem) split.popupMenu().getComponent(2));

            JDialog confirmation =
                    waitDialog(frame, "Install latest MekHQ Experimental (1.2.4)");
            assertNormalInstallQuote(confirmation, OfficialRepository.MEKHQ,
                    FollowChannel.EXPERIMENTAL, "1.2.4",
                    services.quickInstallSnapshot.option(new QuickInstallOption.Key(
                            OfficialRepository.MEKHQ, FollowChannel.EXPERIMENTAL)).asset(),
                    services.destination);
            assertEquals(0, services.installs.get(),
                    "confirmation must precede the shared install backend");
            SwingUtilities.invokeAndWait(
                    () -> ((JButton) find(confirmation,
                            "confirmNormalInstallButton")).doClick());
            assertNotNull(waitButton(frame, "launch-mekhq-button"));
            assertNull(find(frame, "installationReadyNotice"));
            assertNoShowingDialog(frame, "Install complete");
            assertNoDisplayableProgress(frame);

            assertEquals("Launch MekHQ Experimental (1.2.4)",
                    SwingTestSupport.spoken(waitButton(frame, "launch-mekhq-button")));
            assertEquals(FollowChannel.EXPERIMENTAL, services.lastPlannedChannel);
            assertEquals(FollowChannel.EXPERIMENTAL, services.installedChannel);
            assertEquals(1, services.plans.get());
            assertEquals(1, services.installs.get());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void showExperimentalSettingIsSavedAndWidensTheReleasePicker() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("opt-in.json"));
        services.installed = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertEquals(1, pickerChannelCount(frame),
                    "Core is the only offered channel by default");

            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            JCheckBox checkbox = waitFor(
                    () -> find(frame, "showExperimentalReleasesCheckbox"));
            assertFalse(checkbox.isSelected());
            assertEquals("Show Experimental game releases", checkbox.getText());
            JLabel warning = find(frame, "experimentalReleasesWarning");
            assertTrue(warning.getText().contains("may break things"));

            SwingTestSupport.startClick(frame, "showExperimentalReleasesCheckbox");
            JDialog cancelled = waitDialog(frame, LauncherFrame.EXPERIMENTAL_CONFIRM_TITLE);
            assertTrue(LauncherFrame.EXPERIMENTAL_CONFIRM_MESSAGE.contains("for testing"));
            assertTrue(LauncherFrame.EXPERIMENTAL_CONFIRM_MESSAGE.contains(
                    "may break or be incomplete"));
            SwingTestSupport.clickText(cancelled, "Cancel");
            waitUntil(() -> !cancelled.isShowing());
            assertFalse(onEdt(checkbox::isSelected), "cancel leaves the box unticked");
            assertFalse(services.showExperimental, "cancel saves nothing");

            SwingTestSupport.startClick(frame, "showExperimentalReleasesCheckbox");
            JDialog confirmed = waitDialog(frame, LauncherFrame.EXPERIMENTAL_CONFIRM_TITLE);
            SwingTestSupport.click(confirmed, "launcherAlertButton0");
            waitUntil(() -> services.showExperimental);
            assertTrue(onEdt(checkbox::isSelected));

            assertEquals(2, pickerChannelCount(frame),
                    "opting in offers Experimental without changing installed channels");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void gameCrashIsShownAsTheGamesCrashAndReportedToTheGame() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("crash.json"));
        services.installed = true;
        services.launchExitCode = 1;
        services.writesCrashLog = true;
        Path root = Path.of(services.first.canonicalRoot());
        Path logs = Files.createDirectories(root.resolve("logs"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingTestSupport.awaitSettled(frame);
            SwingUtilities.invokeAndWait(() -> frame.launchDirectly(services.first, "mekhq"));
            JDialog crashed = waitDialog(frame, "MekHQ crashed");
            String details = onEdt(() -> ((JTextArea) find(crashed, "errorDetails")).getText());
            assertTrue(details.contains("Java crashed inside MekHQ"), details);
            assertTrue(details.contains("Exit code: 1\n"), details);
            assertTrue(details.contains("Crash log: "
                    + GameCrash.crashLogFile(root, services.launchTag)), details);
            assertTrue(details.contains("Game logs folder: " + logs), details);
            JButton report = find(crashed, "reportErrorButton");
            assertEquals("Opens the MekHQ bug report form",
                    report.getAccessibleContext().getAccessibleDescription(),
                    "the report link leads to the game's tracker, not the launcher's");
            assertNoShowingDialog(frame, "Game exited with code 1");
            SwingUtilities.invokeAndWait(crashed::dispose);
        } finally {
            dispose(frame);
        }
    }

    private static int pickerChannelCount(LauncherFrame frame) throws Exception {
        SwingUtilities.invokeAndWait(frame::downloadDialog);
        JDialog picker = waitFor(() -> {
            for (java.awt.Window window : frame.getOwnedWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()
                        && find(dialog, "downloadChannelCombo") != null) return dialog;
            }
            return null;
        });
        int count = onEdt(() -> ((javax.swing.JComboBox<?>) find(picker,
                "downloadChannelCombo")).getItemCount());
        SwingUtilities.invokeAndWait(picker::dispose);
        return count;
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void concurrentMainIsPreservedAndInstallNoticePointsToInstallations() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("concurrent-main.json"));
        services.installBecameMain = false;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton primary = waitButton(frame, "downloadAndInstallButton");
            waitUntil(primary::isEnabled);
            SwingUtilities.invokeAndWait(primary::doClick);
            JDialog confirmation =
                    waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            SwingUtilities.invokeAndWait(
                    () -> ((JButton) find(confirmation,
                            "confirmNormalInstallButton")).doClick());

            assertNotNull(waitButton(frame, "launch-megamek-button"));
            assertNull(find(frame, "installationReadyNotice"));
            assertNull(find(frame, "mainInstallationName"),
                    "managed Home has no visible global Main block");
            assertNotNull(find(frame, "launch-megamek-button"),
                    "Home continues to show the existing preferred application action");
            assertNoShowingDialog(frame, "Install complete");
            assertNoDisplayableProgress(frame);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void publishedNormalFailureRevealsRepairOnlyInCompactFailureState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("published-failure.json"));
        services.installFailure = new NormalInstallService.PublishedInstallationException(
                services.destination, "fixture-installation",
                "The published copy needs setup repair.", null);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton download = waitButton(frame, "downloadAndInstallButton");
            waitUntil(download::isEnabled);
            SwingUtilities.invokeAndWait(download::doClick);
            JDialog confirmation =
                    waitDialog(frame, "Install latest MekHQ Core (1.2.3)");
            SwingUtilities.invokeAndWait(
                    () -> ((JButton) find(confirmation,
                            "confirmNormalInstallButton")).doClick());

            JDialog failure = waitDialog(frame, "Copy retained — setup needs repair");
            JButton repair = find(failure, "repairNormalInstallButton");
            JButton close = find(failure, "operationCancelButton");
            assertTrue(repair.isEnabled());
            assertTrue(repair.isVisible());
            assertEquals("Close", close.getText());
            assertTrue(find(failure, "operationViewDetailsButton").isVisible());
            assertNull(find(failure, "operationViewLogsButton"));
            assertNull(find(failure, "copyOperationDetailsButton"));
            assertNoShowingDialog(frame, "Installing MekHQ Core (1.2.3) failed");
            assertNoShowingDialog(frame, "Install complete");

            SwingUtilities.invokeAndWait(repair::doClick);
            assertNotNull(waitButton(frame, "manageAddExistingButton"));
            assertFalse(failure.isDisplayable());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void whatsNewOnHomeShowsTheInstalledVersion() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("whats-new.json"));
        services.installed = true;
        InstallationRecord older = new InstallationRecord(services.second.id(), services.second.name(),
                services.second.canonicalRoot(), "0.50.07.1", services.second.products(),
                services.second.pin(), false, services.second.registeredAt());
        InstallationRecord newer = new InstallationRecord(services.first.id(), services.first.name(),
                services.first.canonicalRoot(), "0.51.01.5", services.first.products(),
                services.first.pin(), false, services.first.registeredAt());
        services.preferredApplications = Map.of("megamek", newer, "lab", newer, "mekhq", older);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton whatsNew = waitButton(frame, "whatsNewButton");
            onEdt(() -> {
                java.awt.Container navigation = (java.awt.Container) find(frame, "managedHomeNavigation");
                assertEquals(List.of("manageInstallationsButton", "settingsButton"),
                        java.util.Arrays.stream(navigation.getComponents()).map(Component::getName).toList());
                java.awt.Container help = (java.awt.Container) find(frame, "helpLinks");
                assertEquals(List.of("whatsNewButton", "reportBugButton"),
                        java.util.Arrays.stream(help.getComponents()).map(Component::getName).toList());
                java.awt.Container community = (java.awt.Container) find(frame, "communityLinks");
                assertEquals(List.of("openDiscordButton", "playOnlineButton"),
                        java.util.Arrays.stream(community.getComponents()).map(Component::getName).toList());
                assertNull(find(frame, "homeNewsLinks"), "What's new left the news footer");
                Component row = find(frame, "managedHomeNavigationRow");
                java.awt.Rectangle nav = SwingUtilities.convertRectangle(navigation.getParent(),
                        navigation.getBounds(), row);
                for (Component link : help.getComponents()) {
                    java.awt.Rectangle bounds = SwingUtilities.convertRectangle(link.getParent(),
                            link.getBounds(), row);
                    assertTrue(bounds.x + bounds.width <= nav.x, link.getName() + " sits left of the navigation");
                    assertTrue(link.getWidth() >= link.getPreferredSize().width,
                            link.getName() + " keeps its full text on one line");
                }
                for (Component link : community.getComponents()) {
                    java.awt.Rectangle bounds = SwingUtilities.convertRectangle(link.getParent(),
                            link.getBounds(), row);
                    assertTrue(bounds.x >= nav.x + nav.width, link.getName() + " sits right of the navigation");
                }
                assertTrue(whatsNew instanceof LauncherLink);
                return null;
            });
            SwingUtilities.invokeAndWait(whatsNew::doClick);
            JDialog dialog = waitDialog(frame, WhatsNewDialog.TITLE);
            SwingTestSupport.awaitCondition("What's new loaded", () -> !services.whatsNewRequests.isEmpty());
            assertEquals(List.of("home {MEGAMEK=0.51.01.5, LAB=0.51.01.5, MEKHQ=0.50.07.1}"),
                    services.whatsNewRequests, "each application is described at its own preferred version");
            SwingTestSupport.awaitCondition("one tab per application", () -> onEdt(() -> {
                Component tabs = find(dialog, "whatsNewTabs");
                return tabs instanceof javax.swing.JTabbedPane pane && pane.getTabCount() == 2
                        && "Launcher".equals(pane.getTitleAt(1));
            }));
            SwingUtilities.invokeAndWait(dialog::dispose);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void installationCardsDoNotSilentlyChangePreferencesAndBlockersStayActionable()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("multi.json"));
        services.installed = true;
        services.pending = true;
        services.main = services.firstWithoutJava;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton installations = waitButton(frame, "manageInstallationsButton");
            onEdt(() -> {
                assertNull(find(frame, "resolveHomeBlockerButton"));
                java.awt.Component blocker = find(frame, "homeActionRequiredMessage");
                assertNotNull(blocker);
                frame.validate();
                java.awt.Component deck = find(frame, "managedHomeDeck");
                java.awt.Component launches = find(frame, "homeLaunchActions");
                java.awt.Component navigation = find(frame, "managedHomeNavigationRow");
                java.awt.Rectangle launchBounds = SwingUtilities.convertRectangle(
                        launches.getParent(), launches.getBounds(), deck);
                java.awt.Rectangle navigationBounds = SwingUtilities.convertRectangle(
                        navigation.getParent(), navigation.getBounds(), deck);
                java.awt.Rectangle blockerBounds = SwingUtilities.convertRectangle(
                        blocker.getParent(), blocker.getBounds(), deck);
                assertEquals(navigationBounds.getCenterX(), launchBounds.getCenterX(), 1.5,
                        "the blocker message must not push the launch actions off center");
                assertEquals(navigationBounds.getCenterX(), blockerBounds.getCenterX(), 3.0);
                return null;
            });
            SwingUtilities.invokeAndWait(installations::doClick);
            assertNotNull(waitButton(frame,
                    "installationMenuButton-" + services.firstWithoutJava.id()));
            assertNotNull(waitButton(frame,
                    "installationMenuButton-" + services.second.id()));
            assertNull(find(frame, "makePreferredButton"),
                    "cards never turn selection into an implicit preference mutation");
            assertEquals(services.firstWithoutJava.id(), services.main.id());
            assertEquals(2, services.records.size(), "rendering cards must not move records");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void repairOffersSettingsResetAndReportsWhatItDid()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("reset-menu.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            for (boolean confirm : List.of(false, true)) {
                JPopupMenu popup = SwingTestSupport.installationMenu(frame, services.first.id());
                assertNull(find(popup, "resetPreferences-" + services.first.id()));
                JMenuItem repair = onEdt(() -> find(
                        popup, "repairInstallation-" + services.first.id()));
                assertEquals("Repair…", repair.getText());
                invokeMenuSelection(repair);
                JDialog dialog = waitDialog(frame, "Repair");
                JLabel consent = find(dialog, "launcherAlertMessage");
                String text = consent.getAccessibleContext().getAccessibleName();
                assertTrue(text.contains("Close MegaMek, MekHQ, and MegaMekLab"));
                assertTrue(text.contains("clears the unit cache"));
                assertTrue(text.contains("checks the game files"));
                assertTrue(text.contains("Nothing is downloaded unless"));
                assertTrue(text.contains("Your saves, campaigns, and custom files will stay"));
                assertFalse(text.contains(services.first.name()));
                JCheckBox option = find(dialog, "launcherAlertOption");
                assertFalse(option.isSelected(), "settings stay unless the player asks");
                assertTrue(option.getText().contains("reset settings"));
                if (confirm) SwingUtilities.invokeAndWait(option::doClick);
                click(dialog, confirm ? "Repair" : "Cancel");
                if (confirm) {
                    waitUntil(() -> services.resetCalls.get() == 1);
                    JDialog result = waitDialog(frame, "Repair complete");
                    String body = ((JLabel) find(result, "launcherAlertMessage"))
                            .getAccessibleContext().getAccessibleName();
                    assertTrue(body.contains("Cleared the unit cache"));
                    assertTrue(body.contains("backed up here:\n" + services.resetBackup));
                    assertTrue(body.contains("All game files are intact."));
                    click(result, "OK");
                } else {
                    assertEquals(0, services.tidies.get());
                    assertEquals(0, services.resetCalls.get());
                    clickShowingButton(frame, "homeButton");
                    clickShowingButton(frame, "manageInstallationsButton");
                }
            }
            assertEquals(1, services.tidies.get());
            assertEquals(1, services.resetPlans.get());
            assertEquals(0, services.repairs.get(), "intact files need no download");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void repairMenuIsOfferedForEveryCopyButWaitsForPendingRecovery() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("repair-menu.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            JPopupMenu menu = SwingTestSupport.installationMenu(frame, services.first.id());
            JMenuItem managed = find(menu, "repairInstallation-" + services.first.id());
            assertNotNull(managed);
            assertTrue(managed.isEnabled());
            SwingUtilities.invokeAndWait(() ->
                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
            JPopupMenu otherMenu = SwingTestSupport.installationMenu(frame, services.second.id());
            assertNotNull(find(otherMenu, "repairInstallation-" + services.second.id()),
                    "copies the launcher did not install can still be repaired offline");
            SwingUtilities.invokeAndWait(() ->
                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
            dispose(frame);
            services.pending = true;
            LauncherFrame pendingFrame = onEdt(() -> new LauncherFrame(services));
            try {
                SwingUtilities.invokeAndWait(pendingFrame::showWindow);
                clickShowingButton(pendingFrame, "manageInstallationsButton");
                JPopupMenu pendingMenu = SwingTestSupport.installationMenu(pendingFrame, services.first.id());
                JMenuItem pending = find(pendingMenu, "repairInstallation-" + services.first.id());
                assertFalse(pending.isEnabled());
            } finally {
                dispose(pendingFrame);
            }

        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void launchOptionsDialogCopiesTheCommandsForTheUnsavedForm() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("copy-commands.json"));
        services.installed = true;
        services.main = services.first;
        services.saveInstallationLaunchOptions(services.first,
                new LaunchOptions(3000, null, null, null, null, null));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            JPopupMenu menu = SwingTestSupport.installationMenu(frame, services.first.id());
            assertNull(onEdt(() -> find(menu, "copyLaunchCommands-" + services.first.id())),
                    "copying launch commands lives in the Launch options dialog");
            invokeMenuSelection(onEdt(() -> find(menu, "launchOptions-" + services.first.id())));
            JDialog dialog = SwingTestSupport.await("launch options dialog", () ->
                    java.util.Arrays.stream(frame.getOwnedWindows())
                            .filter(window -> window instanceof JDialog && window.isShowing()
                                    && "launchOptionsDialog".equals(window.getName()))
                            .map(JDialog.class::cast).findFirst().orElse(null));
            JButton reset = onEdt(() -> find(dialog, "restoreLaunchOptionsDefaultsButton"));
            waitUntil(() -> dialog.getFocusOwner() != null);
            assertTrue(SwingUtilities.isDescendingFrom(dialog.getFocusOwner(),
                    find(dialog, "launchOptionsForm")), "focus starts on the first option, not the reset link");
            SwingUtilities.invokeAndWait(() -> {
                reset.doClick();
                ((JButton) find(dialog, "copyLaunchCommandsButton")).doClick();
            });
            JLabel message = onEdt(() -> find(dialog, "launchOptionsMessage"));
            waitUntil(() -> message.getText().startsWith("Copied launch commands"));
            assertEquals(LaunchOptions.INHERIT, services.previewedOverrides,
                    "the copy uses the form as shown, not the saved options");
            assertEquals(3000, services.launchOptions().installation(services.first.id()).megamekHeapMb(),
                    "copying never saves");
            assertTrue(dialog.isShowing(), "the dialog stays open after copying");
            SwingUtilities.invokeAndWait(dialog::dispose);
        } finally {
            dispose(frame);
        }
    }

    @Test
    void repairCanOnlyBeCancelledBeforeItChangesAnything() throws Exception {
        FakeServices services = new FakeServices(temp.resolve("repair-cancel-before.json"));
        OperationContext cancelled = new OperationContext(OperationType.REPAIR);
        assertTrue(cancelled.requestCancellation().accepted());
        assertThrows(OperationCancelledException.class,
                () -> services.quickRepair(services.first, true, cancelled));
        assertEquals(0, services.tidies.get());
        assertEquals(0, services.resetCalls.get());

        services.repairManaged = true;
        services.cancelDuringCheck = true;
        OperationContext context = new OperationContext(OperationType.REPAIR);
        LauncherServices.QuickRepairResult result =
                services.quickRepair(services.first, true, context);
        assertFalse(services.checkCancellation.accepted(),
                "a cancel during the file check must not drop the completed steps");
        assertNotNull(result.settingsReset());
        assertNotNull(result.check());
        assertNull(result.checkError());
    }

    @Test
    void failedFileCheckKeepsTheCompletedRepairSteps() throws Exception {
        FakeServices services = new FakeServices(temp.resolve("repair-check-failure.json"));
        services.repairManaged = true;
        services.checkFailure = new IOException("cannot read MekHQ.jar");
        LauncherServices.QuickRepairResult result = services.quickRepair(services.first, true,
                new OperationContext(OperationType.REPAIR));
        assertEquals(1, services.tidies.get());
        assertNotNull(result.settingsReset());
        assertNull(result.check());
        assertTrue(result.checkError().contains("cannot read MekHQ.jar"), result.checkError());
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void repairReportsTheSettingsBackupWhenTheFileCheckFails() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("repair-check-failure-gui.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        services.checkFailure = new IOException("cannot read MekHQ.jar");
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            JPopupMenu menu = SwingTestSupport.installationMenu(frame, services.first.id());
            JMenuItem repair = onEdt(() -> find(menu, "repairInstallation-" + services.first.id()));
            invokeMenuSelection(repair);
            JDialog consent = waitDialog(frame, "Repair");
            SwingUtilities.invokeAndWait(() -> {
                JCheckBox option = find(consent, "launcherAlertOption");
                option.setSelected(true);
            });
            click(consent, "Repair");
            JDialog result = waitDialog(frame, "Repair complete");
            String body = ((JLabel) find(result, "launcherAlertMessage"))
                    .getAccessibleContext().getAccessibleName();
            assertTrue(body.contains("Settings were reset"), body);
            assertTrue(body.contains(services.resetBackup.toString()), body);
            assertTrue(body.contains("The game files could not be checked: cannot read MekHQ.jar"),
                    body);
            click(result, "OK");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void adoptedCopyRepairSkipsTheFileCheck() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("adopted-repair-menu.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        services.repairAdopted = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            JPopupMenu menu = SwingTestSupport.installationMenu(frame, services.first.id());
            JMenuItem repair = onEdt(() -> find(menu, "repairInstallation-" + services.first.id()));
            invokeMenuSelection(repair);
            JDialog consent = waitDialog(frame, "Repair");
            String text = ((JLabel) find(consent, "launcherAlertMessage"))
                    .getAccessibleContext().getAccessibleName();
            assertFalse(text.contains("checks the game files"));
            click(consent, "Repair");
            JDialog result = waitDialog(frame, "Repair complete");
            String body = ((JLabel) find(result, "launcherAlertMessage"))
                    .getAccessibleContext().getAccessibleName();
            assertTrue(body.contains("Cleared the unit cache"));
            assertFalse(body.contains("game files"));
            assertFalse(body.contains("Settings"));
            click(result, "OK");
            assertEquals(1, services.tidies.get());
            assertEquals(0, services.resetCalls.get());
            assertEquals(0, services.repairs.get());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void damagedFilesNeedSeparateConsentBeforeDownloading() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("repair-consent.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        services.missingFiles = List.of("MekHQ.jar");
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            for (boolean download : List.of(false, true)) {
                JPopupMenu repairMenu = SwingTestSupport.installationMenu(frame, services.first.id());
                JMenuItem repair = onEdt(() -> find(repairMenu, "repairInstallation-" + services.first.id()));
                invokeMenuSelection(repair);
                click(waitDialog(frame, "Repair"), "Repair");
                JDialog restore = waitDialog(frame, "Restore game files");
                String text = ((JLabel) find(restore, "launcherAlertMessage"))
                        .getAccessibleContext().getAccessibleName();
                assertTrue(text.contains("Cleared the unit cache"));
                assertTrue(text.contains("1 game file is missing."));
                assertTrue(text.contains("Download the release ("
                        + BinarySizeFormat.mebibytes(services.asset.size()) + ")"));
                assertTrue(text.contains("back them up first"));
                assertFalse(text.contains("v1.2.3"));
                assertFalse(text.contains("MekHQ.jar"));
                assertEquals(0, services.repairs.get());
                click(restore, download ? "Download and restore" : "Cancel");
            }
            waitUntil(() -> services.repairs.get() == 1);
            JDialog completed = waitDialog(frame, "Repair complete");
            JLabel summary = find(completed, "operationProgressDetail");
            assertEquals("Repair complete. Your installation is ready to use.",
                    summary.getText());
            assertEquals("Some added files may still affect the game. View logs for details.",
                    ((JLabel) find(completed, "operationLoggingWarning")).getText());
            JTextArea log = ((OperationProgressDialog) completed).logArea();
            assertTrue(log.getText().contains("lib/mod.jar"));
            click(completed, "Close");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void repairFailureKeepsProgressAndRecoveryGuidanceVisible() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("repair-failure.json"));
        services.installed = true;
        services.main = services.first;
        services.repairManaged = true;
        services.missingFiles = List.of("MekHQ.jar");
        services.repairFailure = new IOException("fixture repair failed");
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            clickShowingButton(frame, "manageInstallationsButton");
            JPopupMenu repairMenu = SwingTestSupport.installationMenu(frame, services.first.id());
            JMenuItem repair = onEdt(() -> find(repairMenu, "repairInstallation-" + services.first.id()));
            invokeMenuSelection(repair);
            click(waitDialog(frame, "Repair"), "Repair");
            click(waitDialog(frame, "Restore game files"), "Download and restore");
            JDialog failed = waitDialog(frame, "Repair failed — recovery may be required");
            JTextArea log = ((OperationProgressDialog) failed).logArea();
            assertTrue(log.getText().contains("fixture repair failed"));
            assertTrue(log.getText().contains("Recover interrupted update"));
            assertEquals(1, services.repairs.get());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void repairProgressUsesDownloadOnlyPercentageAndPlainLanguageStages() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        LauncherFrame frame = onEdt(() -> new LauncherFrame(
                new FakeServices(temp.resolve("repair-stages.json"))));
        OperationProgressDialog dialog = onEdt(() -> new OperationProgressDialog(frame,
                "Repairing installation", "repairProgressLog", () -> {}));
        try {
            SwingUtilities.invokeAndWait(() -> {
                dialog.useRepairProgress();
                dialog.startNonCancellable(
                        "Please keep the launcher open until repair finishes.");
                dialog.setVisible(true);
            });
            OperationContext context = new OperationContext(
                    org.megamek.launcher.operation.OperationType.UPDATE_APPLY, dialog);
            context.enterFinalization("Repair cannot be cancelled");
            context.phase(OperationPhase.METADATA, "Technical metadata");
            assertRepairStage(dialog, "Downloading installation files", true);
            context.progress(OperationPhase.DOWNLOAD, 250, 1000, ProgressUnit.BYTES,
                    "Downloaded 250 of 1000 bytes");
            waitUntil(() -> "25%".equals(((JProgressBar) find(dialog,
                    "operationProgressBar")).getString()));
            assertEquals("Downloaded 250 B of 1 KB",
                    ((JLabel) find(dialog, "operationProgressDetail")).getText());
            assertRepairStage(dialog, "Downloading installation files", false);
            context.phase(OperationPhase.EXTRACT, "Technical extraction");
            assertRepairStage(dialog, "Preparing installation files", true);
            context.phase(OperationPhase.APPLY, "Technical transaction");
            assertRepairStage(dialog, "Repairing installation", true);
            context.cleanupPhase("Technical cleanup");
            assertRepairStage(dialog, "Finishing up", true);
            assertFalse(((JButton) find(dialog, "operationCancelButton")).isVisible());
            SwingUtilities.invokeAndWait(() -> dialog.showRepairComplete(
                    "Repair complete. No missing or changed installation files were found.",
                    null));
            assertEquals("Repair complete. No missing or changed installation files were found.",
                    ((JLabel) find(dialog, "operationProgressDetail")).getText());
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
            dispose(frame);
        }
    }

    private static void assertRepairStage(JDialog dialog, String title, boolean indeterminate)
            throws Exception {
        waitUntil(() -> title.equals(((JLabel) find(dialog, "operationPhaseLabel")).getText()));
        assertEquals(indeterminate,
                ((JProgressBar) find(dialog, "operationProgressBar")).isIndeterminate());
        if (indeterminate) {
            assertEquals("Please keep the launcher open until repair finishes.",
                    ((JLabel) find(dialog, "operationProgressDetail")).getText());
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void homeUsesUnionOfProductsEvenWhenOldDefaultContainsOnlyMegaMek() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        FakeServices services = new FakeServices(temp.resolve("megamek-only.json"));
        Product megamek = services.first.products().stream()
                .filter(product -> product.key().equals("megamek")).findFirst().orElseThrow();
        services.installed = true;
        services.main = new InstallationRecord(services.first.id(), "MegaMek Main",
                services.first.canonicalRoot(), services.first.observedBuild(),
                List.of(megamek), services.first.pin(),
                services.first.updateEligible(), services.first.registeredAt());
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertEquals("Launch MegaMek (1.2.3)",
                    SwingTestSupport.spoken(waitButton(frame, "launch-megamek-button")));
            assertEquals("Launch MekHQ (1.2.3)",
                    SwingTestSupport.spoken(waitButton(frame, "launch-mekhq-button")));
            assertEquals("Launch MegaMekLab (1.2.3)",
                    SwingTestSupport.spoken(waitButton(frame, "launch-lab-button")));
            HomeLaunchSplitButton split = find(frame, "launch-megamek-split-button");
            assertTrue(split.hasOptions(),
                    "matching alternate copies remain one-off launch choices");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void managedHomeSizeRequirementsFollowIncomingWidthBeforeGridLayout() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing layout requires a display");
        FakeServices services = new FakeServices(temp.resolve("home-row-requirements.json"));
        services.installed = true;
        services.main = services.first;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            waitButton(frame, "launch-lab-button");
            onEdt(() -> {
                JPanel actions = find(frame, "homeLaunchActions");
                Container parent = actions.getParent();
                java.awt.Dimension original = parent.getSize();
                java.awt.GridLayout layout = assertInstanceOf(java.awt.GridLayout.class, actions.getLayout());
                try {
                    int minimum = java.util.Arrays.stream(actions.getComponents())
                            .mapToInt(button -> button.getMinimumSize().height).max().orElseThrow();
                    int preferred = java.util.Arrays.stream(actions.getComponents())
                            .mapToInt(button -> button.getPreferredSize().height).max().orElseThrow();
                    assertEquals(4, actions.getComponentCount(), "three programs plus MekBay");
                    assertEquals("open-mekbay-split-button", actions.getComponent(3).getName(),
                            "MekBay sits right of the installed programs");
                    int cell = homeLaunchCell(actions);
                    int gap = layout.getHgap();
                    java.awt.Insets insets = parent.getInsets();
                    int oneRow = 4 * cell + 3 * gap + insets.left + insets.right;
                    int twoRows = 2 * cell + gap + insets.left + insets.right;
                    for (int[] size : new int[][]{{oneRow, 1}, {oneRow - 1, 2}, {twoRows, 2},
                            {twoRows - 1, 4}, {twoRows, 2}, {oneRow, 1}}) {
                        parent.setSize(size[0], parent.getHeight());
                        int rows = size[1];
                        int gaps = (rows - 1) * layout.getVgap();
                        assertEquals(minimum * rows + gaps, actions.getMinimumSize().height,
                                "minimum row height must use the incoming parent width");
                        assertEquals(preferred * rows + gaps, actions.getPreferredSize().height,
                                "preferred row height must use the incoming parent width");
                        assertEquals(preferred * rows + gaps, actions.getMaximumSize().height);
                        actions.doLayout();
                        assertEquals((actions.getComponentCount() + rows - 1) / rows, layout.getColumns(),
                                "grid columns must follow the incoming parent width");
                    }
                } finally {
                    parent.setSize(original);
                    parent.invalidate();
                    frame.validate();
                }
                return null;
            });
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void managedHomeFitsAllActionsAtTheInitialAndConstrainedWindowSizes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing layout requires a display");
        FakeServices services = new FakeServices(temp.resolve("home-window-size.json"));
        services.installed = true;
        services.main = services.first;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            waitButton(frame, "launch-lab-button");
            onEdt(() -> {
                Rectangle available = GuiScale.usableBounds(frame.getGraphicsConfiguration());
                assertTrue(available.contains(frame.getBounds()));
                if (available.width >= 1250 && available.height >= 870) {
                    assertTrue(frame.getWidth() >= 1180);
                    assertTrue(frame.getHeight() >= 820);
                }
                return null;
            });
            assertHomeAtSize(frame, 1044, 714);
            assertHomeAtSize(frame, 1100, 760);
            assertHomeAtSize(frame, 960, 600);
            assertHomeAtSize(frame, 720, 600);
            assertHomeAtSize(frame, 1100, 760);
            assertHomeAtSize(frame, 720, 600);
        } finally {
            dispose(frame);
        }
    }

    private static void assertHomeAtSize(LauncherFrame frame, int width, int height) throws Exception {
        java.awt.Dimension fitted = onEdt(() -> {
            java.awt.Dimension target = GuiScale.fitWindow(new java.awt.Dimension(width, height),
                    GuiScale.usableBounds(frame.getGraphicsConfiguration()));
            frame.setSize(target);
            frame.validate();
            return target;
        });
        int columns = onEdt(() -> {
            JPanel actions = find(frame, "homeLaunchActions");
            java.awt.Insets frameInsets = frame.getInsets();
            java.awt.Insets controlsInsets = actions.getParent().getInsets();
            int availableWidth = fitted.width - frameInsets.left - frameInsets.right
                    - controlsInsets.left - controlsInsets.right;
            java.awt.GridLayout layout = assertInstanceOf(java.awt.GridLayout.class, actions.getLayout());
            int cell = homeLaunchCell(actions);
            int gap = layout.getHgap();
            return availableWidth >= 4 * cell + 3 * gap ? 4
                    : availableWidth >= 2 * cell + gap ? 2 : 1;
        });
        AtomicReference<List<Rectangle>> previous = new AtomicReference<>();
        AtomicInteger stableSamples = new AtomicInteger();
        AtomicReference<String> observed = new AtomicReference<>();
        awaitHomeLayout("settled Home layout at " + fitted.width + "x" + fitted.height
                + " (requested " + width + "x" + height + ")", observed, () -> {
            frame.validate();
            JPanel actions = find(frame, "homeLaunchActions");
            int preferred = actions.getComponent(0).getPreferredSize().height;
            javax.swing.JScrollPane scroller = find(frame, "managedHomeDeckScroller");
            observed.set("actual=" + frame.getSize() + ", columns=" + columns
                    + ", viewport=" + scroller.getViewport().getViewRect()
                    + ", buttons=" + java.util.Arrays.stream(actions.getComponents())
                    .map(button -> button.getBounds() + " min=" + button.getMinimumSize()
                            + " preferred=" + button.getPreferredSize()).toList());
            boolean ready = frame.getWidth() == fitted.width && frame.getHeight() == fitted.height
                    && java.util.Arrays.stream(actions.getComponents())
                    .allMatch(button -> button.getHeight() >= button.getMinimumSize().height
                            && button.getHeight() <= preferred + 2)
                    && launchesInColumns(actions, columns)
                    && homeActionsVisible(frame);
            if (!ready) {
                previous.set(null);
                stableSamples.set(0);
                return false;
            }
            List<Rectangle> geometry = new ArrayList<>();
            geometry.add(frame.getBounds());
            geometry.add(scroller.getViewport().getViewRect());
            for (Component button : actions.getComponents()) geometry.add(button.getBounds());
            for (Component action : homeActions(frame)) {
                geometry.add(SwingUtilities.convertRectangle(action.getParent(),
                        action.getBounds(), scroller.getViewport().getView()));
            }
            if (geometry.equals(previous.get())) {
                stableSamples.incrementAndGet();
            } else {
                previous.set(geometry);
                stableSamples.set(1);
            }
            if (stableSamples.get() < 3) return false;
            assertCompactLaunches(frame, columns);
            assertHomeActionsVisible(frame);
            return true;
        });
    }

    private static void awaitHomeLayout(String description, AtomicReference<String> observed,
                                        java.util.concurrent.Callable<Boolean> condition) throws Exception {
        try {
            SwingTestSupport.awaitCondition(description, condition);
        } catch (AssertionError failure) {
            throw new AssertionError(description + ": " + observed.get(), failure);
        }
    }

    private static boolean homeActionsVisible(LauncherFrame frame) {
        javax.swing.JScrollPane scroller = find(frame, "managedHomeDeckScroller");
        return homeActions(frame).stream().allMatch(action ->
                scroller.getViewport().getViewRect().contains(
                        SwingUtilities.convertRectangle(action.getParent(),
                                action.getBounds(), scroller.getViewport().getView())));
    }

    private static List<Component> homeActions(LauncherFrame frame) {
        return List.of(find(frame, "managedHomeNavigation"), find(frame, "launch-lab-button"));
    }

    private static void assertHomeActionsVisible(LauncherFrame frame) {
        javax.swing.JScrollPane scroller = find(frame, "managedHomeDeckScroller");
        for (Component action : homeActions(frame)) {
            Rectangle bounds = SwingUtilities.convertRectangle(action.getParent(),
                    action.getBounds(), scroller.getViewport().getView());
            assertTrue(scroller.getViewport().getViewRect().contains(bounds),
                    () -> action.getName() + " should be visible without scrolling: "
                            + bounds + " viewport=" + scroller.getViewport().getViewRect());
        }
    }

    private static int homeLaunchCell(JPanel actions) {
        return java.util.Arrays.stream(actions.getComponents())
                .mapToInt(button -> button.getPreferredSize().width).max().orElseThrow();
    }

    /** True when the launch controls form rows of {@code columns}, in order, with nothing orphaned. */
    private static boolean launchesInColumns(JPanel actions, int columns) {
        Component[] buttons = actions.getComponents();
        for (int index = 0; index < buttons.length; index++) {
            Component first = buttons[index - index % columns];
            Component top = buttons[index % columns];
            if (buttons[index].getY() != first.getY() || buttons[index].getX() != top.getX()) {
                return false;
            }
            if (index % columns == 0 && index > 0
                    && buttons[index].getY() <= buttons[index - columns].getY()) {
                return false;
            }
            if (index % columns > 0 && buttons[index].getX() <= buttons[index - 1].getX()) {
                return false;
            }
        }
        return true;
    }

    private static void assertCompactLaunches(LauncherFrame frame, int columns) {
        JPanel actions = find(frame, "homeLaunchActions");
        assertEquals(4, actions.getComponentCount());
        int buttonHeight = actions.getComponent(0).getPreferredSize().height;
        for (Component button : actions.getComponents()) {
            assertTrue(button.getHeight() >= button.getMinimumSize().height,
                    () -> "launch buttons must not shrink below their minimum height: "
                            + button.getHeight() + " < " + button.getMinimumSize().height
                            + " at window " + frame.getSize());
            assertTrue(button.getHeight() <= buttonHeight + 2,
                    () -> "launch buttons must not be stretched to a multi-row deck height: "
                            + button.getHeight() + " > " + (buttonHeight + 2)
                            + " at window " + frame.getSize());
        }
        assertTrue(launchesInColumns(actions, columns),
                () -> "launch buttons must form rows of " + columns + " at window " + frame.getSize()
                        + ": " + java.util.Arrays.stream(actions.getComponents())
                        .map(Component::getBounds).toList());
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void settingsColumnsStayEqualAndStackWithoutLosingNavigation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing bounds require a display");
        FakeServices services = new FakeServices(temp.resolve("settings-layout.json"));
        services.installed = true;
        services.main = services.first;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            assertNotNull(waitFor(() -> find(frame, "changeDefaultJavaButton")));
            assertSettingsGeometryAtSize(frame, 1080, 760, true);
            assertSettingsGeometryAtSize(frame, 720, 600, false);
        } finally {
            dispose(frame);
        }
    }
    private static LauncherNewsFeed unavailableNews() {
        return new LauncherNewsFeed((uri, accept) ->
                new ReleaseTransport.Response(503, Map.of(), new ByteArrayInputStream(new byte[0])));
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void openingSettingsLeavesTheHomeStatusAlone() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("settings-status.json"));
        services.releaseSettings = new CountDownLatch(1);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton settings = waitButton(frame, "settingsButton");
            JLabel status = onEdt(() -> find(frame, "homeStatusLabel"));
            assertNotNull(status, "first-launch Home shows the status line");
            String before = onEdt(status::getText);
            SwingUtilities.invokeAndWait(settings::doClick);
            assertEquals(before, onEdt(status::getText),
                    "loading Settings must not grow Home with a status line before the page changes");
        } finally {
            services.releaseSettings.countDown();
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void settingsLoadingAndErrorKeepResponsiveGroups() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("settings-error-layout.json"));
        services.installed = true;
        services.main = services.first;
        services.releaseSettings = new CountDownLatch(1);
        services.settingsFailure = new IOException("Unreadable test settings");
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            onEdt(() -> {
                assertNull(find(frame, "settingsLoadingMessage"),
                        "a quick load must not flash the placeholder");
                return null;
            });
            assertNotNull(waitFor(() -> find(frame, "settingsLoadingMessage")),
                    "a slow load shows the placeholder");
            resizeSettingsWindow(frame, 1080, 760);
            onEdt(() -> {
                assertEquals(0, ((JPanel) find(frame, "settingsRightColumn")).getY());
                assertNotNull(find(frame, "settingsLoadingMessage"));
                assertNull(find(frame, "launchOptionsForm"));
                return null;
            });
            services.releaseSettings.countDown();
            assertNotNull(waitFor(() -> find(frame, "settingsErrorMessage")));
            resizeSettingsWindow(frame, 720, 600);
            onEdt(() -> {
                JPanel left = find(frame, "settingsLeftColumn");
                JPanel right = find(frame, "settingsRightColumn");
                assertEquals(left.getWidth(), right.getWidth());
                assertTrue(right.getY() >= left.getHeight());
                assertNotNull(find(frame, "retrySettingsButton"));
                assertNull(find(frame, "launchOptionsForm"));
                return null;
            });
        } finally {
            services.releaseSettings.countDown();
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void missingGameJavaKeepsSettingsOpenAndCanBeReplaced() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path registry = temp.resolve("missing-java.json");
        FakeServices services = new FakeServices(registry);
        services.installed = true;
        services.main = services.first;
        Path removed = temp.resolve("removed-jdk").resolve("bin").resolve("java.exe")
                .toAbsolutePath().normalize();
        new LauncherSettingsStore(registry).writeDefaultJava(removed, 21);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            JButton change = waitButton(frame, "changeDefaultJavaButton");
            onEdt(() -> {
                assertNull(find(frame, "settingsErrorMessage"),
                        "a removed Game Java must not make Settings unreadable");
                assertEquals(removed.toString(),
                        ((javax.swing.JTextField) find(frame, "defaultJavaPath")).getText());
                JLabel status = find(frame, "defaultJavaStatus");
                assertEquals(LauncherTheme.WARNING, status.getForeground());
                assertNotNull(status.getToolTipText());
                return null;
            });

            SwingUtilities.invokeAndWait(change::doClick);
            JDialog selector = waitDialog(frame, "Change default Java");
            SwingUtilities.invokeAndWait(waitButton(selector, "confirmJavaSelectionButton")::doClick);
            Path current = new org.megamek.launcher.launch.JavaRuntime().currentExecutable();
            waitUntil(() -> {
                javax.swing.JTextField path = find(frame, "defaultJavaPath");
                return path != null && current.toString().equals(path.getText());
            });
            onEdt(() -> {
                JLabel status = find(frame, "defaultJavaStatus");
                assertTrue(status.getText().startsWith("Java "), status.getText());
                assertNull(status.getToolTipText());
                return null;
            });
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void successfulGameExitDuringSettingsLoadDoesNotReloadOrShowBusyDialog()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("exit-during-settings.json"));
        services.installed = true;
        services.main = services.first;
        services.releaseSettings = new CountDownLatch(1);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            assertNotNull(waitFor(() -> find(frame, "settingsLoadingMessage")));
            SwingUtilities.invokeAndWait(() -> frame.reloadAfterSuccessfulGameExit("megamek"));
            assertNotNull(onEdt(() -> find(frame, "settingsLoadingMessage")),
                    "the in-flight Settings page must not be replaced by a home reload");
            assertNoShowingDialog(frame, "Please wait");
            services.releaseSettings.countDown();
            assertNotNull(waitButton(frame, "changeDefaultJavaButton"),
                    "the Settings worker must still be able to finish");
        } finally {
            services.releaseSettings.countDown();
            dispose(frame);
        }
    }

    private static void resizeSettingsWindow(LauncherFrame frame, int width, int height) throws Exception {
        java.awt.Dimension target = onEdt(() -> {
            java.awt.Dimension fitted = GuiScale.fitWindow(new java.awt.Dimension(width, height),
                    GuiScale.usableBounds(frame.getGraphicsConfiguration()));
            frame.setSize(fitted);
            return fitted;
        });
        SwingTestSupport.awaitCondition("Settings viewport at " + target.width + "x" + target.height, () -> {
            frame.validate();
            java.awt.Insets insets = frame.getInsets();
            javax.swing.JScrollPane scroll = find(frame, "settingsScrollPane");
            return frame.getWidth() == target.width && frame.getHeight() == target.height
                    && frame.getRootPane().getWidth() == target.width - insets.left - insets.right
                    && frame.getRootPane().getHeight() == target.height - insets.top - insets.bottom
                    && scroll != null && scroll.getViewport().getView() != null
                    && scroll.getViewport().getView().getWidth() == scroll.getViewport().getExtentSize().width;
        });
    }

    private static void assertSettingsGeometryAtSize(LauncherFrame frame, int width, int height,
                                                     boolean wide) throws Exception {
        resizeSettingsWindow(frame, width, height);
        onEdt(() -> {
            assertSettingsGeometry(frame, wide);
            return null;
        });
    }

    private static void assertSettingsGeometry(LauncherFrame frame, boolean wide) {
        JPanel left = find(frame, "settingsLeftColumn");
        JPanel right = find(frame, "settingsRightColumn");
        javax.swing.JScrollPane scroll = find(frame, "settingsScrollPane");
        Component navigation = find(frame, "homeButton");
        assertNotNull(find(frame, "defaultJavaPath"));
        assertNotNull(find(frame, "viewOperationLogsButton"));
        assertNull(find(frame, "editLaunchOptionsButton"), "launcher-wide options are edited inline");
        Component form = find(frame, "launchOptionsForm");
        assertTrue(SwingUtilities.isDescendingFrom(form, right), "launch options live in the right column");
        for (String name : List.of("launchOptionsForm", "launchOptionsJvmArguments",
                "saveGlobalLaunchOptionsButton")) {
            Component component = find(frame, name);
            Rectangle bounds = SwingUtilities.convertRectangle(component.getParent(),
                    component.getBounds(), right);
            assertTrue(bounds.x >= 0 && bounds.x + bounds.width <= right.getWidth(),
                    name + " must fit inside its column");
        }
        Component save = find(frame, "saveGlobalLaunchOptionsButton");
        Component revert = find(frame, "revertLaunchOptionsButton");
        Rectangle saveBounds = SwingUtilities.convertRectangle(save.getParent(), save.getBounds(), form);
        Rectangle revertBounds = SwingUtilities.convertRectangle(revert.getParent(), revert.getBounds(), form);
        assertTrue(Math.abs(saveBounds.x + saveBounds.width - form.getWidth()) <= 1,
                "Save ends at the form's right edge");
        assertTrue(revertBounds.x + revertBounds.width <= saveBounds.x, "Revert sits left of Save");
        assertEquals(0, left.getX());
        if (wide) {
            assertEquals(0, left.getY());
            assertEquals(0, right.getY());
            assertTrue(Math.abs(left.getWidth() - right.getWidth()) <= 1);
            assertTrue(right.getX() >= left.getX() + left.getWidth());
        } else {
            assertEquals(left.getWidth(), right.getWidth());
            assertEquals(0, right.getX());
            assertTrue(right.getY() >= left.getY() + left.getHeight());
            assertFalse(scroll.getHorizontalScrollBar().isVisible());
        }
        Rectangle nav = SwingUtilities.convertRectangle(navigation.getParent(),
                navigation.getBounds(), frame.getContentPane());
        Rectangle viewport = SwingUtilities.convertRectangle(scroll.getParent(),
                scroll.getBounds(), frame.getContentPane());
        assertTrue(nav.y >= viewport.y + viewport.height,
                "bottom navigation stays outside and below the scrolling settings");
        assertTrue(nav.y + nav.height <= frame.getContentPane().getHeight());
    }
    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void latestNewsLoadsOnHomeIndependentlyAndOnlyOncePerWindow() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("news.json"));
        services.installed = true;
        services.main = services.first;
        CountDownLatch releaseNews = new CountDownLatch(1);
        CountDownLatch newsStarted = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        byte[] xml = ("<feed xmlns=\"http://www.w3.org/2005/Atom\"><entry>"
                + "<title>MegaMek update and improvements for players and campaign testers</title>"
                + "<published>2026-08-14T00:00:00Z</published>"
                + "<link rel=\"alternate\" href=\"https://megamek.org/news\"/>"
                + "</entry></feed>").getBytes(StandardCharsets.UTF_8);
        LauncherNewsFeed feed = new LauncherNewsFeed((uri, accept) -> {
            requests.incrementAndGet();
            newsStarted.countDown();
            if (!releaseNews.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new IOException("Test news release timed out");
            }
            return new ReleaseTransport.Response(200, Map.of(),
                    new ByteArrayInputStream(xml));
        });
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, feed));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertTrue(newsStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertNotNull(waitButton(frame, "allNewsButton"));
            assertNotNull(onEdt(() -> find(frame, "newsLoadingMessage")));
            assertNotNull(onEdt(() -> find(frame, "settingsButton")),
                    "the news request does not block home navigation");
            releaseNews.countDown();
            JButton headline = waitButton(frame, "newsArticleButton0");
            String title = "MegaMek update and improvements for players and campaign testers";
            String datedTitle = "Aug 14, 2026 - " + title;
            assertInstanceOf(LauncherLink.class, headline);
            assertEquals(title, onEdt(headline::getText));
            JLabel date = onEdt(() -> assertInstanceOf(JLabel.class, find(frame, "newsArticleDate0")));
            assertEquals("Aug 14, 2026", onEdt(date::getText));
            onEdt(() -> {
                assertEquals(datedTitle, headline.getToolTipText());
                assertEquals(datedTitle,
                        headline.getAccessibleContext().getAccessibleName());
                assertEquals(javax.accessibility.AccessibleRole.HYPERLINK,
                        headline.getAccessibleContext().getAccessibleRole());
                return null;
            });
            assertHomeNewsOverlay(frame);
            assertEquals(1, requests.get());
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            assertNotNull(waitButton(frame, "changeDefaultJavaButton"));
            assertNull(onEdt(() -> find(frame, "homeNewsPanel")), "news no longer lives in Settings");
            SwingUtilities.invokeAndWait(waitButton(frame, "homeButton")::doClick);
            assertNotNull(waitButton(frame, "newsArticleButton0"));
            assertEquals(1, requests.get());
        } finally {
            releaseNews.countDown();
            dispose(frame);
        }
    }

    private static void assertHomeNewsOverlay(LauncherFrame frame) throws Exception {
        SwingTestSupport.awaitCondition("home news overlay laid out", () -> {
            JPanel news = find(frame, "homeNewsPanel");
            return news != null && news.isShowing() && news.getWidth() > 0;
        });
        onEdt(() -> {
            JPanel news = find(frame, "homeNewsPanel");
            Component artwork = find(frame, "homeArtwork");
            Rectangle plate = SwingUtilities.convertRectangle(news.getParent(), news.getBounds(),
                    frame.getContentPane());
            Rectangle art = SwingUtilities.convertRectangle(artwork.getParent(), artwork.getBounds(),
                    frame.getContentPane());
            assertTrue(art.contains(plate), "news backplate stays over the artwork, above the launch deck");
            Component headline = find(frame, "newsArticleButton0");
            Rectangle link = SwingUtilities.convertRectangle(headline.getParent(), headline.getBounds(), news);
            assertTrue(link.x + link.width <= news.getWidth() && link.y + link.height <= news.getHeight(),
                    "headline fits inside the backplate");
            return null;
        });
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void unavailableNewsLeavesArchiveAndHomeUsable() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("news-unavailable.json"));
        services.installed = true;
        services.main = services.first;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertNotNull(waitFor(() -> find(frame, "newsUnavailableMessage")));
            assertNotNull(waitButton(frame, "allNewsButton"));
            assertNotNull(waitButton(frame, "settingsButton"));
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void inlineLaunchOptionsTrackChangesRevertSaveAndGuardNavigation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        FakeServices services = new FakeServices(temp.resolve("inline-options.json"));
        services.installed = true;
        services.main = services.first;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, unavailableNews()));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
            assertNotNull(waitFor(() -> find(frame, "launchOptionsForm")));
            onEdt(() -> {
                assertFalse(((JButton) find(frame, "saveGlobalLaunchOptionsButton")).isEnabled());
                assertFalse(((JButton) find(frame, "revertLaunchOptionsButton")).isEnabled());
                ((javax.swing.JCheckBox) find(frame, "launchOptionsJvmArgumentsInherit")).doClick();
                ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).setText("-Dinline=1");
                assertTrue(((JButton) find(frame, "saveGlobalLaunchOptionsButton")).isEnabled());
                ((JButton) find(frame, "revertLaunchOptionsButton")).doClick();
                return null;
            });
            onEdt(() -> {
                assertTrue(((javax.swing.JCheckBox) find(frame, "launchOptionsJvmArgumentsInherit")).isSelected(),
                        "Revert restores the saved values");
                assertFalse(((JButton) find(frame, "saveGlobalLaunchOptionsButton")).isEnabled());
                ((javax.swing.JCheckBox) find(frame, "launchOptionsJvmArgumentsInherit")).doClick();
                ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).setText("-Dinline=1");
                return null;
            });

            SwingUtilities.invokeLater(() -> ((JButton) find(frame, "homeButton")).doClick());
            JDialog discard = waitDialog(frame, "Save launch options?");
            assertEquals("Save", SwingTestSupport.label(find(discard, "launcherAlertButton0")));
            assertEquals("Don't save", SwingTestSupport.label(find(discard, "launcherAlertButton1")));
            assertEquals("Cancel", SwingTestSupport.label(find(discard, "launcherAlertButton2")));
            invokeDialogEscape(discard);
            SwingTestSupport.awaitCondition("save prompt closed", () -> !discard.isShowing());
            Component unsaved = onEdt(() -> {
                assertEquals("-Dinline=1",
                        ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).getText(),
                        "cancelling the prompt keeps the unsaved edit");
                ((JButton) find(frame, "saveGlobalLaunchOptionsButton")).doClick();
                return find(frame, "launchOptionsForm");
            });
            SwingTestSupport.awaitCondition("launch options saved", () ->
                    "-Dinline=1".equals(services.savedJvmArguments));
            // The saved page is rendered after the operation finishes.
            assertNotNull(waitFor(() -> {
                Component form = find(frame, "launchOptionsForm");
                return form != null && form != unsaved ? form : null;
            }));
            assertNotNull(waitFor(() -> {
                JButton save = find(frame, "saveGlobalLaunchOptionsButton");
                return save != null && !save.isEnabled() ? save : null;
            }));

            CountDownLatch gate = new CountDownLatch(1);
            services.launchOptionsSaveGate = gate;
            Component saving = onEdt(() -> {
                ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).setText("-Dinline=2");
                ((JButton) find(frame, "saveGlobalLaunchOptionsButton")).doClick();
                ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).setText("-Dinline=3");
                return find(frame, "launchOptionsForm");
            });
            gate.countDown();
            SwingTestSupport.awaitCondition("second save finished", () ->
                    "-Dinline=2".equals(services.savedJvmArguments));
            assertNotNull(waitFor(() -> {
                Component form = find(frame, "launchOptionsForm");
                return form != null && form != saving ? form : null;
            }));
            onEdt(() -> {
                assertEquals("-Dinline=3",
                        ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).getText(),
                        "edits made while saving are kept as unsaved changes");
                ((JButton) find(frame, "revertLaunchOptionsButton")).doClick();
                return null;
            });
            services.launchOptionsSaveGate = null;
            SwingUtilities.invokeAndWait(waitButton(frame, "homeButton")::doClick);
            assertNoShowingDialog(frame, "Save launch options?");
            assertNotNull(waitButton(frame, "settingsButton"));

            editLaunchOptionsThenLeave(frame, "-Dinline=4");
            SwingTestSupport.clickText(waitDialog(frame, "Save launch options?"), "Don't save");
            assertNotNull(waitButton(frame, "settingsButton"));
            assertEquals("-Dinline=2", services.savedJvmArguments, "Don't save keeps the saved values");

            editLaunchOptionsThenLeave(frame, "-Dinline=5");
            SwingTestSupport.clickText(waitDialog(frame, "Save launch options?"), "Save");
            SwingTestSupport.awaitCondition("prompt saved the edit", () ->
                    "-Dinline=5".equals(services.savedJvmArguments));
            assertNotNull(waitButton(frame, "settingsButton"));

            assertNotNull(waitFor(() -> find(frame, "launchOptionsJvmArguments") == null ? frame : null),
                    "the prompt's Save left Settings");
            CountDownLatch leaving = new CountDownLatch(1);
            services.launchOptionsSaveGate = leaving;
            editLaunchOptionsThenLeave(frame, "-Dinline=6");
            SwingTestSupport.clickText(waitDialog(frame, "Save launch options?"), "Save");
            onEdt(() -> {
                ((javax.swing.JTextField) find(frame, "launchOptionsJvmArguments")).setText("-Dinline=7");
                return null;
            });
            leaving.countDown();
            SwingTestSupport.awaitCondition("prompt saved before the later edit", () ->
                    "-Dinline=6".equals(services.savedJvmArguments));
            javax.swing.JTextField kept = waitFor(() -> {
                javax.swing.JTextField field = find(frame, "launchOptionsJvmArguments");
                return field != null && "-Dinline=7".equals(field.getText()) ? field : null;
            });
            assertNotNull(kept, "an edit made while saving keeps Settings open with that edit");
            services.launchOptionsSaveGate = null;
            onEdt(() -> {
                ((JButton) find(frame, "revertLaunchOptionsButton")).doClick();
                return null;
            });
        } finally {
            dispose(frame);
        }
    }
    @Test
    void launcherTitleShowsPackagedVersionOrDevelopmentBuild() {
        assertEquals("MegaMek Launcher 0.14.0", LauncherFrame.titleFor("0.14.0"));
        assertEquals("MegaMek Launcher (development build)", LauncherFrame.titleFor(null));
    }

    @Test
    void copiedLaunchCommandsQuoteArgumentsWithSpaces() {
        assertEquals("-Da=1", LauncherFrame.quoteArgument("-Da=1"));
        assertEquals("\"C:\\Program Files\\Java\\bin\\java.exe\"",
                LauncherFrame.quoteArgument("C:\\Program Files\\Java\\bin\\java.exe"));
        assertEquals("\"\"", LauncherFrame.quoteArgument(""));
    }

    private static final class FakeServices extends LauncherServices {
        private final Path registry;
        private final Path destination;
        private final ReleaseCatalog.Asset asset;
        private final ReleaseCatalog.Release release;
        private final InstallationRecord first;
        private final InstallationRecord firstWithoutJava;
        private final InstallationRecord second;
        private final List<InstallationRecord> records;
        private final AtomicInteger plans = new AtomicInteger();
        private final AtomicInteger installs = new AtomicInteger();
        private final AtomicInteger releaseFetches = new AtomicInteger();
        private final AtomicInteger catalogRequests = new AtomicInteger();
        private final List<String> whatsNewRequests = new java.util.concurrent.CopyOnWriteArrayList<>();
        private Map<String, InstallationRecord> preferredApplications = Map.of();

        @Override
        public org.megamek.launcher.release.ReleaseNotes.WhatsNew whatsNew(
                Map<org.megamek.launcher.release.OfficialRepository, InstallationRecord> installations) {
            Map<org.megamek.launcher.release.OfficialRepository, String> versions = new java.util.TreeMap<>();
            installations.forEach((repository, record) -> versions.put(repository, record.observedBuild()));
            whatsNewRequests.add("home " + versions);
            java.net.URI page = java.net.URI.create("https://github.com/MegaMek/megamek/releases");
            return new org.megamek.launcher.release.ReleaseNotes.WhatsNew(null, null, List.of(
                    new org.megamek.launcher.release.ReleaseNotes.Application("MegaMek", "0.51.01.5", null,
                            List.of(), List.of(), page, null, false),
                    new org.megamek.launcher.release.ReleaseNotes.Application("Launcher", "0.14.3", null,
                            List.of(), List.of(), page, null, false)));
        }
        private volatile CountDownLatch launchOptionsSaveGate;
        private final AtomicInteger selections = new AtomicInteger();
        private final AtomicInteger launchAttempts = new AtomicInteger();
        private final AtomicInteger resetPlans = new AtomicInteger();
        private final AtomicInteger resetCalls = new AtomicInteger();
        private final AtomicInteger repairs = new AtomicInteger();
        private final AtomicInteger tidies = new AtomicInteger();
        private volatile List<String> missingFiles = List.of();
        private volatile IOException checkFailure;
        private volatile boolean cancelDuringCheck;
        private volatile OperationContext.CancellationRequest checkCancellation;
        private final Path resetBackup;
        private final List<QuickInstallOption.Key> plannedChoices =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<Path> plannedDestinations =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<String> plannedSources =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<Path> retargetedDestinations =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<Path> installedDestinations =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private volatile IOException retargetFailure;
        private volatile CountDownLatch retargetGate;
        private volatile boolean retargetedOnEdt;
        private NormalInstallService.TargetKind capturedTargetKind =
                NormalInstallService.TargetKind.CAPTURED_CURRENT;
        private volatile Path unplannableDestination;
        private volatile String savedJvmArguments;
        private volatile String currentBrowsedSource;
        private volatile boolean showExperimental;
        private volatile QuickInstallSnapshot quickInstallSnapshot =
                QuickInstallTestData.snapshot("1.2.3", "1.2.4");
        private volatile boolean installed;
        private volatile InstallationRecord installedRecord;
        private volatile boolean pending;
        private volatile boolean repairManaged;
        private volatile boolean repairAdopted;
        private volatile IOException repairFailure;
        private volatile boolean launched;
        /** When set, the launched game keeps running until the test counts it down. */
        private volatile CountDownLatch launchExit;
        private volatile int launchExitCode;
        private volatile boolean writesCrashLog;
        private volatile String launchTag;
        private volatile InstallationRecord previewedRecord;
        private volatile LaunchOptions previewedOverrides;
        private volatile String previewedProduct;
        private volatile InstallationRecord launchedRecord;
        private volatile String launchedProduct;
        private volatile InstallationRecord main;
        private volatile OfficialRepository lastPlannedRepository;
        private volatile FollowChannel lastPlannedChannel;
        private volatile FollowChannel installedChannel;
        private volatile CountDownLatch planStarted;
        private volatile CountDownLatch releasePlan;
        private volatile CountDownLatch snapshotStarted;
        private volatile CountDownLatch releaseSnapshot;
        private final AtomicInteger snapshotFailures = new AtomicInteger();
        private volatile IOException snapshotError;
        private volatile CountDownLatch installStarted;
        private volatile CountDownLatch releaseInstall;
        private volatile boolean installBecameMain = true;
        private volatile IOException installFailure;
        private volatile CountDownLatch releaseSettings;
        private volatile IOException settingsFailure;

        private FakeServices(Path registry) {
            super(registry);
            this.registry = registry.toAbsolutePath().normalize();
            resetBackup = registry.getParent().resolve("reset-backup");
            destination = registry.getParent().resolve("installations").resolve("Main");
            asset = new ReleaseCatalog.Asset("MekHQ-v1.2.3.tar.gz", 1234,
                    "sha256:" + "a".repeat(64),
                    URI.create("https://github.com/MegaMek/mekhq/releases/download/"
                            + "v1.2.3/MekHQ-v1.2.3.tar.gz"));
            release = new ReleaseCatalog.Release("v1.2.3", "Milestone 1.2.3",
                    false, false,
                    URI.create("https://github.com/MegaMek/mekhq/releases/tag/v1.2.3"),
                    List.of(asset));
            List<Product> products = List.of(
                    new Product("megamek", "MegaMek.jar", "megamek.MegaMek",
                            "1.2.3", List.of()),
                    new Product("mekhq", "MekHQ.jar", "mekhq.MekHQ",
                            "1.2.3", List.of()),
                    new Product("lab", "MegaMekLab.jar", "megameklab.MegaMekLab",
                            "1.2.3", List.of()));
            first = record("1", "Main", destination, products,
                    Path.of(System.getProperty("java.home"), "bin", "java.exe").toString());
            firstWithoutJava = new InstallationRecord(first.id(), first.name(),
                    first.canonicalRoot(), first.observedBuild(), first.products(),
                    first.pin(), false, first.registeredAt());
            second = record("2", "Other copy", registry.getParent().resolve("Other"),
                    products, null);
            records = List.of(firstWithoutJava, second);
            main = first;
        }

        @Override
        public LaunchOptionsStore.Document saveGlobalLaunchOptions(LaunchOptions options) throws IOException {
            CountDownLatch gate = launchOptionsSaveGate;
            if (gate != null) {
                try {
                    if (!gate.await(10, TimeUnit.SECONDS)) throw new IOException("save gate timed out");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
            }
            LaunchOptionsStore.Document saved = super.saveGlobalLaunchOptions(options);
            // Tests poll this instead of re-reading the file: on Windows a concurrent read can
            // make the store's atomic replace fail.
            savedJvmArguments = saved.global().extraJvmArguments();
            return saved;
        }
        @Override public void requireInstallationPresent(InstallationRecord record) {
            assertTrue(records.stream().anyMatch(candidate -> candidate.id().equals(record.id())));
        }

        @Override public PreferencesResetService.Plan planPreferencesReset(
                InstallationRecord record) {
            resetPlans.incrementAndGet();
            return new PreferencesResetService.Plan(record, "mekhq",
                    List.of("mm.preferences"), resetBackup, Map.of());
        }

        @Override public RealUpdateService.Snapshot repairSource(InstallationRecord record) {
            CurrentUpdateState current = new CurrentUpdateState(1, 1, record.id(),
                    record.canonicalRoot(), record.registeredAt(), "mekhq", "v1.2.3",
                    asset.name(), asset.size(), "a".repeat(64), null, List.of(),
                    List.of(), List.of(), null);
            return new RealUpdateService.Snapshot(registry, record, null, current,
                    Path.of(record.canonicalRoot()));
        }

        @Override public RealUpdateService.RepairResult repair(
                RealUpdateService.Snapshot consented, java.io.PrintStream progress)
                throws IOException {
            repairs.incrementAndGet();
            if (repairFailure != null) throw repairFailure;
            return new RealUpdateService.RepairResult(consented.record(), 1, 1,
                    List.of("lib/mod.jar"),
                    "Temporary backups removed.");
        }

        @Override public RealUpdateService.RepairResult repair(
                RealUpdateService.Snapshot consented, java.io.PrintStream progress,
                OperationContext context) throws IOException {
            return repair(consented, progress);
        }

        @Override public boolean fileCheckEligible(InstallationRecord record) {
            return repairManaged && !repairAdopted && record.id().equals(first.id());
        }

        @Override public InstallationRepairService.Tidy tidyInstallation(
                InstallationRecord record) {
            tidies.incrementAndGet();
            return new InstallationRepairService.Tidy(record,
                    List.of("data/mekfiles/units.cache"), null);
        }

        @Override public RepairCheck checkInstallationFiles(InstallationRecord record,
                                                            OperationContext context)
                throws IOException {
            if (cancelDuringCheck) checkCancellation = context.requestCancellation();
            if (checkFailure != null) throw checkFailure;
            if (!fileCheckEligible(record)) return null;
            return new RepairCheck(repairSource(record),
                    new InstallationRepairService.FileCheck(missingFiles, List.of()));
        }

        @Override public PreferencesResetService.Result resetPreferences(
                PreferencesResetService.Plan plan) {
            resetCalls.incrementAndGet();
            return new PreferencesResetService.Result(plan.files(), plan.backup());
        }

        @Override public SettingsView settingsView() throws IOException, InterruptedException {
            CountDownLatch release = releaseSettings;
            if (release != null) release.await();
            if (settingsFailure != null) throw settingsFailure;
            return super.settingsView();
        }

        @Override boolean showExperimental() {
            return showExperimental;
        }

        @Override void saveShowExperimental(boolean showExperimental) {
            this.showExperimental = showExperimental;
        }

        @Override public QuickInstallSnapshot quickInstallSnapshot(boolean showExperimental)
                throws IOException, InterruptedException {
            catalogRequests.incrementAndGet();
            CountDownLatch started = snapshotStarted;
            CountDownLatch release = releaseSnapshot;
            if (started != null) started.countDown();
            if (release != null) release.await();
            if (snapshotFailures.getAndUpdate(value -> Math.max(0, value - 1)) > 0) {
                throw new IOException("fixture metadata unavailable");
            }
            if (snapshotError != null) throw snapshotError;
            return quickInstallSnapshot == null ? null
                    : QuickInstallTestData.offered(quickInstallSnapshot, showExperimental);
        }

        @Override
        public Path normalInstallDestination(OfficialRepository repository,
                                             FollowChannel channel) {
            return destination;
        }

        @Override
        public NormalInstallService.Plan prepareNormalInstall(OfficialRepository repository,
                                                              FollowChannel channel, Path target)
                throws InterruptedException {
            return plan(new QuickInstallOption.Key(repository, channel), target,
                    NormalInstallService.TargetKind.CURRENT_CHANNEL);
        }

        @Override
        public NormalInstallService.Plan prepareCapturedNormalInstall(QuickInstallOption option,
                                                                      Path target)
                throws IOException, InterruptedException {
            rejectDestination(target);
            return plan(option.key(), target,
                    capturedTargetKind);
        }

        private void rejectDestination(Path target) throws IOException {
            if (target != null && target.equals(unplannableDestination)) {
                plannedDestinations.add(target.toAbsolutePath().normalize());
                throw new IOException("install parent is not writable: " + target.getParent());
            }
        }

        @Override
        public NormalInstallService.Plan prepareExactNormalInstall(OfficialRepository repository,
                FollowChannel channel, String tag, Path target) throws InterruptedException {
            return plan(new QuickInstallOption.Key(repository, channel), target,
                    NormalInstallService.TargetKind.BROWSED_EXACT, currentBrowsedSource);
        }

        @Override
        public NormalInstallService.Plan prepareExactNormalInstall(OfficialRepository repository,
                FollowChannel channel, String tag, String source, Path target) throws InterruptedException {
            return plan(new QuickInstallOption.Key(repository, channel), target,
                    NormalInstallService.TargetKind.BROWSED_EXACT, source);
        }

        private NormalInstallService.Plan plan(QuickInstallOption.Key key, Path target,
                                               NormalInstallService.TargetKind targetKind)
                throws InterruptedException {
            return plan(key, target, targetKind, null);
        }

        private NormalInstallService.Plan plan(QuickInstallOption.Key key, Path target,
                                               NormalInstallService.TargetKind targetKind, String source)
                throws InterruptedException {
            plans.incrementAndGet();
            OfficialRepository repository = key.repository();
            FollowChannel channel = key.channel();
            lastPlannedRepository = key.repository();
            lastPlannedChannel = key.channel();
            plannedDestinations.add(target.toAbsolutePath().normalize());
            plannedChoices.add(key);
            CountDownLatch started = planStarted;
            CountDownLatch releasePlanning = releasePlan;
            if (started != null) started.countDown();
            if (releasePlanning != null) releasePlanning.await();
            RegistryData empty = new RegistryData(RegistryStore.SCHEMA, null, List.of());
            QuickInstallOption option = quickInstallSnapshot.option(key);
            String capturedSource = source == null ? option.target().source() : source;
            plannedSources.add(capturedSource);
            java.util.Set<String> expectedProducts = switch (repository) {
                case MEKHQ -> NormalInstallService.SUITE_PRODUCTS;
                case MEGAMEK -> java.util.Set.of("megamek");
                case LAB -> java.util.Set.of("lab");
            };
            return new NormalInstallService.Plan(
                    registry, new NormalInstallService.RegistrySnapshot(false, empty), target,
                    List.of(), channel, repository, option.version(), expectedProducts,
                    option.release(), option.asset(),
                    capturedSource,
                    targetKind);
        }

        @Override
        public NormalInstallService.Plan retargetNormalInstall(NormalInstallService.Plan plan,
                                                               Path target)
                throws IOException {
            if (SwingUtilities.isEventDispatchThread()) retargetedOnEdt = true;
            retargetedDestinations.add(target);
            CountDownLatch gate = retargetGate;
            if (gate != null) {
                try {
                    gate.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("retarget interrupted", interrupted);
                }
            }
            if (retargetFailure != null) throw retargetFailure;
            return new NormalInstallService.Plan(plan.registry(), plan.registrySnapshot(),
                    target, plan.missingParents(), plan.channel(), plan.repository(),
                    plan.version(), plan.requiredProducts(), plan.release(), plan.asset(),
                    plan.source(), plan.targetKind());
        }

        @Override
        public NormalInstallService.Result installNormal(NormalInstallService.Plan plan,
                                                         PrintStream progress,
                                                         OperationContext context)
                throws IOException, InterruptedException {
            context.phase(OperationPhase.METADATA, "fixture metadata");
            context.phase(OperationPhase.DOWNLOAD, "fixture download");
            CountDownLatch started = installStarted;
            CountDownLatch releaseGate = releaseInstall;
            if (started != null) started.countDown();
            if (releaseGate != null) releaseGate.await();
            if (installFailure != null) throw installFailure;
            installedDestinations.add(plan.destination());
            installs.incrementAndGet();
            installed = true;
            installedChannel = plan.channel();
            installedRecord = new InstallationRecord(
                    first.id(), first.name(), first.canonicalRoot(), plan.version(),
                    first.products(), first.pin(),
                    first.updateEligible(), first.registeredAt());
            main = installBecameMain ? installedRecord : second;
            return new NormalInstallService.Result(installedRecord, release, asset,
                    destination, null, installBecameMain);
        }

        @Override
        public HomeState loadHome() {
            if (!installed) {
                return new HomeState(new RegistryData(RegistryStore.SCHEMA, null, List.of()),
                        null, null, null, null, false, null);
            }
            InstallationRecord current = main;
            List<InstallationRecord> currentRecords = installedRecord == null
                    ? records : List.of(installedRecord, second);
            Inspection inspection = new Inspection(current.canonicalRoot(), current.products(),
                    current.observedBuild(), "fixture");
            ChannelPreference preference = new ChannelPreference(1, current.id(),
                    current.canonicalRoot(), current.registeredAt(),
                    installedChannel == null ? FollowChannel.CORE : installedChannel, true);
            return new HomeState(new RegistryData(
                    RegistryStore.SCHEMA, current.id(), currentRecords), current,
                    inspection, null,
                    new UpdatePreviewService.Eligibility(current, true,
                            "fixture managed copy", null, null),
                    pending && current.id().equals(first.id()),
                    new ChannelPreferenceStore.ReadResult(
                            ChannelPreferenceStore.Status.CONFIGURED,
                            preference, "Configured"), preferredApplications,
                    repairManaged ? Map.of(current.id(), new InstallationStatus(
                            new ChannelPreferenceStore.ReadResult(
                                    ChannelPreferenceStore.Status.CONFIGURED,
                                    preference, "Configured"),
                            new UpdatePreviewService.Eligibility(current, true,
                                    "fixture managed copy", null, null),
                            pending, false, null,
                            ImportedCopyAdoptionService.Availability.MANAGED,
                            repairAdopted)) : Map.of());
        }

        @Override
        public void select(InstallationRecord selected) {
            selections.incrementAndGet();
            main = selected;
        }

        @Override
        public ReleaseCatalog.Page releases(OfficialRepository repository, int page) {
            releaseFetches.incrementAndGet();
            return new ReleaseCatalog.Page(page, 10, List.of(), false);
        }

        @Override
        public List<String> preview(InstallationRecord record, String product) {
            previewedRecord = record;
            previewedProduct = product;
            return List.of("fixture-java", product);
        }

        @Override
        public List<String> preview(InstallationRecord record, String product, LaunchOptions overrides) {
            previewedOverrides = overrides;
            return preview(record, product);
        }

        @Override
        public int launch(InstallationRecord record, String product, LaunchObserver observer,
                          String launchTag)
                throws IOException, InterruptedException {
            launchAttempts.incrementAndGet();
            launched = true;
            launchedRecord = record;
            launchedProduct = product;
            observer.ready();
            CountDownLatch exit = launchExit;
            if (exit != null && !exit.await(30, TimeUnit.SECONDS)) {
                throw new IOException("The test never let the launched game exit");
            }
            this.launchTag = launchTag;
            if (writesCrashLog) {
                // Plays Java crashing: it writes the crash log the launch named.
                Files.writeString(GameCrash.crashLogFile(Path.of(record.canonicalRoot()), launchTag),
                        "# A fatal error has been detected by the Java Runtime Environment\n");
            }
            return launchExitCode;
        }

        private static InstallationRecord record(String suffix, String name, Path root,
                                                 List<Product> products, String java) {
            return new InstallationRecord("00000000-0000-0000-0000-00000000000" + suffix,
                    name, root.toAbsolutePath().normalize().toString(), "1.2.3", products,
                    null, false, "2026-09-17T00:00:0" + suffix + "Z");
        }
    }

    private static String display(OfficialRepository repository) {
        return switch (repository) {
            case MEKHQ -> "MekHQ";
            case MEGAMEK -> "MegaMek";
            case LAB -> "MegaMekLab";
        };
    }

    private static void click(JDialog dialog, String text) throws Exception {
        SwingTestSupport.startClickText(dialog, text);
        waitUntil(() -> !dialog.isDisplayable());
    }

    private static void assertNoShowingDialog(LauncherFrame frame, String title)
            throws Exception {
        boolean[] showing = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Window window : frame.getOwnedWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()
                        && title.equals(dialog.getAccessibleContext().getAccessibleName())) {
                    showing[0] = true;
                }
            }
        });
        assertFalse(showing[0], title + " must not be shown");
    }

    private static void assertNoDisplayableProgress(LauncherFrame frame) throws Exception {
        boolean[] displayable = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Window window : frame.getOwnedWindows()) {
                if (window instanceof OperationProgressDialog && window.isDisplayable()) {
                    displayable[0] = true;
                }
            }
        });
        assertFalse(displayable[0], "successful progress must be disposed before Home renders");
    }

    private static void assertNormalInstallQuote(
            JDialog dialog, OfficialRepository repository, FollowChannel channel,
            String version, ReleaseCatalog.Asset asset, Path destination) throws Exception {
        String product = display(repository);
        String releaseLabel =
            VersionDisplay.installLatest(product, channel.toString(), version);
        assertEquals(releaseLabel, dialog.getAccessibleContext().getAccessibleName());
        assertEquals(releaseLabel,
            ((JLabel) find(dialog, "normalInstallHeading")).getText());
        assertNull(find(dialog, "normalInstallVersion"));
        assertEquals(expectedIncludes(repository),
                ((JLabel) find(dialog, "normalInstallIncludes")).getText());
        assertEquals("Download: "
                        + NormalInstallConfirmationDialog.formatBinaryBytes(asset.size()),
                ((JLabel) find(dialog, "normalInstallDownloadSize")).getText());
        assertNull(find(dialog, "normalInstallChannelMeaning"));

        javax.swing.text.JTextComponent location = find(dialog, "normalInstallDestination");
        String exactDestination = destination.toAbsolutePath().normalize().toString();
        assertEquals(exactDestination, location.getText());
        assertEquals(exactDestination, location.getToolTipText());
        assertFalse(location.isEditable());
        assertTrue(location.isFocusable(), "the destination remains selectable/copyable");
        location.selectAll();
        assertEquals(exactDestination, location.getSelectedText());
        location.setCaretPosition(0);
        assertTrue(location.isVisible());

        JPanel summary = find(dialog, "normalInstallSummary");
        String summaryText = componentText(summary);
        assertFalse(summaryText.contains("https://"),
                "raw repository and asset URLs stay out of the normal summary");
        assertFalse(summaryText.contains("Repository:"));
        assertFalse(summaryText.contains("sha256:"),
                "the digest stays out of the normal summary");
        assertFalse(summaryText.contains("SHA-256:"));
        assertFalse(summaryText.contains(asset.name()),
                "the raw asset name stays out of the normal summary");
        assertEquals(NormalInstallConfirmationDialog.PANEL, summary.getBackground());
        assertEquals(NormalInstallConfirmationDialog.BACKGROUND,
                ((JPanel) find(dialog, "normalInstallConfirmationContent")).getBackground());

        for (String removed : List.of("normalInstallConfirmationDetails",
                "normalInstallTechnicalToggle", "normalInstallTechnicalDetailsPane",
                "normalInstallUpdateBehavior", "changeNormalJavaButton")) {
            assertNull(find(dialog, removed), removed + " is absent from the simple quote");
        }
        for (String name : List.of("changeNormalLocationButton", "cancelNormalInstallButton",
                "confirmNormalInstallButton")) {
            JButton action = find(dialog, name);
            assertTrue(action instanceof FirstLaunchButton,
                    name + " uses the shared first-launch button painting");
            assertNotNull(action.getAccessibleContext().getAccessibleName());
            assertNotNull(action.getAccessibleContext().getAccessibleDescription());
            int textWidth = action.getFontMetrics(action.getFont())
                    .stringWidth(action.getText()) + action.getInsets().left
                    + action.getInsets().right;
            assertTrue(textWidth <= action.getWidth(), name + " text is not clipped");
        }
        assertEquals(find(dialog, "confirmNormalInstallButton"),
                dialog.getRootPane().getDefaultButton());
        assertTrue(dialog.getWidth() <= 680,
                "logical width is not multiplied by the monitor transform");
        Rectangle usable = GuiScale.usableBounds(dialog.getGraphicsConfiguration());
        assertTrue(usable.contains(dialog.getBounds()),
                "the quote is clamped to the monitor's logical work area");
        assertComponentsWithin(dialog, List.of(
                "normalInstallSummary", "normalInstallDestination",
                "changeNormalLocationButton",
                "cancelNormalInstallButton", "confirmNormalInstallButton"));
    }

    private static String expectedIncludes(OfficialRepository repository) {
        return switch (repository) {
            case MEKHQ -> "Includes: MegaMek, MekHQ, MegaMekLab";
            case MEGAMEK -> "Includes: MegaMek";
            case LAB -> "Includes: MegaMekLab";
        };
    }

    private static String componentText(Container root) {
        StringBuilder text = new StringBuilder();
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel label) text.append(label.getText()).append('\n');
            if (child instanceof javax.swing.text.JTextComponent area) {
                text.append(area.getText()).append('\n');
            }
            if (child instanceof Container nested) text.append(componentText(nested));
        }
        return text.toString();
    }

    private static void assertComponentsWithin(JDialog dialog, List<String> names)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            dialog.validate();
            Rectangle visible = new Rectangle(dialog.getContentPane().getSize());
            for (String name : names) {
                Component component = find(dialog, name);
                assertNotNull(component, name);
                Rectangle bounds = SwingUtilities.convertRectangle(component.getParent(),
                        component.getBounds(), dialog.getContentPane());
                assertTrue(bounds.width > 0 && bounds.height > 0, name + " has usable bounds");
                assertTrue(visible.contains(bounds), name + " remains visible without clipping");
            }
        });
    }

    private static JDialog waitDialog(LauncherFrame frame, String title) throws Exception {
        return SwingTestSupport.dialog(frame, title);
    }

    private static JButton waitButton(Container root, String name) throws Exception {
        return waitFor(() -> find(root, name));
    }

    private static JButton waitShowingButton(Container root, String name) throws Exception {
        return waitFor(() -> {
            JButton button = find(root, name);
            return button != null && button.isShowing() ? button : null;
        });
    }

    private static void clickShowingButton(Container root, String name) throws Exception {
        SwingTestSupport.click(root, name);
    }

    private static <T> T waitFor(java.util.function.Supplier<T> probe) throws Exception {
        return SwingTestSupport.await("home presentation", probe::get);
    }

    private static void waitUntil(BooleanSupplier condition) throws Exception {
        SwingTestSupport.awaitCondition("home state", condition::getAsBoolean);
    }

    private static void invokeKeyBinding(JButton button, KeyStroke stroke) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Object key = button.getInputMap(JComponent.WHEN_FOCUSED).get(stroke);
            assertNotNull(key);
            assertNotNull(button.getActionMap().get(key));
            button.getActionMap().get(key).actionPerformed(
                    new ActionEvent(button, ActionEvent.ACTION_PERFORMED, key.toString()));
        });
    }

    private static void invokePopupEscape(JPopupMenu popup) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
            Object key = popup.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
            assertNotNull(key);
            assertNotNull(popup.getActionMap().get(key));
            popup.getActionMap().get(key).actionPerformed(
                    new ActionEvent(popup, ActionEvent.ACTION_PERFORMED, key.toString()));
        });
    }

    private static void saveReviewImage(String name, Container component) throws Exception {
        String directory = System.getenv("MM_LAUNCHER_REVIEW_IMAGES");
        if (directory == null) return;
        BufferedImage image = onEdt(() -> {
            BufferedImage rendered = new BufferedImage(component.getWidth(),
                    component.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = rendered.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                component.printAll(graphics);
            } finally {
                graphics.dispose();
            }
            return rendered;
        });
        Path path = Path.of(directory);
        Files.createDirectories(path);
        ImageIO.write(image, "PNG", path.resolve(name).toFile());
    }

    private static void editLaunchOptionsThenLeave(LauncherFrame frame, String jvmArguments)
            throws Exception {
        SwingUtilities.invokeAndWait(waitButton(frame, "settingsButton")::doClick);
        javax.swing.JTextField field = waitFor(() -> find(frame, "launchOptionsJvmArguments"));
        SwingUtilities.invokeAndWait(() -> field.setText(jvmArguments));
        SwingUtilities.invokeLater(() -> ((JButton) find(frame, "homeButton")).doClick());
    }

    private static void invokeDialogEscape(JDialog dialog) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
            Object key = dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
            assertNotNull(key);
            assertNotNull(dialog.getRootPane().getActionMap().get(key));
            dialog.getRootPane().getActionMap().get(key).actionPerformed(
                    new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, key.toString()));
        });
    }

    private static void invokeMenuSelection(JMenuItem item) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.Action action = item.getActionMap().get("doClick");
            assertNotNull(action);
            action.actionPerformed(new ActionEvent(
                    item, ActionEvent.ACTION_PERFORMED, "keyboard-select"));
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends Component> T find(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) return (T) child;
            if (child instanceof Container nested) {
                T found = find(nested, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton findByText(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && text.equals(SwingTestSupport.label(button))) return button;
            if (child instanceof Container nested) {
                JButton found = findByText(nested, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> work) throws Exception {
        return SwingTestSupport.onEdt(work);
    }

    private static void dispose(LauncherFrame frame) throws Exception {
        SwingTestSupport.dispose(frame);
    }
}
