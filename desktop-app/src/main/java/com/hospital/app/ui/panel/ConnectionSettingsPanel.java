package com.hospital.app.ui.panel;

import com.hospital.app.card.PcscTransport;
import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.DemoSeeder;
import com.hospital.app.service.LocalCardRegistry;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.dialog.RawMemoryDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.util.List;
import java.util.Optional;

public class ConnectionSettingsPanel extends JPanel {

    private final PatientCardService cardService;
    private final CardRegistry registry;
    private final Runnable onStatusChanged;

    private final JRadioButton simRadio = new JRadioButton("JCardSim Simulator (Mặc định — chạy thật AES + RSA)", true);
    private final JRadioButton pcscRadio = new JRadioButton("Đầu đọc thẻ vật lý PC/SC (Khung stub — khi có thẻ JCOP thật)");
    private final JLabel readersLabel = new JLabel("Đầu đọc PC/SC phát hiện: (chưa quét)");
    private final JLabel feedbackLabel = new JLabel(" ");

    public ConnectionSettingsPanel(PatientCardService cardService, CardRegistry registry, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.registry = registry;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, wrap 1", "[640!, fill]"));
        setOpaque(false);

        JLabel title = new JLabel("Cài đặt kết nối thẻ & Công cụ Demo Giai đoạn 2");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        add(title, "gapbottom 8");

        ButtonGroup group = new ButtonGroup();
        group.add(simRadio);
        group.add(pcscRadio);

        JPanel modeCard = new JPanel(new MigLayout("insets 18, wrap 1, fillx", "[grow]"));
        modeCard.setBackground(Color.WHITE);
        modeCard.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel modeTitle = new JLabel("Chọn nguồn kết nối thẻ");
        modeTitle.setFont(modeTitle.getFont().deriveFont(Font.BOLD, 14f));
        modeCard.add(modeTitle);
        modeCard.add(simRadio);
        modeCard.add(pcscRadio);
        readersLabel.setForeground(new Color(100, 116, 139));
        modeCard.add(readersLabel, "gaptop 4");

        if (registry instanceof LocalCardRegistry local) {
            JLabel regLabel = new JLabel("LocalCardRegistry JSON: " + local.getStoragePath());
            regLabel.setForeground(new Color(71, 85, 105));
            modeCard.add(regLabel, "gaptop 2");
        }

        JButton applyBtn = new JButton("Áp dụng kết nối");
        JButton scanBtn = new JButton("Quét đầu đọc PC/SC");
        JPanel row1 = new JPanel(new MigLayout("insets 6 0 0 0", "[]8[]"));
        row1.setOpaque(false);
        row1.add(applyBtn);
        row1.add(scanBtn);
        modeCard.add(row1);
        modeCard.add(feedbackLabel, "gaptop 6");
        add(modeCard, "gapbottom 12");

        JPanel simToolsCard = new JPanel(new MigLayout("insets 18, wrap 1, fillx", "[grow]"));
        simToolsCard.setBackground(Color.WHITE);
        simToolsCard.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel simTitle = new JLabel("Công cụ Demo Lần 2 trên Simulator");
        simTitle.setFont(simTitle.getFont().deriveFont(Font.BOLD, 14f));
        JLabel simDesc = new JLabel("Mô phỏng nhanh các tình huống demo: thẻ mẫu hợp lệ, thẻ giả (chưa đăng ký), thẻ trắng, rút/cắm thẻ và kiểm tra bản mã AES.");
        simDesc.setForeground(new Color(100, 116, 139));

        JButton seedDemoBtn = new JButton("Tạo thẻ mẫu hợp lệ (DemoSeeder)");
        JButton foreignBtn = new JButton("Lắp thẻ lạ / giả (Demo huy hiệu đỏ)");
        JButton blankBtn = new JButton("Lắp thẻ trắng mới (BLANK)");
        JButton reinsertBtn = new JButton("Rút & cắm lại thẻ (Xóa phiên PIN)");
        JButton rawMemBtn = new JButton("Xem bản mã AES trong bộ nhớ thẻ");

        seedDemoBtn.setBackground(new Color(22, 128, 61));
        seedDemoBtn.setForeground(Color.WHITE);
        foreignBtn.setBackground(new Color(185, 28, 28));
        foreignBtn.setForeground(Color.WHITE);

        JPanel row2 = new JPanel(new MigLayout("insets 6 0 0 0, wrap 2", "[grow, fill]8[grow, fill]"));
        row2.setOpaque(false);
        row2.add(seedDemoBtn, "h 32!");
        row2.add(foreignBtn, "h 32!");
        row2.add(blankBtn, "h 32!");
        row2.add(reinsertBtn, "h 32!");
        row2.add(rawMemBtn, "span 2, h 32!");

        simToolsCard.add(simTitle);
        simToolsCard.add(simDesc);
        simToolsCard.add(row2, "growx");
        add(simToolsCard);

        applyBtn.addActionListener(e -> applyMode());
        scanBtn.addActionListener(e -> scanPcscReaders());
        seedDemoBtn.addActionListener(e -> runDemoTask("Đang tạo thẻ mẫu có AES + RSA + ảnh...", () -> {
            long ms = DemoSeeder.seedDemoCard(cardService, registry);
            return "Đã tạo thẻ mẫu hợp lệ (" + DemoSeeder.DEMO_PATIENT_CODE + ", PIN: 123456, Admin: 999999, RSA: " + ms + " ms).";
        }));
        foreignBtn.addActionListener(e -> runDemoTask("Đang lắp thẻ lạ có cặp khóa RSA chưa đăng ký...", () -> {
            DemoSeeder.seedUnregisteredForeignCard(cardService);
            return "Đã lắp thẻ lạ (khóa RSA chưa đăng ký) — huy hiệu xác thực sẽ chuyển ĐỎ.";
        }));
        reinsertBtn.addActionListener(e -> runDemoTask("Đang rút & cắm lại thẻ...", () -> {
            cardService.reinsertSimulatedCard();
            return "Đã giả lập rút & cắm lại thẻ — phiên PIN và khóa DEK trên RAM đã được xóa.";
        }));
        blankBtn.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Lắp thẻ trắng mới sẽ bỏ thẻ mô phỏng hiện tại. Tiếp tục?",
                    "Xác nhận", JOptionPane.YES_NO_OPTION);
            if (ok == JOptionPane.YES_OPTION) {
                runDemoTask("Đang lắp thẻ trắng mới...", () -> {
                    cardService.resetSimulatedBlankCard();
                    return "Đã lắp thẻ trắng (BLANK) mới trên Simulator.";
                });
            }
        });
        rawMemBtn.addActionListener(e -> openRawMemoryDialog());
    }

    private void openRawMemoryDialog() {
        Optional<SimulatorTransport.RawCardMemory> mem = cardService.inspectRawMemory();
        if (mem.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Chỉ hỗ trợ xem bản mã bộ nhớ ở chế độ JCardSim Simulator.",
                    "Không hỗ trợ", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new RawMemoryDialog(SwingUtilities.getWindowAncestor(this), mem.get()).setVisible(true);
    }

    private void runDemoTask(String progressMsg, TaskWithMessage task) {
        feedbackLabel.setText(progressMsg);
        feedbackLabel.setForeground(new Color(37, 99, 235));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return task.run();
            }

            @Override
            protected void done() {
                try {
                    feedbackLabel.setText(get());
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    feedbackLabel.setText(cause.getMessage());
                    feedbackLabel.setForeground(new Color(185, 28, 28));
                }
            }
        }.execute();
    }

    private void applyMode() {
        boolean useSim = simRadio.isSelected();
        feedbackLabel.setText("Đang chuyển chế độ kết nối...");
        feedbackLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                if (useSim) {
                    if (!cardService.isSimulatorMode()) {
                        cardService.switchTransport(new SimulatorTransport());
                    }
                    cardService.connect();
                } else {
                    new PcscTransport().connect();
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    feedbackLabel.setText("Đã kết nối thành công tới JCardSim Simulator.");
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    feedbackLabel.setText(cause.getMessage());
                    feedbackLabel.setForeground(new Color(185, 28, 28));
                    simRadio.setSelected(true);
                }
            }
        }.execute();
    }

    private void scanPcscReaders() {
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() {
                return new PcscTransport().listReaders();
            }

            @Override
            protected void done() {
                try {
                    List<String> list = get();
                    if (list.isEmpty()) {
                        readersLabel.setText("Đầu đọc PC/SC phát hiện: Không tìm thấy đầu đọc nào.");
                    } else {
                        readersLabel.setText("Đầu đọc PC/SC phát hiện: " + String.join(", ", list));
                    }
                } catch (Exception ex) {
                    readersLabel.setText("Không thể quét đầu đọc PC/SC.");
                }
            }
        }.execute();
    }

    @FunctionalInterface
    private interface TaskWithMessage {
        String run();
    }
}
