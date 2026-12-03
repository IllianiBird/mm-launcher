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

package org.megamek.launcher.distribution;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class WindowsInstallerUiTest {
    private static final Path RESOURCES = Path.of("src/distribution/windows/msi");
    private static final String WIX = "http://schemas.microsoft.com/wix/2006/wi";
    private static final String WIX_LOCALIZATION = "http://schemas.microsoft.com/wix/2006/localization";
    private static final String ENGLISH_STRINGS = "MegaMekLauncher_en-us.wxl";
    private static final Pattern LOC_REFERENCE = Pattern.compile("!\\(loc\\.([A-Za-z0-9_.]+)\\)");

    @Test
    void progressLabelDoesNotRenderUnresolvedInstallerActionTokens() throws Exception {
        Document doc = loadLocalizedUi();

        Element progress = find(doc, "Dialog", "LauncherProgress");
        Element status = find(doc, "Control", "StatusText");
        assertSame(progress, status.getParentNode());
        assertEquals("Text", status.getAttribute("Type"));
        assertEquals("Setting up MegaMek Launcher...", status.getAttribute("Text"),
                "Use literal text, not an MSI property or an unverified action template");
        assertEquals(0, status.getElementsByTagNameNS(WIX, "Subscribe").getLength(),
                "ActionText fallback may show raw bracketed placeholders on localized Windows");

        Element bar = find(doc, "Control", "ProgressBar");
        assertSame(progress, bar.getParentNode());
        assertEquals("ProgressBar", bar.getAttribute("Type"));
        var subscriptions = bar.getElementsByTagNameNS(WIX, "Subscribe");
        assertEquals(1, subscriptions.getLength());
        Element subscription = (Element) subscriptions.item(0);
        assertEquals("SetProgress", subscription.getAttribute("Event"));
        assertEquals("Progress", subscription.getAttribute("Attribute"));
        var allSubscriptions = doc.getElementsByTagNameNS(WIX, "Subscribe");
        for (int i = 0; i < allSubscriptions.getLength(); i++) {
            assertNotEquals("ActionText", ((Element) allSubscriptions.item(i)).getAttribute("Event"),
                    "No control should render unverified default action messages");
        }
    }

    @Test
    void progressDoesNotBlockExecuteActionAndOnlyFinishCanLaunch() throws Exception {
        Document doc = loadLocalizedUi();

        Element progress = find(doc, "Dialog", "LauncherProgress");
        assertEquals("yes", progress.getAttribute("Modeless"),
                "A modal Show before ExecuteAction blocks the installation indefinitely");
        Element show = find(doc, "Show", "LauncherProgress");
        assertEquals("ExecuteAction", show.getAttribute("Before"));
        assertEquals("NOT Installed", show.getTextContent().trim());
        assertEquals("success", find(doc, "Show", "Exit").getAttribute("OnExit"));
        assertEquals("error", find(doc, "Show", "FatalError").getAttribute("OnExit"));

        Element detail = find(doc, "Control", "Detail");
        assertSame(find(doc, "Dialog", "LauncherWelcome"), detail.getParentNode());
        assertEquals("[INSTALLDIR]", find(doc, "Control", "Folder").getAttribute("Text"));
        assertFalse(detail.getAttribute("Text").contains("folder is fixed"));
        Element hint = find(doc, "Control", "GamesHint");
        assertEquals("LauncherWelcome", ((Element) hint.getParentNode()).getAttribute("Id"));
        assertEquals("{\\LauncherHint}Games can be installed anywhere from the launcher later.",
                hint.getAttribute("Text"));
        find(doc, "TextStyle", "LauncherHint");
        Element launch = find(doc, "Publish", "LaunchMegaMekLauncher");
        assertEquals("DoAction", launch.getAttribute("Event"));
        String launchCondition = "LAUNCH_AFTER_INSTALL = 1 AND UILevel = 5 AND NOT REMOVE";
        assertEquals(launchCondition, launch.getTextContent().trim());
        assertEquals(launchCondition, find(doc, "Publish", "SetLauncherTarget").getTextContent().trim(),
                "Both finish actions must share the interactive, non-removal condition");
        assertEquals("Finish", ((Element) launch.getParentNode()).getAttribute("Id"));
        Element desktop = find(doc, "Control", "DesktopShortcut");
        assertEquals("LauncherWelcome", ((Element) desktop.getParentNode()).getAttribute("Id"));
        assertEquals("JP_INSTALL_DESKTOP_SHORTCUT", desktop.getAttribute("Property"));
        assertEquals("1", desktop.getAttribute("CheckBoxValue"));
        assertEquals("Create a desktop shortcut", desktop.getAttribute("Text"));
        Element finish = find(doc, "Dialog", "Exit");
        Element launchBox = find(doc, "Control", "Launch");
        assertSame(finish, launchBox.getParentNode());
        assertEquals("LAUNCH_AFTER_INSTALL", launchBox.getAttribute("Property"));
        assertEquals("1", launchBox.getAttribute("CheckBoxValue"));
        assertEquals("Launch MegaMek Launcher", launchBox.getAttribute("Text"));
        for (Element checkBox : new Element[] {desktop, launchBox}) {
            assertEquals("CheckBox", checkBox.getAttribute("Type"));
            assertEquals("190", checkBox.getAttribute("X"));
            assertEquals("165", checkBox.getAttribute("Width"),
                    "The label must be inside the clickable checkbox, not a separate text control");
            assertEquals("20", checkBox.getAttribute("Height"));
            Element owner = (Element) checkBox.getParentNode();
            var controls = owner.getElementsByTagNameNS(WIX, "Control");
            for (int i = 0; i < controls.getLength(); i++) {
                assertFalse(((Element) controls.item(i)).getAttribute("Id").endsWith("Label"),
                        "No detached checkbox label or isolated focus rectangle");
            }
        }
        Element preference = find(doc, "RegistryValue", "DesktopShortcutOptOut");
        assertEquals("1", preference.getAttribute("Value"));
        assertEquals("string", preference.getAttribute("Type"),
                "A raw registry search of a DWORD adds a # prefix, breaking the comparison");
        assertEquals("NOT JP_INSTALL_DESKTOP_SHORTCUT",
                find(doc, "Component", "DesktopOptOutPreference")
                        .getElementsByTagNameNS(WIX, "Condition").item(0).getTextContent().trim());
        assertEquals("{}", find(doc, "CustomAction", "RestoreDesktopOptOut").getAttribute("Value"));
        assertEquals("DesktopOptOutPreference",
                find(doc, "ComponentRef", "DesktopOptOutPreference").getAttribute("Id"));
        var restores = doc.getElementsByTagNameNS(WIX, "Custom");
        int count = 0;
        for (int i = 0; i < restores.getLength(); i++) {
            Element action = (Element) restores.item(i);
            if ("RestoreDesktopOptOut".equals(action.getAttribute("Action"))) {
                assertEquals("AppSearch", action.getAttribute("After"));
                assertTrue(action.getTextContent().contains("LAUNCHER_DESKTOP_OPTOUT = 1"));
                if ("InstallExecuteSequence".equals(((Element) action.getParentNode()).getTagName())) {
                    assertTrue(action.getTextContent().contains("UILevel < 5"),
                            "Execute sequence must not overwrite the interactive Welcome choice");
                }
                count++;
            }
        }
        assertEquals(2, count, "Interactive and silent installs must both restore the prior opt-out");
    }

    @Test
    void wizardArtIsOnlyOnTheLeftAndRightPanelUsesNativeDialogBackground() throws Exception {
        Document doc = loadLocalizedUi();
        for (String dialogId : new String[] {"LauncherWelcome", "LauncherWelcomeRefresh", "Exit"}) {
            Element dialogElement = find(doc, "Dialog", dialogId);
            var controls = dialogElement.getElementsByTagNameNS(WIX, "Control");
            int bitmapCount = 0;
            for (int i = 0; i < controls.getLength(); i++) {
                Element control = (Element) controls.item(i);
                if ("Bitmap".equals(control.getAttribute("Type"))) {
                    assertEquals("0", control.getAttribute("X"));
                    assertEquals("180", control.getAttribute("Width"));
                    assertEquals("234", control.getAttribute("Height"));
                    bitmapCount++;
                } else if ("Detail".equals(control.getAttribute("Id"))
                        || "Title".equals(control.getAttribute("Id"))
                        || "CheckBox".equals(control.getAttribute("Type"))) {
                    assertTrue(Integer.parseInt(control.getAttribute("X")) >= 180);
                    assertNotEquals("yes", control.getAttribute("Transparent"));
                }
            }
            assertEquals(1, bitmapCount, "No opaque image should cover the native right-hand panel");
        }

        var dialog = ImageIO.read(RESOURCES.resolve("wizard-dialog.bmp").toFile());
        var banner = ImageIO.read(RESOURCES.resolve("wizard-banner.bmp").toFile());
        assertEquals(240, dialog.getWidth());
        assertEquals(312, dialog.getHeight());
        assertEquals(653, banner.getWidth());
        assertEquals(58, banner.getHeight());
        assertNotEquals(0xffffff, dialog.getRGB(180, 150) & 0xffffff);
        int bannerCenter = banner.getRGB(326, 29);
        assertTrue(((bannerCenter >> 8) & 255) < 100, "Banner center should contain machinery, not sky");
    }

    @Test
    void requiredInstallerUiTablesAndPerUserFolderCleanupAreAuthored() throws Exception {
            Document doc = loadLocalizedUi();

            // These map to ICE20's Property, Dialog, InstallUISequence and
            // AdminUISequence checks; don't silence ICE20 in light.exe instead.
            assertEquals("LauncherError", find(doc, "Property", "ErrorDialog").getAttribute("Value"));
            Element error = find(doc, "Dialog", "LauncherError");
            assertEquals("yes", error.getAttribute("ErrorDialog"),
                    "Windows Installer must handle the buttons, message and standard error sound");
            var errorControls = error.getElementsByTagNameNS(WIX, "Control");
            assertEquals(8, errorControls.getLength());
            Element text = (Element) errorControls.item(0);
            assertEquals("ErrorText", text.getAttribute("Id"),
                    "ErrorText must be the first control in the Dialog table");
            assertEquals("Text", text.getAttribute("Type"));
            for (String[] response : new String[][] {
                    {"A", "ErrorAbort"}, {"C", "ErrorCancel"}, {"I", "ErrorIgnore"},
                    {"N", "ErrorNo"}, {"O", "ErrorOk"}, {"R", "ErrorRetry"}, {"Y", "ErrorYes"}
            }) {
                Element button = null;
                for (int i = 1; i < errorControls.getLength(); i++) {
                    Element candidate = (Element) errorControls.item(i);
                    if (response[0].equals(candidate.getAttribute("Id"))) {
                        button = candidate;
                        break;
                    }
                }
                assertNotNull(button, "Missing error response " + response[0]);
                assertEquals("PushButton", button.getAttribute("Type"));
                assertEquals("150", button.getAttribute("X"));
                assertEquals("243", button.getAttribute("Y"));
                assertEquals("70", button.getAttribute("Width"));
                assertEquals("18", button.getAttribute("Height"));
                var events = button.getElementsByTagNameNS(WIX, "Publish");
                assertEquals(1, events.getLength());
                Element event = (Element) events.item(0);
                assertEquals("EndDialog", event.getAttribute("Event"));
                assertEquals(response[1], event.getAttribute("Value"));
            }
            Element filesInUse = find(doc, "Dialog", "FilesInUse");
            assertEquals("yes", filesInUse.getAttribute("KeepModeless"),
                    "Native FilesInUse must not close the modeless progress dialog");
            for (String action : new String[] {"FatalError", "UserExit", "Exit"}) {
                find(doc, "Dialog", action);
                for (String sequence : new String[] {"InstallUISequence", "AdminUISequence"}) {
                    Element ui = find(doc, "UI", "JpUI");
                    var sequences = ui.getElementsByTagNameNS(WIX, sequence);
                    assertEquals(1, sequences.getLength());
                    var shows = ((Element) sequences.item(0)).getElementsByTagNameNS(WIX, "Show");
                    boolean found = false;
                    for (int i = 0; i < shows.getLength(); i++) {
                        found |= action.equals(((Element) shows.item(i)).getAttribute("Dialog"));
                    }
                    assertTrue(found, sequence + " must have a " + action + " action");
                }
            }

            // This RemoveFolder becomes a RemoveFile row keyed to the generated
            // Programs directory, not to the shared LocalAppDataFolder or Start Menu.
            String programsId = "dir3b50371ef2d03bb0b1971278ecbab3a3";
            assertTrue(Files.readString(Path.of("build.gradle.kts"))
                            .contains("\"--install-dir\", \"Programs/MegaMek Launcher\""),
                    "Inspect the generated MSI Directory table and update this ID if --install-dir changes");
            Element directory = find(doc, "DirectoryRef", programsId);
            Element cleanup = find(doc, "Component", "LauncherProgramsFolderCleanup");
            assertSame(directory, cleanup.getParentNode());
            Element remove = find(doc, "RemoveFolder", "RemoveEmptyLauncherProgramsFolder");
            assertSame(cleanup, remove.getParentNode());
            assertEquals("uninstall", remove.getAttribute("On"));
            assertEquals("", remove.getAttribute("Directory"));
            Element marker = find(doc, "RegistryValue", "ProgramsFolderOwned");
            assertSame(cleanup, marker.getParentNode());
            assertEquals("HKCU", marker.getAttribute("Root"));
            assertEquals("yes", marker.getAttribute("KeyPath"));
            find(doc, "ComponentRef", "LauncherProgramsFolderCleanup");
        }

    @Test
    void upgradesNeverDeleteTheLauncherFolderRecursively() throws Exception {
        Document doc = loadLocalizedUi();
        Element disable = find(doc, "CustomAction", "DisableOldRecursiveRemoval");
        // Native: a DTF action cannot unpack itself in the execute sequence's action server.
        assertEquals("WixCA", disable.getAttribute("BinaryKey"));
        assertEquals("WixQuietExec64", disable.getAttribute("DllEntry"));
        assertEquals("immediate", disable.getAttribute("Execute"),
                "It must change the registry before the old uninstall reads it");
        assertEquals("check", disable.getAttribute("Return"),
                "If the values can't be removed, setup must stop before the old uninstall runs");
        Element command = find(doc, "CustomAction", "SetDisableOldRecursiveRemovalCommand");
        assertEquals("WixQuietExec64CmdLine", command.getAttribute("Property"));
        String value = command.getAttribute("Value");
        assertTrue(value.startsWith("\"[System64Folder]WindowsPowerShell\\v1.0\\powershell.exe\""));
        assertTrue(value.contains("$p='HKCU:\\Software\\MegaMek\\MegaMek Launcher';"
                        + "$t=Test-Path $p;"),
                "jpackage records INSTALLDIR in RM_RF* values under per-version HKCU keys; "
                        + "a wildcard Test-Path would treat an unlistable key as missing");
        assertTrue(value.contains("rp $p\\* RM_RF* -EA Stop"));
        assertTrue(value.contains("exit ($t -and ((gci $p -EA Stop).Property -like 'RM_RF*'))"),
                "Setup must list the version keys and verify that no value remains");
        String powershell = value.substring(value.indexOf("-Command"));
        assertFalse(powershell.matches(".*[\\[\\]{}].*"),
                "MSI formatting would rewrite [ ] and { } in the command");
        assertTrue(value.length() <= 255, "MSI CustomAction targets are limited to 255 characters");

        Map<String, String> before = new TreeMap<>();
        var customs = doc.getElementsByTagNameNS(WIX, "Custom");
        for (int i = 0; i < customs.getLength(); i++) {
            Element action = (Element) customs.item(i);
            String name = action.getAttribute("Action");
            if (name.equals("DisableOldRecursiveRemoval")
                    || name.equals("SetDisableOldRecursiveRemovalCommand")) {
                assertEquals("InstallExecuteSequence",
                        ((Element) action.getParentNode()).getLocalName());
                assertEquals("NOT REMOVE", action.getTextContent().trim());
                assertNull(before.put(name, action.getAttribute("Before")), name);
            }
        }
        assertEquals(Map.of("DisableOldRecursiveRemoval", "RemoveExistingProducts",
                "SetDisableOldRecursiveRemovalCommand", "DisableOldRecursiveRemoval"), before);

        String build = Files.readString(Path.of("build.gradle.kts"));
        String script = "src/distribution/windows/remove-recursive-folder-removal.ps1";
        assertTrue(build.contains(script), "The MSI build must strip RemoveFolderEx");
        assertTrue(build.indexOf("upgradeRemovalScript.get()")
                        < build.indexOf("recursiveRemovalScript.get()")
                        && build.indexOf("recursiveRemovalScript.get()")
                        < build.indexOf("signFiles(listOf(generated))"),
                "Strip after rescheduling RemoveExistingProducts, which it checks, and before signing");
        String strip = Files.readString(Path.of(script));
        assertTrue(strip.contains("DELETE FROM ``WixRemoveFolderEx``"));
        assertTrue(strip.contains("Get-ActionSequence 'DisableOldRecursiveRemoval'"));
    }

    @Test
    void chosenInstallFolderIsAlwaysOwnedAndRememberedForUpgrades() throws Exception {
        Document doc = loadLocalizedUi();

        Element change = find(doc, "Control", "ChangeFolder");
        assertSame(find(doc, "Dialog", "LauncherWelcome"), change.getParentNode());
        var events = change.getElementsByTagNameNS(WIX, "Publish");
        boolean picks = false;
        boolean assigns = false;
        boolean retargets = false;
        for (int i = 0; i < events.getLength(); i++) {
            Element event = (Element) events.item(i);
            picks |= "DoAction".equals(event.getAttribute("Event"))
                    && "LauncherPickFolder".equals(event.getAttribute("Value"));
            retargets |= "SetTargetPath".equals(event.getAttribute("Event"))
                    && "INSTALLDIR".equals(event.getAttribute("Value"))
                    && event.getTextContent().contains("LAUNCHER_PICKED_DIR");
            if ("INSTALLDIR".equals(event.getAttribute("Property"))) {
                assertEquals("[LAUNCHER_PICKED_DIR]", event.getAttribute("Value"));
                assertTrue(event.getTextContent().contains("LAUNCHER_PICKED_DIR"),
                        "A cancelled picker must keep the current folder");
                assigns = true;
            }
        }
        assertTrue(picks, "Change must open the standard Windows folder dialog");
        assertTrue(assigns && retargets, "SetTargetPath must re-resolve the chosen directory");
        assertEquals("LauncherWelcomeRefresh",
                find(doc, "Publish", "LauncherWelcomeRefresh").getAttribute("Value"));
        assertSame(change, find(doc, "Publish", "LauncherWelcomeRefresh").getParentNode(),
                "MSI never redraws the current dialog; Change must switch to the clone");
        assertEquals(describeDialog(find(doc, "Dialog", "LauncherWelcome")),
                describeDialog(find(doc, "Dialog", "LauncherWelcomeRefresh")),
                "Both welcome dialogs must look and behave the same");
        assertEquals(0, doc.getElementsByTagNameNS(WIX, "DirectoryList").getLength(),
                "The native folder dialog replaces the MSI browse controls");

        Element picker = find(doc, "CustomAction", "LauncherPickFolder");
        assertEquals("LauncherPickerCA", picker.getAttribute("BinaryKey"));
        assertEquals("PickInstallFolder", picker.getAttribute("DllEntry"));
        assertEquals("ignore", picker.getAttribute("Return"),
                "A picker failure must never abort setup");
        assertTrue(find(doc, "Binary", "LauncherPickerCA").getAttribute("SourceFile")
                .startsWith("$(env.MM_LAUNCHER_CA_DIR)"));
        String source = Files.readString(RESOURCES.resolveSibling("folder-picker")
                .resolve("LauncherFolderPicker.cs"));
        assertTrue(source.contains("LauncherFolderName = \"MegaMek Launcher\""));
        assertTrue(source.contains("session[ResultProperty] = folder"),
                "The installer owns INSTALLDIR; never install directly into a picked folder");
        assertTrue(source.contains("string folder = InstallFolderFor(picked)"));
        assertTrue(source.contains("FolderProblem(folder,"),
                "Reject the launcher's state folders and other people's files before INSTALLDIR");
        assertTrue(source.contains("new[] { \"MegaMek Launcher\", \"MegaMek\" }"),
                "Both the current and legacy state folders under LOCALAPPDATA are protected");

        Element remembered = find(doc, "RegistryValue", "InstallDir");
        assertEquals("[INSTALLDIR]", remembered.getAttribute("Value"));
        assertEquals("HKCU", remembered.getAttribute("Root"));
        assertEquals("string", remembered.getAttribute("Type"));
        find(doc, "ComponentRef", "InstallDirPreference");
        assertEquals("[LAUNCHER_PREVIOUS_INSTALLDIR]",
                find(doc, "CustomAction", "RestoreInstallDir").getAttribute("Value"));
        var customs = doc.getElementsByTagNameNS(WIX, "Custom");
        int restores = 0;
        for (int i = 0; i < customs.getLength(); i++) {
            Element action = (Element) customs.item(i);
            if ("RestoreInstallDir".equals(action.getAttribute("Action"))) {
                assertEquals("AppSearch", action.getAttribute("After"),
                        "Restore before CostFinalize resolves directories");
                assertTrue(action.getTextContent().contains("NOT INSTALLDIR"),
                        "An explicit INSTALLDIR on the command line wins");
                restores++;
            }
        }
        assertEquals(2, restores, "Interactive and silent upgrades must both keep the folder");
    }

    @Test
    void everyUiLocalizationReferenceIsDefinedInTheEnglishStrings() throws Exception {
        Document strings = parse(RESOURCES.resolve(ENGLISH_STRINGS));
        Element root = strings.getDocumentElement();
        assertEquals(WIX_LOCALIZATION, root.getNamespaceURI());
        assertEquals("WixLocalization", root.getLocalName());
        assertEquals("en-us", root.getAttribute("Culture"),
                "jpackage adds this Culture to light's -cultures list");
        assertFalse(ENGLISH_STRINGS.startsWith("MsiInstallerStrings_"),
                "jpackage would treat this as an override of its own strings, not an extra file");

        Map<String, String> english = englishStrings();
        Set<String> used = new TreeSet<>();
        Matcher references = LOC_REFERENCE.matcher(Files.readString(RESOURCES.resolve("ui.wxf")));
        while (references.find()) {
            used.add(references.group(1));
        }
        assertFalse(used.isEmpty());
        for (String id : used) {
            assertTrue(english.containsKey(id), "ui.wxf uses !(loc." + id + ") but "
                    + ENGLISH_STRINGS + " does not define it");
        }
        assertEquals(used, english.keySet(), "Remove strings that ui.wxf no longer uses");
        for (String id : english.keySet()) {
            // jpackage passes its MsiInstallerStrings_*.wxl to the same light run.
            assertTrue(id.startsWith("MmlUi"), "Prefix launcher string ids to avoid jpackage's: " + id);
        }
    }

    @Test
    void playerVisibleUiTextIsLocalized() throws Exception {
        Document doc = parse(RESOURCES.resolve("ui.wxf"));
        Pattern allowed = Pattern.compile("(\\{\\\\\\w+})?" + LOC_REFERENCE.pattern() + "|\\[\\w+]");
        var dialogs = doc.getElementsByTagNameNS(WIX, "Dialog");
        for (int i = 0; i < dialogs.getLength(); i++) {
            Element dialog = (Element) dialogs.item(i);
            assertTrue(allowed.matcher(dialog.getAttribute("Title")).matches(),
                    "Dialog " + dialog.getAttribute("Id") + " has a hard-coded title");
        }
        var controls = doc.getElementsByTagNameNS(WIX, "Control");
        for (int i = 0; i < controls.getLength(); i++) {
            Element control = (Element) controls.item(i);
            if ("Bitmap".equals(control.getAttribute("Type")) || !control.hasAttribute("Text")) {
                continue;
            }
            assertTrue(allowed.matcher(control.getAttribute("Text")).matches(),
                    "Control " + control.getAttribute("Id") + " has hard-coded text: "
                            + control.getAttribute("Text"));
        }
    }

    private static Document parse(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    private static Map<String, String> englishStrings() throws Exception {
        var strings = parse(RESOURCES.resolve(ENGLISH_STRINGS))
                .getElementsByTagNameNS(WIX_LOCALIZATION, "String");
        Map<String, String> english = new TreeMap<>();
        for (int i = 0; i < strings.getLength(); i++) {
            Element string = (Element) strings.item(i);
            assertNull(english.put(string.getAttribute("Id"), string.getTextContent()),
                    "Duplicate string id " + string.getAttribute("Id"));
        }
        return english;
    }

    /** Parses ui.wxf with every !(loc.Id) resolved to its en-us text, as light.exe does. */
    private static Document loadLocalizedUi() throws Exception {
        Map<String, String> english = englishStrings();
        Document doc = parse(RESOURCES.resolve("ui.wxf"));
        var elements = doc.getElementsByTagNameNS(WIX, "*");
        for (int i = 0; i < elements.getLength(); i++) {
            var attributes = elements.item(i).getAttributes();
            for (int j = 0; j < attributes.getLength(); j++) {
                var attribute = attributes.item(j);
                Matcher reference = LOC_REFERENCE.matcher(attribute.getNodeValue());
                StringBuilder resolved = new StringBuilder();
                while (reference.find()) {
                    String text = english.get(reference.group(1));
                    assertNotNull(text, "Undefined !(loc." + reference.group(1) + ")");
                    reference.appendReplacement(resolved, Matcher.quoteReplacement(text));
                }
                reference.appendTail(resolved);
                attribute.setNodeValue(resolved.toString());
            }
        }
        return doc;
    }

    private static String describeDialog(Element dialog) {
        StringBuilder description = new StringBuilder();
        var attributes = dialog.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            if (!"Id".equals(attributes.item(i).getNodeName())) {
                description.append(attributes.item(i)).append(' ');
            }
        }
        var children = dialog.getElementsByTagNameNS(WIX, "*");
        for (int i = 0; i < children.getLength(); i++) {
            Element child = (Element) children.item(i);
            description.append('\n').append(child.getLocalName());
            var childAttributes = child.getAttributes();
            var normalized = new java.util.TreeMap<String, String>();
            for (int j = 0; j < childAttributes.getLength(); j++) {
                String name = childAttributes.item(j).getNodeName();
                // MSI keys the CheckBox table by property, so the clone references it.
                if ("CheckBoxValue".equals(name)) {
                    continue;
                }
                if ("CheckBoxPropertyRef".equals(name)) {
                    name = "Property";
                }
                String value = childAttributes.item(j).getNodeValue();
                if (value.startsWith("LauncherWelcome")) {
                    value = "<other welcome dialog>";
                }
                normalized.put(name, value);
            }
            description.append(' ').append(normalized);
            if (child.getElementsByTagNameNS(WIX, "*").getLength() == 0) {
                description.append(" : ").append(child.getTextContent().trim());
            }
        }
        return description.toString();
    }

    private static Element find(Document doc, String tag, String id) {
        var elements = doc.getElementsByTagNameNS(WIX, tag);
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (id.equals(element.getAttribute("Id"))
                    || ("RegistryValue".equals(tag) && id.equals(element.getAttribute("Name")))
                    || ("Show".equals(tag) && id.equals(element.getAttribute("Dialog")))
                    || ("Publish".equals(tag) && id.equals(element.getAttribute("Value")))) {
                return element;
            }
        }
        fail("Missing " + tag + " " + id);
        throw new AssertionError();
    }
}
