package com.hospital.app.ui.panel;

import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.model.Role;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.LocalCardRegistry;
import com.hospital.app.service.PatientCardService;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.Color;
import java.awt.Font;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Màn hình xem danh sách tất cả các thẻ đã phát hành (từ CardRegistry JSON)
 * và danh sách các thẻ ảo đang có trong khay Simulator để chuyển đổi nhanh.
 */
public class CardRegistryPanel extends JPanel {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

    private final PatientCardService cardService;
    private final CardRegistry registry;
    private final Runnable onStatusChanged;

    private final DefaultTableModel registryModel;
    private final JTable registryTable;
    private final DefaultTableModel simSlotsModel;
    private final JTable simSlotsTable;

    private final JButton revokeBtn = new JButton("Thu hồi khóa (Revoke)");
    private final JButton deleteRegBtn = new JButton("Xóa khỏi sổ");
    private final JButton insertSelectedSlotBtn = new JButton("Cắm thẻ ảo này vào đầu đọc");
    private final JButton deleteSlotBtn = new JButton("Xóa thẻ ảo khỏi khay");
    private final JButton refreshBtn = new JButton("Làm mới danh sách");
    private final JLabel infoLabel = new JLabel(" ");

    public CardRegistryPanel(PatientCardService cardService, CardRegistry registry, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.registry = registry;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, fill", "[grow]", "[][][grow]"));
        setOpaque(false);

        JLabel title = new JLabel("Danh sách thẻ đã phát hành & Khay thẻ ảo");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        JPanel top = new JPanel(new MigLayout("insets 0, fillx", "[grow][]"));
        top.setOpaque(false);
        top.add(title, "growx");
        top.add(refreshBtn);
        add(top, "growx, wrap, gapbottom 4");

        String pathText = (registry instanceof LocalCardRegistry local)
                ? "Nguồn lưu khóa công khai: " + local.getStoragePath()
                : "Nguồn lưu khóa công khai: CardRegistry";
        JLabel sub = new JLabel(pathText);
        sub.setForeground(new Color(100, 116, 139));
        add(sub, "growx, wrap, gapbottom 8");

        // Tab 1: Bảng CardRegistry (tất cả thẻ từng phát hành lưu trong JSON)
        String[] regCols = {"STT", "Mã bệnh nhân", "Trạng thái khóa", "RSA Fingerprint (SHA-256)", "Cập nhật lúc"};
        registryModel = new DefaultTableModel(regCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        registryTable = new JTable(registryModel);
        registryTable.setRowHeight(28);
        registryTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        registryTable.getColumnModel().getColumn(0).setMaxWidth(50);

        JPanel regTab = new JPanel(new MigLayout("insets 12, fill", "[grow]", "[grow][]"));
        regTab.setBackground(Color.WHITE);
        regTab.add(new JScrollPane(registryTable), "grow, wrap");

        revokeBtn.setBackground(new Color(217, 119, 6));
        revokeBtn.setForeground(Color.WHITE);
        revokeBtn.setFont(revokeBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        deleteRegBtn.setBackground(new Color(185, 28, 28));
        deleteRegBtn.setForeground(Color.WHITE);
        deleteRegBtn.setFont(deleteRegBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        JPanel regActions = new JPanel(new MigLayout("insets 6 0 0 0, fillx", "[grow][]8[]"));
        regActions.setOpaque(false);
        regActions.add(infoLabel, "growx");
        regActions.add(revokeBtn, "h 32!, hidemode 3");
        regActions.add(deleteRegBtn, "h 32!, hidemode 3");
        regTab.add(regActions, "growx");

        // Tab 2: Khay thẻ ảo đang có trong phiên Simulator
        String[] slotCols = {"Khe", "Nhãn thẻ ảo", "Tình trạng cắm"};
        simSlotsModel = new DefaultTableModel(slotCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        simSlotsTable = new JTable(simSlotsModel);
        simSlotsTable.setRowHeight(28);
        simSlotsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        simSlotsTable.getColumnModel().getColumn(0).setMaxWidth(60);

        JPanel slotTab = new JPanel(new MigLayout("insets 12, fill", "[grow]", "[][grow][]"));
        slotTab.setBackground(Color.WHITE);
        JLabel slotHint = new JLabel("Mỗi thẻ bạn phát hành trong phiên Simulator được giữ nguyên trong khay này. Chọn 1 dòng để cắm hoặc xóa thẻ ảo.");
        slotHint.setForeground(new Color(71, 85, 105));
        slotTab.add(slotHint, "wrap, gapbottom 6");
        slotTab.add(new JScrollPane(simSlotsTable), "grow, wrap");

        insertSelectedSlotBtn.setBackground(new Color(15, 98, 254));
        insertSelectedSlotBtn.setForeground(Color.WHITE);
        insertSelectedSlotBtn.setFont(insertSelectedSlotBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        deleteSlotBtn.setBackground(new Color(185, 28, 28));
        deleteSlotBtn.setForeground(Color.WHITE);
        deleteSlotBtn.setFont(deleteSlotBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        JPanel slotActions = new JPanel(new MigLayout("insets 6 0 0 0, fillx", "[grow][]8[]"));
        slotActions.setOpaque(false);
        slotActions.add(new JLabel(), "growx");
        slotActions.add(deleteSlotBtn, "h 32!, hidemode 3");
        slotActions.add(insertSelectedSlotBtn, "h 32!");
        slotTab.add(slotActions, "growx");

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBorder(BorderFactory.createEmptyBorder());
        tabs.addTab("Khay thẻ ảo đang có (Simulator)", slotTab);
        tabs.addTab("Sổ đăng ký khóa RSA (CardRegistry JSON)", regTab);
        add(tabs, "grow");

        refreshBtn.addActionListener(e -> reloadData());
        revokeBtn.addActionListener(e -> revokeSelectedRegistryEntry());
        deleteRegBtn.addActionListener(e -> deleteSelectedRegistryEntry());
        insertSelectedSlotBtn.addActionListener(e -> switchToSelectedVirtualCard());
        deleteSlotBtn.addActionListener(e -> deleteSelectedVirtualCard());
    }

    public void setRole(Role role) {
        boolean isAdmin = (role == Role.ADMIN);
        revokeBtn.setVisible(isAdmin);
        deleteRegBtn.setVisible(isAdmin);
        deleteSlotBtn.setVisible(isAdmin);
    }

    public void reloadData() {
        new SwingWorker<LoadBundle, Void>() {
            @Override
            protected LoadBundle doInBackground() {
                List<CardRegistry.Summary> regList = registry.listAll();
                List<SimulatorTransport.CardSlotInfo> slotList = cardService.listSimulatedCards();
                return new LoadBundle(regList, slotList);
            }

            @Override
            protected void done() {
                try {
                    LoadBundle bundle = get();
                    registryModel.setRowCount(0);
                    int i = 1;
                    for (CardRegistry.Summary s : bundle.regList) {
                        registryModel.addRow(new Object[]{
                                i++,
                                s.patientCode(),
                                s.active() ? "ACTIVE (Hợp lệ)" : "REVOKED (Đã thu hồi)",
                                s.rsaFingerprint(),
                                formatTime(s.updatedAt())
                        });
                    }

                    simSlotsModel.setRowCount(0);
                    for (SimulatorTransport.CardSlotInfo slot : bundle.slotList) {
                        simSlotsModel.addRow(new Object[]{
                                "#" + (slot.index() + 1),
                                slot.label(),
                                slot.active() ? "Đang cắm trên đầu đọc" : "Đang rút (trong khay)"
                        });
                    }
                    infoLabel.setText("Tổng số thẻ trong CardRegistry: " + bundle.regList.size()
                            + " · Thẻ ảo trong khay Simulator: " + bundle.slotList.size());
                    infoLabel.setForeground(new Color(71, 85, 105));
                } catch (Exception ex) {
                    infoLabel.setText("Lỗi tải danh sách thẻ: " + ex.getMessage());
                    infoLabel.setForeground(new Color(185, 28, 28));
                }
            }
        }.execute();
    }

    private void revokeSelectedRegistryEntry() {
        int row = registryTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một thẻ trong bảng để thu hồi.", "Chưa chọn thẻ", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String patientCode = String.valueOf(registryModel.getValueAt(row, 1));
        int ok = JOptionPane.showConfirmDialog(this,
                "Thu hồi khóa công khai RSA của bệnh nhân " + patientCode + " trong CardRegistry?\n"
                        + "(Thẻ mang khóa này sẽ lập tức bị báo ĐỎ \"Thẻ không xác thực được\").",
                "Xác nhận thu hồi từ xa", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) {
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                registry.revoke(patientCode);
                return null;
            }

            @Override
            protected void done() {
                reloadData();
                onStatusChanged.run();
            }
        }.execute();
    }

    private void deleteSelectedRegistryEntry() {
        int row = registryTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một bản ghi trong bảng để xóa.", "Chưa chọn thẻ", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String patientCode = String.valueOf(registryModel.getValueAt(row, 1));
        int ok = JOptionPane.showConfirmDialog(this,
                "XÓA VĨNH VIỄN bản ghi khóa RSA của bệnh nhân " + patientCode + " khỏi CardRegistry?\n"
                        + "(Thẻ vật lý/ảo mang khóa này sẽ không còn xác thực được nữa).",
                "Xác nhận xóa bản ghi thẻ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) {
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                registry.delete(patientCode);
                return null;
            }

            @Override
            protected void done() {
                reloadData();
                onStatusChanged.run();
            }
        }.execute();
    }

    private void deleteSelectedVirtualCard() {
        int row = simSlotsTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một thẻ ảo trong bảng để xóa.", "Chưa chọn thẻ", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String label = String.valueOf(simSlotsModel.getValueAt(row, 1));
        int ok = JOptionPane.showConfirmDialog(this,
                "Xóa hẳn thẻ ảo \"" + label + "\" khỏi khay Simulator?\n"
                        + "(Nếu đây là thẻ duy nhất, hệ thống sẽ tự lắp một thẻ trắng mới).",
                "Xác nhận xóa thẻ ảo", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) {
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.removeSimulatedCard(row);
                return null;
            }

            @Override
            protected void done() {
                reloadData();
                onStatusChanged.run();
            }
        }.execute();
    }

    private void switchToSelectedVirtualCard() {
        int row = simSlotsTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một thẻ ảo trong bảng để cắm vào đầu đọc.", "Chưa chọn thẻ", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.selectSimulatedCard(row);
                return null;
            }

            @Override
            protected void done() {
                reloadData();
                onStatusChanged.run();
            }
        }.execute();
    }

    private static String formatTime(String iso) {
        if (iso == null || iso.isBlank()) return "—";
        try {
            return TIME_FMT.format(Instant.parse(iso));
        } catch (Exception ex) {
            return iso;
        }
    }

    private record LoadBundle(List<CardRegistry.Summary> regList, List<SimulatorTransport.CardSlotInfo> slotList) {
    }
}
