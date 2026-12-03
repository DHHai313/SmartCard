package com.hospital.app.ui;

import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.Role;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.dialog.PinDialog;
import com.hospital.app.ui.panel.ChangePinPanel;
import com.hospital.app.ui.panel.ConnectionSettingsPanel;
import com.hospital.app.ui.panel.IssueCardPanel;
import com.hospital.app.ui.panel.MockupPanels;
import com.hospital.app.ui.panel.ProfilePanel;
import com.hospital.app.ui.panel.UnblockPinPanel;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Map;

public class MainFrame extends JFrame {

    private static final String PAGE_ISSUE = "issue";
    private static final String PAGE_PROFILE = "profile";
    private static final String PAGE_CHANGE_PIN = "change_pin";
    private static final String PAGE_UNBLOCK = "unblock";
    private static final String PAGE_SETTINGS = "settings";
    private static final String PAGE_MOCK_EXAM = "mock_exam";
    private static final String PAGE_MOCK_HISTORY = "mock_history";
    private static final String PAGE_MOCK_WALLET = "mock_wallet";
    private static final String PAGE_MOCK_ADMIN = "mock_admin";

    private final PatientCardService cardService;

    private final JComboBox<Role> roleCombo = new JComboBox<>(Role.values());
    private final JLabel connPill = new JLabel("Đang kết nối...");
    private final JLabel statePill = new JLabel("—");
    private final JLabel pinPill = new JLabel("PIN: —");
    private final JButton verifyPinBtn = new JButton("Nhập PIN");
    private final JButton reinsertBtn = new JButton("Rút / Cắm lại thẻ");
    private final JButton refreshBtn = new JButton("Làm mới");

    private final JPanel sidebarPanel = new JPanel();
    private final CardLayout contentLayout = new CardLayout();
    private final JPanel contentPanel = new JPanel(contentLayout);
    private final Map<String, JButton> navButtons = new LinkedHashMap<>();

    private final ProfilePanel profilePanel;

