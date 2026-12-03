package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.service.PatientCardService;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;

public class UnblockPinPanel extends JPanel {

    private final PatientCardService cardService;
    private final Runnable onStatusChanged;

    private final JPasswordField adminPinField = new JPasswordField(16);
    private final JPasswordField newUserPinField = new JPasswordField(16);
    private final JPasswordField confirmPinField = new JPasswordField(16);
    private final JButton unblockBtn = new JButton("Mở khóa thẻ & đặt PIN mới");
    private final JLabel feedbackLabel = new JLabel(" ");

    public UnblockPinPanel(PatientCardService cardService, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, wrap 1", "[500!, fill]"));
        setOpaque(false);

        JLabel title = new JLabel("Mở khóa thẻ bằng PIN Quản trị (Admin)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        JLabel sub = new JLabel("Khôi phục thẻ bị khóa về trạng thái ACTIVE và cấp mã PIN người dùng mới (PIN Admin sai tối đa 5 lần).");
        sub.setForeground(new Color(100, 116, 139));
        add(title);
        add(sub, "gapbottom 10");

        JPanel card = new JPanel(new MigLayout("insets 20, fillx", "[right]12[grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        card.add(new JLabel("Mã PIN Admin:"));
        card.add(adminPinField, "wrap");
        card.add(new JLabel("PIN bệnh nhân mới (4–8 số):"));
        card.add(newUserPinField, "wrap");
        card.add(new JLabel("Xác nhận PIN mới:"));
        card.add(confirmPinField, "wrap, gapbottom 8");

        card.add(feedbackLabel, "span 2, wrap, gapbottom 6");
        unblockBtn.putClientProperty("JButton.buttonType", "default");
        card.add(unblockBtn, "span 2, alignx right");

        add(card);

        unblockBtn.addActionListener(e -> performUnblock());
    }

    private void performUnblock() {
        String adminPin = new String(adminPinField.getPassword()).trim();
        String newPin = new String(newUserPinField.getPassword()).trim();
        String confirm = new String(confirmPinField.getPassword()).trim();

        if (adminPin.isEmpty()) {
            setError("Vui lòng nhập PIN Admin.");
            return;
        }
        if (!newPin.matches("\\d{4,8}")) {
            setError("PIN bệnh nhân mới phải gồm 4 đến 8 chữ số.");
            return;
        }
        if (!newPin.equals(confirm)) {
            setError("Xác nhận PIN mới không trùng khớp.");
            return;
        }

        unblockBtn.setEnabled(false);
        feedbackLabel.setText("Đang gửi lệnh mở khóa thẻ...");
        feedbackLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.unblock(adminPin, newPin);
                return null;
            }

            @Override
            protected void done() {
                unblockBtn.setEnabled(true);
                adminPinField.setText("");
                newUserPinField.setText("");
                confirmPinField.setText("");
                try {
                    get();
                    feedbackLabel.setText("Mở khóa thẻ thành công! Thẻ đã về trạng thái ACTIVE (cần xác thực lại PIN mới).");
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                    JOptionPane.showMessageDialog(UnblockPinPanel.this,
                            "Đã mở khóa thẻ và cấp PIN mới thành công.",
                            "Thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    setError(cause instanceof CardException ? cause.getMessage() : "Lỗi mở khóa thẻ: " + cause.getMessage());
                    onStatusChanged.run();
                }
            }
        }.execute();
    }

    private void setError(String msg) {
        feedbackLabel.setText(msg);
        feedbackLabel.setForeground(new Color(185, 28, 28));
    }
}
