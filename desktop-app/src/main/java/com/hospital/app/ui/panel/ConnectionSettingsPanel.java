package com.hospital.app.ui.panel;

import com.hospital.app.card.PcscTransport;
import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.service.PatientCardService;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.util.List;

public class ConnectionSettingsPanel extends JPanel {

    private final PatientCardService cardService;
    private final Runnable onStatusChanged;

    private final JRadioButton simRadio = new JRadioButton("JCardSim Simulator (Mặc định GĐ1 — chạy thật)", true);
    private final JRadioButton pcscRadio = new JRadioButton("Đầu đọc thẻ vật lý PC/SC (Khung stub — hoàn thiện khi có thẻ thật)");
    private final JLabel readersLabel = new JLabel("Đầu đọc PC/SC phát hiện: (chưa quét)");
    private final JLabel feedbackLabel = new JLabel(" ");

    public ConnectionSettingsPanel(PatientCardService cardService, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, wrap 1", "[560!, fill]"));
        setOpaque(false);

        JLabel title = new JLabel("Cài đặt kết nối thẻ Smart Card");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        add(title, "gapbottom 8");

        ButtonGroup group = new ButtonGroup();
        group.add(simRadio);
        group.add(pcscRadio);

        JPanel modeCard = new JPanel(new MigLayout("insets 18, wrap 1, fillx", "[grow]"));
        modeCard.setBackground(Color.WHITE);
        modeCard.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        JLabel modeTitle = new JLabel("Chọn nguồn kết nối");
        modeTitle.setFont(modeTitle.getFont().deriveFont(Font.BOLD, 14f));
        modeCard.add(modeTitle);
        modeCard.add(simRadio);
        modeCard.add(pcscRadio);
        readersLabel.setForeground(new Color(100, 116, 139));
        modeCard.add(readersLabel, "gaptop 4");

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

        JLabel simTitle = new JLabel("Công cụ hỗ trợ Demo trên Simulator");
        simTitle.setFont(simTitle.getFont().deriveFont(Font.BOLD, 14f));
        JLabel simDesc = new JLabel("Dùng để mô phỏng rút/cắm thẻ (xóa phiên PIN) hoặc lắp một thẻ trắng BLANK mới.");
        simDesc.setForeground(new Color(100, 116, 139));

        JButton reinsertBtn = new JButton("Rút & cắm lại thẻ (Xóa phiên PIN)");
        JButton blankBtn = new JButton("Lắp thẻ trắng mới (BLANK)");
        JPanel row2 = new JPanel(new MigLayout("insets 6 0 0 0", "[]8[]"));
        row2.setOpaque(false);
        row2.add(reinsertBtn);
        row2.add(blankBtn);

        simToolsCard.add(simTitle);
        simToolsCard.add(simDesc);
        simToolsCard.add(row2);
        add(simToolsCard);

        applyBtn.addActionListener(e -> applyMode());
        scanBtn.addActionListener(e -> scanPcscReaders());
        reinsertBtn.addActionListener(e -> runSimAction(false));
        blankBtn.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Tạo thẻ trắng mới sẽ xóa toàn bộ dữ liệu trên thẻ mô phỏng hiện tại. Tiếp tục?",
                    "Xác nhận", JOptionPane.YES_NO_OPTION);
            if (ok == JOptionPane.YES_OPTION) {
                runSimAction(true);
            }
        });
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
                    PcscTransport pcsc = new PcscTransport();
                    pcsc.connect();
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

    private void runSimAction(boolean freshBlank) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                if (freshBlank) {
                    cardService.resetSimulatedBlankCard();
                } else {
                    cardService.reinsertSimulatedCard();
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    feedbackLabel.setText(freshBlank
                            ? "Đã lắp thẻ trắng (BLANK) mới trên Simulator."
                            : "Đã giả lập rút & cắm lại thẻ — phiên PIN đã được đặt lại.");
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
}
