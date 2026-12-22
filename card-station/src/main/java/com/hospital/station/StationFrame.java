package com.hospital.station;

import com.hospital.contract.StationApi.Command;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/** Màn hình quầy: hỏi máy chủ mỗi giây, có lệnh thì hiện lên cho bệnh nhân xác nhận. */
public final class StationFrame extends JFrame {
    private final HostTransport reader;
    private final PatientCard card;
    private final ServerApi api;
    private final StationFlow flow;

    private final JLabel title = new JLabel("Mời cắm thẻ", SwingConstants.CENTER);
    private final JLabel detail = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel cardInfo = new JLabel("Chưa cắm thẻ", SwingConstants.CENTER);
    private final JButton confirm = Ui.button("Xác nhận", true);
    private final JButton cancel = Ui.button("Không đồng ý", false);
    private final JComboBox<Integer> box = new JComboBox<>();
    private Command current;
    private boolean busy;
    private boolean inserted;         // đầu đọc đang có thẻ
    private long tried = -1;          // lệnh đã tự làm, không làm lại tới khi cắm thẻ lại
    private boolean remoteRunning;    // đang chờ bệnh nhân nhập PIN trên web
    private volatile boolean stopRemote;
    private boolean refuseRequested;

    public StationFrame(HostTransport reader, ServerApi api) {
        super("Phần mềm đọc thẻ");
        this.reader = reader;
        this.card = new PatientCard(new LoggingTransport(reader));
        this.api = api;
        this.flow = new StationFlow(card, api);

        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        detail.setFont(detail.getFont().deriveFont(Font.PLAIN, 15f));
        title.setForeground(Ui.INK);
        detail.setForeground(Ui.MUTED);
        cardInfo.setOpaque(true);
        cardInfo.setBackground(Ui.SOFT);
        cardInfo.setForeground(Ui.INK);
        cardInfo.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Ui.LINE),
                BorderFactory.createEmptyBorder(12, 16, 12, 16)));

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Ui.INK);
        header.setBorder(BorderFactory.createEmptyBorder(14, 20, 14, 20));
        JLabel brand = new JLabel("SMARTCARD");
        brand.setForeground(Color.WHITE);
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 18f));
        JLabel stationLabel = new JLabel("TRẠM ĐỌC THẺ BỆNH NHÂN");
        stationLabel.setForeground(new Color(0xBFE5E3));
        stationLabel.setFont(stationLabel.getFont().deriveFont(Font.PLAIN, 13f));
        header.add(brand, BorderLayout.WEST);
        header.add(stationLabel, BorderLayout.EAST);

        JPanel operation = new JPanel(new GridLayout(0, 1, 0, 8));
        operation.setBackground(Color.WHITE);
        operation.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Ui.LINE),
                BorderFactory.createEmptyBorder(20, 22, 20, 22)));
        JLabel operationLabel = new JLabel("TÁC VỤ ĐANG CHỜ");
        operationLabel.setForeground(Ui.MUTED);
        operationLabel.setFont(operationLabel.getFont().deriveFont(Font.BOLD, 12f));
        operation.add(operationLabel);
        operation.add(title);
        operation.add(detail);

        JButton view = Ui.button("Xem thẻ của tôi", false);
        JButton pin = Ui.button("Đổi PIN", false);
        confirm.addActionListener(e -> {
            if (remoteRunning) {
                stopRemote = true; // bệnh nhân không dùng web, nhập PIN tại đây
            } else if (current != null) {
                doCommand(current);
            }
        });
        cancel.addActionListener(e -> {
            if (remoteRunning) {
                refuseRequested = true;
                stopRemote = true;
            } else if (current != null) {
                refuse(current);
            }
        });
        view.addActionListener(e -> viewCard());
        pin.addActionListener(e -> changePin(false));
        JPanel actions = new JPanel(new GridLayout(2, 2, 8, 8));
        actions.setBackground(Color.WHITE);
        actions.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(Ui.LINE), "Thao tác tại trạm"));
        for (JButton b : new JButton[]{confirm, cancel, view, pin}) {
            actions.add(b);
        }

        // Hàng dưới giả lập đầu đọc: thẻ thật thì bỏ cả hàng này
        JButton insert = Ui.button("Cắm thẻ", false);
        JButton eject = Ui.button("Rút thẻ", false);
        JButton blank = Ui.button("Thẻ trắng mới", false);
        insert.addActionListener(e -> {
            if (box.getSelectedItem() != null) {
                work(() -> reader.insert((Integer) box.getSelectedItem()), ok -> {
                    inserted = ok;
                    tried = -1; // thẻ mới cắm thì thử lại lệnh đang chờ
                    showCard();
                });
            }
        });
        eject.addActionListener(e -> work(() -> {
            reader.eject();
            return null;
        }, x -> {
            inserted = false;
            cardInfo.setText("Chưa cắm thẻ");
        }));
        blank.addActionListener(e -> work(reader::newBlankCard, this::fillBox));
        JButton dump = Ui.button("Xem bộ nhớ", false);
        dump.addActionListener(e -> work(reader::dump, b -> say(b.length == 0 ? "Chưa cắm thẻ"
                : HexFormat.ofDelimiter(" ").formatHex(b).replaceAll("(.{96})", "$1\n"))));
        JPanel fake = new JPanel();
        fake.setBackground(Ui.SOFT);
        fake.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Ui.LINE),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        fake.add(new JLabel("Thẻ số"));
        fake.add(box);
        for (JButton b : new JButton[]{insert, eject, blank, dump}) {
            fake.add(b);
        }

        JPanel cardPanel = new JPanel(new BorderLayout(0, 14));
        cardPanel.setBackground(Color.WHITE);
        JLabel cardLabel = new JLabel("TRẠNG THÁI THẺ");
        cardLabel.setForeground(Ui.MUTED);
        cardLabel.setFont(cardLabel.getFont().deriveFont(Font.BOLD, 12f));
        cardPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Ui.LINE),
                BorderFactory.createEmptyBorder(20, 22, 20, 22)));
        cardPanel.add(cardLabel, BorderLayout.NORTH);
        cardPanel.add(cardInfo, BorderLayout.CENTER);

        JPanel center = new JPanel(new GridLayout(1, 2, 16, 0));
        center.setBackground(Color.WHITE);
        center.setBorder(BorderFactory.createEmptyBorder(18, 20, 14, 20));
        center.add(cardPanel);
        JPanel right = new JPanel(new BorderLayout(0, 14));
        right.setBackground(Color.WHITE);
        right.add(operation, BorderLayout.CENTER);
        right.add(actions, BorderLayout.SOUTH);
        center.add(right);

        JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.setBackground(Ui.SOFT);
        footer.setBorder(BorderFactory.createEmptyBorder(0, 20, 16, 20));
        JLabel simulator = new JLabel("MÔ PHỎNG ĐẦU ĐỌC");
        simulator.setForeground(Ui.MUTED);
        simulator.setFont(simulator.getFont().deriveFont(Font.BOLD, 12f));
        footer.add(simulator, BorderLayout.WEST);
        footer.add(fake, BorderLayout.CENTER);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(header, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
        setMinimumSize(new Dimension(900, 560));
        setSize(980, 620);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        show(null);
        fillBox(reader.cardCount() - 1);
        new Timer(1000, e -> poll()).start();
    }

    // ---------- Lệnh từ máy chủ ----------

    private void poll() {
        if (busy) {
            return; // đang làm lệnh thì không thay màn hình
        }
        new SwingWorker<Command, Void>() {
            @Override
            protected Command doInBackground() {
                return api.next();
            }

            @Override
            protected void done() {
                if (busy) {
                    return;
                }
                try {
                    show(get());
                    // Nhân viên đã bấm trên web nên trạm tự làm, không cần ai bấm ở đây
                    if (current != null && inserted && current.id() != tried) {
                        tried = current.id();
                        auto(current);
                    }
                } catch (InterruptedException | ExecutionException e) {
                    show(null);
                    detail.setText("Mất kết nối máy chủ, vẫn xem được hồ sơ trong thẻ");
                }
            }
        }.execute();
    }

    private void show(Command c) {
        current = c;
        confirm.setEnabled(c != null);
        cancel.setEnabled(c != null);
        if (c == null) {
            title.setText("Mời cắm thẻ");
            detail.setText(" ");
            return;
        }
        title.setText(switch (c.kind()) {
            case ISSUE -> "Cấp thẻ mới";
            case CHECK_IN -> "Tiếp nhận khám";
            case TOPUP -> "Nạp tiền " + money(c.amount());
            case PAY -> "Thanh toán " + money(c.amount());
            case REFUND -> "Hoàn tiền " + money(c.amount());
            case TRANSFER -> "Nhận số dư thẻ cũ " + money(c.amount());
            case RESET_PIN -> "Đặt lại PIN";
            case VIEW -> "Bệnh nhân đọc hồ sơ trong thẻ";
            case CHANGE_PIN -> "Bệnh nhân đổi PIN";
        });
        detail.setText((c.patientName() == null ? "" : c.patientName())
                + (c.code() == null ? "" : "  ·  " + c.code()));
    }

    private void auto(Command c) {
        if (c.kind().webPin()) {
            startRemote(c);
        } else {
            doCommand(c);
        }
    }

    /** Chờ PIN từ web bệnh nhân. Trong lúc chờ, bấm Xác nhận là chuyển sang nhập PIN tại quầy. */
    private void startRemote(Command c) {
        busy = true;
        remoteRunning = true;
        stopRemote = false;
        refuseRequested = false;
        detail.setText("<html><center>" + (c.patientName() == null ? "" : c.patientName())
                + "<br>Chờ bệnh nhân nhập PIN trên web. Không dùng web thì bấm Xác nhận để nhập tại đây</center></html>");
        new SwingWorker<StationFlow.Remote, Void>() {
            @Override
            protected StationFlow.Remote doInBackground() throws Exception {
                return flow.remote(c, () -> stopRemote);
            }

            @Override
            protected void done() {
                busy = false;
                remoteRunning = false;
                try {
                    StationFlow.Remote r = get();
                    if (r == null) {
                        if (refuseRequested) {
                            refuse(c);
                        } else {
                            doCommand(c);
                        }
                        return;
                    }
                    say(r.tx() != null ? "Bệnh nhân đã xác nhận trên web. Số dư còn " + money(r.tx().balance())
                            : r.view() != null ? "Bệnh nhân đã đọc hồ sơ trong thẻ trên web"
                            : "Bệnh nhân đã đổi PIN trên web");
                    show(null);
                    showCard();
                } catch (ExecutionException e) {
                    // Thẻ cấp trước bản này hoặc mạng lỗi: lệnh vẫn còn, nhân viên có thể cho nhập tại quầy
                    say(e.getCause().getMessage() + (e.getCause() instanceof HttpServerApi.Rejected
                            ? ". Bấm Xác nhận để nhập PIN tại quầy" : ""));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void doCommand(Command c) {
        switch (c.kind()) {
            case ISSUE -> work(() -> flow.issue(c), code -> {
                say("Đã cấp thẻ " + code + ". Mời bệnh nhân đổi PIN mặc định 123456.");
                changePin(true);
            });
            case CHECK_IN -> work(() -> run(() -> flow.checkIn(c)), x -> say("Thẻ hợp lệ, mời chờ nhân viên."));
            case RESET_PIN -> work(() -> run(() -> flow.resetPin(c)), x -> {
                say("PIN đã về 123456. Mời bệnh nhân đặt PIN mới.");
                changePin(true);
            });
            case VIEW -> {
                viewCard();
                work(() -> run(() -> api.fail(c.id(), "Bệnh nhân xem tại quầy")), x -> show(null));
            }
            case CHANGE_PIN -> {
                changePin(false);
                work(() -> run(() -> api.fail(c.id(), "Bệnh nhân đổi PIN tại quầy")), x -> show(null));
            }
            default -> {
                String pin = askPin("Nhập PIN để xác nhận " + title.getText().toLowerCase());
                if (pin != null) {
                    work(() -> flow.money(c, pin), tx -> say("Xong. Số dư còn " + money(tx.balance())));
                }
            }
        }
    }

    private void refuse(Command c) {
        work(() -> run(() -> api.fail(c.id(), "Bệnh nhân không đồng ý")), x -> show(null));
    }

    // ---------- Việc không cần lệnh ----------

    private void viewCard() {
        String pin = askPin("Nhập PIN để xem thẻ");
        if (pin == null) {
            return;
        }
        work(() -> {
            try {
                return flow.view(pin, true);
            } catch (HttpServerApi.Offline e) {
                return flow.view(pin, false);
            }
        }, v -> JOptionPane.showMessageDialog(this, Ui.profile(v.profile(), v.balance()),
                "Hồ sơ trong thẻ", JOptionPane.PLAIN_MESSAGE));
    }

    /** mustChange: thẻ vừa cấp hoặc vừa đặt lại PIN, chưa đổi xong thì thẻ chưa dùng được. */
    private void changePin(boolean mustChange) {
        if (PinChangeDialog.open(this, flow, mustChange)) {
            say("Đã đổi PIN. Từ giờ dùng PIN mới.");
        }
        showCard();
    }

    // ---------- Tiện ích ----------

    /** Mọi việc với thẻ và mạng chạy ở luồng nền, nếu không cửa sổ sẽ đứng hình. */
    private <T> void work(Callable<T> job, Consumer<T> done) {
        busy = true;
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return job.call();
            }

            @Override
            protected void done() {
                busy = false;
                try {
                    done.accept(get());
                } catch (ExecutionException e) {
                    say(e.getCause().getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private static Void run(Runnable r) {
        r.run();
        return null;
    }

    private void showCard() {
        work(card::status, s -> cardInfo.setText(switch (s.state()) {
            case PatientCard.Status.BLANK, PatientCard.Status.PERSO -> "Thẻ trắng";
            case PatientCard.Status.MUST_CHANGE -> s.cardCode() + ", chưa đổi PIN mặc định";
            case PatientCard.Status.TERMINATED -> "Thẻ đã hủy";
            default -> s.cardCode() + (s.pinTries() == 0 ? ", đã khóa vì sai PIN 3 lần, cần admin Đặt lại PIN" : ", hoạt động");
        }));
    }

    private void fillBox(int last) {
        box.removeAllItems();
        for (int i = 0; i <= last; i++) {
            box.addItem(i);
        }
        if (last >= 0) {
            box.setSelectedItem(last);
        }
    }

    private String askPin(String label) {
        JPasswordField field = new JPasswordField(6);
        Ui.onlyDigits(field, 6);
        int ok = JOptionPane.showConfirmDialog(this, field, label, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        char[] typed = field.getPassword();
        String pin = new String(typed);
        Arrays.fill(typed, '0');
        if (ok != JOptionPane.OK_OPTION) {
            return null;
        }
        if (!pin.matches("\\d{6}")) {
            say("PIN gồm đúng 6 số");
            return null;
        }
        return pin;
    }

    private void say(String text) {
        JOptionPane.showMessageDialog(this, text);
    }

    static String money(int thousand) {
        return NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(thousand * 1000L) + " đ";
    }

    public static void main(String[] args) throws Exception {
        String server = System.getenv().getOrDefault("SERVER_URL", "http://127.0.0.1:8080");
        String key = System.getenv("STATION_KEY");
        if (key == null) {
            System.err.println("Chưa đặt biến môi trường STATION_KEY");
            return;
        }
        Ui.setup();
        HostTransport reader;
        try {
            reader = new HostTransport(9025);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(null, "Chưa thấy đầu đọc thẻ. Hãy chạy card-host trước.");
            return;
        }
        SwingUtilities.invokeLater(() -> new StationFrame(reader, new HttpServerApi(server, key)).setVisible(true));
    }
}
