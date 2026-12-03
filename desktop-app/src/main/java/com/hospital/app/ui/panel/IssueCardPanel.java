package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.model.BloodType;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.component.AvatarPanel;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class IssueCardPanel extends JPanel {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final PatientCardService cardService;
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

    private final JPasswordField adminPinField = new JPasswordField("999999");
    private final JPasswordField userPinField = new JPasswordField();
    private final JPasswordField confirmUserPinField = new JPasswordField();

    private final JButton fillSampleBtn = new JButton("Điền dữ liệu mẫu");
    private final JButton issueBtn = new JButton("Phát hành thẻ");
    private final JLabel feedbackLabel = new JLabel(" ");

    public IssueCardPanel(PatientCardService cardService, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, fill", "[grow]", "[][grow]"));
        setOpaque(false);

        JLabel header = new JLabel("Phát hành thẻ bệnh nhân mới");
        header.setFont(header.getFont().deriveFont(Font.BOLD, 18f));
        JLabel sub = new JLabel("Thiết lập PIN Admin, PIN chủ thẻ, ghi hồ sơ cốt lõi và ảnh đại diện (≤ 6 KB) lên thẻ trắng.");
        sub.setForeground(new Color(100, 116, 139));

        JPanel headPanel = new JPanel(new MigLayout("insets 0, fillx", "[grow][]8[]"));
        headPanel.setOpaque(false);
        JPanel titleCol = new JPanel(new MigLayout("insets 0, wrap 1", "[grow]"));
        titleCol.setOpaque(false);
        titleCol.add(header);
        titleCol.add(sub);

        issueBtn.setBackground(new Color(15, 98, 254));
        issueBtn.setForeground(Color.WHITE);
        issueBtn.setFont(issueBtn.getFont().deriveFont(Font.BOLD, 13f));

        headPanel.add(titleCol, "growx");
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

        fillSampleBtn.addActionListener(e -> fillSampleData());
        issueBtn.addActionListener(e -> performIssue());
    }

    private void fillSampleData() {
        codeField.setText("BN-2026-000123");
        nameField.setText("Nguyễn Thị Minh Anh");
        dobField.setText("15/08/1999");
        genderBox.setSelectedItem(Gender.FEMALE);
        bloodBox.setSelectedItem(BloodType.O_POS);
        insuranceField.setText("DN4012345678901");
        phoneField.setText("0912345678");
        allergiesField.setText("Penicillin, Hải sản");
        chronicField.setText("Viêm mũi dị ứng");
        addressField.setText("123 Nguyễn Trãi, Thanh Xuân, Hà Nội");
        adminPinField.setText("999999");
        userPinField.setText("123456");
        confirmUserPinField.setText("123456");
        feedbackLabel.setText("Đã điền hồ sơ mẫu (PIN Admin: 999999, PIN BN: 123456). Bạn có thể chọn thêm ảnh đại diện.");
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
        feedbackLabel.setText("Đang phát hành thẻ và ghi dữ liệu lên thẻ...");
        feedbackLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.issueCard(adminPin, userPin, profile, photo);
                return null;
            }

            @Override
            protected void done() {
                issueBtn.setEnabled(true);
                try {
                    get();
                    feedbackLabel.setText("Phát hành thẻ thành công! Hồ sơ" + (photo != null ? " và ảnh đại diện" : "") + " đã được lưu lên thẻ.");
                    feedbackLabel.setForeground(new Color(22, 128, 61));
                    userPinField.setText("");
                    confirmUserPinField.setText("");
                    onStatusChanged.run();
                    JOptionPane.showMessageDialog(IssueCardPanel.this,
                            "Phát hành thẻ thành công cho bệnh nhân " + profile.getFullName() + " (" + profile.getPatientCode() + ").",
                            "Thành công", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    String msg = (cause instanceof CardException) ? cause.getMessage() : "Lỗi phát hành thẻ: " + cause.getMessage();
                    showError(msg);
                    onStatusChanged.run();
                }
            }
        }.execute();
    }

    private void showError(String msg) {
        feedbackLabel.setText(msg);
        feedbackLabel.setForeground(new Color(185, 28, 28));
    }

    private static boolean isValidPin(String pin) {
        return pin != null && pin.matches("\\d{4,8}");
    }
}
