package com.hospital.station;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Đổi PIN trong một cửa sổ: sai thì báo đỏ ngay tại chỗ và cho nhập lại, không đóng cửa sổ.
 * Nút Đổi PIN chỉ bấm được khi đủ 6 số ở cả ba ô và hai ô PIN mới giống nhau.
 */
final class PinChangeDialog extends JDialog {
    private static final Color RED = new Color(0xB3261E);

    private final StationFlow flow;
    private final boolean mustChange;
    private final JPasswordField old = field();
    private final JPasswordField first = field();
    private final JPasswordField second = field();
    private final JLabel error = new JLabel(" ");
    private final JButton ok = Ui.button("Đổi PIN", true);
    private final JButton later = Ui.button("Để sau", false);
    private boolean changed;

    /** mustChange: thẻ vừa cấp hoặc vừa đặt lại, PIN hiện tại là 123456. Trả true nếu đã đổi xong. */
    static boolean open(Component parent, StationFlow flow, boolean mustChange) {
        PinChangeDialog d = new PinChangeDialog(SwingUtilities.getWindowAncestor(parent), flow, mustChange);
        d.setVisible(true); // cửa sổ modal: dừng ở đây tới khi đóng
        return d.changed;
    }

    private PinChangeDialog(Window owner, StationFlow flow, boolean mustChange) {
        super(owner, "Đổi PIN", ModalityType.APPLICATION_MODAL);
        this.flow = flow;
        this.mustChange = mustChange;

        error.setForeground(RED);
        JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
        form.setBorder(BorderFactory.createEmptyBorder(16, 20, 8, 20));
        form.add(new JLabel(mustChange ? "PIN hiện tại (thẻ mới cấp: 123456)" : "PIN hiện tại"));
        form.add(old);
        form.add(new JLabel("PIN mới, 6 số, không dùng số dễ đoán như 111111, 234567"));
        form.add(first);
        form.add(new JLabel("Nhập lại PIN mới"));
        form.add(second);
        form.add(error);

        JPanel buttons = new JPanel();
        buttons.add(ok);
        buttons.add(later);
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);

        DocumentListener check = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { live(); }
            public void removeUpdate(DocumentEvent e) { live(); }
            public void changedUpdate(DocumentEvent e) { live(); }
        };
        for (JPasswordField f : new JPasswordField[]{old, first, second}) {
            f.getDocument().addDocumentListener(check);
        }
        ok.addActionListener(e -> submit());
        later.addActionListener(e -> later());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                later();
            }
        });
        getRootPane().setDefaultButton(ok);
        live();
        pack();
        setLocationRelativeTo(owner);
    }

    private static JPasswordField field() {
        JPasswordField f = new JPasswordField(6);
        Ui.onlyDigits(f, 6);
        return f;
    }

    private static String text(JPasswordField f) {
        char[] c = f.getPassword();
        String s = new String(c);
        Arrays.fill(c, '0');
        return s;
    }

    /** Kiểm tra ngay khi gõ, chưa cần hỏi thẻ. */
    private void live() {
        String a = text(first);
        String b = text(second);
        boolean full = text(old).length() == 6 && a.length() == 6 && b.length() == 6;
        if (b.length() == 6 && !a.equals(b)) {
            error.setText("Hai lần nhập PIN mới không giống nhau");
        } else if (a.length() == 6 && a.equals(text(old))) {
            error.setText("PIN mới phải khác PIN hiện tại");
        } else if (!error.getText().startsWith("Sai")) {
            error.setText(" ");
        }
        ok.setEnabled(full && a.equals(b) && !a.equals(text(old)));
    }

    private void submit() {
        if (!ok.isEnabled()) {
            return;
        }
        String o = text(old);
        String n = text(first);
        setBusy(true);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                flow.changePin(o, n);
                return null;
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    get();
                    changed = true;
                    dispose();
                } catch (ExecutionException e) {
                    show(e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /** Thẻ từ chối: báo đỏ, xóa đúng ô sai, để nhập lại. */
    private void show(Throwable t) {
        if (t instanceof CardException c && (c.wrongPin() || c.sw == 0x6983)) {
            int left = c.wrongPin() ? c.sw & 0x0F : 0;
            if (left == 0) {
                JOptionPane.showMessageDialog(this, "Sai PIN 3 lần, thẻ đã tự khóa.\n"
                        + "Mời bệnh nhân gặp admin để bấm \"Đặt lại PIN\".");
                dispose();
                return;
            }
            old.setText("");
            old.requestFocusInWindow();
            error.setText("Sai PIN hiện tại, còn " + left + " lần thử");
        } else if (t instanceof CardException c && c.sw == 0x6F11) {
            first.setText("");
            second.setText("");
            first.requestFocusInWindow();
            error.setText("PIN mới quá dễ đoán, hãy chọn PIN khác");
        } else {
            error.setText(t.getMessage());
        }
        ok.setEnabled(false);
    }

    private void setBusy(boolean busy) {
        ok.setEnabled(!busy);
        later.setEnabled(!busy);
        ok.setText(busy ? "Đang đổi…" : "Đổi PIN");
    }

    private void later() {
        if (!later.isEnabled()) {
            return;
        }
        if (mustChange && JOptionPane.showConfirmDialog(this,
                "Chưa đổi PIN mặc định thì thẻ chưa dùng được: không xem, không nạp, không trả tiền.\n"
                        + "Bệnh nhân có thể bấm \"Đổi PIN\" ở trạm vào lần sau. Đóng?",
                "Để sau", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        dispose();
    }
}
