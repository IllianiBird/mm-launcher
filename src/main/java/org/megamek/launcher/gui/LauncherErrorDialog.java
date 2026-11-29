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

import org.megamek.launcher.internationalization.I18n;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.Objects;

/**
 * Themed replacement for the raw {@link javax.swing.JOptionPane}-backed error details dialog,
 * matching the design-token background / accent heading / {@link FirstLaunchButton} styling used
 * elsewhere in the launcher. Stays non-modal, like the dialog it replaces, so the main window
 * remains usable while diagnostics are being saved in the background.
 */
final class LauncherErrorDialog extends JDialog {
    private static final String BUNDLE = "org.megamek.launcher.gui.dialogs";
    /** Lines of details shown initially, and kept visible when the dialog is shrunk. */
    private static final int DETAIL_LINES = 12;
    private static final int MINIMUM_DETAIL_LINES = 4;

    private final JLabel logging;

    private LauncherErrorDialog(Window owner, String title, String details, String loggingStatus,
                                GuiScale scale, Runnable copyAction, Runnable viewLogsAction,
                                Runnable reportAction, String reportDescription) {
        super(owner, title, ModalityType.MODELESS);
        setName("launcherErrorDialog");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        getAccessibleContext().setAccessibleName(title);
        getAccessibleContext().setAccessibleDescription(details);

        Font base = UIManager.getFont("Label.font");
        if (base == null) base = new Font(Font.DIALOG, Font.PLAIN, 12);

        JLabel heading = new JLabel(title);
        heading.setName("launcherErrorHeading");
        heading.setForeground(FirstLaunchPanel.ACCENT);
        heading.setFont(scale.font(base, "headline"));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextArea area = LauncherFrame.textArea(details);
        area.setName("errorDetails");
        area.setFont(scale.font(base, "body"));
        area.setBackground(NormalInstallConfirmationDialog.FIELD_BACKGROUND);
        area.setForeground(FirstLaunchPanel.TEXT);
        area.setCaretColor(FirstLaunchPanel.TEXT);
        area.setSelectionColor(LauncherTheme.SELECTION_BACKGROUND);
        area.setSelectedTextColor(LauncherTheme.TEXT);
        area.setBorder(scale.padding("sm", "md"));
        JScrollPane scroll = new JScrollPane(area);
        LauncherTheme.styleScrollPane(scroll, scale);
        scroll.setBorder(BorderFactory.createLineBorder(LauncherTheme.BORDER));
        scroll.setPreferredSize(new Dimension(scale.size("dialog.md"),
                DETAIL_LINES * area.getFontMetrics(area.getFont()).getHeight()
                        + area.getInsets().top + area.getInsets().bottom));
        scroll.getViewport().setBackground(NormalInstallConfirmationDialog.FIELD_BACKGROUND);
        scroll.setAlignmentX(Component.LEFT_ALIGNMENT);

        logging = new JLabel(loggingStatus);
        logging.setName("errorLoggingStatus");
        logging.setForeground(FirstLaunchPanel.MUTED);
        logging.setFont(scale.font(base, "small"));
        logging.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel fields = new JPanel();
        fields.setName("launcherErrorFields");
        fields.setOpaque(false);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.add(heading);
        fields.add(Box.createVerticalStrut(scale.space("md")));
        fields.add(logging);
        fields.add(Box.createVerticalStrut(scale.space("md")));
        fields.add(scroll);

        JButton copy = new FirstLaunchButton(I18n.getTextAt(BUNDLE, "LauncherErrorDialog.copyDetails"), "copyErrorDetailsButton",
                false, scale, FirstLaunchButton.Size.SMALL);
        copy.addActionListener(event -> copyAction.run());
        JButton logs = new FirstLaunchButton(I18n.getTextAt(BUNDLE, "LauncherErrorDialog.viewLogs"), "viewOperationLogsButton",
                false, scale, FirstLaunchButton.Size.SMALL);
        logs.addActionListener(event -> viewLogsAction.run());
        JButton report = new LauncherLink(I18n.getTextAt(BUNDLE, "LauncherErrorDialog.report"), "reportErrorButton", scale);
        report.getAccessibleContext().setAccessibleDescription(reportDescription);
        report.addActionListener(event -> reportAction.run());
        JButton close = new FirstLaunchButton(I18n.getTextAt(BUNDLE, "LauncherErrorDialog.close"), "closeErrorDialogButton",
                true, scale, FirstLaunchButton.Size.SMALL);
        close.addActionListener(event -> dispose());

        DialogFooter footer = new DialogFooter(scale).tool(copy).tool(logs).tool(report).primary(close);
        JPanel actions = footer.panel();
        actions.setName("launcherErrorActions");

        JPanel content = new JPanel(new BorderLayout(0, scale.space("xl")));
        content.setName("launcherErrorContent");
        content.setBackground(FirstLaunchPanel.BACKGROUND);
        content.setBorder(scale.padding("xxl", "xxl"));
        content.add(fields, BorderLayout.CENTER);
        content.add(actions, BorderLayout.SOUTH);
        setContentPane(content);

        footer.install(this, this::dispose);

        pack();
        Rectangle available = GuiScale.usableBounds(getGraphicsConfiguration());
        Dimension fitted = GuiScale.fitWindow(getSize(), available);
        // Shrinking takes height from the details, keeping a few lines of them visible.
        int shrinkable = scroll.getPreferredSize().height
                - MINIMUM_DETAIL_LINES * area.getFontMetrics(area.getFont()).getHeight();
        setMinimumSize(new Dimension(Math.min(scale.size("dialog.sm"), fitted.width),
                Math.max(1, fitted.height - Math.max(0, shrinkable))));
        setSize(fitted);
        setLocationRelativeTo(owner);
    }

    /** Shows the themed, non-modal error details dialog and returns it so its logging status
     * label can be updated once local diagnostics finish recording. */
    static LauncherErrorDialog show(Window owner, String title, String details,
                                    String loggingStatus, GuiScale scale, Runnable copyAction,
                                    Runnable viewLogsAction, Runnable reportAction) {
        return show(owner, title, details, loggingStatus, scale, copyAction, viewLogsAction,
                reportAction, I18n.getTextAt(BUNDLE, "LauncherErrorDialog.reportDescription"));
    }

    /** As {@link #show}, with {@code reportDescription} saying where the report link leads. */
    static LauncherErrorDialog show(Window owner, String title, String details,
                                    String loggingStatus, GuiScale scale, Runnable copyAction,
                                    Runnable viewLogsAction, Runnable reportAction,
                                    String reportDescription) {
        Objects.requireNonNull(copyAction, "copyAction");
        Objects.requireNonNull(viewLogsAction, "viewLogsAction");
        Objects.requireNonNull(reportAction, "reportAction");
        LauncherErrorDialog dialog = new LauncherErrorDialog(owner, title, details, loggingStatus,
                scale, copyAction, viewLogsAction, reportAction, reportDescription);
        dialog.setVisible(true);
        return dialog;
    }

    void updateLoggingStatus(String message) {
        if (isDisplayable()) logging.setText(message);
    }
}
