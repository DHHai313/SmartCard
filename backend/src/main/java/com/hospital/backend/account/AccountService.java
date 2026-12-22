package com.hospital.backend.account;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.security.Actor;
import java.security.SecureRandom;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final Audit audit;
    private final String dummyHash;

    public AccountService(JdbcTemplate db, PasswordEncoder encoder, Audit audit) {
        this.db = db;
        this.encoder = encoder;
        this.audit = audit;
        this.dummyHash = encoder.encode(randomPassword());
    }

    /** Sai 5 lần thì khóa 15 phút. Mã bệnh nhân dễ đoán nên chặn dò mật khẩu là bắt buộc. */
    public Actor login(String username, String password) {
        String name = username == null ? "" : username.strip();
        List<String> hash = db.queryForList("SELECT password_hash FROM account WHERE username = ? AND active "
                + "AND (locked_until IS NULL OR locked_until <= now())", String.class, name);
        // Không có tài khoản vẫn băm một lần, để thời gian trả lời không tố cáo tên nào tồn tại
        boolean ok = encoder.matches(password == null ? "" : password, hash.isEmpty() ? dummyHash : hash.get(0))
                && !hash.isEmpty();
        if (!ok) {
            db.update("UPDATE account SET failed_count = CASE WHEN failed_count >= 4 THEN 0 ELSE failed_count + 1 END, "
                    + "locked_until = CASE WHEN failed_count >= 4 THEN now() + INTERVAL '15 minutes' ELSE locked_until END "
                    + "WHERE username = ? AND (locked_until IS NULL OR locked_until <= now())", name);
            throw new ApiException(401, "Sai tên đăng nhập hoặc mật khẩu, hoặc tài khoản đang tạm khóa");
        }
        db.update("UPDATE account SET failed_count = 0, locked_until = NULL WHERE username = ?", name);
        audit.log(name, "DANG_NHAP", null, null);
        return find(name);
    }

    /** Đọc lại từ CSDL ở mỗi yêu cầu, nên khóa tài khoản có hiệu lực ngay. */
    public Actor find(String username) {
        List<Actor> r = db.query("SELECT id, username, role, must_change_password, patient_id FROM account "
                        + "WHERE username = ? AND active", (rs, i) -> new Actor(rs.getLong(1), rs.getString(2),
                        rs.getString(3), rs.getBoolean(4), (Long) rs.getObject(5)), username);
        return r.isEmpty() ? null : r.get(0);
    }

    @Transactional
    public void changePassword(Actor who, String oldPassword, String newPassword) {
        String hash = db.queryForObject("SELECT password_hash FROM account WHERE id = ?", String.class, who.id());
        if (oldPassword == null || !encoder.matches(oldPassword, hash)) {
            throw ApiException.badRequest("Mật khẩu cũ không đúng");
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 64
                || newPassword.equals(oldPassword) || newPassword.equalsIgnoreCase(who.username())) {
            throw ApiException.badRequest("Mật khẩu mới dài 8 đến 64 ký tự, khác mật khẩu cũ và tên đăng nhập");
        }
        db.update("UPDATE account SET password_hash = ?, must_change_password = FALSE WHERE id = ?",
                encoder.encode(newPassword), who.id());
        audit.log(who.username(), "DOI_MAT_KHAU", null, null);
    }

    /** Trả về mật khẩu tạm. Chỉ hiện một lần, không lưu ở đâu khác. */
    @Transactional
    public String createForPatient(String patientCode, String actor) {
        String temp = randomPassword();
        db.update("INSERT INTO account (username, password_hash, role, full_name, patient_id) "
                + "SELECT code, ?, 'PATIENT', full_name, id FROM patient WHERE code = ?", encoder.encode(temp), patientCode);
        audit.log(actor, "TAO_TAI_KHOAN", patientCode, "PATIENT");
        return temp;
    }

    @Transactional
    public String createStaff(String username, String fullName, String role, String actor) {
        if (!List.of("ADMIN", "STAFF", "DOCTOR").contains(role) || username == null
                || !username.matches("[a-z][a-z0-9.]{3,30}") || fullName == null || fullName.isBlank()) {
            throw ApiException.badRequest("Thông tin tài khoản không hợp lệ");
        }
        String temp = randomPassword();
        try {
            db.update("INSERT INTO account (username, password_hash, role, full_name) VALUES (?, ?, ?, ?)",
                    username, encoder.encode(temp), role, fullName.strip());
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Tên đăng nhập đã có");
        }
        audit.log(actor, "TAO_TAI_KHOAN", username, role);
        return temp;
    }

    @Transactional
    public String resetPassword(String username, boolean patientOnly, String actor) {
        String temp = randomPassword();
        int n = db.update("UPDATE account SET password_hash = ?, must_change_password = TRUE, failed_count = 0, "
                + "locked_until = NULL WHERE username = ? AND (NOT ? OR role = 'PATIENT')",
                encoder.encode(temp), username, patientOnly);
        if (n == 0) {
            throw ApiException.notFound("Không tìm thấy tài khoản");
        }
        audit.log(actor, "CAP_LAI_MAT_KHAU", username, null);
        return temp;
    }

    /** Ngừng hoạt động hoặc kích hoạt lại tài khoản nhân sự (giữ nguyên tên trên bản ghi lịch sử). */
    @Transactional
    public void setActive(String username, boolean active, String actor) {
        if (!active && username != null && username.equalsIgnoreCase(actor)) {
            throw ApiException.conflict("Không thể tự ngừng hoạt động tài khoản đang đăng nhập");
        }
        int n = db.update("UPDATE account SET active = ? WHERE username = ? AND role <> 'PATIENT'",
                active, username);
        if (n == 0) {
            throw ApiException.notFound("Không tìm thấy tài khoản nhân sự " + username);
        }
        audit.log(actor, active ? "KICH_HOAT_TAI_KHOAN" : "NGUNG_TAI_KHOAN", username, null);
    }

    private static String randomPassword() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            s.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        }
        return s.toString();
    }
}
