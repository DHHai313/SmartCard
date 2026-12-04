package com.hospital.app.ui.dialog;

import com.hospital.app.card.SimulatorTransport;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import java.awt.Color;
import java.awt.Font;
import java.awt.Window;

/**
 * Hộp thoại dành riêng cho demo chế độ Simulator: hiển thị dữ liệu bản mã AES-128-CBC
 * thực tế đang nằm trong mảng EEPROM (store[] và photo[]) của PatientCardApplet.
 */
public class RawMemoryDialog extends JDialog {

    public RawMemoryDialog(Window owner, SimulatorTransport.RawCardMemory mem) {
        super(owner, "Bộ nhớ EEPROM thô trên thẻ (Demo mã hóa AES-128-CBC)", ModalityType.APPLICATION_MODAL);

        JPanel root = new JPanel(new MigLayout("insets 16, fill", "[740!, grow]", "[][][420!, grow][]"));

        JLabel title = new JLabel("Bản mã AES-128-CBC đang lưu trong bộ nhớ thẻ (Simulator)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 15.5f));

        JLabel note = new JLabel(
                "<html>Dữ liệu dưới đây đọc trực tiếp từ mảng <code>store[]</code> và <code>photo[]</code> của Applet (không qua giải mã). "
                        + "Mỗi trường hồ sơ gồm <b>16 byte IV ngẫu nhiên + bản mã AES-128-CBC</b>; không xuất hiện chuỗi rõ hay header ảnh JPEG (<code>FF D8 FF</code>).</html>");
        note.setForeground(new Color(71, 85, 105));

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Hồ sơ store[] (" + mem.store().length + " byte)", createDumpArea(buildStoreReport(mem)));
        tabs.addTab("Ảnh photo[] (" + mem.photoLen() + " byte hợp lệ)", createDumpArea(buildPhotoReport(mem)));

        JButton closeBtn = new JButton("Đóng");
        closeBtn.addActionListener(e -> dispose());

        root.add(title, "wrap");
        root.add(note, "growx, wrap, gapbottom 6");
        root.add(tabs, "grow, wrap");
        root.add(closeBtn, "alignx right");

        setContentPane(root);
        pack();
        setLocationRelativeTo(owner);
    }

    private static JScrollPane createDumpArea(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setBackground(new Color(15, 23, 42));
        area.setForeground(new Color(226, 232, 240));
        area.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        area.setCaretPosition(0);
        return new JScrollPane(area);
    }

    private static String buildStoreReport(SimulatorTransport.RawCardMemory mem) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== MẢNG fieldLen[] (độ dài bản rõ từng tag 01..0C) ===\n");
        byte[] fl = mem.fieldLen();
        for (int t = 1; t < fl.length; t++) {
            if (t == 11) continue;
            sb.append(String.format("Tag 0x%02X: %d byte  ", t, fl[t] & 0xFF));
            if (t % 4 == 0) sb.append('\n');
        }
        sb.append("\n\n=== MẢNG store[] (IV 16 byte || Bản mã AES-128-CBC) ===\n");
        sb.append(hexDump(mem.store(), mem.store().length));
        return sb.toString();
    }

    private static String buildPhotoReport(SimulatorTransport.RawCardMemory mem) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== photoNonce (12 byte sinh ngẫu nhiên mỗi lần tải ảnh) ===\n");
        sb.append(hexDump(mem.photoNonce(), mem.photoNonce().length));
        sb.append("\n=== 512 byte đầu của mảng photo[] (mã hóa theo từng mảnh 240 byte) ===\n");
        if (mem.photoLen() == 0) {
            sb.append("(Chưa có ảnh đại diện trên thẻ — photoLen = 0)\n");
        } else {
            sb.append(hexDump(mem.photo(), Math.min(512, mem.photo().length)));
        }
        return sb.toString();
    }

    private static String hexDump(byte[] data, int maxLen) {
        StringBuilder sb = new StringBuilder();
        int len = Math.min(data.length, maxLen);
        for (int i = 0; i < len; i += 16) {
            sb.append(String.format("%04X: ", i));
            StringBuilder ascii = new StringBuilder();
            for (int j = 0; j < 16; j++) {
                if (i + j < len) {
                    int b = data[i + j] & 0xFF;
                    sb.append(String.format("%02X ", b));
                    ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
                if (j == 7) sb.append(' ');
            }
            sb.append(" | ").append(ascii).append('\n');
        }
        return sb.toString();
    }
}
