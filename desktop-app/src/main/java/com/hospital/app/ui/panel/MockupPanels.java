package com.hospital.app.ui.panel;

import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.Color;
import java.awt.Font;

/**
 * Các màn hình Mockup cho GĐ1 (có dữ liệu mẫu và biểu ngữ rõ ràng, không gọi thẻ).
 */
public final class MockupPanels {

    private MockupPanels() {
    }

    private static JLabel createMockupBanner(String stageNote) {
        JLabel banner = new JLabel("  [MOCKUP] Hoàn thiện ở " + stageNote + " — Dữ liệu bên dưới là dữ liệu mẫu minh họa giao diện.");
        banner.setOpaque(true);
        banner.setBackground(new Color(254, 243, 199));
        banner.setForeground(new Color(146, 64, 14));
        banner.setFont(banner.getFont().deriveFont(Font.BOLD, 12.5f));
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(252, 211, 77)),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));
        return banner;
    }

    public static JPanel createExamPanel() {
        JPanel root = new JPanel(new MigLayout("insets 16, fill", "[grow]", "[][][][grow]"));
        root.setOpaque(false);

        JLabel title = new JLabel("Khám bệnh, kê đơn & cảnh báo dị ứng");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        root.add(title, "wrap, gapbottom 6");
        root.add(createMockupBanner("Lần 3 (Backend + CSDL)"), "growx, wrap, gapbottom 8");

        JLabel allergyWarn = new JLabel("  [!] Cảnh báo dị ứng mẫu: Bệnh nhân dị ứng nhóm Penicillin — Amoxicillin 500mg trùng nhóm dị ứng!");
        allergyWarn.setOpaque(true);
        allergyWarn.setBackground(new Color(254, 226, 226));
        allergyWarn.setForeground(new Color(185, 28, 28));
        allergyWarn.setFont(allergyWarn.getFont().deriveFont(Font.BOLD, 12.5f));
        allergyWarn.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        root.add(allergyWarn, "growx, wrap, gapbottom 8");

        JPanel body = new JPanel(new MigLayout("insets 16, fill", "[right]10[grow, fill]", "[][60!][][grow][]"));
        body.setBackground(Color.WHITE);
        body.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JTextField diagField = new JTextField("Viêm họng cấp không đặc hiệu (J02.9)");
        diagField.setEditable(false);
        JTextArea noteArea = new JTextArea("Nghỉ ngơi, súc họng nước muối ấm, tránh dùng kháng sinh nhóm Beta-lactam.");
        noteArea.setEditable(false);
        noteArea.setLineWrap(true);
        noteArea.setWrapStyleWord(true);

        body.add(new JLabel("Chẩn đoán:"));
        body.add(diagField, "wrap");
        body.add(new JLabel("Ghi chú bác sĩ:"), "aligny top");
        body.add(new JScrollPane(noteArea), "grow, wrap");

        body.add(new JLabel("Đơn thuốc mẫu:"), "span 2, gaptop 6, wrap");
        String[] cols = {"Tên thuốc", "Hoạt chất", "Nhóm thuốc", "Liều dùng", "Số ngày", "Cảnh báo"};
        Object[][] rows = {
                {"Paracetamol 500mg", "Paracetamol", "Giảm đau hạ sốt", "1 viên x 3 lần/ngày", 5, "An toàn"},
                {"Azithromycin 250mg", "Azithromycin", "Macrolide", "1 viên/ngày", 3, "An toàn (thay Penicillin)"},
                {"Amoxicillin 500mg", "Amoxicillin", "Penicillin", "1 viên x 2 lần/ngày", 5, "[!] DỊ ỨNG NHÓM PENICILLIN"}
        };
        JTable table = new JTable(new DefaultTableModel(rows, cols) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        table.setRowHeight(26);
        body.add(new JScrollPane(table), "span 2, grow, wrap");

        JButton saveBtn = new JButton("Lưu lượt khám (Mockup)");
        saveBtn.setEnabled(false);
        body.add(saveBtn, "span 2, alignx right");

        root.add(body, "grow");
        return root;
    }

    public static JPanel createHistoryPanel() {
        JPanel root = new JPanel(new MigLayout("insets 16, fill", "[grow]", "[][][grow]"));
        root.setOpaque(false);

        JLabel title = new JLabel("Lịch sử khám bệnh liên viện");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        root.add(title, "wrap, gapbottom 6");
        root.add(createMockupBanner("Lần 3 (Backend + Access Grant RSA)"), "growx, wrap, gapbottom 8");

        String[] cols = {"Ngày khám", "Bệnh viện", "Bác sĩ", "Chẩn đoán", "Đơn thuốc / Xét nghiệm", "Tái khám"};
        Object[][] rows = {
                {"20/11/2026", "BV Đa khoa Bạch Mai (Viện A)", "BS. Trần Văn Hùng", "Viêm mũi dị ứng", "Loratadin 10mg (7 ngày)", "05/12/2026"},
                {"12/09/2026", "BV Hữu nghị Việt Đức (Viện B)", "BS. Lê Thu Hà", "Kiểm tra tổng quát", "Công thức máu bình thường", "—"},
                {"03/04/2026", "BV Đa khoa Bạch Mai (Viện A)", "BS. Trần Văn Hùng", "Viêm họng cấp", "Paracetamol 500mg, súc họng", "—"}
        };
        JTable table = new JTable(new DefaultTableModel(rows, cols) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        table.setRowHeight(28);

        JPanel card = new JPanel(new MigLayout("insets 12, fill", "[grow]", "[grow]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));
        card.add(new JScrollPane(table), "grow");
        root.add(card, "grow");
        return root;
    }

    public static JPanel createWalletPanel() {
        JPanel root = new JPanel(new MigLayout("insets 16, fill", "[grow]", "[][][][grow]"));
        root.setOpaque(false);

        JLabel title = new JLabel("Ví điện tử y tế trên thẻ Smart Card");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        root.add(title, "wrap, gapbottom 6");
        root.add(createMockupBanner("Lần 3 (Applet ví + chữ ký RSA + sổ cái Backend)"), "growx, wrap, gapbottom 10");

        JPanel summary = new JPanel(new MigLayout("insets 16, fillx", "[grow][]8[]"));
        summary.setBackground(Color.WHITE);
        summary.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel bal = new JLabel("Số dư mẫu trên thẻ: 1.250.000 VND (1.250 đơn vị · Counter #4)");
        bal.setFont(bal.getFont().deriveFont(Font.BOLD, 15f));
        bal.setForeground(new Color(15, 98, 254));
        JButton topupBtn = new JButton("Nạp tiền (Mockup)");
        JButton debitBtn = new JButton("Thanh toán viện phí (Mockup)");
        topupBtn.setEnabled(false);
        debitBtn.setEnabled(false);

        summary.add(bal, "growx");
        summary.add(topupBtn);
        summary.add(debitBtn);
        root.add(summary, "growx, wrap, gapbottom 10");

        String[] cols = {"Counter", "Thời gian", "Loại GD", "Số tiền", "Số dư sau", "Chữ ký RSA"};
        Object[][] rows = {
                {"#4", "20/11/2026 09:15", "Trừ viện phí", "-250.000 VND", "1.250.000 VND", "Hợp lệ (SHA256withRSA)"},
                {"#3", "20/11/2026 08:40", "Nạp tiền", "+500.000 VND", "1.500.000 VND", "Hợp lệ (SHA256withRSA)"},
                {"#2", "12/09/2026 14:20", "Trừ xét nghiệm", "-300.000 VND", "1.000.000 VND", "Hợp lệ (SHA256withRSA)"},
                {"#1", "01/09/2026 10:00", "Nạp tiền", "+1.300.000 VND", "1.300.000 VND", "Hợp lệ (SHA256withRSA)"}
        };
        JTable table = new JTable(new DefaultTableModel(rows, cols) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        table.setRowHeight(26);

        JPanel ledger = new JPanel(new MigLayout("insets 12, fill", "[grow]", "[][grow]"));
        ledger.setBackground(Color.WHITE);
        ledger.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));
        JLabel lTitle = new JLabel("Sổ cái giao dịch mẫu");
        lTitle.setFont(lTitle.getFont().deriveFont(Font.BOLD, 13.5f));
        ledger.add(lTitle, "wrap, gapbottom 6");
        ledger.add(new JScrollPane(table), "grow");
        root.add(ledger, "grow");
        return root;
    }

    public static JPanel createAdminAuditPanel() {
        JPanel root = new JPanel(new MigLayout("insets 16, fill", "[grow]", "[][][grow]"));
        root.setOpaque(false);

        JLabel title = new JLabel("Quản trị tài khoản & Nhật ký truy cập (HMAC-SHA256)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        root.add(title, "wrap, gapbottom 6");
        root.add(createMockupBanner("Lần 3 (Backend Spring Security + chuỗi băm Audit)"), "growx, wrap, gapbottom 8");

        JTabbedPane tabs = new JTabbedPane();

        String[] userCols = {"Tài khoản", "Họ tên", "Vai trò", "Bệnh viện", "Trạng thái"};
        Object[][] userRows = {
                {"admin", "Quản trị hệ thống", "ADMIN", "Toàn hệ thống", "Hoạt động"},
                {"nv_tiepnhan", "Phạm Thu Trang", "STAFF", "BV Bạch Mai (Viện A)", "Hoạt động"},
                {"bs_hung", "BS. Trần Văn Hùng", "DOCTOR", "BV Bạch Mai (Viện A)", "Hoạt động"},
                {"bs_ha", "BS. Lê Thu Hà", "DOCTOR", "BV Việt Đức (Viện B)", "Hoạt động"}
        };
        JTable userTable = new JTable(new DefaultTableModel(userRows, userCols) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        userTable.setRowHeight(26);
        tabs.addTab("Tài khoản nhân viên", new JScrollPane(userTable));

        String[] auditCols = {"ID", "Thời gian", "Tài khoản", "Hành động", "Mã BN", "Hash (rút gọn)"};
        Object[][] auditRows = {
                {"103", "20/11/2026 09:16:02", "bs_hung", "VISIT_CREATE", "BN-2026-000123", "9f4c2a...8b12 (OK)"},
                {"102", "20/11/2026 09:10:44", "bs_hung", "CARD_AUTH_OK", "BN-2026-000123", "3a81e0...44d9 (OK)"},
                {"101", "20/11/2026 08:30:11", "nv_tiepnhan", "CARD_ISSUE", "BN-2026-000123", "71bc09...10ae (OK)"}
        };
        JTable auditTable = new JTable(new DefaultTableModel(auditRows, auditCols) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        auditTable.setRowHeight(26);
        tabs.addTab("Nhật ký truy cập (Chuỗi băm)", new JScrollPane(auditTable));

        root.add(tabs, "grow");
        return root;
    }
}
