package com.hospital.station;

import com.hospital.contract.CardProfile;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.time.format.DateTimeFormatter;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;

/** Màu sắc và vài khung dùng chung, để StationFrame chỉ còn phần điều khiển. */
final class Ui {
    static final Color BRAND = new Color(0x0B6E6E);
    static final Color INK = new Color(0x17323A);
    static final Color MUTED = new Color(0x62777B);
    static final Color SOFT = new Color(0xEEF5F5);
    static final Color LINE = new Color(0xC9D8DA);

    private Ui() {
    }

    static void setup() {
        Font font = new Font("Segoe UI", Font.PLAIN, 15);
        for (String key : new String[]{"Label.font", "Button.font", "ComboBox.font", "PasswordField.font",
            "OptionPane.messageFont", "OptionPane.buttonFont", "TitledBorder.font"}) {
            UIManager.put(key, font);
        }
        UIManager.put("Panel.background", Color.WHITE);
        UIManager.put("OptionPane.background", Color.WHITE);
        UIManager.put("Label.foreground", INK);
        UIManager.put("OptionPane.okButtonText", "Đồng ý");
        UIManager.put("OptionPane.cancelButtonText", "Bỏ qua");
        UIManager.put("Button.font", font.deriveFont(Font.BOLD, 14f));
    }

    static JButton button(String text, boolean primary) {
        JButton b = new JButton(text);
        b.setBackground(primary ? BRAND : Color.WHITE);
        b.setForeground(primary ? Color.WHITE : BRAND);
        Border pad = BorderFactory.createEmptyBorder(10, 16, 10, 16);
        b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(BRAND), pad));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Chỉ nhận chữ số và tối đa max ký tự, dán vào cũng bị lọc. */
    static void onlyDigits(JTextField field, int max) {
        ((AbstractDocument) field.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String text, AttributeSet attr)
                    throws BadLocationException {
                replace(fb, offset, 0, text, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attr)
                    throws BadLocationException {
                String digits = text == null ? "" : text.replaceAll("\\D", "");
                int room = max - (fb.getDocument().getLength() - length);
                super.replace(fb, offset, length, digits.substring(0, Math.min(digits.length(), room)), attr);
            }
        });
    }

    /** Hồ sơ đọc từ thẻ, có ảnh. */
    static Component profile(CardProfile p, int balance) {
        JPanel rows = new JPanel(new GridLayout(0, 1, 0, 4));
        row(rows, "Mã bệnh nhân", p.patientCode());
        row(rows, "Họ tên", p.fullName());
        row(rows, "Ngày sinh", p.birthDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        row(rows, "Quê quán", p.hometown());
        row(rows, "Mã thẻ BHYT", p.insuranceNo());
        row(rows, "Nhóm máu", "?".equals(p.bloodType()) ? "" : p.bloodType());
        row(rows, "Điện thoại", p.phone());
        row(rows, "Địa chỉ", p.address());
        row(rows, "Dị ứng", p.allergies());
        row(rows, "Bệnh nền", p.chronic());
        row(rows, "Số dư", StationFrame.money(balance));

        JLabel photo = p.photo() == null ? new JLabel("Chưa có ảnh", JLabel.CENTER) : new JLabel(new ImageIcon(p.photo()));
        photo.setPreferredSize(new Dimension(170, 170));
        photo.setVerticalAlignment(JLabel.TOP);
        JPanel panel = new JPanel(new BorderLayout(16, 0));
        panel.add(photo, BorderLayout.WEST);
        panel.add(rows, BorderLayout.CENTER);
        return panel;
    }

    private static void row(JPanel panel, String label, String value) {
        // Tắt HTML: dữ liệu trong thẻ bắt đầu bằng <html> cũng chỉ hiện thành chữ
        JLabel l = new JLabel();
        l.putClientProperty("html.disable", Boolean.TRUE);
        l.setText(label + ": " + (value == null || value.isEmpty() ? "chưa ghi" : value));
        panel.add(l);
    }
}