    public MainFrame(PatientCardService cardService) {
        super("Hệ thống Thẻ Bệnh Nhân Smart Card — Giai đoạn 1 (Demo)");
        this.cardService = cardService;

        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1080, 680));
        setSize(1180, 740);
        setLayout(new BorderLayout());

        // Thanh trên cùng (chọn vai trò + thanh trạng thái thẻ)
        add(buildHeaderAndStatusBar(), BorderLayout.NORTH);

        // Thanh điều hướng bên trái
        sidebarPanel.setLayout(new MigLayout("insets 14 10 14 10, wrap 1, fillx", "[220!, fill]"));
        sidebarPanel.setBackground(Color.WHITE);
        sidebarPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, new Color(226, 232, 240)));
        add(sidebarPanel, BorderLayout.WEST);

        // Khu vực nội dung chính
        contentPanel.setBackground(new Color(244, 246, 249));
        profilePanel = new ProfilePanel(cardService, this::refreshCardStatus);
        contentPanel.add(new IssueCardPanel(cardService, this::refreshCardStatus), PAGE_ISSUE);
        contentPanel.add(profilePanel, PAGE_PROFILE);
        contentPanel.add(new ChangePinPanel(cardService, this::refreshCardStatus), PAGE_CHANGE_PIN);
        contentPanel.add(new UnblockPinPanel(cardService, this::refreshCardStatus), PAGE_UNBLOCK);
        contentPanel.add(new ConnectionSettingsPanel(cardService, this::refreshCardStatus), PAGE_SETTINGS);
        contentPanel.add(MockupPanels.createExamPanel(), PAGE_MOCK_EXAM);
        contentPanel.add(MockupPanels.createHistoryPanel(), PAGE_MOCK_HISTORY);
        contentPanel.add(MockupPanels.createWalletPanel(), PAGE_MOCK_WALLET);
        contentPanel.add(MockupPanels.createAdminAuditPanel(), PAGE_MOCK_ADMIN);
        add(contentPanel, BorderLayout.CENTER);

        roleCombo.addActionListener(e -> onRoleSelected((Role) roleCombo.getSelectedItem()));
        verifyPinBtn.addActionListener(e -> openPinDialogFromBar());
        refreshBtn.addActionListener(e -> refreshCardStatus());
        reinsertBtn.addActionListener(e -> reinsertCard());

        roleCombo.setSelectedItem(Role.STAFF);
        onRoleSelected(Role.STAFF);

        setLocationRelativeTo(null);
        connectAndRefreshOnStartup();
    }

    private JPanel buildHeaderAndStatusBar() {
        JPanel wrapper = new JPanel(new BorderLayout());

        // Thanh tiêu đề + chọn vai trò
        JPanel topBar = new JPanel(new MigLayout("insets 10 16 10 16, fillx", "[grow][]8[]12[]"));
        topBar.setBackground(new Color(15, 23, 42));

        JLabel brand = new JLabel("[+]  THẺ BỆNH NHÂN SMART CARD");
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 15.5f));
        brand.setForeground(Color.WHITE);

        JLabel demoBadge = new JLabel("Demo GĐ1 — Chưa đăng nhập Backend");
        demoBadge.setOpaque(true);
        demoBadge.setBackground(new Color(51, 65, 85));
        demoBadge.setForeground(new Color(226, 232, 240));
        demoBadge.setFont(demoBadge.getFont().deriveFont(11.5f));
        demoBadge.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));

        JLabel roleLabel = new JLabel("Vai trò:");
        roleLabel.setForeground(new Color(203, 213, 225));

        topBar.add(brand, "growx");
        topBar.add(demoBadge);
        topBar.add(roleLabel);
        topBar.add(roleCombo, "w 200!");

        // Thanh trạng thái thẻ
        JPanel statusBar = new JPanel(new MigLayout("insets 7 16 7 16, fillx", "[]10[]10[][grow][]8[]8[]"));
        statusBar.setBackground(new Color(248, 250, 252));
        statusBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(226, 232, 240)));

        stylePill(connPill, new Color(226, 232, 240), new Color(51, 65, 85));
        stylePill(statePill, new Color(226, 232, 240), new Color(51, 65, 85));
        stylePill(pinPill, new Color(226, 232, 240), new Color(51, 65, 85));

        statusBar.add(connPill);
        statusBar.add(statePill);
        statusBar.add(pinPill);
        statusBar.add(new JLabel(), "growx");
        statusBar.add(verifyPinBtn);
        statusBar.add(reinsertBtn);
        statusBar.add(refreshBtn);

        wrapper.add(topBar, BorderLayout.NORTH);
        wrapper.add(statusBar, BorderLayout.SOUTH);
        return wrapper;
    }

    private static void stylePill(JLabel label, Color bg, Color fg) {
        label.setOpaque(true);
        label.setBackground(bg);
        label.setForeground(fg);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 12f));
        label.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
    }

    private void onRoleSelected(Role role) {
        if (role == null) return;
        profilePanel.setRole(role);

        sidebarPanel.removeAll();
        navButtons.clear();

        JLabel roleTitle = new JLabel(role.getDisplayName().toUpperCase());
        roleTitle.setFont(roleTitle.getFont().deriveFont(Font.BOLD, 11.5f));
        roleTitle.setForeground(new Color(100, 116, 139));
        sidebarPanel.add(roleTitle, "gapbottom 6");

        String defaultPage;
        switch (role) {
            case STAFF -> {
                addNav("Phát hành thẻ mới", PAGE_ISSUE, false);
                addNav("Hồ sơ trên thẻ", PAGE_PROFILE, false);
                addNav("Ví điện tử (Mockup)", PAGE_MOCK_WALLET, true);
                defaultPage = PAGE_ISSUE;
            }
            case PATIENT -> {
                addNav("Hồ sơ trên thẻ", PAGE_PROFILE, false);
                addNav("Đổi mã PIN", PAGE_CHANGE_PIN, false);
                addNav("Lịch sử khám (Mockup)", PAGE_MOCK_HISTORY, true);
                addNav("Ví điện tử (Mockup)", PAGE_MOCK_WALLET, true);
                defaultPage = PAGE_PROFILE;
            }
            case DOCTOR -> {
                addNav("Hồ sơ trên thẻ", PAGE_PROFILE, false);
                addNav("Khám & Kê đơn (Mockup)", PAGE_MOCK_EXAM, true);
                addNav("Lịch sử liên viện (Mockup)", PAGE_MOCK_HISTORY, true);
                defaultPage = PAGE_PROFILE;
            }
            case ADMIN -> {
                addNav("Mở khóa thẻ (PIN Admin)", PAGE_UNBLOCK, false);
                addNav("Phát hành thẻ mới", PAGE_ISSUE, false);
                addNav("Hồ sơ trên thẻ", PAGE_PROFILE, false);
                addNav("Cài đặt kết nối thẻ", PAGE_SETTINGS, false);
                addNav("Tài khoản & Nhật ký (Mockup)", PAGE_MOCK_ADMIN, true);
                defaultPage = PAGE_UNBLOCK;
            }
            default -> defaultPage = PAGE_PROFILE;
        }

        sidebarPanel.revalidate();
        sidebarPanel.repaint();
        showPage(defaultPage);
    }

    private void addNav(String label, String pageKey, boolean mockup) {
        JButton btn = new JButton(label);
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setFocusPainted(false);
        if (mockup) {
            btn.setForeground(new Color(146, 64, 14));
        }
        btn.addActionListener(e -> showPage(pageKey));
        navButtons.put(pageKey, btn);
        sidebarPanel.add(btn, "h 36!, gapbottom 4");
    }

    private void showPage(String pageKey) {
        contentLayout.show(contentPanel, pageKey);
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean active = entry.getKey().equals(pageKey);
            JButton b = entry.getValue();
            b.setFont(b.getFont().deriveFont(active ? Font.BOLD : Font.PLAIN));
            b.setBackground(active ? new Color(219, 234, 254) : null);
        }
    }

    private void connectAndRefreshOnStartup() {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.connect();
                return null;
            }

            @Override
            protected void done() {
                refreshCardStatus();
            }
        }.execute();
    }

    private void openPinDialogFromBar() {
        verifyPinBtn.setEnabled(false);
        new SwingWorker<CardStatus, Void>() {
            @Override
            protected CardStatus doInBackground() {
                return cardService.getStatus();
            }

            @Override
            protected void done() {
                verifyPinBtn.setEnabled(true);
                try {
                    CardStatus st = get();
                    PinDialog dialog = new PinDialog(MainFrame.this, cardService, st);
                    dialog.setVisible(true);
                    refreshCardStatus();
                } catch (Exception ignored) {
                    refreshCardStatus();
                }
            }
        }.execute();
    }

    private void reinsertCard() {
        reinsertBtn.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.reinsertSimulatedCard();
                return null;
            }

            @Override
            protected void done() {
                reinsertBtn.setEnabled(true);
                refreshCardStatus();
            }
        }.execute();
    }

    public void refreshCardStatus() {
        new SwingWorker<CardStatus, Void>() {
            @Override
            protected CardStatus doInBackground() {
                if (!cardService.isConnected()) {
                    return null;
                }
                return cardService.getStatus();
            }

            @Override
            protected void done() {
                try {
                    CardStatus st = get();
                    if (st == null) {
                        stylePill(connPill, new Color(254, 226, 226), new Color(185, 28, 28));
                        connPill.setText("● Chưa kết nối thẻ");
                        statePill.setText("Trạng thái: —");
                        pinPill.setText("PIN: —");
                        return;
                    }
                    String mode = cardService.isSimulatorMode() ? "Simulator" : "PC/SC";
                    stylePill(connPill, new Color(220, 252, 231), new Color(22, 101, 52));
                    connPill.setText("● Đã kết nối (" + mode + ")");

                    switch (st.state()) {
                        case BLANK -> {
                            stylePill(statePill, new Color(254, 243, 199), new Color(146, 64, 14));
                            statePill.setText("Trạng thái: BLANK (Thẻ trắng)");
                        }
                        case ACTIVE -> {
                            stylePill(statePill, new Color(219, 234, 254), new Color(30, 64, 175));
                            statePill.setText("Trạng thái: ACTIVE" + (st.hasPhoto() ? " · Có ảnh" : ""));
                        }
                        case LOCKED -> {
                            stylePill(statePill, new Color(254, 226, 226), new Color(185, 28, 28));
                            statePill.setText("Trạng thái: LOCKED (Đã khóa)");
                        }
                    }

                    if (st.state() == CardState.BLANK) {
                        stylePill(pinPill, new Color(241, 245, 249), new Color(71, 85, 105));
                        pinPill.setText("PIN: Chưa thiết lập");
                        verifyPinBtn.setEnabled(false);
                    } else if (st.state() == CardState.LOCKED) {
                        stylePill(pinPill, new Color(254, 226, 226), new Color(185, 28, 28));
                        pinPill.setText("PIN: Đã khóa (0/3)");
                        verifyPinBtn.setEnabled(true);
                    } else if (st.pinValidated()) {
                        stylePill(pinPill, new Color(220, 252, 231), new Color(22, 101, 52));
                        pinPill.setText("PIN: Đã xác thực (" + st.pinTriesRemaining() + "/3)");
                        verifyPinBtn.setEnabled(false);
                    } else {
                        stylePill(pinPill, new Color(241, 245, 249), new Color(51, 65, 85));
                        pinPill.setText("PIN: Chưa xác thực (còn " + st.pinTriesRemaining() + "/3)");
                        verifyPinBtn.setEnabled(true);
                    }
                    reinsertBtn.setEnabled(cardService.isSimulatorMode());
                } catch (Exception ex) {
                    stylePill(connPill, new Color(254, 226, 226), new Color(185, 28, 28));
                    connPill.setText("● Lỗi kết nối thẻ");
                }
            }
        }.execute();
    }
}
