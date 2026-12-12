package com.hospital.app.ui;

import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.Role;
import com.hospital.app.service.CardAuthService;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.DemoSeeder;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.dialog.PinDialog;
import com.hospital.app.ui.dialog.RawMemoryDialog;
import com.hospital.app.ui.panel.AdminCardControlPanel;
import com.hospital.app.ui.panel.CardRegistryPanel;
import com.hospital.app.ui.panel.ChangePinPanel;
import com.hospital.app.ui.panel.ConnectionSettingsPanel;
import com.hospital.app.ui.panel.IssueCardPanel;
import com.hospital.app.ui.panel.MockupPanels;
import com.hospital.app.ui.panel.ProfilePanel;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class MainFrame extends JFrame {

    private static final String PAGE_ISSUE = "issue";
    private static final String PAGE_PROFILE = "profile";
    private static final String PAGE_REGISTRY = "registry";
    private static final String PAGE_CHANGE_PIN = "change_pin";
    private static final String PAGE_ADMIN_CARD = "admin_card";
    private static final String PAGE_SETTINGS = "settings";
    private static final String PAGE_MOCK_EXAM = "mock_exam";
    private static final String PAGE_MOCK_HISTORY = "mock_history";
    private static final String PAGE_MOCK_WALLET = "mock_wallet";
    private static final String PAGE_MOCK_ADMIN = "mock_admin";

    private final PatientCardService cardService;
    private final CardRegistry registry;
    private final CardAuthService authService;

    private final JComboBox<Role> roleCombo = new JComboBox<>(Role.values());
    private final JLabel cardSlotLabel = new JLabel("Thẻ đang cắm:");
    private final JComboBox<SimulatorTransport.CardSlotInfo> cardSlotCombo = new JComboBox<>();
    private boolean updatingCardSlotCombo;

    private final JLabel connPill = new JLabel("Đang khởi tạo...");
    private final JLabel authPill = new JLabel("RSA: —");
    private final JLabel statePill = new JLabel("—");
    private final JLabel pinPill = new JLabel("PIN: —");
    private final JButton rawMemBtn = new JButton("Bản mã AES");
    private final JButton verifyPinBtn = new JButton("Nhập PIN");
    private final JButton reinsertBtn = new JButton("Rút / Cắm lại thẻ");
    private final JButton refreshBtn = new JButton("Làm mới");

    private final JPanel sidebarPanel = new JPanel();
    private final CardLayout contentLayout = new CardLayout();
    private final JPanel contentPanel = new JPanel(contentLayout);
    private final Map<String, JButton> navButtons = new LinkedHashMap<>();

    private final ProfilePanel profilePanel;
    private final CardRegistryPanel cardRegistryPanel;

    public MainFrame(PatientCardService cardService, CardRegistry registry, CardAuthService authService) {
        super("Hệ thống Thẻ Bệnh Nhân Smart Card — Giai đoạn 2 (AES-128 & RSA-2048)");
        this.cardService = cardService;
        this.registry = registry;
        this.authService = authService;

        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1120, 700));
        setSize(1240, 760);
        setLayout(new BorderLayout());

        add(buildHeaderAndStatusBar(), BorderLayout.NORTH);

        sidebarPanel.setLayout(new MigLayout("insets 14 10 14 10, wrap 1, fillx", "[225!, fill]"));
        sidebarPanel.setBackground(Color.WHITE);
        sidebarPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, new Color(226, 232, 240)));
        add(sidebarPanel, BorderLayout.WEST);

        contentPanel.setBackground(new Color(244, 246, 249));
        profilePanel = new ProfilePanel(cardService, authService, this::refreshCardStatus);
        cardRegistryPanel = new CardRegistryPanel(cardService, registry, this::refreshCardStatus);
        contentPanel.add(new IssueCardPanel(cardService, registry, this::refreshCardStatus), PAGE_ISSUE);
        contentPanel.add(profilePanel, PAGE_PROFILE);
        contentPanel.add(cardRegistryPanel, PAGE_REGISTRY);
        contentPanel.add(new ChangePinPanel(cardService, this::refreshCardStatus), PAGE_CHANGE_PIN);
        contentPanel.add(new AdminCardControlPanel(cardService, authService, registry, this::refreshCardStatus), PAGE_ADMIN_CARD);
        contentPanel.add(new ConnectionSettingsPanel(cardService, registry, this::refreshCardStatus), PAGE_SETTINGS);
        contentPanel.add(MockupPanels.createExamPanel(), PAGE_MOCK_EXAM);
        contentPanel.add(MockupPanels.createHistoryPanel(), PAGE_MOCK_HISTORY);
        contentPanel.add(MockupPanels.createWalletPanel(), PAGE_MOCK_WALLET);
        contentPanel.add(MockupPanels.createAdminAuditPanel(), PAGE_MOCK_ADMIN);
        add(contentPanel, BorderLayout.CENTER);

        roleCombo.addActionListener(e -> onRoleSelected((Role) roleCombo.getSelectedItem()));
        cardSlotCombo.addActionListener(e -> onVirtualCardSelected());
        rawMemBtn.addActionListener(e -> openRawMemoryDialog());
        verifyPinBtn.addActionListener(e -> openPinDialogFromBar());
        refreshBtn.addActionListener(e -> refreshCardStatus());
        reinsertBtn.addActionListener(e -> reinsertCard());

        roleCombo.setSelectedItem(Role.PATIENT);
        onRoleSelected(Role.PATIENT);

        setLocationRelativeTo(null);
        connectAndSeedDemoOnStartup();
    }

    private JPanel buildHeaderAndStatusBar() {
        JPanel wrapper = new JPanel(new BorderLayout());

        JPanel topBar = new JPanel(new MigLayout("insets 10 16 10 16, fillx", "[grow][]8[]12[]"));
        topBar.setBackground(new Color(15, 23, 42));

        JLabel brand = new JLabel("[+]  THẺ BỆNH NHÂN SMART CARD");
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 15.5f));
        brand.setForeground(Color.WHITE);

        JLabel stageBadge = new JLabel("GĐ2 — AES-128 & RSA-2048 (Local Registry)");
        stageBadge.setOpaque(true);
        stageBadge.setBackground(new Color(30, 58, 138));
        stageBadge.setForeground(new Color(219, 234, 254));
        stageBadge.setFont(stageBadge.getFont().deriveFont(Font.BOLD, 11.5f));
        stageBadge.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));

        JLabel roleLabel = new JLabel("Vai trò:");
        roleLabel.setForeground(new Color(203, 213, 225));

        topBar.add(brand, "growx");
        topBar.add(stageBadge);
        topBar.add(roleLabel);
        topBar.add(roleCombo, "w 200!");

        JPanel statusBar = new JPanel(new MigLayout("insets 7 16 7 16, fillx", "[]8[]8[]8[][grow][]6[]6[]6[]"));
        statusBar.setBackground(new Color(248, 250, 252));
        statusBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(226, 232, 240)));

        stylePill(connPill, new Color(226, 232, 240), new Color(51, 65, 85));
        stylePill(authPill, new Color(226, 232, 240), new Color(51, 65, 85));
        stylePill(statePill, new Color(226, 232, 240), new Color(51, 65, 85));
        stylePill(pinPill, new Color(226, 232, 240), new Color(51, 65, 85));

        rawMemBtn.setToolTipText("Demo Simulator: xem bản mã AES-128-CBC trực tiếp trong EEPROM của thẻ");

        statusBar.add(connPill);
        statusBar.add(authPill);
        statusBar.add(statePill);
        statusBar.add(pinPill);
        statusBar.add(new JLabel(), "growx");
        statusBar.add(rawMemBtn);
        statusBar.add(verifyPinBtn);
        statusBar.add(reinsertBtn);
        statusBar.add(refreshBtn);

        JPanel simTrayBar = new JPanel(new MigLayout("insets 5 16 5 16, fillx", "[]8[320!, fill]12[grow]"));
        simTrayBar.setBackground(new Color(241, 245, 249));
        simTrayBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(226, 232, 240)));
        cardSlotLabel.setForeground(new Color(30, 41, 59));
        cardSlotLabel.setFont(cardSlotLabel.getFont().deriveFont(Font.BOLD, 12f));
        cardSlotCombo.setToolTipText("Chọn thẻ ảo đang cắm vào đầu đọc Simulator (có thể phát hành nhiều thẻ và đổi qua lại)");
        JLabel trayHint = new JLabel("Mẹo: Phát hành nhiều bệnh nhân — mỗi thẻ ảo được giữ lại trong khay này để đổi qua lại bất cứ lúc nào.");
        trayHint.setForeground(new Color(100, 116, 139));
        trayHint.setFont(trayHint.getFont().deriveFont(11.5f));
        simTrayBar.add(cardSlotLabel, "hidemode 3");
        simTrayBar.add(cardSlotCombo, "hidemode 3");
        simTrayBar.add(trayHint, "growx");

        JPanel bars = new JPanel(new BorderLayout());
        bars.add(statusBar, BorderLayout.NORTH);
        bars.add(simTrayBar, BorderLayout.SOUTH);

        wrapper.add(topBar, BorderLayout.NORTH);
        wrapper.add(bars, BorderLayout.SOUTH);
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
        cardRegistryPanel.setRole(role);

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
                addNav("Danh sách thẻ đã phát hành", PAGE_REGISTRY, false);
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
                addNav("Quản trị thẻ (Khóa/Mở/Thu hồi)", PAGE_ADMIN_CARD, false);
                addNav("Danh sách thẻ đã phát hành", PAGE_REGISTRY, false);
                addNav("Cài đặt kết nối & Demo", PAGE_SETTINGS, false);
                addNav("Tài khoản & Nhật ký (Mockup)", PAGE_MOCK_ADMIN, true);
                defaultPage = PAGE_ADMIN_CARD;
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
        if (PAGE_REGISTRY.equals(pageKey)) {
            cardRegistryPanel.reloadData();
        }
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean active = entry.getKey().equals(pageKey);
            JButton b = entry.getValue();
            b.setFont(b.getFont().deriveFont(active ? Font.BOLD : Font.PLAIN));
            b.setBackground(active ? new Color(219, 234, 254) : null);
        }
    }

    private void onVirtualCardSelected() {
        if (updatingCardSlotCombo) {
            return;
        }
        SimulatorTransport.CardSlotInfo selected = (SimulatorTransport.CardSlotInfo) cardSlotCombo.getSelectedItem();
        if (selected == null || selected.active()) {
            return;
        }
        cardSlotCombo.setEnabled(false);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.selectSimulatedCard(selected.index());
                return null;
            }

            @Override
            protected void done() {
                cardSlotCombo.setEnabled(true);
                refreshCardStatus();
            }
        }.execute();
    }

    private void connectAndSeedDemoOnStartup() {
        connPill.setText("Đang khởi tạo thẻ mẫu...");
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.connect();
                if (cardService.isSimulatorMode()) {
                    DemoSeeder.seedDemoCard(cardService, registry);
                }
                return null;
            }

            @Override
            protected void done() {
                refreshCardStatus();
            }
        }.execute();
    }

    private void openRawMemoryDialog() {
        Optional<SimulatorTransport.RawCardMemory> mem = cardService.inspectRawMemory();
        if (mem.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Tính năng xem bản mã thô chỉ khả dụng ở chế độ Simulator.",
                    "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new RawMemoryDialog(this, mem.get()).setVisible(true);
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
        refreshBtn.setEnabled(false);
        refreshBtn.setText("Đang đọc...");
        new SwingWorker<StatusSnapshot, Void>() {
            @Override
            protected StatusSnapshot doInBackground() {
                if (!cardService.isConnected()) {
                    return null;
                }
                CardStatus status = cardService.getStatus();
                CardAuthService.AuthResult auth = authService.authenticateConnectedCard();
                List<SimulatorTransport.CardSlotInfo> slots = cardService.listSimulatedCards();
                return new StatusSnapshot(status, auth, slots);
            }

            @Override
            protected void done() {
                refreshBtn.setText("Làm mới");
                refreshBtn.setEnabled(true);
                try {
                    StatusSnapshot snap = get();
                    if (snap == null) {
                        stylePill(connPill, new Color(254, 226, 226), new Color(185, 28, 28));
                        connPill.setText("● Chưa kết nối");
                        authPill.setText("RSA: —");
                        statePill.setText("Trạng thái: —");
                        pinPill.setText("PIN: —");
                        rawMemBtn.setVisible(false);
                        cardSlotLabel.setVisible(false);
                        cardSlotCombo.setVisible(false);
                        return;
                    }
                    CardStatus st = snap.status;
                    CardAuthService.AuthResult auth = snap.auth;
                    profilePanel.syncWithCardStatus(st, auth);
                    cardRegistryPanel.reloadData();

                    boolean simMode = cardService.isSimulatorMode();
                    cardSlotLabel.setVisible(simMode);
                    cardSlotCombo.setVisible(simMode);
                    if (simMode) {
                        updatingCardSlotCombo = true;
                        try {
                            cardSlotCombo.removeAllItems();
                            SimulatorTransport.CardSlotInfo activeItem = null;
                            for (SimulatorTransport.CardSlotInfo slot : snap.slots) {
                                cardSlotCombo.addItem(slot);
                                if (slot.active()) {
                                    activeItem = slot;
                                }
                            }
                            if (activeItem != null) {
                                cardSlotCombo.setSelectedItem(activeItem);
                            }
                        } finally {
                            updatingCardSlotCombo = false;
                        }
                    }

                    String mode = cardService.isSimulatorMode() ? "Simulator" : "PC/SC";
                    stylePill(connPill, new Color(220, 252, 231), new Color(22, 101, 52));
                    connPill.setText("● " + mode + " (v" + st.protocolVersion() + ")");
                    rawMemBtn.setVisible(cardService.isSimulatorMode());

                    // Huy hiệu xác thực RSA
                    authPill.setToolTipText(auth.message());
                    if (auth.isValid()) {
                        stylePill(authPill, new Color(22, 163, 74), Color.WHITE);
                        authPill.setText("[OK] Thẻ hợp lệ");
                    } else if (auth.state() == CardAuthService.AuthState.BLANK) {
                        stylePill(authPill, new Color(241, 245, 249), new Color(71, 85, 105));
                        authPill.setText("RSA: Chưa có khóa");
                    } else if (auth.state() == CardAuthService.AuthState.LOCKED) {
                        stylePill(authPill, new Color(254, 243, 199), new Color(146, 64, 14));
                        authPill.setText("RSA: Thẻ bị khóa");
                    } else {
                        stylePill(authPill, new Color(220, 38, 38), Color.WHITE);
                        authPill.setText("[!] Thẻ không xác thực được");
                    }

                    switch (st.state()) {
                        case BLANK -> {
                            stylePill(statePill, new Color(254, 243, 199), new Color(146, 64, 14));
                            statePill.setText("BLANK");
                        }
                        case ACTIVE -> {
                            stylePill(statePill, new Color(219, 234, 254), new Color(30, 64, 175));
                            statePill.setText("ACTIVE" + (st.hasPhoto() ? " · Có ảnh" : ""));
                        }
                        case LOCKED -> {
                            stylePill(statePill, new Color(254, 226, 226), new Color(185, 28, 28));
                            statePill.setText("LOCKED");
                        }
                    }

                    if (st.state() == CardState.BLANK) {
                        stylePill(pinPill, new Color(241, 245, 249), new Color(71, 85, 105));
                        pinPill.setText("PIN: Chưa đặt");
                        verifyPinBtn.setEnabled(false);
                    } else if (st.state() == CardState.LOCKED) {
                        stylePill(pinPill, new Color(254, 226, 226), new Color(185, 28, 28));
                        pinPill.setText("PIN: Đã khóa");
                        verifyPinBtn.setEnabled(true);
                    } else if (st.pinValidated()) {
                        stylePill(pinPill, new Color(220, 252, 231), new Color(22, 101, 52));
                        pinPill.setText("PIN: OK (" + st.pinTriesRemaining() + "/3)");
                        verifyPinBtn.setEnabled(false);
                    } else {
                        stylePill(pinPill, new Color(241, 245, 249), new Color(51, 65, 85));
                        pinPill.setText("PIN: Chưa nhập (" + st.pinTriesRemaining() + "/3)");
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

    private record StatusSnapshot(
            CardStatus status,
            CardAuthService.AuthResult auth,
            List<SimulatorTransport.CardSlotInfo> slots) {
    }
}
