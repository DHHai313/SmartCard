package com.hospital.app.ui.dialog;

import net.miginfocom.swing.MigLayout;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Font;
import java.awt.Window;

public class ProgressDialog extends JDialog {

    private final JLabel messageLabel;

    public ProgressDialog(Window owner, String title, String initialMessage) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JPanel panel = new JPanel(new MigLayout("insets 20, wrap 1, fillx", "[380!, fill]"));
        messageLabel = new JLabel(initialMessage);
        messageLabel.setFont(messageLabel.getFont().deriveFont(Font.PLAIN, 13f));

        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);

        panel.add(messageLabel, "gapbottom 10");
        panel.add(bar, "h 18!");

        setContentPane(panel);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    public void updateMessage(String text) {
        SwingUtilities.invokeLater(() -> messageLabel.setText(text));
    }
}
