package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.model.BloodType;
import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.DemoSeeder;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.component.AvatarPanel;
import com.hospital.app.ui.dialog.ProgressDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class IssueCardPanel extends JPanel {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final PatientCardService cardService;
    private final CardRegistry registry;
    private final Runnable onStatusChanged;

    private final AvatarPanel avatarPanel = new AvatarPanel();
    private final JTextField codeField = new JTextField();
    private final JTextField nameField = new JTextField();
    private final JTextField dobField = new JTextField();
    private final JComboBox<Gender> genderBox = new JComboBox<>(Gender.values());
    private final JComboBox<BloodType> bloodBox = new JComboBox<>(BloodType.values());
    private final JTextField insuranceField = new JTextField();
    private final JTextField phoneField = new JTextField();
    private final JTextField allergiesField = new JTextField();
    private final JTextField chronicField = new JTextField();
    private final JTextField addressField = new JTextField();
    private final JCheckBox allowDoctorCheck = new JCheckBox("Cho phép bác sĩ xem hồ sơ y tế trên thẻ", true);
    private final JCheckBox allowCrossCheck = new JCheckBox("Cho phép xem lịch sử khám liên viện", true);

    private final JPasswordField adminPinField = new JPasswordField(DemoSeeder.DEMO_ADMIN_PIN);
    private final JPasswordField userPinField = new JPasswordField();
    private final JPasswordField confirmUserPinField = new JPasswordField();

    private final JButton blankCardBtn = new JButton("Lắp thẻ trắng (BLANK)");
    private final JButton fillSampleBtn = new JButton("Điền dữ liệu mẫu");
    private final JButton issueBtn = new JButton("Phát hành thẻ (AES + RSA)");
    private final JLabel feedbackLabel = new JLabel(" ");

    public IssueCardPanel(PatientCardService cardService, CardRegistry registry, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.registry = registry;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, fill", "[grow]", "[][grow]"));
        setOpaque(false);

        JLabel header = new JLabel("Phát hành thẻ bệnh nhân mới (GĐ2: AES-128 & RSA-2048)");
        header.setFont(header.getFont().deriveFont(Font.BOLD, 18f));
        JLabel sub = new JLabel("Thiết lập PIN, sinh cặp khóa RSA-2048 trên thẻ, đăng ký khóa công khai và ghi hồ sơ + ảnh mã hóa AES-128-CBC.");
        sub.setForeground(new Color(100, 116, 139));

        JPanel headPanel = new JPanel(new MigLayout("insets 0, fillx", "[grow][]6[]6[]"));
        headPanel.setOpaque(false);
        JPanel titleCol = new JPanel(new MigLayout("insets 0, wrap 1", "[grow]"));
        titleCol.setOpaque(false);
        titleCol.add(header);
        titleCol.add(sub);

        issueBtn.setBackground(new Color(15, 98, 254));
        issueBtn.setForeground(Color.WHITE);
        issueBtn.setFont(issueBtn.getFont().deriveFont(Font.BOLD, 13f));
        blankCardBtn.setToolTipText("Lắp một thẻ trắng (BLANK) mới trên Simulator trước khi phát hành");
        blankCardBtn.setVisible(cardService.isSimulatorMode());

        headPanel.add(titleCol, "growx");
        headPanel.add(blankCardBtn, "aligny center, hidemode 3");
        headPanel.add(fillSampleBtn, "aligny center");
        headPanel.add(issueBtn, "aligny center, h 34!");
        add(headPanel, "growx, wrap, gapbottom 8");

        JPanel card = new JPanel(new MigLayout(
                "insets 18, fillx",
                "[160!][right]8[grow, fill, 100::]14[right]8[grow, fill, 100::]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        dobField.putClientProperty("JTextField.placeholderText", "dd/MM/yyyy (VD: 20/05/1998)");
        codeField.putClientProperty("JTextField.placeholderText", "BN-2026-000123");
        allergiesField.putClientProperty("JTextField.placeholderText", "Các mục cách nhau dấu phẩy");

        card.add(avatarPanel, "spany 7, aligny top, gapright 10");

        card.add(new JLabel("Mã bệnh nhân (*):"));
        card.add(codeField);
        card.add(new JLabel("Họ và tên (*):"));
        card.add(nameField, "wrap");

        card.add(new JLabel("Ngày sinh:"));
        card.add(dobField);
        card.add(new JLabel("Giới tính:"));
        card.add(genderBox, "wrap");

        card.add(new JLabel("Nhóm máu:"));
        card.add(bloodBox);
        card.add(new JLabel("Số BHYT:"));
        card.add(insuranceField, "wrap");

        card.add(new JLabel("Số điện thoại:"));
        card.add(phoneField);
        card.add(new JLabel("Dị ứng:"));
        card.add(allergiesField, "wrap");

        card.add(new JLabel("Bệnh mãn tính:"));
        card.add(chronicField, "span 3, wrap");

        card.add(new JLabel("Địa chỉ:"));
        card.add(addressField, "span 3, wrap");

        JPanel consentRow = new JPanel(new MigLayout("insets 2 0 2 0", "[]16[]"));
        consentRow.setOpaque(false);
        consentRow.add(allowDoctorCheck);
        consentRow.add(allowCrossCheck);
        card.add(new JLabel("Quyền truy cập:"));
        card.add(consentRow, "span 3, wrap, gapbottom 10");

        JLabel pinHeader = new JLabel("Thiết lập mã PIN (4–8 chữ số)");
        pinHeader.setFont(pinHeader.getFont().deriveFont(Font.BOLD, 13.5f));
        card.add(pinHeader, "span 5, gaptop 6, wrap");

        card.add(new JLabel("PIN Admin (*):"), "skip 1");
        card.add(adminPinField);
        card.add(new JLabel("PIN bệnh nhân (*):"));
        card.add(userPinField, "wrap");

        card.add(new JLabel("Xác nhận PIN BN (*):"), "skip 3");
        card.add(confirmUserPinField, "wrap, gapbottom 10");

        card.add(feedbackLabel, "span 5, growx, wmin 0, wrap");

        add(card, "growx, aligny top");

        blankCardBtn.addActionListener(e -> insertBlankCard());
        fillSampleBtn.addActionListener(e -> fillSampleData());
        issueBtn.addActionListener(e -> performIssue());
    }

    private void insertBlankCard() {
        blankCardBtn.setEnabled(false);
        feedbackLabel.setText("Đang lắp thẻ trắng (BLANK) mới trên Simulator...");
        feedbackLabel.setForeground(new Color(37, 99, 235));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.resetSimulatedBlankCard();
                return null;
            }

            @Override
            protected void done() {
                blankCardBtn.setEnabled(true);
                try {
                    get();
                    clearForm();
                    feedbackLabel.setText("Đã lắp thẻ trắng (BLANK) mới! Bạn có thể nhập hồ sơ mới và bấm \"Phát hành thẻ (AES + RSA)\".");
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    showError("Không thể lắp thẻ trắng: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void clearForm() {
        codeField.setText("");
        nameField.setText("");
        dobField.setText("");
        genderBox.setSelectedItem(Gender.MALE);
        bloodBox.setSelectedItem(BloodType.UNKNOWN);
        insuranceField.setText("");
        phoneField.setText("");
        allergiesField.setText("");
        chronicField.setText("");
        addressField.setText("");
        allowDoctorCheck.setSelected(true);
        allowCrossCheck.setSelected(true);
        avatarPanel.clear();
        adminPinField.setText(DemoSeeder.DEMO_ADMIN_PIN);
        userPinField.setText("");
        confirmUserPinField.setText("");
    }

    private void fillSampleData() {
        PatientProfile s = DemoSeeder.createSampleProfile();
        codeField.setText(s.getPatientCode());
        nameField.setText(s.getFullName());
        dobField.setText(s.getBirthDate().format(DATE_FMT));
        genderBox.setSelectedItem(s.getGender());
        bloodBox.setSelectedItem(s.getBloodType());
        insuranceField.setText(s.getInsuranceNumber());
        phoneField.setText(s.getPhone());
        allergiesField.setText(s.getAllergies());
        chronicField.setText(s.getChronicConditions());
        addressField.setText(s.getAddress());
        avatarPanel.setPhotoBytes(DemoSeeder.createSampleAvatarJpeg());
        adminPinField.setText(DemoSeeder.DEMO_ADMIN_PIN);
        userPinField.setText(DemoSeeder.DEMO_USER_PIN);
        confirmUserPinField.setText(DemoSeeder.DEMO_USER_PIN);
        feedbackLabel.setText("Đã điền hồ sơ + ảnh mẫu (PIN Admin: 999999, PIN BN: 123456). Nhấn \"Phát hành thẻ\" khi thẻ đang BLANK.");
        feedbackLabel.setForeground(new Color(37, 99, 235));
    }

    private void performIssue() {
        String code = codeField.getText().trim();
        String name = nameField.getText().trim();
        String adminPin = new String(adminPinField.getPassword()).trim();
        String userPin = new String(userPinField.getPassword()).trim();
        String confirmPin = new String(confirmUserPinField.getPassword()).trim();

        if (code.isEmpty() || name.isEmpty()) {
            showError("Vui lòng nhập đầy đủ Mã bệnh nhân và Họ tên.");
            return;
        }
        if (!isValidPin(adminPin) || !isValidPin(userPin)) {
            showError("PIN Admin và PIN bệnh nhân phải gồm từ 4 đến 8 chữ số.");
            return;
        }
        if (!userPin.equals(confirmPin)) {
            showError("Xác nhận PIN bệnh nhân không khớp.");
            return;
        }

        LocalDate dob = null;
        String dobText = dobField.getText().trim();
        if (!dobText.isEmpty()) {
            try {
                dob = LocalDate.parse(dobText, DATE_FMT);
            } catch (DateTimeParseException ex) {
                showError("Ngày sinh không đúng định dạng dd/MM/yyyy.");
                return;
            }
        }

        PatientProfile profile = new PatientProfile();
        profile.setPatientCode(code);
        profile.setFullName(name);
        profile.setBirthDate(dob);
        profile.setGender((Gender) genderBox.getSelectedItem());
        profile.setBloodType((BloodType) bloodBox.getSelectedItem());
        profile.setInsuranceNumber(insuranceField.getText());
        profile.setPhone(phoneField.getText());
        profile.setAllergies(allergiesField.getText());
        profile.setChronicConditions(chronicField.getText());
        profile.setAddress(addressField.getText());
        profile.setAllowDoctorView(allowDoctorCheck.isSelected());
        profile.setAllowCrossHospital(allowCrossCheck.isSelected());

        byte[] photo = avatarPanel.getPhotoBytes();

        issueBtn.setEnabled(false);
        feedbackLabel.setText("Đang kiểm tra trạng thái thẻ...");
        feedbackLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<CardStatus, Void>() {
            @Override
            protected CardStatus doInBackground() {
                return cardService.getStatus();
            }

            @Override
            protected void done() {
                try {
                    CardStatus status = get();
                    boolean resetToBlankFirst = false;
                    if (status.state() != CardState.BLANK) {
                        if (cardService.isSimulatorMode()) {
                            int choice = JOptionPane.showConfirmDialog(
                                    IssueCardPanel.this,
                                    "Thẻ đang cắm trên Simulator đã được phát hành (trạng thái " + status.state().name() + ").\n"
                                            + "Theo hợp đồng thẻ (SW 6985), chỉ có thể phát hành lên thẻ trắng (BLANK).\n\n"
                                            + "Bạn có muốn tự động lắp một thẻ trắng (BLANK) mới và phát hành hồ sơ này ngay không?",
                                    "Thẻ hiện tại không phải thẻ trắng",
                                    JOptionPane.YES_NO_OPTION,
                                    JOptionPane.QUESTION_MESSAGE);
                            if (choice != JOptionPane.YES_OPTION) {
                                issueBtn.setEnabled(true);
                                showError("Đã hủy. Hãy bấm \"Lắp thẻ trắng (BLANK)\" hoặc dùng Admin thu hồi (WIPE) trước khi phát hành.");
                                return;
                            }
                            resetToBlankFirst = true;
                        } else {
                            issueBtn.setEnabled(true);
                            showError("Thẻ hiện tại đang ở trạng thái " + status.state().name()
                                    + ". Vui lòng lắp thẻ trắng (BLANK) hoặc dùng Admin thu hồi (WIPE) trước khi phát hành.");
                            return;
                        }
                    }
                    executeIssueWorker(adminPin, userPin, profile, photo, resetToBlankFirst);
                } catch (Exception ex) {
                    issueBtn.setEnabled(true);
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    showError("Không đọc được trạng thái thẻ: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void executeIssueWorker(
            String adminPin,
            String userPin,
            PatientProfile profile,
            byte[] photo,
            boolean resetToBlankFirst) {
        ProgressDialog progress = new ProgressDialog(
                SwingUtilities.getWindowAncestor(this),
                "Đang phát hành thẻ Smart Card",
                "Đang khởi tạo thẻ và sinh cặp khóa RSA-2048...");

        SwingWorker<Long, Void> worker = new SwingWorker<>() {
            @Override
            protected Long doInBackground() {
                if (resetToBlankFirst) {
                    progress.updateMessage("Đang lắp thẻ trắng (BLANK) mới trên Simulator...");
                    cardService.resetSimulatedBlankCard();
                }
                return cardService.issueCardWithRsa(
                        adminPin, userPin, profile, photo, registry, progress::updateMessage);
            }

            @Override
            protected void done() {
                progress.dispose();
                issueBtn.setEnabled(true);
                try {
                    long genMs = get();
                    String msg = "Phát hành thẻ thành công! Sinh khóa RSA-2048 mất " + genMs
                            + " ms; hồ sơ" + (photo != null ? " và ảnh đại diện" : "") + " đã được mã hóa AES-128-CBC trên thẻ.";
                    clearForm();
                    feedbackLabel.setText(msg);
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                    JOptionPane.showMessageDialog(IssueCardPanel.this, msg, "Thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    String msg = (cause instanceof CardException)
                            ? cause.getMessage()
                            : "Lỗi phát hành thẻ: " + cause.getMessage();
                    showError(msg);
                    onStatusChanged.run();
                }
            }
        };

        worker.execute();
        progress.setVisible(true);
    }

    private void showError(String msg) {
        feedbackLabel.setText(msg);
        feedbackLabel.setForeground(new Color(185, 28, 28));
    }

    private static boolean isValidPin(String pin) {
        return pin != null && pin.matches("\\d{4,8}");
    }
}
