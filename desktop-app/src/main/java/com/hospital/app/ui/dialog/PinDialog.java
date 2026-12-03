package com.hospital.app.ui.dialog;

import com.hospital.app.card.CardBlockedException;
import com.hospital.app.card.CardException;
import com.hospital.app.card.WrongPinException;
import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.service.PatientCardService;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.awt.Window;

public class PinDialog extends JDialog {

    private final PatientCardService cardService;
    private final JPasswordField pinField;
    private final JLabel infoLabel;
    private final JLabel errorLabel;
    private final JButton okButton;
    private final JButton cancelButton;

    private boolean verified;

    public PinDialog(Window owner, PatientCardService cardService, CardStatus initialStatus) {
        super(owner, "Xác thực mã PIN thẻ bệnh nhân", ModalityType.APPLICATION_MODAL);
        this.cardService = cardService;

        JPanel content = new JPanel(new MigLayout("insets 18, wrap 1, fillx", "[340!, fill]"));
        JLabel title = new JLabel("Nhập mã PIN chủ thẻ (4–8 chữ số)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));

        infoLabel = new JLabel();
        infoLabel.setForeground(new Color(71, 85, 105));

        pinField = new JPasswordField();
        pinField.setColumns(16);

        errorLabel = new JLabel(" ");
        errorLabel.setForeground(new Color(185, 28, 28));

        okButton = new JButton("Xác thực");
        cancelButton = new JButton("Hủy");

        JPanel buttons = new JPanel(new MigLayout("insets 4 0 0 0, alignx right", "[]8[]"));
        buttons.add(cancelButton);
        buttons.add(okButton);

        content.add(title);
        content.add(infoLabel);
        content.add(pinField, "gapy 6");
        content.add(errorLabel);
        content.add(buttons, "gapy 8");

        setContentPane(content);
        getRootPane().setDefaultButton(okButton);

        updateStatusHint(initialStatus);

        okButton.addActionListener(e -> submitPin());
        cancelButton.addActionListener(e -> dispose());

        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private void updateStatusHint(CardStatus status) {
        if (status == null) {
            infoLabel.setText("Vui lòng nhập mã PIN để truy cập dữ liệu trên thẻ.");
            return;
        }
        if (status.state() == CardState.LOCKED || status.pinTriesRemaining() == 0) {
            infoLabel.setText("<html><b>Thẻ đang bị khóa!</b> Vui lòng liên hệ Quản trị viên (Admin) để mở khóa bằng PIN Admin.</html>");
            infoLabel.setForeground(new Color(185, 28, 28));
            pinField.setEnabled(false);
            okButton.setEnabled(false);
        } else if (status.state() == CardState.BLANK) {
            infoLabel.setText("Thẻ trắng (chưa phát hành). Hãy phát hành thẻ trước.");
            infoLabel.setForeground(new Color(180, 83, 9));
            pinField.setEnabled(false);
            okButton.setEnabled(false);
        } else {
            infoLabel.setText("Số lần nhập PIN còn lại: " + status.pinTriesRemaining() + " / 3");
            infoLabel.setForeground(new Color(71, 85, 105));
        }
    }

    private void submitPin() {
        String pin = new String(pinField.getPassword()).trim();
        if (pin.isEmpty()) {
            errorLabel.setText("Vui lòng nhập mã PIN.");
            return;
        }
        okButton.setEnabled(false);
        errorLabel.setText("Đang kiểm tra mã PIN...");
        errorLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.verifyPin(pin);
                return null;
            }

            @Override
            protected void done() {
                pinField.setText("");
                try {
                    get();
                    verified = true;
                    dispose();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    errorLabel.setForeground(new Color(185, 28, 28));
                    if (cause instanceof WrongPinException wpe) {
                        if (wpe.getTriesLeft() == 0) {
                            infoLabel.setText("<html><b>Thẻ đã bị khóa!</b> Vui lòng gặp Quản trị viên (Admin) để mở khóa.</html>");
                            infoLabel.setForeground(new Color(185, 28, 28));
                            errorLabel.setText("Sai PIN 3 lần liên tiếp — thẻ đã bị khóa.");
                            pinField.setEnabled(false);
                            okButton.setEnabled(false);
                        } else {
                            infoLabel.setText("Số lần nhập PIN còn lại: " + wpe.getTriesLeft() + " / 3");
                            errorLabel.setText(wpe.getMessage());
                            okButton.setEnabled(true);
                            pinField.requestFocusInWindow();
                        }
                    } else if (cause instanceof CardBlockedException cbe) {
                        infoLabel.setText("<html><b>Thẻ đã bị khóa!</b> Vui lòng gặp Quản trị viên (Admin) để mở khóa.</html>");
                        infoLabel.setForeground(new Color(185, 28, 28));
                        errorLabel.setText(cbe.getMessage());
                        pinField.setEnabled(false);
                        okButton.setEnabled(false);
                    } else if (cause instanceof CardException ce) {
                        errorLabel.setText(ce.getMessage());
                        okButton.setEnabled(true);
                    } else {
                        errorLabel.setText("Lỗi xác thực: " + cause.getMessage());
                        okButton.setEnabled(true);
                    }
                }
            }
        }.execute();
    }

    public boolean isVerified() {
        return verified;
    }

    public static boolean promptAndVerify(Window owner, PatientCardService service) {
        CardStatus status = service.getStatus();
        if (status.state() == CardState.ACTIVE && status.pinValidated()) {
            return true;
        }
        PinDialog dialog = new PinDialog(owner, service, status);
        dialog.setVisible(true);
        return dialog.isVerified();
    }
}
