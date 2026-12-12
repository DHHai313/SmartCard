package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.model.CardStatus;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.dialog.PinDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;

public class ChangePinPanel extends JPanel {

    private final PatientCardService cardService;
    private final Runnable onStatusChanged;

    private final JPasswordField oldPinField = new JPasswordField(16);
    private final JPasswordField newPinField = new JPasswordField(16);
    private final JPasswordField confirmField = new JPasswordField(16);
    private final JButton submitBtn = new JButton("Đổi mã PIN");
    private final JLabel feedbackLabel = new JLabel(" ");

    public ChangePinPanel(PatientCardService cardService, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, wrap 1", "[480!, fill]"));
        setOpaque(false);

        JLabel title = new JLabel("Đổi mã PIN chủ thẻ");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        JLabel sub = new JLabel("PIN mới phải gồm từ 4 đến 8 chữ số (0–9). Nhập sai PIN cũ quá 3 lần thẻ sẽ tự động khóa.");
        sub.setForeground(new Color(100, 116, 139));
        add(title);
        add(sub, "gapbottom 10");

        JPanel card = new JPanel(new MigLayout("insets 20, fillx", "[right]12[grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        card.add(new JLabel("Mã PIN hiện tại:"));
        card.add(oldPinField, "wrap");
        card.add(new JLabel("Mã PIN mới (4–8 số):"));
        card.add(newPinField, "wrap");
        card.add(new JLabel("Xác nhận PIN mới:"));
        card.add(confirmField, "wrap, gapbottom 8");

        card.add(feedbackLabel, "span 2, wrap, gapbottom 6");
        submitBtn.putClientProperty("JButton.buttonType", "default");
        card.add(submitBtn, "span 2, alignx right");

        add(card);

        submitBtn.addActionListener(e -> performChangePin());
    }

    private void performChangePin() {
        String oldPin = new String(oldPinField.getPassword()).trim();
        String newPin = new String(newPinField.getPassword()).trim();
        String confirm = new String(confirmField.getPassword()).trim();

        if (oldPin.isEmpty()) {
            setError("Vui lòng nhập mã PIN hiện tại.");
            return;
        }
        if (!newPin.matches("\\d{4,8}")) {
            setError("Mã PIN mới phải gồm 4 đến 8 chữ số.");
            return;
        }
        if (newPin.equals(oldPin)) {
            setError("Mã PIN mới phải khác mã PIN hiện tại.");
            return;
        }
        if (!newPin.equals(confirm)) {
            setError("Xác nhận PIN mới không trùng khớp.");
            return;
        }

        submitBtn.setEnabled(false);
        feedbackLabel.setText("Đang kiểm tra trạng thái xác thực...");
        feedbackLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<CardStatus, Void>() {
            @Override
            protected CardStatus doInBackground() {
                return cardService.getStatus();
            }

            @Override
            protected void done() {
                try {
                    CardStatus status = get();
                    if (!status.pinValidated()) {
                        PinDialog dialog = new PinDialog(SwingUtilities.getWindowAncestor(ChangePinPanel.this), cardService, status);
                        dialog.setVisible(true);
                        onStatusChanged.run();
                        if (!dialog.isVerified()) {
                            submitBtn.setEnabled(true);
                            setError("Cần xác thực PIN trước khi thực hiện đổi PIN.");
                            return;
                        }
                    }
                    executeChange(oldPin, newPin);
                } catch (Exception ex) {
                    submitBtn.setEnabled(true);
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    setError(cause.getMessage());
                }
            }
        }.execute();
    }

    private void executeChange(String oldPin, String newPin) {
        feedbackLabel.setText("Đang cập nhật mã PIN trên thẻ...");
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.changePin(oldPin, newPin);
                return null;
            }

            @Override
            protected void done() {
                submitBtn.setEnabled(true);
                oldPinField.setText("");
                newPinField.setText("");
                confirmField.setText("");
                try {
                    get();
                    feedbackLabel.setText("Đổi mã PIN thành công!");
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                    JOptionPane.showMessageDialog(ChangePinPanel.this,
                            "Mã PIN đã được thay đổi thành công.",
                            "Thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    setError(cause instanceof CardException ? cause.getMessage() : "Lỗi đổi PIN: " + cause.getMessage());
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
