package com.hospital.app.ui.panel;

import com.hospital.app.card.CardException;
import com.hospital.app.model.BloodType;
import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.model.Role;
import com.hospital.app.service.CardAuthService;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.component.AvatarPanel;
import com.hospital.app.ui.dialog.PinDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Font;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class ProfilePanel extends JPanel {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final PatientCardService cardService;
    private final CardAuthService authService;
    private final Runnable onStatusChanged;

    private Role currentRole = Role.PATIENT;
    private boolean photoDirty;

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
    private final JCheckBox allowDoctorCheck = new JCheckBox("Cho phép bác sĩ xem hồ sơ y tế");
    private final JCheckBox allowCrossCheck = new JCheckBox("Cho phép xem lịch sử khám liên viện");

    private final JLabel authBannerLabel = new JLabel(" ");
    private final JLabel allergyAlertLabel = new JLabel(" ");
    private final JLabel statusMsgLabel = new JLabel("Nhấn \"Xác thực RSA & Đọc thẻ\" để kiểm tra thẻ chính hãng, nhập PIN và giải mã hồ sơ AES.");
    private final JButton loadBtn = new JButton("Xác thực & Đọc thẻ");
    private final JButton saveBtn = new JButton("Lưu thay đổi lên thẻ");

    public ProfilePanel(PatientCardService cardService, CardAuthService authService, Runnable onStatusChanged) {
        this.cardService = cardService;
        this.authService = authService;
        this.onStatusChanged = onStatusChanged;

        setLayout(new MigLayout("insets 16, fill", "[grow]", "[][][][grow]"));
        setOpaque(false);

        JLabel title = new JLabel("Hồ sơ bệnh nhân trên thẻ Smart Card (AES-128-CBC)");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        JPanel top = new JPanel(new MigLayout("insets 0, fillx", "[grow][]8[]"));
        top.setOpaque(false);
        top.add(title, "growx");
        loadBtn.setBackground(new Color(15, 98, 254));
        loadBtn.setForeground(Color.WHITE);
        loadBtn.setFont(loadBtn.getFont().deriveFont(Font.BOLD, 12.5f));
        top.add(loadBtn, "h 32!");
        top.add(saveBtn, "h 32!");
        add(top, "growx, wrap, gapbottom 6");

        authBannerLabel.setOpaque(true);
        authBannerLabel.setVisible(false);
        authBannerLabel.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        authBannerLabel.setFont(authBannerLabel.getFont().deriveFont(Font.BOLD, 12.5f));
        add(authBannerLabel, "growx, hidemode 3, wrap, gapbottom 6");

        allergyAlertLabel.setOpaque(true);
        allergyAlertLabel.setVisible(false);
        allergyAlertLabel.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        allergyAlertLabel.setBackground(new Color(254, 242, 242));
        allergyAlertLabel.setForeground(new Color(185, 28, 28));
        allergyAlertLabel.setFont(allergyAlertLabel.getFont().deriveFont(Font.BOLD, 12.5f));
        add(allergyAlertLabel, "growx, hidemode 3, wrap, gapbottom 6");

        JPanel card = new JPanel(new MigLayout(
                "insets 18, fillx",
                "[160!][right]8[grow, fill, 100::]14[right]8[grow, fill, 100::]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));

        avatarPanel.setOnChangeListener(() -> photoDirty = true);

        card.add(avatarPanel, "spany 7, aligny top, gapright 10");

        card.add(new JLabel("Mã bệnh nhân:"));
        card.add(codeField);
        card.add(new JLabel("Họ và tên:"));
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

        JPanel consentPanel = new JPanel(new MigLayout("insets 2 0 2 0", "[]16[]"));
        consentPanel.setOpaque(false);
        consentPanel.add(allowDoctorCheck);
        consentPanel.add(allowCrossCheck);
        card.add(new JLabel("Cờ cấp quyền:"));
        card.add(consentPanel, "span 3, wrap, gapbottom 10");

        statusMsgLabel.setForeground(new Color(71, 85, 105));
        card.add(statusMsgLabel, "span 5, growx, wmin 0");

        add(card, "growx, aligny top");

        loadBtn.addActionListener(e -> loadProfileWithAuthAndPin());
        saveBtn.addActionListener(e -> saveProfile());

        applyRolePermissions(Role.PATIENT);
    }

    public void setRole(Role role) {
        this.currentRole = role;
        applyRolePermissions(role);
    }

    private void applyRolePermissions(Role role) {
        boolean staff = (role == Role.STAFF);
        boolean patient = (role == Role.PATIENT);
        boolean canEditAny = staff || patient;

        codeField.setEditable(staff);
        nameField.setEditable(staff);
        dobField.setEditable(staff);
        genderBox.setEnabled(staff);
        bloodBox.setEnabled(staff);
        insuranceField.setEditable(staff);
        allergiesField.setEditable(staff);
        chronicField.setEditable(staff);

        phoneField.setEditable(canEditAny);
        addressField.setEditable(canEditAny);
        avatarPanel.setEditable(canEditAny);
        allowDoctorCheck.setEnabled(patient);
        allowCrossCheck.setEnabled(patient);

        saveBtn.setVisible(canEditAny);
    }

    public void loadProfileWithAuthAndPin() {
        loadBtn.setEnabled(false);
        statusMsgLabel.setText("Đang xác thực thẻ bằng RSA-2048 challenge-response...");
        statusMsgLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<PreCheckResult, Void>() {
            @Override
            protected PreCheckResult doInBackground() {
                CardStatus status = cardService.getStatus();
                CardAuthService.AuthResult auth = authService.authenticateConnectedCard();
                return new PreCheckResult(status, auth);
            }

            @Override
            protected void done() {
                try {
                    PreCheckResult res = get();
                    CardStatus st = res.status;
                    CardAuthService.AuthResult auth = res.auth;
                    updateAuthBanner(auth);

                    if (st.state() == CardState.BLANK) {
                        loadBtn.setEnabled(true);
                        statusMsgLabel.setText("Thẻ hiện đang trắng (chưa phát hành).");
                        statusMsgLabel.setForeground(new Color(180, 83, 9));
                        clearForm();
                        onStatusChanged.run();
                        return;
                    }

                    if (!auth.isValid() && st.state() == CardState.ACTIVE) {
                        loadBtn.setEnabled(true);
                        clearForm();
                        statusMsgLabel.setText("Từ chối đọc hồ sơ: " + auth.message());
                        statusMsgLabel.setForeground(new Color(185, 28, 28));
                        onStatusChanged.run();
                        JOptionPane.showMessageDialog(ProfilePanel.this,
                                auth.message() + "\nHệ thống không cho phép đọc dữ liệu từ thẻ chưa được xác thực RSA.",
                                "Cảnh báo xác thực thẻ", JOptionPane.WARNING_MESSAGE);
                        return;
                    }

                    if (!st.pinValidated()) {
                        PinDialog dialog = new PinDialog(SwingUtilities.getWindowAncestor(ProfilePanel.this), cardService, st);
                        dialog.setVisible(true);
                        onStatusChanged.run();
                        if (!dialog.isVerified()) {
                            loadBtn.setEnabled(true);
                            statusMsgLabel.setText("Đã hủy hoặc chưa xác thực PIN.");
                            statusMsgLabel.setForeground(new Color(100, 116, 139));
                            return;
                        }
                    }
                    readProfileAndPhotoFromCard();
                } catch (Exception ex) {
                    loadBtn.setEnabled(true);
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    statusMsgLabel.setText("Lỗi xác thực/đọc thẻ: " + cause.getMessage());
                    statusMsgLabel.setForeground(new Color(185, 28, 28));
                }
            }
        }.execute();
    }

    private void updateAuthBanner(CardAuthService.AuthResult auth) {
        if (auth == null || auth.state() == CardAuthService.AuthState.BLANK) {
            authBannerLabel.setVisible(false);
        } else if (auth.isValid()) {
            authBannerLabel.setBackground(new Color(220, 252, 231));
            authBannerLabel.setForeground(new Color(22, 101, 52));
            authBannerLabel.setText("[OK] Xác thực thẻ RSA-2048 thành công — " + auth.message());
            authBannerLabel.setVisible(true);
        } else {
            authBannerLabel.setBackground(new Color(254, 226, 226));
            authBannerLabel.setForeground(new Color(185, 28, 28));
            authBannerLabel.setText("[!] " + auth.message());
            authBannerLabel.setVisible(true);
        }
        revalidate();
    }

    private void readProfileAndPhotoFromCard() {
        statusMsgLabel.setText("Đang giải mã AES-128-CBC hồ sơ và ảnh đại diện từ thẻ...");
        new SwingWorker<ProfileBundle, Void>() {
            @Override
            protected ProfileBundle doInBackground() {
                PatientProfile p = cardService.readProfile();
                byte[] photo = cardService.readPhoto();
                return new ProfileBundle(p, photo);
            }

            @Override
            protected void done() {
                loadBtn.setEnabled(true);
                try {
                    ProfileBundle bundle = get();
                    if (currentRole == Role.DOCTOR && !bundle.profile.isAllowDoctorView()) {
                        clearForm();
                        statusMsgLabel.setText("Bệnh nhân đã tắt cờ cho phép bác sĩ xem hồ sơ trên thẻ.");
                        statusMsgLabel.setForeground(new Color(185, 28, 28));
                        return;
                    }
                    populateForm(bundle.profile, bundle.photo);
                    photoDirty = false;
                    statusMsgLabel.setText("Đã giải mã và đọc hồ sơ thành công từ thẻ Smart Card.");
                    statusMsgLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    statusMsgLabel.setText((cause instanceof CardException) ? cause.getMessage() : "Lỗi đọc thẻ: " + cause.getMessage());
                    statusMsgLabel.setForeground(new Color(185, 28, 28));
                    onStatusChanged.run();
                }
            }
        }.execute();
    }

    private void saveProfile() {
        LocalDate dob = null;
        String dobText = dobField.getText().trim();
        if (!dobText.isEmpty()) {
            try {
                dob = LocalDate.parse(dobText, DATE_FMT);
            } catch (DateTimeParseException ex) {
                JOptionPane.showMessageDialog(this, "Ngày sinh phải đúng định dạng dd/MM/yyyy.", "Sai định dạng", JOptionPane.WARNING_MESSAGE);
                return;
            }
        }

        PatientProfile p = new PatientProfile();
        p.setPatientCode(codeField.getText());
        p.setFullName(nameField.getText());
        p.setBirthDate(dob);
        p.setGender((Gender) genderBox.getSelectedItem());
        p.setBloodType((BloodType) bloodBox.getSelectedItem());
        p.setInsuranceNumber(insuranceField.getText());
        p.setPhone(phoneField.getText());
        p.setAllergies(allergiesField.getText());
        p.setChronicConditions(chronicField.getText());
        p.setAddress(addressField.getText());
        p.setAllowDoctorView(allowDoctorCheck.isSelected());
        p.setAllowCrossHospital(allowCrossCheck.isSelected());

        byte[] photo = photoDirty ? avatarPanel.getPhotoBytes() : null;

        saveBtn.setEnabled(false);
        statusMsgLabel.setText("Đang mã hóa AES-128-CBC (IV ngẫu nhiên mới) và ghi lên thẻ...");
        statusMsgLabel.setForeground(new Color(37, 99, 235));

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                cardService.writeProfile(p);
                if (photo != null && photo.length > 0) {
                    cardService.writePhoto(photo);
                }
                return null;
            }

            @Override
            protected void done() {
                saveBtn.setEnabled(true);
                try {
                    get();
                    photoDirty = false;
                    updateAllergyBanner(p.getAllergies());
                    statusMsgLabel.setText("Đã mã hóa và lưu hồ sơ cập nhật lên thẻ thành công.");
                    statusMsgLabel.setForeground(new Color(22, 128, 61));
                    onStatusChanged.run();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    statusMsgLabel.setText((cause instanceof CardException) ? cause.getMessage() : "Lỗi lưu hồ sơ: " + cause.getMessage());
                    statusMsgLabel.setForeground(new Color(185, 28, 28));
                }
            }
        }.execute();
    }

    private void populateForm(PatientProfile p, byte[] photo) {
        codeField.setText(p.getPatientCode());
        nameField.setText(p.getFullName());
        dobField.setText(p.getBirthDate() == null ? "" : p.getBirthDate().format(DATE_FMT));
        genderBox.setSelectedItem(p.getGender());
        bloodBox.setSelectedItem(p.getBloodType());
        insuranceField.setText(p.getInsuranceNumber());
        phoneField.setText(p.getPhone());
        allergiesField.setText(p.getAllergies());
        chronicField.setText(p.getChronicConditions());
        addressField.setText(p.getAddress());
        allowDoctorCheck.setSelected(p.isAllowDoctorView());
        allowCrossCheck.setSelected(p.isAllowCrossHospital());
        avatarPanel.setPhotoBytes(photo);
        updateAllergyBanner(p.getAllergies());
    }

    public void syncWithCardStatus(CardStatus status, CardAuthService.AuthResult auth) {
        updateAuthBanner(auth);
        if (status.state() == CardState.BLANK
                || status.state() == CardState.LOCKED
                || !status.pinValidated()
                || (auth != null && !auth.isValid())) {
            clearForm();
            if (status.state() == CardState.BLANK) {
                statusMsgLabel.setText("Thẻ hiện đang trắng (chưa phát hành).");
                statusMsgLabel.setForeground(new Color(180, 83, 9));
            } else if (status.state() == CardState.LOCKED) {
                statusMsgLabel.setText("Thẻ đang bị khóa. Vui lòng liên hệ Quản trị viên (Admin) để mở khóa.");
                statusMsgLabel.setForeground(new Color(185, 28, 28));
            } else if (!status.pinValidated()) {
                statusMsgLabel.setText("Chưa xác thực PIN. Nhấn \"Xác thực & Đọc thẻ\" để nhập mã PIN và giải mã hồ sơ.");
                statusMsgLabel.setForeground(new Color(71, 85, 105));
            }
        }
    }

    private void clearForm() {
        codeField.setText("");
        nameField.setText("");
        dobField.setText("");
        insuranceField.setText("");
        phoneField.setText("");
        allergiesField.setText("");
        chronicField.setText("");
        addressField.setText("");
        avatarPanel.clear();
        allergyAlertLabel.setVisible(false);
    }

    private void updateAllergyBanner(String allergies) {
        if (allergies != null && !allergies.isBlank()) {
            allergyAlertLabel.setText("[!] Lưu ý dị ứng ghi trên thẻ: " + allergies);
            allergyAlertLabel.setVisible(true);
        } else {
            allergyAlertLabel.setVisible(false);
        }
        revalidate();
    }

    private record PreCheckResult(CardStatus status, CardAuthService.AuthResult auth) {
    }

    private record ProfileBundle(PatientProfile profile, byte[] photo) {
    }
}
