package com.hospital.backend.patient;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardProfile;
import com.hospital.contract.ProfileCodec;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientService {
    /** Phần hành chính do nhân viên y tế nhập. Dị ứng, bệnh nền thuộc về bác sĩ. */
    public record Input(String fullName, LocalDate birthDate, String gender, String hometown,
                        String insuranceNo, String phone, String address, String bloodType, byte[] photo) {
    }

    private final JdbcTemplate db;
    private final SecretBox box;
    private final Audit audit;

    public PatientService(JdbcTemplate db, SecretBox box, Audit audit) {
        this.db = db;
        this.box = box;
        this.audit = audit;
    }

    @Transactional
    public String create(Input raw, String actor) {
        Input in = clean(raw);
        Long n = db.queryForObject("SELECT nextval('seq_patient')", Long.class);
        String code = String.format("BN%08d", n);
        db.update("INSERT INTO patient (code, full_name, birth_date, gender, hometown, insurance_no, phone, "
                        + "address, blood_type, photo) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                code, in.fullName(), java.sql.Date.valueOf(in.birthDate()), in.gender(), in.hometown(),
                in.insuranceNo(), in.phone(), in.address(), in.bloodType(),
                new SqlParameterValue(Types.BINARY, in.photo()));
        audit.log(actor, "TAO_HO_SO", code, null);
        return code;
    }

    /** photo null nghĩa là giữ ảnh cũ. profile_version tăng để thẻ biết mà cập nhật. */
    @Transactional
    public void update(String code, Input raw, String actor) {
        Input in = clean(raw);
        int n = db.update("UPDATE patient SET full_name = ?, birth_date = ?, gender = ?, hometown = ?, "
                        + "insurance_no = ?, phone = ?, address = ?, blood_type = ?, photo = coalesce(?, photo), "
                        + "profile_version = profile_version + 1 WHERE code = ?",
                in.fullName(), java.sql.Date.valueOf(in.birthDate()), in.gender(), in.hometown(),
                in.insuranceNo(), in.phone(), in.address(), in.bloodType(),
                new SqlParameterValue(Types.BINARY, in.photo()), code);
        if (n == 0) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + code);
        }
        audit.log(actor, "SUA_HO_SO", code, null);
    }

    /** Chỉ VisitService gọi, sau khi đã kiểm tra bác sĩ được mở hồ sơ này. */
    @Transactional
    public void updateMedical(String code, String allergies, String chronic, String actor) {
        String a = text("Dị ứng", allergies, 0, 160);
        String c = text("Bệnh nền", chronic, 0, 160);
        db.update("UPDATE patient SET allergies_enc = ?, chronic_enc = ?, "
                        + "profile_version = profile_version + 1 WHERE code = ?",
                new SqlParameterValue(Types.BINARY, box.encrypt(a, "patient|" + code + "|allergies")),
                new SqlParameterValue(Types.BINARY, box.encrypt(c, "patient|" + code + "|chronic")), code);
        audit.log(actor, "SUA_DI_UNG_BENH_NEN", code, null);
    }

    public CardProfile profile(long patientId) {
        return one("SELECT * FROM patient WHERE id = ?", patientId);
    }

    public CardProfile profile(String code) {
        return one("SELECT * FROM patient WHERE code = ?", code);
    }

    private CardProfile one(String sql, Object key) {
        List<CardProfile> r = db.query(sql, mapper(), key);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân");
        }
        return r.get(0);
    }

    private RowMapper<CardProfile> mapper() {
        return (rs, i) -> {
            String code = rs.getString("code");
            return new CardProfile(code, rs.getString("full_name"), rs.getDate("birth_date").toLocalDate(),
                    rs.getString("hometown"), rs.getString("insurance_no"), rs.getString("gender"),
                    rs.getString("blood_type"), rs.getString("phone"), rs.getString("address"),
                    box.decrypt(rs.getBytes("allergies_enc"), "patient|" + code + "|allergies"),
                    box.decrypt(rs.getBytes("chronic_enc"), "patient|" + code + "|chronic"),
                    rs.getInt("profile_version"), rs.getBytes("photo"));
        };
    }

    // ---------- Kiểm tra dữ liệu ----------

    public static Input clean(Input in) {
        if (in == null) {
            throw ApiException.badRequest("Thiếu dữ liệu hồ sơ bệnh nhân");
        }
        if (in.birthDate() == null || in.birthDate().isAfter(LocalDate.now())
                || in.birthDate().isBefore(LocalDate.of(1900, 1, 1))) {
            throw ApiException.badRequest("Ngày sinh không hợp lệ");
        }
        String insurance = text("Mã thẻ BHYT", in.insuranceNo(), 0, 15).toUpperCase();
        if (!insurance.isEmpty() && !insurance.matches("[A-Z]{2}\\d{13}|\\d{10}")) {
            throw ApiException.badRequest("Mã thẻ BHYT gồm 2 chữ và 13 số, hoặc 10 số");
        }
        String phone = text("Số điện thoại", in.phone(), 1, 12).replace(" ", "");
        if (!phone.matches("0\\d{9}")) {
            throw ApiException.badRequest("Số điện thoại gồm 10 số, bắt đầu bằng 0");
        }
        String name = text("Họ tên", in.fullName(), 2, 64);
        if (!name.matches("[\\p{L}\\p{M} '.-]+")) {
            throw ApiException.badRequest("Họ tên chỉ gồm chữ cái và khoảng trắng");
        }
        if (in.gender() == null || !ProfileCodec.GENDERS.contains(in.gender())) {
            throw ApiException.badRequest("Giới tính không hợp lệ");
        }
        String blood = in.bloodType() == null ? "?" : in.bloodType();
        if (!ProfileCodec.BLOOD.contains(blood)) {
            throw ApiException.badRequest("Nhóm máu không hợp lệ");
        }
        byte[] photo = in.photo();
        if (photo != null && (photo.length > 6144 || photo.length < 4
                || (photo[0] & 0xFF) != 0xFF || (photo[1] & 0xFF) != 0xD8)) {
            throw ApiException.badRequest("Ảnh phải là JPEG, tối đa 6 KB");
        }
        return new Input(name, in.birthDate(), in.gender(), text("Quê quán", in.hometown(), 1, 96),
                insurance.isEmpty() ? null : insurance, phone, text("Địa chỉ", in.address(), 0, 128), blood, photo);
    }

    /** Bỏ khoảng trắng thừa rồi kiểm tra độ dài theo BYTE, vì ô nhớ trên thẻ tính bằng byte. */
    public static String text(String label, String s, int min, int maxBytes) {
        String v = s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFC)
                .strip().replaceAll("\\s+", " ");
        if (v.length() < min) {
            throw ApiException.badRequest(label + " không được để trống");
        }
        if (v.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            throw ApiException.badRequest(label + " quá dài");
        }
        return v;
    }
}
