package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.service.CardAuthService;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.PatientCardService;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTabbedPane;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;

/**
 * Màn hình Quản trị thẻ cho Admin (GĐ2): Mở khóa thẻ (UNBLOCK_PIN), Khóa thẻ (LOCK_CARD),
 * và Thu hồi / xóa trắng thẻ (WIPE_CARD kèm thu hồi khóa công khai trong CardRegistry).
 */
public class AdminCardControlPanel extends JPanel {

    private final PatientCardService cardService;
    private final CardAuthService authService;
    private final CardRegistry registry;
    private final Runnable onStatusChanged;

    public AdminCardControlPanel(
            PatientCardService cardService,
            CardAuthService authService,
            CardRegistry registry,
            Runnable onStatusChanged) {
        this.cardService = cardService;
        this.authService = authService;
        this.registry = registry;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, fill", "[grow]", "[][grow]"));
        setOpaque(false);

        JLabel title = new JLabel("Quản trị vòng đời thẻ (Quản trị viên — Admin)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        JLabel sub = new JLabel("Sử dụng PIN Admin (sai tối đa 5 lần) để mở khóa, khóa khẩn cấp hoặc thu hồi xóa sạch dữ liệu thẻ.");
        sub.setForeground(new Color(100, 116, 139));

        JPanel head = new JPanel(new MigLayout("insets 0, wrap 1", "[grow]"));
        head.setOpaque(false);
        head.add(title);
        head.add(sub);
        add(head, "growx, wrap, gapbottom 8");

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Mở khóa thẻ (UNBLOCK)", buildUnblockTab());
        tabs.addTab("Khóa thẻ khẩn cấp (LOCK)", buildLockTab());
        tabs.addTab("Thu hồi & Xóa trắng thẻ (WIPE)", buildWipeTab());

        add(tabs, "grow");
    }

    private JPanel buildUnblockTab() {
        JPanel wrap = new JPanel(new MigLayout("insets 16, wrap 1", "[520!, fill]"));
        wrap.setOpaque(false);

        JPanel card = new JPanel(new MigLayout("insets 20, fillx", "[right]12[grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel info = new JLabel("<html>Mở khóa thẻ <b>LOCKED</b> về <b>ACTIVE</b>: thẻ mở lại DEK bằng bản bọc của PIN Admin rồi bọc lại bằng PIN mới — <b>giữ nguyên toàn bộ dữ liệu đã mã hóa</b>.</html>");
        info.setForeground(new Color(71, 85, 105));

        JPasswordField adminPinField = new JPasswordField();
        JPasswordField newUserPinField = new JPasswordField();
        JPasswordField confirmPinField = new JPasswordField();
        JLabel feedback = new JLabel(" ");
        JButton btn = new JButton("Mở khóa thẻ & đặt PIN mới");
        btn.setBackground(new Color(15, 98, 254));
        btn.setForeground(Color.WHITE);
        btn.setFont(btn.getFont().deriveFont(Font.BOLD, 13f));

        card.add(info, "span 2, growx, wrap, gapbottom 10");
        card.add(new JLabel("PIN Admin:"));
        card.add(adminPinField, "wrap");
        card.add(new JLabel("PIN bệnh nhân mới (4–8 số):"));
        card.add(newUserPinField, "wrap");
        card.add(new JLabel("Xác nhận PIN mới:"));
        card.add(confirmPinField, "wrap, gapbottom 8");
        card.add(feedback, "span 2, wrap, gapbottom 6");
        card.add(btn, "span 2, alignx right, h 34!");

        btn.addActionListener(e -> {
            String adminPin = new String(adminPinField.getPassword()).trim();
            String newPin = new String(newUserPinField.getPassword()).trim();
            String confirm = new String(confirmPinField.getPassword()).trim();
            if (adminPin.isEmpty()) {
                setMsg(feedback, "Vui lòng nhập PIN Admin.", true);
                return;
            }
            if (!newPin.matches("\\d{4,8}")) {
                setMsg(feedback, "PIN mới phải gồm 4–8 chữ số.", true);
                return;
            }
            if (!newPin.equals(confirm)) {
                setMsg(feedback, "Xác nhận PIN mới không khớp.", true);
                return;
            }
            btn.setEnabled(false);
            setMsg(feedback, "Đang mở khóa thẻ và bọc lại DEK...", false);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    cardService.unblock(adminPin, newPin);
                    return null;
                }

                @Override
                protected void done() {
                    btn.setEnabled(true);
                    adminPinField.setText("");
                    newUserPinField.setText("");
                    confirmPinField.setText("");
                    try {
                        get();
                        setMsg(feedback, "Mở khóa thẻ thành công! Thẻ đã về ACTIVE và giữ nguyên dữ liệu AES.", false);
                        feedback.setForeground(new Color(22, 128, 61));
                        onStatusChanged.run();
                        JOptionPane.showMessageDialog(AdminCardControlPanel.this,
                                "Đã mở khóa thẻ và cấp PIN mới thành công.", "Thành công", JOptionPane.INFORMATION_MESSAGE);
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        setMsg(feedback, c instanceof CardException ? c.getMessage() : "Lỗi: " + c.getMessage(), true);
                        onStatusChanged.run();
                    }
                }
            }.execute();
        });

        wrap.add(card);
        return wrap;
    }

    private JPanel buildLockTab() {
        JPanel wrap = new JPanel(new MigLayout("insets 16, wrap 1", "[520!, fill]"));
        wrap.setOpaque(false);

        JPanel card = new JPanel(new MigLayout("insets 20, fillx", "[right]12[grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel info = new JLabel("<html>Chuyển thẻ <b>ACTIVE</b> sang trạng thái <b>LOCKED</b> ngay lập tức (lệnh <code>LOCK_CARD</code>) và xóa khóa DEK khỏi RAM. Dữ liệu vẫn được giữ lại để mở khóa sau.</html>");
        info.setForeground(new Color(71, 85, 105));

        JPasswordField adminPinField = new JPasswordField();
        JLabel feedback = new JLabel(" ");
        JButton btn = new JButton("Khóa thẻ ngay");
        btn.setBackground(new Color(217, 119, 6));
        btn.setForeground(Color.WHITE);
        btn.setFont(btn.getFont().deriveFont(Font.BOLD, 13f));

        card.add(info, "span 2, growx, wrap, gapbottom 10");
        card.add(new JLabel("PIN Admin:"));
        card.add(adminPinField, "wrap, gapbottom 8");
        card.add(feedback, "span 2, wrap, gapbottom 6");
        card.add(btn, "span 2, alignx right, h 34!");

        btn.addActionListener(e -> {
            String adminPin = new String(adminPinField.getPassword()).trim();
            if (adminPin.isEmpty()) {
                setMsg(feedback, "Vui lòng nhập PIN Admin.", true);
                return;
            }
            btn.setEnabled(false);
            setMsg(feedback, "Đang gửi lệnh khóa thẻ...", false);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    cardService.lockCard(adminPin);
                    return null;
                }

                @Override
                protected void done() {
                    btn.setEnabled(true);
                    adminPinField.setText("");
                    try {
                        get();
                        feedback.setText("Đã khóa thẻ thành công (trạng thái LOCKED).");
                        feedback.setForeground(new Color(22, 128, 61));
                        onStatusChanged.run();
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        setMsg(feedback, c instanceof CardException ? c.getMessage() : "Lỗi: " + c.getMessage(), true);
                        onStatusChanged.run();
                    }
                }
            }.execute();
        });

        wrap.add(card);
        return wrap;
    }

    private JPanel buildWipeTab() {
        JPanel wrap = new JPanel(new MigLayout("insets 16, wrap 1", "[520!, fill]"));
        wrap.setOpaque(false);

        JPanel card = new JPanel(new MigLayout("insets 20, fillx", "[right]12[grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(252, 165, 165)));

        JLabel warn = new JLabel("<html><b style='color:#B91C1C'>CẢNH BÁO:</b> Lệnh <code>WIPE_CARD</code> sẽ xóa sạch toàn bộ hồ sơ, ảnh đại diện, khóa DEK, cặp khóa RSA trên thẻ về trạng thái <b>BLANK</b> đồng thời đánh dấu thu hồi (<code>REVOKED</code>) trong CardRegistry!</html>");

        JPasswordField adminPinField = new JPasswordField();
        JLabel feedback = new JLabel(" ");
        JButton btn = new JButton("Thu hồi & Xóa trắng thẻ");
        btn.setBackground(new Color(185, 28, 28));
        btn.setForeground(Color.WHITE);
        btn.setFont(btn.getFont().deriveFont(Font.BOLD, 13f));

        card.add(warn, "span 2, growx, wrap, gapbottom 10");
        card.add(new JLabel("PIN Admin:"));
        card.add(adminPinField, "wrap, gapbottom 8");
        card.add(feedback, "span 2, wrap, gapbottom 6");
        card.add(btn, "span 2, alignx right, h 34!");

        btn.addActionListener(e -> {
            String adminPin = new String(adminPinField.getPassword()).trim();
            if (adminPin.isEmpty()) {
                setMsg(feedback, "Vui lòng nhập PIN Admin.", true);
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(AdminCardControlPanel.this,
                    "Bạn chắc chắn muốn THU HỒI và XÓA TRẮNG toàn bộ dữ liệu + khóa RSA trên thẻ?",
                    "Xác nhận thu hồi thẻ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }

            btn.setEnabled(false);
            setMsg(feedback, "Đang thu hồi và xóa trắng thẻ...", false);
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() {
                    String revokedCode = null;
                    CardAuthService.AuthResult before = authService.authenticateConnectedCard();
                    if (before.patientCode() != null) {
                        revokedCode = before.patientCode();
                    }
                    cardService.wipeCard(adminPin);
                    if (revokedCode != null && registry != null) {
                        registry.revoke(revokedCode);
                    }
                    return revokedCode;
                }

                @Override
                protected void done() {
                    btn.setEnabled(true);
                    adminPinField.setText("");
                    try {
                        String code = get();
                        String msg = "Đã thu hồi và xóa trắng thẻ về trạng thái BLANK"
                                + (code != null ? " (đã revoke mã " + code + " trong registry)." : ".");
                        feedback.setText(msg);
                        feedback.setForeground(new Color(22, 128, 61));
                        onStatusChanged.run();
                        JOptionPane.showMessageDialog(AdminCardControlPanel.this, msg, "Hoàn tất thu hồi", JOptionPane.INFORMATION_MESSAGE);
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        setMsg(feedback, c instanceof CardException ? c.getMessage() : "Lỗi: " + c.getMessage(), true);
                        onStatusChanged.run();
                    }
                }
            }.execute();
        });

        wrap.add(card);
        return wrap;
    }

    private static void setMsg(JLabel label, String text, boolean error) {
        label.setText(text);
        label.setForeground(error ? new Color(185, 28, 28) : new Color(37, 99, 235));
    }
}
