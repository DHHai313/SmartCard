package com.hospital.backend.view;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.security.SecretBox;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Các truy vấn chỉ đọc cho màn hình web. Tên cột đặt sẵn kiểu camelCase cho frontend. */
@Service
public class ViewService {
    private final JdbcTemplate db;
    private final SecretBox box;

    public ViewService(JdbcTemplate db, SecretBox box) {
        this.db = db;
        this.box = box;
    }

    /** Tìm theo mã, tên hoặc số điện thoại. Không trả dữ liệu y tế. */
    public List<Map<String, Object>> patients(String q) {
        String like = "%" + (q == null ? "" : q.strip()).replaceAll("([%_\\\\])", "\\\\$1") + "%";
        return db.queryForList("SELECT p.code, p.full_name AS \"fullName\", p.birth_date::text AS \"birthDate\", "
                + "p.phone, c.code AS \"cardCode\", c.status AS \"cardStatus\" FROM patient p "
                + "LEFT JOIN LATERAL (SELECT code, status FROM card WHERE patient_id = p.id "
                + "AND status IN ('ACTIVE', 'LOCKED', 'ISSUING') ORDER BY id DESC LIMIT 1) c ON TRUE "
                + "WHERE p.code ILIKE ? OR p.full_name ILIKE ? OR p.phone LIKE ? ORDER BY p.id DESC LIMIT 50",
                like, like, like);
    }

    /** Danh sách chờ cấp thẻ của admin: hồ sơ chưa có thẻ nào. */
    public List<Map<String, Object>> withoutCard() {
        return db.queryForList("SELECT code, full_name AS \"fullName\", birth_date::text AS \"birthDate\" FROM patient p "
                + "WHERE NOT EXISTS (SELECT 1 FROM card c WHERE c.patient_id = p.id "
                + "AND c.status IN ('ACTIVE', 'LOCKED', 'REPLACED')) ORDER BY id");
    }

    public List<Map<String, Object>> waiting() {
        return db.queryForList("SELECT v.id, p.code, p.full_name AS \"fullName\", v.reason, "
                + "to_char(v.created_at, 'HH24:MI') AS \"time\" FROM visit v JOIN patient p ON p.id = v.patient_id "
                + "WHERE v.status = 'WAITING' ORDER BY v.id");
    }

    public List<Map<String, Object>> unpaidInvoices() {
        return db.queryForList("SELECT i.code, i.total, i.status, p.code AS \"patientCode\", "
                + "p.full_name AS \"fullName\" FROM invoice i JOIN visit v ON v.id = i.visit_id "
                + "JOIN patient p ON p.id = v.patient_id WHERE i.status <> 'PAID' ORDER BY i.id");
    }

    /** Bệnh nhân xem của chính mình. patientId lấy từ tài khoản đăng nhập, không nhận từ URL. */
    public List<Map<String, Object>> visitsOf(long patientId) {
        List<Map<String, Object>> visits = db.queryForList("SELECT v.id, v.status, v.reason, "
                + "to_char(v.created_at, 'DD/MM/YYYY') AS \"date\", a.full_name AS \"doctor\", "
                + "v.diagnosis_enc AS \"diagnosis\", i.code AS \"invoiceCode\", i.total, i.status AS \"invoiceStatus\" "
                + "FROM visit v LEFT JOIN account a ON a.id = v.doctor_id LEFT JOIN invoice i ON i.visit_id = v.id "
                + "WHERE v.patient_id = ? ORDER BY v.id DESC", patientId);
        for (Map<String, Object> v : visits) {
            v.put("diagnosis", box.decrypt((byte[]) v.get("diagnosis"), "visit|" + v.get("id") + "|diagnosis"));
            v.put("drugs", db.queryForList("SELECT m.name, p.quantity, m.unit, p.dosage FROM prescription_item p "
                    + "JOIN medicine m ON m.id = p.medicine_id WHERE p.visit_id = ? ORDER BY p.id", v.get("id")));
        }
        return visits;
    }

    public Map<String, Object> walletOf(long patientId) {
        List<Map<String, Object>> card = db.queryForList("SELECT id, code, status FROM card WHERE patient_id = ? "
                + "AND status IN ('ACTIVE', 'LOCKED') ORDER BY id DESC LIMIT 1", patientId);
        if (card.isEmpty()) {
            throw ApiException.notFound("Chưa có thẻ");
        }
        List<Map<String, Object>> txs = db.queryForList("SELECT code, type, amount, balance, "
                + "to_char(created_at, 'DD/MM/YYYY HH24:MI') AS \"time\" FROM card_tx WHERE card_id = ? "
                + "ORDER BY seq DESC", card.get(0).get("id"));
        return Map.of("cardCode", card.get(0).get("code"), "cardStatus", card.get(0).get("status"),
                "balance", txs.isEmpty() ? 0 : txs.get(0).get("balance"), "transactions", txs);
    }

    public List<Map<String, Object>> audit(long beforeId) {
        return db.queryForList("SELECT id, to_char(at, 'DD/MM/YYYY HH24:MI:SS') AS \"time\", actor, action, target, "
                + "detail FROM audit_log WHERE id < ? ORDER BY id DESC LIMIT 100", beforeId);
    }

    public List<Map<String, Object>> stations() {
        return db.queryForList("SELECT id, name FROM station WHERE active ORDER BY id");
    }

    public List<Map<String, Object>> medicines() {
        return db.queryForList("SELECT id, name, unit, price, allergy_group AS \"allergyGroup\" FROM medicine "
                + "WHERE active ORDER BY name");
    }

    public List<Map<String, Object>> accounts() {
        return db.queryForList("SELECT username, full_name AS \"fullName\", role, active FROM account "
                + "WHERE role <> 'PATIENT' ORDER BY id");
    }
}
