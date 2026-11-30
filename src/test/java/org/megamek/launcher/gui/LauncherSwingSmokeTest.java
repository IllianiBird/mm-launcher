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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.megamek.launcher.channel.FollowChannel;
import org.megamek.launcher.channel.SelectedChannelReleaseCatalog;
import org.megamek.launcher.release.FreshInstaller;
import org.megamek.launcher.release.OfficialRepository;
import org.megamek.launcher.release.ReleaseCatalog;
import org.megamek.launcher.operation.OperationContext;
import org.megamek.launcher.operation.OperationPhase;
import org.megamek.launcher.operation.OperationType;
import org.megamek.launcher.operation.ProgressUnit;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.JTextArea;
import java.awt.Component;
import java.awt.Color;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("gui-smoke")
class LauncherSwingSmokeTest {
    @TempDir Path temp;

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void showsAccessibleEmptyHomeSplitAndCloses() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing smoke requires a display");
        LauncherFrame[] holder = new LauncherFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new LauncherFrame(
                    new LauncherServices(temp.resolve("registry.json")) {
                        @Override public org.megamek.launcher.channel.QuickInstallSnapshot
                                quickInstallSnapshot(boolean showExperimental) {
                            return QuickInstallTestData.offered(QuickInstallTestData.snapshot("0.51.0", "0.52.0"), showExperimental);
                        }
                    });
            holder[0].showWindow();
        });
        try {
            assertNotNull(waitForButton(holder[0], "downloadAndInstallButton"));
            JButton options = waitForButton(holder[0], "downloadOptionsButton");
            assertNotNull(options);
            JButton existing = waitForButton(holder[0], "useExistingCopyButton");
            assertNotNull(existing, "first Home exposes the secondary import action");
            assertEquals("Use existing installation", SwingTestSupport.label(existing));
            FirstLaunchSplitButton split = (FirstLaunchSplitButton) options.getParent();
            waitFor(() -> options.isEnabled() && split.isShowing());
            SwingUtilities.invokeAndWait(options::doClick);
            waitFor(() -> split.popupMenu().isVisible());
            assertEquals(2, split.popupMenu().getComponentCount(),
                    "Experimental stays hidden until the player opts in");
            SwingUtilities.invokeAndWait(split::closePopup);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                for (java.awt.Window window : holder[0].getOwnedWindows()) window.dispose();
                holder[0].dispose();
            });
        }
    }

    @Test
    void publishedDatesUseThePlayersCalendarDay() {
        java.time.Instant lateUtc = java.time.Instant.parse("2026-11-03T05:12:00Z");
        assertEquals("Nov 3, 2026", VersionDisplay.publishedDate(lateUtc,
                java.time.ZoneOffset.UTC, java.util.Locale.US));
        assertEquals("Nov 2, 2026", VersionDisplay.publishedDate(lateUtc,
                java.time.ZoneId.of("America/Los_Angeles"), java.util.Locale.US),
                "a Tuesday-morning UTC build is still Monday on the US west coast");
    }

    @Test
    void safeSubfolderRejectsEscapesReservedNamesAndInvalidInput() {
        assertEquals(Path.of("v0.51.0"), LauncherFrame.safeSubfolder("v0.51.0"));
        for (String unsafe : List.of("", ".", "..", "a/b", "a\\b", "C:", "NUL", "COM1.txt",
                "trailing.", "trailing ")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> LauncherFrame.safeSubfolder(unsafe), unsafe);
            assertFalse(error.getMessage().isBlank(), "UI error detail for " + unsafe);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void corruptRegistryShowsNonblankRetrySurface() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        Path registry = java.nio.file.Files.writeString(temp.resolve("corrupt.json"), "{broken");
        LauncherFrame frame = onEdt(() -> new LauncherFrame(new LauncherServices(registry)));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertNotNull(waitForButton(frame, "retryRegistryButton"));
            assertEquals("{broken", java.nio.file.Files.readString(registry));
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void withTheIntroOffTheWindowWaitsForHomeBeforeShowing() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        CountDownLatch loading = new CountDownLatch(1);
        LauncherServices services = new LauncherServices(temp.resolve("intro-off.json")) {
            @Override
            public HomeState loadHome() throws IOException {
                try {
                    loading.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
                return super.loadHome();
            }
        };
        services.register("Main", createSuite(temp.resolve("intro-off-copy")));
        services.savePlayIntro(false);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindowWithGreeting);
            assertFalse(onEdt(frame::isVisible), "an empty window must not show while Home loads");
            loading.countDown();
            assertNotNull(waitForButton(frame, "manageInstallationsButton"));
            waitFor(frame::isVisible);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void damagedPreferredStillRendersActionableHomeAndOpensManage() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        LauncherServices services = new LauncherServices(temp.resolve("damaged.json"));
        Path root = createSuite(temp.resolve("damaged-copy"));
        services.register("Damaged copy", root);
        java.nio.file.Files.delete(root.resolve("MegaMek.jar"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            JButton manage = waitForButton(frame, "manageInstallationsButton");
            assertNotNull(manage);
            SwingUtilities.invokeAndWait(manage::doClick);
            assertNotNull(waitForButton(frame, "manageAddExistingButton"));
            assertEquals(1, services.readRegistry().installations().size(),
                    "opening Manage must not inspect or remove the broken entry");
            openDownloadFromManage(frame);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void homeNewsUsesWrappedDatedLinksAndSettingsKeepMatchingUtilityButtonSizes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "actual Swing controls require a display");
        PagingServices services = new PagingServices(temp.resolve("settings-links.json"));
        services.register("Main", createSuite(temp.resolve("settings-links-copy")));
        String title = "MegaMek improvements to equipment, campaign tools, installation management, "
                + "and usability with a complete announcement title that remains readable at every window size";
        String xml = "<feed xmlns=\"http://www.w3.org/2005/Atom\"><entry><title>" + title
                + "</title><published>2026-10-01T00:00:00Z</published>"
                + "<link rel=\"alternate\" href=\"https://megamek.org/settings-news\"/></entry></feed>";
        java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
        LauncherNewsFeed feed = new LauncherNewsFeed((uri, accept) -> {
            requests.incrementAndGet();
            return new org.megamek.launcher.release.ReleaseTransport.Response(200, java.util.Map.of(),
                    new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        });
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services, feed));
        try {
            onEdt(() -> {
                frame.showWindow();
                frame.setSize(1180, 820);
                frame.validate();
                return null;
            });
            SwingTestSupport.awaitCondition("wrapped home headline layout", () -> {
                if (!(find(frame, "newsArticleButton0") instanceof LauncherLink link)) return false;
                return link.isShowing() && link.getWidth() > 0
                        && link.getHeight() >= link.getPreferredSize().height;
            });
            onEdt(() -> {
                LauncherLink link = assertInstanceOf(LauncherLink.class, find(frame, "newsArticleButton0"));
                assertEquals(title, link.getText());
                assertEquals(javax.accessibility.AccessibleRole.HYPERLINK,
                        link.getAccessibleContext().getAccessibleRole());
                assertTrue(link.getHeight() > link.getFontMetrics(link.getFont()).getHeight() * 2);
                JLabel date = component(frame, "newsArticleDate0");
                assertEquals(LauncherTheme.MUTED, date.getForeground());
                assertTrue(date.getFont().getSize2D() < link.getFont().getSize2D());
                assertTrue(link.getAccessibleContext().getAccessibleName().contains(date.getText()));
                assertInstanceOf(LauncherLink.class, find(frame, "allNewsButton"));
                JPanel news = component(frame, "homeNewsPanel");
                assertTrue(link.getX() + link.getWidth() <= news.getWidth() - news.getInsets().right);
                JPanel deck = component(frame, "managedHomeDeck");
                JPanel navigation = component(frame, "managedHomeNavigation");
                java.awt.Rectangle nav = SwingUtilities.convertRectangle(navigation.getParent(),
                        navigation.getBounds(), deck);
                java.awt.Rectangle settingsBounds = SwingUtilities.convertRectangle(
                        find(frame, "settingsButton").getParent(), find(frame, "settingsButton").getBounds(), deck);
                java.awt.Rectangle manageBounds = SwingUtilities.convertRectangle(
                        find(frame, "manageInstallationsButton").getParent(),
                        find(frame, "manageInstallationsButton").getBounds(), deck);
                int buttonsCenter = (manageBounds.x + settingsBounds.x + settingsBounds.width) / 2;
                assertTrue(Math.abs(buttonsCenter - deck.getWidth() / 2) <= 2,
                        "the navigation buttons stay centered between the link groups");
                for (String name : new String[]{"openDiscordButton", "playOnlineButton"}) {
                    LauncherLink community = assertInstanceOf(LauncherLink.class, find(frame, name));
                    java.awt.Rectangle bounds = SwingUtilities.convertRectangle(community.getParent(),
                            community.getBounds(), deck);
                    assertTrue(bounds.x >= nav.x + nav.width, name + " sits right of the navigation");
                    assertTrue(bounds.x + bounds.width <= deck.getWidth(), name + " stays inside the deck");
                }
                LauncherLink report = assertInstanceOf(LauncherLink.class, find(frame, "reportBugButton"));
                java.awt.Rectangle reportBounds = SwingUtilities.convertRectangle(report.getParent(),
                        report.getBounds(), deck);
                assertTrue(reportBounds.x + reportBounds.width <= nav.x, "Report a bug sits left of the navigation");
                assertTrue(reportBounds.x >= 0, "Report a bug stays inside the deck");
                return null;
            });
            onEdt(() -> {
                frame.toFront();
                find(frame, "newsArticleButton0").requestFocusInWindow();
                return null;
            });
            SwingTestSupport.awaitCondition("focused news link", () ->
                    find(frame, "newsArticleButton0").isFocusOwner());
            onEdt(() -> {
                LauncherLink link = assertInstanceOf(LauncherLink.class, find(frame, "newsArticleButton0"));
                BufferedImage image = new BufferedImage(link.getWidth(), link.getHeight(),
                        BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = image.createGraphics();
                try {
                    link.paint(graphics);
                } finally {
                    graphics.dispose();
                }
                int middle = link.getHeight() / 2;
                assertTrue(java.util.stream.IntStream.range(0, 3)
                                .anyMatch(x -> image.getRGB(x, middle) == LauncherTheme.FOCUS.getRGB()),
                        "keyboard focus has a visible focus-ring outline");
                return null;
            });
            saveReviewImage("home-news-wide.png", frame);

            onEdt(() -> {
                frame.setSize(680, 470);
                frame.validate();
                return null;
            });
            SwingTestSupport.awaitCondition("compact home layout", () ->
                    ((Component) component(frame, "managedHomeNavigationRow")).getWidth() < 680);
            onEdt(() -> {
                Component row = component(frame, "managedHomeNavigationRow");
                assertTrue(row.getHeight() > find(frame, "settingsButton").getHeight() * 3 / 2,
                        "the community links drop below the navigation: row=" + row.getBounds()
                                + " pref=" + row.getPreferredSize() + " nav="
                                + ((Component) component(frame, "managedHomeNavigation")).getBounds()
                                + " links=" + find(frame, "openDiscordButton").getParent().getParent().getBounds());
                return null;
            });
            onEdt(() -> {
                JPanel navigation = component(frame, "managedHomeNavigation");
                JButton manage = find(frame, "manageInstallationsButton");
                JButton settingsButton = find(frame, "settingsButton");
                assertEquals(manage.getY(), settingsButton.getY(), "compact navigation stays on one line");
                for (JButton button : new JButton[]{manage, settingsButton}) {
                    assertTrue(button.isShowing());
                    assertTrue(button.getX() >= 0 && button.getX() + button.getWidth() <= navigation.getWidth()
                            && button.getY() >= 0 && button.getY() + button.getHeight() <= navigation.getHeight(),
                            button.getName() + " is not clipped at the minimum window size");
                }
                Component row = component(frame, "managedHomeNavigationRow");
                java.awt.Rectangle nav = SwingUtilities.convertRectangle(navigation.getParent(),
                        navigation.getBounds(), row);
                for (String name : new String[]{"openDiscordButton", "playOnlineButton",
                        "reportBugButton"}) {
                    Component community = find(frame, name);
                    assertTrue(community.isShowing(), name + " stays visible");
                    java.awt.Rectangle bounds = SwingUtilities.convertRectangle(community.getParent(),
                            community.getBounds(), row);
                    assertTrue(bounds.y >= nav.y + nav.height, name + " drops below the navigation");
                    assertTrue(bounds.x >= 0 && bounds.x + bounds.width <= row.getWidth()
                            && bounds.y + bounds.height <= row.getHeight(), name + " stays inside the row");
                }
                return null;
            });
            saveReviewImage("home-news-compact.png", frame);
            onEdt(() -> {
                frame.setSize(1180, 820);
                frame.validate();
                return null;
            });

            JButton settings = waitForButton(frame, "settingsButton");
            SwingUtilities.invokeAndWait(settings::doClick);
            SwingTestSupport.awaitCondition("loaded settings", () ->
                    find(frame, "changeDefaultJavaButton") != null);
            onEdt(() -> {
                frame.setSize(1180, 820);
                frame.validate();
                return null;
            });
            assertSettingsFitsDefaultWindow(frame);
            for (int width : new int[]{1180, 680}) {
                onEdt(() -> {
                    frame.setSize(width, width == 680 ? 470 : 760);
                    frame.validate();
                    return null;
                });
                onEdt(() -> {
                    assertNull(find(frame, "openDiscordButton"), "community links live on Home");
                    assertNotNull(component(frame, "launchOptionsForm"));
                    JButton java = find(frame, "changeDefaultJavaButton");
                    JButton logs = find(frame, "viewOperationLogsButton");
                    JButton report = find(frame, "reportBugSettingsButton");
                    assertEquals(java.getSize(), logs.getSize());
                    assertEquals(java.getSize(), report.getSize());
                    assertEquals(logs.getY(), report.getY(), "diagnostic actions share one row");
                    assertTrue(report.getX() >= logs.getX() + logs.getWidth());
                    Component column = component(frame, "settingsLeftColumn");
                    assertTrue(SwingUtilities.convertRectangle(report.getParent(), report.getBounds(), column)
                            .getMaxX() <= column.getWidth(), "Report a bug fits its column");
                    Component userDirectory = component(frame, "launchOptionsUserDirectory");
                    JButton browse = find(frame, "launchOptionsBrowseUserDirectory");
                    assertEquals(userDirectory.getY(), browse.getY(), "Browse sits beside the user directory");
                    assertEquals(browse.getWidth(), browse.getHeight());
                    assertEquals("Browse…", browse.getAccessibleContext().getAccessibleName());
                    assertNull(find(frame, "launchOptionsClearUserDirectory"));
                    JButton update = find(frame, "checkLauncherUpdateButton");
                    if (update != null) assertEquals(java.getSize(), update.getSize());
                    return null;
                });
                saveReviewImage(width == 1180 ? "settings-links-wide.png" : "settings-links-compact.png", frame);
            }
            assertEquals(1, requests.get(), "resizing and navigating must not fetch the feed again");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void registeredCopyCanDownloadFromManageWithoutRemovingExistingCopy() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        Path registry = temp.resolve("registered.json");
        PagingServices services = new PagingServices(registry);
        Path root = createSuite(temp.resolve("existing-copy"));
        services.register("Main", root);
        var before = services.readRegistry();
        byte[] registryBytes = java.nio.file.Files.readAllBytes(registry);
        var registryTime = java.nio.file.Files.getLastModifiedTime(registry);
        Path jar = root.resolve("MegaMek.jar");
        byte[] jarBytes = java.nio.file.Files.readAllBytes(jar);
        var jarTime = java.nio.file.Files.getLastModifiedTime(jar);
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(frame::showWindow);
            assertNotNull(waitForButton(frame, "launch-megamek-button"));
            JButton settings = waitForButton(frame, "settingsButton");
            SwingUtilities.invokeAndWait(settings::doClick);
            waitFor(() -> component(frame, "defaultJavaPath") != null);
            assertNull(component(frame, "installedVersionsCheckMasterCheckbox"));
            assertNull(find(frame, "saveSettingsButton"),
                    "settings are persisted immediately without a save workflow");
            JPanel settingsSections = component(frame, "settingsSections");
            assertEquals(FirstLaunchPanel.BACKGROUND, settingsSections.getBackground());
            JPanel gameJava = component(frame, "settingsGameJavaSection");
            JPanel diagnostics = component(frame, "settingsDiagnosticsSection");
            assertNull(component(frame, "settingsUpdatesSection"));
            assertFalse(gameJava.isOpaque());
            assertFalse(diagnostics.isOpaque());
            assertNotNull(component(frame, "defaultJavaPath"));
            assertTrue(((JLabel) component(frame, "defaultJavaStatus")).getText()
                    .startsWith("Java "));
            JButton changeDefaultJava = waitForButton(frame, "changeDefaultJavaButton");
            SwingUtilities.invokeAndWait(() -> {
                JPanel javaRow = component(frame, "defaultJavaRow");
                java.awt.Component javaPath = component(frame, "defaultJavaPath");
                assertEquals(gameJava, changeDefaultJava.getParent());
                assertTrue(changeDefaultJava.getY() >= javaRow.getY() + javaRow.getHeight());
                assertEquals(javaRow.getX(), changeDefaultJava.getX());
                assertTrue(javaPath.getWidth() > changeDefaultJava.getWidth(),
                        "the path has its own full row");
            });
            assertEquals("https://discord.gg/megamek", LauncherFrame.DISCORD_INVITE_URL);
            SwingUtilities.invokeAndWait(changeDefaultJava::doClick);
            JDialog javaSelector = owned(frame, "Change default Java");
            assertEquals(FirstLaunchPanel.BACKGROUND,
                    component(javaSelector, "javaSelectionDialogContent").getBackground());
            assertTrue(component(javaSelector, "defaultJavaCandidateCombo")
                    instanceof StyledComboBox<?>);
            assertTrue(find(javaSelector, "confirmJavaSelectionButton")
                    instanceof FirstLaunchButton);
            assertTrue(find(javaSelector, "cancelJavaSelectionButton")
                    instanceof FirstLaunchButton);
            assertNull(find(javaSelector, "downloadJavaButton"),
                    "Java acquisition remains explicitly deferred");
            saveReviewImage("java-selector.png", javaSelector);
            SwingUtilities.invokeAndWait(javaSelector::dispose);
            JComboBox<?> theme = findCombo(frame, "appearanceThemeCombo");
            LauncherAppearance.Theme initial = LauncherAppearance.current().theme();
            LauncherAppearance.Theme other = initial == LauncherAppearance.Theme.DARK
                    ? LauncherAppearance.Theme.LIGHT : LauncherAppearance.Theme.DARK;
            assertEquals(initial, onEdt(theme::getSelectedItem));
            assertNull(component(frame, "appearanceColorBlindCheckbox"));
            assertNull(component(frame, "appearanceReduceMotionCheckbox"));
            Color initialBackground = new Color(LauncherTheme.BACKGROUND.getRGB());
            try {
                SwingUtilities.invokeAndWait(() -> theme.setSelectedItem(other));
                assertEquals(other, LauncherAppearance.current().theme());
                assertNotEquals(initialBackground, LauncherTheme.BACKGROUND,
                        "the theme applies immediately without a restart");
                assertEquals(other, onEdt(() -> findCombo(frame, "appearanceThemeCombo").getSelectedItem()),
                        "the re-rendered page keeps the selection");
                waitFor(() -> services.appearance().theme() == other);
            } finally {
                SwingUtilities.invokeAndWait(() -> findCombo(frame, "appearanceThemeCombo")
                        .setSelectedItem(initial));
            }
            waitFor(() -> services.appearance().theme() == initial);
            JComboBox<?> languageCombo = findCombo(frame, "languageCombo");
            Component languageNote = component(frame, "languageRestartNote");
            assertFalse(onEdt(languageNote::isVisible), "the restart note waits for a language change");
            assertEquals(org.megamek.launcher.internationalization.I18n.getText("Settings.language.restart"),
                    onEdt(languageCombo::getToolTipText));
            int openedIndex = onEdt(languageCombo::getSelectedIndex);
            int otherIndex = openedIndex == 0 ? 1 : 0;
            try {
                SwingUtilities.invokeAndWait(() -> languageCombo.setSelectedIndex(otherIndex));
                assertTrue(onEdt(languageNote::isVisible), "a pending language shows the restart note");
            } finally {
                SwingUtilities.invokeAndWait(() -> languageCombo.setSelectedIndex(openedIndex));
            }
            assertFalse(onEdt(languageNote::isVisible), "choosing the open language hides the note again");
            Object openedTag = ((LauncherFrame.LanguageChoice) onEdt(languageCombo::getSelectedItem)).tag();
            waitFor(() -> java.util.Objects.equals(services.language(), openedTag));
            JButton logs = waitForButton(frame, "viewOperationLogsButton");
            SwingUtilities.invokeAndWait(logs::doClick);
            JDialog logViewer = owned(frame, "Local operation logs");
            JPanel logContent = component(logViewer, "operationLogDialogContent");
            assertEquals(FirstLaunchPanel.BACKGROUND, logContent.getBackground());
            assertTrue(find(logViewer, "copyOperationLogButton") instanceof FirstLaunchButton);
            assertTrue(find(logViewer, "closeOperationLogButton") instanceof FirstLaunchButton);
            waitFor(() -> findText(logViewer, "operationLogViewer").getText()
                    .contains("No local operation logs"));
            saveReviewImage("logs.png", logViewer);
            SwingUtilities.invokeAndWait(logViewer::dispose);
            JButton installations = waitForButton(frame, "installationsButton");
            SwingUtilities.invokeAndWait(installations::doClick);
            JDialog download = openDownloadFromManage(frame);
            assertTrue(services.pages.isEmpty(), "opening the picker must not fetch releases");
            SwingUtilities.invokeAndWait(download::dispose);
            assertEquals(before, services.readRegistry());
            assertArrayEquals(registryBytes, java.nio.file.Files.readAllBytes(registry));
            assertEquals(registryTime, java.nio.file.Files.getLastModifiedTime(registry));
            assertArrayEquals(jarBytes, java.nio.file.Files.readAllBytes(jar));
            assertEquals(jarTime, java.nio.file.Files.getLastModifiedTime(jar));
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void releasePagingStartsDisabledAndRetriesFailedPage() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        PagingServices services = new PagingServices(temp.resolve("paging.json"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                frame.downloadDialog();
            });
            JDialog dialog = owned(frame, "Install another version");
            JButton previous = find(dialog, "previousReleasePageButton");
            JButton next = find(dialog, "nextReleasePageButton");
            JButton fetch = find(dialog, "fetchReleasesButton");
            JComboBox<?> product = findCombo(dialog, "downloadProductCombo");
            JComboBox<?> channel = findCombo(dialog, "downloadChannelCombo");
            assertEquals(List.of(FollowChannel.CORE), onEdt(() -> List.of(channel.getItemAt(0))));
            assertEquals(1, (int) onEdt(channel::getItemCount),
                    "Experimental stays hidden until the player opts in");
            assertFalse(previous.isEnabled());
            assertFalse(next.isEnabled());
            SwingUtilities.invokeAndWait(() -> product.setSelectedIndex(1));
            assertFalse(next.isEnabled());

            SwingUtilities.invokeAndWait(fetch::doClick);
            waitFor(() -> next.isEnabled());
            assertEquals(List.of(1), services.pages);
            assertEquals("Page 1", findLabel(dialog, "releasePageIndicator").getText());
            assertFalse(previous.isEnabled());

            SwingUtilities.invokeAndWait(next::doClick);
            waitFor(() -> services.pages.size() == 2);
            waitFor(next::isEnabled);
            closeOwned(frame, "Fetching releases failed");
            assertTrue(findLabel(dialog, "releasePickerStatus").getText()
                    .startsWith("Request failed"));
            SwingUtilities.invokeAndWait(next::doClick);
            waitFor(() -> services.pages.size() == 3);
            assertEquals(List.of(1, 2, 2), services.pages);
            waitFor(previous::isEnabled);
            assertEquals("Page 2", findLabel(dialog, "releasePageIndicator").getText());
            SwingUtilities.invokeAndWait(previous::doClick);
            waitFor(() -> services.pages.size() == 4);
            assertEquals(List.of(1, 2, 2, 1), services.pages);
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void installPickerUsesOneProductChannelFetchAndSimpleHumanSizedRows()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        PagingServices services = new PagingServices(temp.resolve("selected-target.json"));
        services.showExperimental = true;
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                frame.downloadDialog();
            });
            JDialog dialog = owned(frame, "Install another version");
            JComboBox<?> product = findCombo(dialog, "downloadProductCombo");
            JComboBox<?> channel = findCombo(dialog, "downloadChannelCombo");
            assertTrue(product instanceof StyledComboBox<?>);
            assertTrue(channel instanceof StyledComboBox<?>);
            assertEquals(OfficialRepository.MEKHQ, onEdt(product::getSelectedItem));
            assertEquals(FollowChannel.CORE, onEdt(channel::getSelectedItem));
            assertEquals(2, (int) onEdt(channel::getItemCount),
                    "an opted-in player can browse Experimental releases");
            assertEquals("Product", product.getAccessibleContext().getAccessibleName());
            assertEquals("Release type", channel.getAccessibleContext().getAccessibleName());
            assertEquals(LauncherFrame.CORE_RELEASE_INFO,
                    findLabel(dialog, "releaseTypeCoreInfo").getText());
            assertEquals(LauncherFrame.EXPERIMENTAL_RELEASE_INFO,
                    findLabel(dialog, "releaseTypeExperimentalInfo").getText(),
                    "an opted-in player also sees what Experimental means");

            JButton fetch = find(dialog, "fetchReleasesButton");
            assertEquals("Fetch releases", fetch.getText());
            assertEquals(product.getParent(), channel.getParent());
            assertEquals(product.getParent(), fetch.getParent(),
                    "Product, Release type, and Fetch belong to one responsive control row");
            java.awt.GridBagLayout controlLayout =
                    (java.awt.GridBagLayout) product.getParent().getLayout();
            assertEquals(controlLayout.getConstraints(product).gridy,
                    controlLayout.getConstraints(channel).gridy);
            assertEquals(controlLayout.getConstraints(product).gridy,
                    controlLayout.getConstraints(fetch).gridy);
            int fetchHeight = onEdt(() -> fetch.getPreferredSize().height);
            assertEquals(fetchHeight, (int) onEdt(() -> product.getPreferredSize().height),
                    "selects and buttons in one row share the control.md height");
            assertEquals(fetchHeight, (int) onEdt(() -> channel.getPreferredSize().height));
            SwingUtilities.invokeAndWait(fetch::doClick);
            waitFor(() -> {
                JList<?> found = findList(dialog, "releaseList");
                return found != null && found.getModel().getSize() == 3;
            });
            JList<?> list = findList(dialog, "releaseList");
            assertEquals(1, services.currentFetches);
            assertEquals(OfficialRepository.MEKHQ, services.currentRepository);
            assertEquals(FollowChannel.CORE, services.currentChannel);
            assertEquals(List.of(1), services.pages);
            assertTrue(list.getModel().getElementAt(0).toString()
                    .equals("MekHQ Core (0.51.0) — 4.0 KB"));
            assertTrue(list.getModel().getElementAt(1).toString()
                    .equals("MekHQ Core (0.50.1) — 4.0 KB"));
            assertEquals("MekHQ Core (0.49.1) — Unavailable",
                    list.getModel().getElementAt(2).toString());
            assertEquals("Install", find(dialog, "installReleaseButton").getText());
            assertFalse(list.getModel().getElementAt(0).toString().contains("Available"));
            assertFalse(list.getModel().getElementAt(0).toString().contains("bytes"));
            assertFalse(list.getModel().getElementAt(2).toString().contains("SHA-256"));
            assertEquals(-1, list.getSelectedIndex());
            assertEquals(" ", findLabel(dialog, "releasePickerStatus").getText());
            JButton previous = find(dialog, "previousReleasePageButton");
            JLabel indicator = findLabel(dialog, "releasePageIndicator");
            JButton next = find(dialog, "nextReleasePageButton");
            JButton destination = find(dialog, "installReleaseButton");
            assertEquals(previous.getParent(), indicator.getParent());
            assertEquals(previous.getParent(), next.getParent());
            assertTrue(previous.getParent().getComponentZOrder(previous)
                    < previous.getParent().getComponentZOrder(indicator));
            assertTrue(previous.getParent().getComponentZOrder(indicator)
                    < previous.getParent().getComponentZOrder(next));
            JButton cancelPicker = find(dialog, "cancelReleasePickerButton");
            assertEquals("releasePickerActions", destination.getParent().getName());
            assertEquals(destination.getParent(), cancelPicker.getParent());
            assertTrue(destination.getX() < cancelPicker.getX(), "Install leads the dialog footer");
            assertEquals(destination, dialog.getRootPane().getDefaultButton());
            SwingUtilities.invokeAndWait(() -> list.setSelectedIndex(2));
            assertFalse(find(dialog, "installReleaseButton").isEnabled(),
                    "an unavailable row cannot enable destination selection");

            SwingUtilities.invokeAndWait(
                    () -> channel.setSelectedItem(FollowChannel.EXPERIMENTAL));
            assertEquals(0, list.getModel().getSize(),
                    "changing the channel invalidates all fetched rows");
            assertEquals("Page —", findLabel(dialog, "releasePageIndicator").getText());
            SwingUtilities.invokeAndWait(
                    () -> product.setSelectedItem(OfficialRepository.LAB));
            assertEquals(0, findList(dialog, "releaseList").getModel().getSize(),
                    "changing product invalidates all fetched rows");
            assertEquals(" ",
                    findLabel(dialog, "releasePickerStatus").getText());
            assertFalse(find(dialog, "previousReleasePageButton").isEnabled());
            assertFalse(find(dialog, "nextReleasePageButton").isEnabled());
            assertFalse(find(dialog, "installReleaseButton").isEnabled());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void releasePickerDiscardsInFlightResultsAfterProductChange() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing controls require a display");
        StalePickerServices services = new StalePickerServices(temp.resolve("stale-picker.json"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                frame.downloadDialog();
            });
            JDialog dialog = owned(frame, "Install another version");
            JButton fetch = find(dialog, "fetchReleasesButton");
            JComboBox<?> product = findCombo(dialog, "downloadProductCombo");
            SwingTestSupport.startClick(dialog, "fetchReleasesButton");
            assertTrue(services.started.await(5, TimeUnit.SECONDS));

            SwingUtilities.invokeAndWait(
                    () -> product.setSelectedItem(OfficialRepository.LAB));
            services.release.countDown();
            waitFor(fetch::isEnabled);

            assertEquals(0, findList(dialog, "releaseList").getModel().getSize());
            assertEquals("Page —", findLabel(dialog, "releasePageIndicator").getText());
            assertFalse(find(dialog, "previousReleasePageButton").isEnabled());
            assertFalse(find(dialog, "nextReleasePageButton").isEnabled());
        } finally {
            services.release.countDown();
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void failedInstallUsesOneCompactFailureSurfaceAndClosesStream() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing worker controls require a display");
        FailingInstallServices services = new FailingInstallServices(temp.resolve("install.json"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                frame.install(OfficialRepository.MEGAMEK, "v-test", temp.resolve("destination"),
                        "Test", FollowChannel.CORE);
            });
            assertTrue(services.started.await(5, TimeUnit.SECONDS));
            assertFalse(services.wasEdt);
            JDialog progress = owned(frame, "Downloading and installing");
            JButton repair = find(progress, "repairPublishedInstallButton");
            JButton cancel = find(progress, "operationCancelButton");
            JButton details = find(progress, "operationViewDetailsButton");
            assertFalse(repair.isEnabled());
            assertFalse(repair.isVisible());
            assertTrue(cancel.isVisible());
            assertEquals("Cancel", cancel.getText());
            assertFalse(details.isVisible());
            assertNull(find(progress, "operationViewLogsButton"));
            assertNull(find(progress, "copyOperationDetailsButton"));
            assertNull(findText(progress, "installProgressLog"),
                    "the bounded legacy log is not in the visible component hierarchy");
            assertEquals(1, services.attempts);

            services.release.countDown();
            waitFor(details::isVisible);
            assertEquals("Close", cancel.getText());
            assertTrue(cancel.isVisible());
            assertFalse(repair.isVisible(),
                    "an unpublished failure must not offer repair or generic Retry");
            services.streams.getFirst().print("after close");
            assertTrue(services.streams.getFirst().checkError(), "failed stream must be closed");
            assertFalse(hasShowingDialog(frame, "Downloading and installing failed"),
                    "the progress failure state replaces the generic error dialog");
            SwingUtilities.invokeAndWait(details::doClick);
            JDialog failureDetails = owned(frame, "Installation failed details");
            assertTrue(findText(failureDetails, "errorDetails").getText()
                    .contains("fixture install failure"));
            JButton viewLogs = find(failureDetails, "viewOperationLogsButton");
            SwingUtilities.invokeAndWait(viewLogs::doClick);
            JDialog logViewer = owned(frame, "Local operation logs");
            waitFor(() -> findText(logViewer, "operationLogViewer").getText()
                    .contains("fixture install failure"));
            SwingUtilities.invokeAndWait(logViewer::dispose);
            JButton report = find(failureDetails, "reportErrorButton");
            assertInstanceOf(LauncherLink.class, report);
            SwingUtilities.invokeAndWait(report::doClick);
            JDialog bugReport = owned(frame, "Report a bug");
            assertNotNull(find(bugReport, "openBugReportFormButton"));
            SwingUtilities.invokeAndWait(report::doClick);
            assertEquals(1, java.util.Arrays.stream(frame.getOwnedWindows())
                    .filter(window -> "bugReportDialog".equals(window.getName())
                            && window.isDisplayable())
                    .count(), "reporting again reuses the open helper");
            SwingUtilities.invokeAndWait(bugReport::dispose);
            SwingUtilities.invokeAndWait(failureDetails::dispose);
            assertEquals(1, services.attempts,
                    "failure does not expose an implicit retry");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void activeOperationCancelButtonRemainsReachableWhileBusyAndDisposesWorkerResources()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing worker controls require a display");
        FailingInstallServices services =
                new FailingInstallServices(temp.resolve("cancel-install.json"));
        LauncherFrame frame = onEdt(() -> new LauncherFrame(services));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                frame.install(OfficialRepository.MEGAMEK, "v-test",
                        temp.resolve("cancel-destination"), "Cancel test",
                        FollowChannel.CORE);
            });
            assertTrue(services.started.await(5, TimeUnit.SECONDS));
            JDialog progress = owned(frame, "Downloading and installing");
            JButton cancel = find(progress, "operationCancelButton");
            assertTrue(cancel.isEnabled(),
                    "the blanket busy gate must not disable the authoritative Cancel control");
            assertNull(find(progress, "operationViewLogsButton"));
            assertNull(find(progress, "copyOperationDetailsButton"));
            SwingUtilities.invokeAndWait(cancel::doClick);
            waitFor(() -> !progress.isDisplayable());
            services.streams.getFirst().print("after close");
            assertTrue(services.streams.getFirst().checkError(),
                    "cancelled worker must close its attempt stream");
            assertFalse(java.nio.file.Files.exists(temp.resolve("cancel-destination")));
        } finally {
            services.release.countDown();
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void progressDialogIsCompactStyledAndKeepsOnlyBoundedHiddenDetails() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing progress controls require a display");
        LauncherFrame frame = onEdt(() ->
                new LauncherFrame(new LauncherServices(temp.resolve("styled-progress.json"))));
        AtomicReference<OperationProgressDialog> holder = new AtomicReference<>();
        AtomicReference<JButton> repairHolder = new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.FRESH_INSTALL,
                event -> holder.get().onProgress(event));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                OperationProgressDialog dialog = new OperationProgressDialog(
                        frame, "Installing MekHQ 0.51.0", "styledFixtureLog", () -> {
                        });
                JButton repair = new JButton("Open Installations");
                repair.setName("styledFixtureRepair");
                repair.setEnabled(false);
                dialog.addActionButton(repair);
                holder.set(dialog);
                repairHolder.set(repair);
                dialog.bind(context);
                dialog.append("x".repeat(70_000) + "tail");
                dialog.setVisible(true);
            });

            JDialog dialog = holder.get();
            JPanel content = component(dialog, "operationProgressContent");
            JPanel summary = component(dialog, "operationSummary");
            JLabel phase = findLabel(dialog, "operationPhaseLabel");
            JProgressBar bar = component(dialog, "operationProgressBar");
            JButton cancel = find(dialog, "operationCancelButton");
            JButton details = find(dialog, "operationViewDetailsButton");
            assertEquals(OperationProgressDialog.BACKGROUND, content.getBackground());
            assertFalse(summary.isOpaque(),
                    "phase, progress, and detail sit directly on the dialog background");
            assertEquals(0, summary.getBorder().getBorderInsets(summary).top);
            assertEquals(0, summary.getBorder().getBorderInsets(summary).left);
            assertEquals(OperationProgressDialog.ACCENT, phase.getForeground());
            assertEquals(OperationProgressDialog.ACCENT, bar.getForeground());
            assertTrue(cancel instanceof FirstLaunchButton,
                    "Cancel uses the local vector-painted secondary control");
            assertFalse(cancel.isOpaque());
            assertFalse(cancel.isContentAreaFilled());
            assertFalse(cancel.isFocusPainted(),
                    "the custom whole-plate focus outline replaces the OS focus artifact");
            assertTrue(cancel.isVisible());
            assertFalse(details.isVisible());
            assertFalse(repairHolder.get().isVisible());
            assertNull(find(dialog, "operationViewLogsButton"));
            assertNull(find(dialog, "copyOperationDetailsButton"));
            assertNull(findText(dialog, "styledFixtureLog"));
            assertNull(holder.get().logArea().getParent());
            assertTrue(holder.get().logArea().getDocument().getLength() <= 64_000);
            assertTrue(holder.get().logArea().getText().endsWith("tail"));

            context.phase(OperationPhase.DOWNLOAD,
                    "C:\\private\\technical\\package.tar.gz");
            waitFor(() -> "Downloading package".equals(phase.getText()));
            assertEquals("Downloading the verified package…",
                    findLabel(dialog, "operationProgressDetail").getText());

            context.progress(OperationPhase.DOWNLOAD, 282_000_000, 690_000_000,
                    ProgressUnit.BYTES, "282000000 / 690000000 bytes");
            waitFor(() -> "41%".equals(bar.getString()));
            assertEquals("Downloaded 282 MB of 690 MB",
                    findLabel(dialog, "operationProgressDetail").getText());
            assertFalse(bar.getString().contains("282000000"));
            assertTrue(bar.getAccessibleContext().getAccessibleDescription()
                    .contains("Downloaded 282 MB of 690 MB"));
            assertTrue(hasPaintedColor(bar, OperationProgressDialog.TEXT),
                    "percentage text is light on the unfilled dark track");
            saveReviewImage("download-progress.png", dialog);
            onEdt(() -> {
                bar.setValue(100);
                bar.setString("100%");
                return null;
            });
            assertTrue(hasPaintedColor(bar, OperationProgressDialog.BACKGROUND),
                    "percentage text is dark on the filled cyan bar");

            context.progress(OperationPhase.EXTRACT, 4_218, -1, ProgressUnit.FILES,
                    "Extracted 4218 archive entries");
            waitFor(() -> "Extracting application files".equals(phase.getText()));
            assertEquals("4,218 files processed",
                    findLabel(dialog, "operationProgressDetail").getText());
            assertTrue(bar.isIndeterminate(),
                    "unknown archive totals remain truthfully indeterminate");
            assertFalse(bar.isStringPainted(),
                    "extraction remains indeterminate without a progress-bar string");

            SwingUtilities.invokeAndWait(() -> holder.get().showFailure(
                    new IOException("The package could not be installed."),
                    "fixture logging warning"));
            assertFalse(bar.isVisible());
            assertEquals("Close", cancel.getText());
            assertTrue(cancel.isVisible());
            assertTrue(details.isVisible());
            assertFalse(repairHolder.get().isVisible());
            assertSame(cancel, dialog.getRootPane().getDefaultButton(), "Enter closes a plain result");
            for (JButton button : new JButton[]{cancel, details, repairHolder.get()}) {
                assertNotNull(button.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                        .get(javax.swing.KeyStroke.getKeyStroke("ENTER")), "Enter presses a focused button");
            }
            JLabel logging = findLabel(dialog, "operationLoggingWarning");
            assertTrue(logging.isVisible());
            assertTrue(logging.getText().contains("original failure"));

            SwingUtilities.invokeAndWait(() -> repairHolder.get().setEnabled(true));
            assertTrue(repairHolder.get().isVisible(),
                    "a needed repair action appears only after failure");
            assertSame(repairHolder.get(), dialog.getRootPane().getDefaultButton(),
                    "the result's own action is its main action");
        } finally {
            context.finish(org.megamek.launcher.operation.OperationOutcome.FAILED, "done");
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void progressDialogKeepsExpectedValidationFailureSimple() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing progress controls require a display");
        LauncherFrame frame = onEdt(() ->
                new LauncherFrame(new LauncherServices(temp.resolve("friendly-failure.json"))));
        AtomicReference<OperationProgressDialog> holder = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                OperationProgressDialog dialog = new OperationProgressDialog(
                        frame, "This folder can't be used", "friendlyFailureLog", () -> {
                        });
                dialog.setExpectedFailureSummary(
                        "Choose the main MegaMek, MekHQ, or MegaMekLab installation folder, "
                                + "then try again.");
                dialog.showFailure(new IOException(
                        "unsupported layout: missing directory data"),
                        "fixture logging warning");
                holder.set(dialog);
                dialog.setVisible(true);
            });

            OperationProgressDialog dialog = holder.get();
            JLabel detail = findLabel(dialog, "operationProgressDetail");
            JLabel logging = findLabel(dialog, "operationLoggingWarning");
            assertTrue(detail.getText().contains(
                    "Choose the main MegaMek, MekHQ, or MegaMekLab installation folder"));
            assertFalse(detail.getText().contains("unsupported layout"));
            assertFalse(logging.isVisible(),
                    "expected input errors do not expose diagnostics-recording failures");
            assertFalse(find(dialog, "operationViewDetailsButton").isVisible(),
                    "expected input errors do not open developer diagnostics");
            assertTrue(detail.getBorder().getBorderInsets(detail).top > 0,
                    "failure heading and body retain visible separation");
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void progressDialogShowsNotEnoughSpaceAsAPlainResult() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing progress controls require a display");
        LauncherFrame frame = onEdt(() ->
                new LauncherFrame(new LauncherServices(temp.resolve("no-space.json"))));
        AtomicReference<OperationProgressDialog> holder = new AtomicReference<>();
        org.megamek.launcher.release.NotEnoughSpaceException noSpace =
                new org.megamek.launcher.release.NotEnoughSpaceException(
                        temp, 3_000_000_000L, 1_760_000_000L);
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                OperationProgressDialog dialog = new OperationProgressDialog(
                        frame, "Updating", "noSpaceLog", () -> {
                        });
                JButton repair = new JButton("Open installations");
                repair.setName("noSpaceRepairButton");
                dialog.addActionButton(repair);
                dialog.setHeading("Update failed — recovery may be required");
                dialog.showFailure(new IOException("preview failed", noSpace), null);
                holder.set(dialog);
                dialog.setVisible(true);
            });

            OperationProgressDialog dialog = holder.get();
            assertEquals("Not enough disk space", findLabel(dialog, "operationPhaseLabel").getText());
            assertEquals("Not enough disk space", dialog.getTitle());
            String detail = findLabel(dialog, "operationProgressDetail").getText();
            // A 1.24 GB shortfall rounds up, so freeing the amount shown is enough.
            assertTrue(detail.contains("Free up " + OperationProgressDialog.humanSize(1_300_000_000L)
                    + " on " + noSpace.location() + " and try again."), detail);
            assertFalse(find(dialog, "operationViewDetailsButton").isVisible());
            assertFalse(find(dialog, "noSpaceRepairButton").isVisible());
        } finally {
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void progressDialogShowsAtomicCutoffReasonAndDeniesLateCancellation()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing progress controls require a display");
        LauncherFrame frame = onEdt(() ->
                new LauncherFrame(new LauncherServices(temp.resolve("cutoff.json"))));
        AtomicReference<OperationProgressDialog> holder = new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.UPDATE_APPLY,
                event -> holder.get().onProgress(event));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                OperationProgressDialog dialog = new OperationProgressDialog(
                        frame, "Cutoff fixture", "cutoffFixtureLog", () -> {
                        });
                holder.set(dialog);
                dialog.bind(context);
                dialog.setVisible(true);
            });
            context.phase(OperationPhase.APPLY, "entering transaction");
            context.enterFinalization("The fixture transaction has begun.");
            JDialog dialog = owned(frame, "Cutoff fixture");
            JButton cancel = find(dialog, "operationCancelButton");
            JLabel detail = findLabel(dialog, "operationProgressDetail");
            waitFor(() -> !cancel.isEnabled()
                    && !cancel.isVisible()
                    && detail.getText().equals(
                    "Finishing update — do not close the launcher."));
            assertFalse(context.requestCancellation().accepted());
            assertFalse(Thread.currentThread().isInterrupted());
            SwingUtilities.invokeAndWait(() -> dialog.dispatchEvent(
                    new java.awt.event.WindowEvent(dialog,
                            java.awt.event.WindowEvent.WINDOW_CLOSING)));
            assertTrue(dialog.isDisplayable(),
                    "window close cannot dismiss progress after the atomic cutoff");
            assertFalse(hasShowingDialog(frame, "Cancellation unavailable"));
        } finally {
            context.finish(org.megamek.launcher.operation.OperationOutcome.SUCCEEDED, "done");
            dispose(frame);
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("native-gui")
    void adoptionProgressDistinguishesEachScanAndNeverShowsRunningFinished()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
                "actual Swing progress controls require a display");
        LauncherFrame frame = onEdt(() ->
                new LauncherFrame(new LauncherServices(
                        temp.resolve("adoption-progress.json"))));
        AtomicReference<OperationProgressDialog> holder = new AtomicReference<>();
        OperationContext context = new OperationContext(OperationType.ADOPT_EXISTING,
                event -> holder.get().onProgress(event));
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setVisible(true);
                OperationProgressDialog dialog = new OperationProgressDialog(
                        frame, "Verifying imported copy", "adoptionFixtureLog", () -> {
                        });
                holder.set(dialog);
                dialog.bind(context);
                dialog.setVisible(true);
            });
            JDialog dialog = owned(frame, "Verifying imported copy");
            JLabel phase = findLabel(dialog, "operationPhaseLabel");
            JLabel detail = findLabel(dialog, "operationProgressDetail");
            JButton cancel = find(dialog, "operationCancelButton");

            context.progress(OperationPhase.METADATA, 1, 3, ProgressUnit.FILES,
                    "Checking existing installation — 1 of 3 files and folders");
            waitFor(() -> "Reading metadata".equals(phase.getText())
                    && detail.getText().contains("Checking existing installation"));
            assertTrue(detail.getText().contains("1 of 3 files and folders"));

            context.progress(OperationPhase.PLAN, 2, 3, ProgressUnit.FILES,
                    "Checking official package — 2 of 3 files and folders");
            waitFor(() -> "Planning changes".equals(phase.getText())
                    && detail.getText().contains("Checking official package"));
            assertFalse("Finished".equals(phase.getText()));

            context.progress(OperationPhase.PREPARE_INSTALL, 3, 3, ProgressUnit.FILES,
                    "Confirming installation has not changed — 3 of 3 files and folders");
            waitFor(() -> "Final local check".equals(phase.getText())
                    && detail.getText().contains(
                    "Confirming installation has not changed"));
            assertTrue(cancel.isVisible() && cancel.isEnabled());

            context.enterFinalization(
                    "Managed-update metadata publication has begun; "
                            + "cancellation can no longer be performed safely.");
            context.phase(OperationPhase.APPLY,
                    "Publishing managed-update metadata outside the application folder");
            waitFor(() -> "Enabling managed updates".equals(phase.getText())
                    && detail.getText().contains("Publishing managed-update metadata"));
            assertFalse(cancel.isVisible());
            assertFalse(cancel.isEnabled());
            assertFalse(context.requestCancellation().accepted());

            context.finish(org.megamek.launcher.operation.OperationOutcome.SUCCEEDED,
                    "Operation completed");
            onEdt(() -> { holder.get().flush(); return null; });
            assertEquals("Enabling managed updates", onEdt(phase::getText),
                    "terminal FINAL stays hidden until the authoritative callback closes UI");
            assertFalse("Finished".equals(onEdt(phase::getText)));
        } finally {
            dispose(frame);
        }
    }

    private static JDialog openDownloadFromManage(LauncherFrame frame) throws Exception {
        JButton download = onEdt(() -> find(frame, "installAnotherVersionButton"));
        assertNotNull(download);
        SwingUtilities.invokeAndWait(download::doClick);
        JDialog picker = owned(frame, "Install another version");
        assertTrue(onEdt(picker::isVisible));
        JButton fetch = onEdt(() -> find(picker, "fetchReleasesButton"));
        assertNotNull(fetch);
        assertTrue(onEdt(fetch::isEnabled));
        assertEquals("Fetch releases", fetch.getText());
        assertFalse(onEdt(() -> find(picker, "previousReleasePageButton").isEnabled()));
        assertFalse(onEdt(() -> find(picker, "installReleaseButton").isEnabled()));
        return picker;
    }

    private static JButton waitForButton(Container root, String name) throws Exception {
        return SwingTestSupport.await("button " + name, () -> find(root, name));
    }

    /**
     * Some CI displays are smaller than the default window, and the OS clamps the frame (and may apply the size
     * asynchronously), so only check for a scrollbar once the frame really is 1180x820.
     */
    private static void assertSettingsFitsDefaultWindow(LauncherFrame frame) throws Exception {
        java.awt.Dimension target = new java.awt.Dimension(1180, 820);
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while (true) {
            boolean settled = onEdt(() -> {
                frame.validate();
                javax.swing.JScrollPane scroll = component(frame, "settingsScrollPane");
                return target.equals(frame.getSize()) && !scroll.getVerticalScrollBar().isVisible();
            });
            if (settled || System.nanoTime() > deadline) break;
            Thread.sleep(50);
        }
        onEdt(() -> {
            java.awt.Rectangle screen = frame.getGraphicsConfiguration().getBounds();
            if (!target.equals(frame.getSize())) {
                System.out.println("Skipping the Settings no-scroll check: the frame is " + frame.getSize()
                        + " on a " + screen.width + "x" + screen.height + " screen.");
                return null;
            }
            javax.swing.JScrollPane scroll = component(frame, "settingsScrollPane");
            assertFalse(scroll.getVerticalScrollBar().isVisible(),
                    "Settings fits the default window without scrolling: viewport="
                            + scroll.getViewport().getExtentSize() + " view="
                            + scroll.getViewport().getView().getPreferredSize() + " content="
                            + frame.getContentPane().getSize() + " screen=" + screen.getSize());
            return null;
        });
    }

    private static JButton find(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && name.equals(button.getName())) return button;
            if (child instanceof Container container) {
                JButton found = find(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JComboBox<?> findCombo(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JComboBox<?> combo && name.equals(combo.getName())) return combo;
            if (child instanceof Container container) {
                JComboBox<?> found = findCombo(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JList<?> findList(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JList<?> list && name.equals(list.getName())) return list;
            if (child instanceof Container container) {
                JList<?> found = findList(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JTextArea findText(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JTextArea area && name.equals(area.getName())) return area;
            if (child instanceof Container container) {
                JTextArea found = findText(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static javax.swing.JLabel findLabel(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof javax.swing.JLabel label && name.equals(label.getName())) {
                return label;
            }
            if (child instanceof Container container) {
                javax.swing.JLabel found = findLabel(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JDialog owned(LauncherFrame frame, String title) throws Exception {
        return SwingTestSupport.dialog(frame, title);
    }

    private static boolean hasShowingDialog(LauncherFrame frame, String title) throws Exception {
        boolean[] result = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Window window : frame.getOwnedWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()
                        && title.equals(dialog.getAccessibleContext().getAccessibleName())) {
                    result[0] = true;
                }
            }
        });
        return result[0];
    }

    private static <T extends Component> T component(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) {
                @SuppressWarnings("unchecked") T cast = (T) child;
                return cast;
            }
            if (child instanceof Container container) {
                T found = component(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void closeOwned(LauncherFrame frame, String title) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Window window : frame.getOwnedWindows()) {
                if (window instanceof JDialog dialog && title.equals(dialog.getAccessibleContext().getAccessibleName())) {
                    dialog.dispose();
                }
            }
        });
    }

    private static void dispose(LauncherFrame frame) throws Exception {
        SwingTestSupport.dispose(frame);
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        SwingTestSupport.awaitCondition("launcher presentation", condition::getAsBoolean);
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> operation) throws Exception {
        return SwingTestSupport.onEdt(operation);
    }

    private static void saveReviewImage(String name, Container component) throws Exception {
        String directory = System.getenv("MM_LAUNCHER_REVIEW_IMAGES");
        if (directory == null) return;
        BufferedImage image = renderReviewImage(component);
        Path path = Path.of(directory);
        java.nio.file.Files.createDirectories(path);
        ImageIO.write(image, "PNG", path.resolve(name).toFile());
    }

    private static boolean hasPaintedColor(Container component, Color color) throws Exception {
        BufferedImage image = renderReviewImage(component);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == color.getRGB()) return true;
            }
        }
        return false;
    }

    private static BufferedImage renderReviewImage(Container component) throws Exception {
        return onEdt(() -> {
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
    }

    private static Path createSuite(Path root) throws Exception {
        java.nio.file.Files.createDirectory(root);
        java.nio.file.Files.createDirectories(root.resolve("data"));
        java.nio.file.Files.createDirectories(root.resolve("mmconf"));
        java.nio.file.Files.createDirectories(root.resolve("lib"));
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "megamek.MegaMek");
        try (JarOutputStream ignored = new JarOutputStream(
                java.nio.file.Files.newOutputStream(root.resolve("MegaMek.jar")), manifest)) {
            // Static fixture.
        }
        return root;
    }

    private static final class PagingServices extends LauncherServices {
        final List<Integer> pages = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile int currentFetches;
        volatile OfficialRepository currentRepository;
        volatile FollowChannel currentChannel;
        volatile boolean showExperimental;

        PagingServices(Path registry) {
            super(registry);
        }

        @Override
        boolean showExperimental() {
            return showExperimental;
        }

        @Override
        public SelectedChannelReleaseCatalog.Result installableReleases(
                OfficialRepository repository, FollowChannel channel, int page)
                throws IOException {
            currentFetches++;
            currentRepository = repository;
            currentChannel = channel;
            pages.add(page);
            if (page == 2 && pages.stream().filter(value -> value == 2).count() == 1) {
                throw new IOException("fixture page failure");
            }
            List<SelectedChannelReleaseCatalog.Entry> entries = new ArrayList<>();
            if (page == 1) {
                entries.add(entry(repository,
                        channel == FollowChannel.CORE ? "v0.51.0" : "v0.52.0",
                        SelectedChannelReleaseCatalog.Classification.SELECTED_CHANNEL, true));
            }
            entries.add(entry(repository, "v0.50." + page,
                    SelectedChannelReleaseCatalog.Classification.UNKNOWN, true));
            if (page == 1) {
                entries.add(entry(repository, "v0.49.1",
                        SelectedChannelReleaseCatalog.Classification.UNKNOWN, false));
            }
            return new SelectedChannelReleaseCatalog.Result(repository, channel, page, 10,
                    channel == FollowChannel.CORE ? "0.51.0" : "0.52.0",
                    channel == FollowChannel.CORE ? "v0.51.0" : "v0.52.0",
                    entries, true);
        }

        private static SelectedChannelReleaseCatalog.Entry entry(
                OfficialRepository repository, String tag,
                SelectedChannelReleaseCatalog.Classification classification,
                boolean eligible) {
            ReleaseCatalog.Asset asset = new ReleaseCatalog.Asset(
                    repository.assetPrefix() + tag + ".tar.gz", 4096,
                    eligible ? null : "sha256:not-a-valid-digest",
                    java.net.URI.create("https://github.com/" + repository.slug()
                            + "/releases/download/" + tag + "/"
                            + repository.assetPrefix() + tag + ".tar.gz"));
            ReleaseCatalog.Release release = new ReleaseCatalog.Release(tag,
                    "Mutable title must not classify this row", false, false,
                    java.net.URI.create("https://github.com/" + repository.slug()
                            + "/releases/tag/" + tag), List.of(asset));
            return new SelectedChannelReleaseCatalog.Entry(
                    new SelectedChannelReleaseCatalog.Identity(repository, tag),
                    classification, release,
                    new ReleaseCatalog.Assessment(eligible, asset,
                            eligible ? "Available" : "Published SHA-256 checksum is invalid"));
        }
    }

    private static final class StalePickerServices extends LauncherServices {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        StalePickerServices(Path registry) {
            super(registry);
        }

        @Override
        public SelectedChannelReleaseCatalog.Result installableReleases(
                OfficialRepository repository, FollowChannel channel, int page)
                throws InterruptedException {
            started.countDown();
            release.await();
            ReleaseCatalog.Asset asset = new ReleaseCatalog.Asset(
                    repository.assetPrefix() + "v0.51.0.tar.gz", 4096,
                    "sha256:" + "c".repeat(64),
                    java.net.URI.create("https://github.com/" + repository.slug()
                            + "/releases/download/v0.51.0/"
                            + repository.assetPrefix() + "v0.51.0.tar.gz"));
            ReleaseCatalog.Release releaseMetadata = new ReleaseCatalog.Release(
                    "v0.51.0", "Ignored stale result", false, false,
                    java.net.URI.create("https://github.com/" + repository.slug()
                            + "/releases/tag/v0.51.0"), List.of(asset));
            SelectedChannelReleaseCatalog.Entry entry =
                    new SelectedChannelReleaseCatalog.Entry(
                            new SelectedChannelReleaseCatalog.Identity(
                                    repository, releaseMetadata.tag()),
                            SelectedChannelReleaseCatalog.Classification.SELECTED_CHANNEL,
                            releaseMetadata,
                            new ReleaseCatalog.Assessment(true, asset, "Available"));
            return new SelectedChannelReleaseCatalog.Result(repository, channel, page, 10,
                    "0.51.0", "v0.51.0", List.of(entry), false);
        }
    }

    private static final class FailingInstallServices extends LauncherServices {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final List<PrintStream> streams = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile int attempts;
        volatile boolean wasEdt = true;

        FailingInstallServices(Path registry) {
            super(registry);
        }

        private FreshInstaller.Result failInstall(PrintStream progress)
                throws IOException, InterruptedException {
            attempts++;
            streams.add(progress);
            wasEdt = SwingUtilities.isEventDispatchThread();
            started.countDown();
            if (attempts == 1) release.await(5, TimeUnit.SECONDS);
            progress.println("NOT REGISTERED fixture detail");
            throw new IOException("fixture install failure");
        }

        @Override public FreshInstaller.Result install(
                OfficialRepository repository, String tag, Path destination, String name,
                FollowChannel channel, PrintStream progress, OperationContext context)
                throws IOException, InterruptedException {
            return failInstall(progress);
        }
    }
}
