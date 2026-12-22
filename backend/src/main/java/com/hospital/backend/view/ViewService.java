package com.hospital.backend.view;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.security.SecretBox;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Các truy vấn chỉ đọc cho màn hình web. Tên cột đặt sẵn kiểu camelCase cho frontend. */
@Service
public class ViewService {
    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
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
                + "to_char(v.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI') AS \"time\", "
                + "(v.draft_enc IS NOT NULL) AS \"hasDraft\", "
                + "to_char(v.draft_saved_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI:SS DD/MM/YYYY') AS \"draftSavedAt\" "
                + "FROM visit v JOIN patient p ON p.id = v.patient_id "
                + "WHERE v.status = 'WAITING' ORDER BY v.id");
    }

    /** Lần khám trước (chỉ đọc) của đúng bệnh nhân đang chờ khám ở lượt visitId. */
    public List<Map<String, Object>> previousVisitsForVisit(long visitId) {
        List<Long> pids = db.queryForList(
                "SELECT patient_id FROM visit WHERE id = ? AND status = 'WAITING'", Long.class, visitId);
        if (pids.isEmpty()) {
            throw ApiException.forbidden("Bệnh nhân này không có trong danh sách chờ khám");
        }
        List<Map<String, Object>> visits = db.queryForList(
                "SELECT v.id, v.reason, to_char(v.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"date\", "
                        + "a.full_name AS \"doctor\", v.diagnosis_enc AS \"diagnosis\" "
                        + "FROM visit v LEFT JOIN account a ON a.id = v.doctor_id "
                        + "WHERE v.patient_id = ? AND v.id <> ? AND v.status IN ('WAIT_PAY', 'DONE') "
                        + "ORDER BY v.id DESC LIMIT 20", pids.get(0), visitId);
        for (Map<String, Object> v : visits) {
            v.put("diagnosis", box.decrypt((byte[]) v.get("diagnosis"), "visit|" + v.get("id") + "|diagnosis"));
            v.put("drugs", db.queryForList(
                    "SELECT m.name, p.quantity, m.unit, p.dosage FROM prescription_item p "
                            + "JOIN medicine m ON m.id = p.medicine_id WHERE p.visit_id = ? ORDER BY p.id", v.get("id")));
        }
        return visits;
    }

    /** Lịch sử khám cho bác sĩ (lọc theo mã/tên bệnh nhân và khoảng ngày). */
    public List<Map<String, Object>> doctorHistory(long doctorId, String q, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder(
                "SELECT v.id, p.code AS \"patientCode\", p.full_name AS \"fullName\", v.reason, "
                        + "to_char(v.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"date\", "
                        + "a.full_name AS \"doctor\", v.diagnosis_enc AS \"diagnosis\", "
                        + "i.code AS \"invoiceCode\", i.total, i.status AS \"invoiceStatus\" "
                        + "FROM visit v JOIN patient p ON p.id = v.patient_id "
                        + "LEFT JOIN account a ON a.id = v.doctor_id LEFT JOIN invoice i ON i.visit_id = v.id "
                        + "WHERE v.status IN ('WAIT_PAY', 'DONE') AND (v.doctor_id = ? OR ? <> '')");
        List<Object> params = new ArrayList<>();
        String trimmed = q == null ? "" : q.strip();
        params.add(doctorId);
        params.add(trimmed);
        if (!trimmed.isEmpty()) {
            String like = "%" + trimmed.replaceAll("([%_\\\\])", "\\\\$1") + "%";
            sql.append(" AND (p.code ILIKE ? OR p.full_name ILIKE ?)");
            params.add(like);
            params.add(like);
        }
        if (from != null) {
            sql.append(" AND v.created_at >= ?");
            params.add(Timestamp.from(from.atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }
        if (to != null) {
            sql.append(" AND v.created_at < ?");
            params.add(Timestamp.from(to.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }
        sql.append(" ORDER BY v.id DESC LIMIT 50");
        List<Map<String, Object>> visits = db.queryForList(sql.toString(), params.toArray());
        for (Map<String, Object> v : visits) {
            v.put("diagnosis", box.decrypt((byte[]) v.get("diagnosis"), "visit|" + v.get("id") + "|diagnosis"));
            v.put("drugs", db.queryForList(
                    "SELECT m.name, p.quantity, m.unit, p.dosage FROM prescription_item p "
                            + "JOIN medicine m ON m.id = p.medicine_id WHERE p.visit_id = ? ORDER BY p.id", v.get("id")));
        }
        return visits;
    }

    public List<Map<String, Object>> unpaidInvoices() {
        return db.queryForList("SELECT i.code, i.total, i.status, p.code AS \"patientCode\", "
                + "p.full_name AS \"fullName\", to_char(i.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS \"createdDate\", "
                + "to_char(i.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"createdAt\", "
                + "(SELECT c.id FROM card_command c "
                + "WHERE c.code = i.code AND c.kind = 'PAY' AND (c.status = 'CLAIMED' "
                + "OR (c.status = 'PENDING' AND c.expires_at > now())) "
                + "ORDER BY c.id DESC LIMIT 1) AS \"commandId\" "
                + "FROM invoice i JOIN visit v ON v.id = i.visit_id "
                + "JOIN patient p ON p.id = v.patient_id WHERE i.status <> 'PAID' ORDER BY i.id DESC");
    }

    /** Tra cứu hóa đơn Cần thu / Đã thu theo từ khóa, khoảng ngày (múi giờ bệnh viện), trạng thái/phương thức. */
    public Map<String, Object> searchInvoices(String tab, String q, String status, String method,
                                              LocalDate from, LocalDate to) {
        boolean paid = "paid".equalsIgnoreCase(tab);
        StringBuilder where = new StringBuilder(paid ? " WHERE i.status = 'PAID'" : " WHERE i.status <> 'PAID'");
        List<Object> params = new ArrayList<>();

        if (q != null && !q.isBlank()) {
            String like = "%" + q.strip().replaceAll("([%_\\\\])", "\\\\$1") + "%";
            where.append(" AND (i.code ILIKE ? OR p.code ILIKE ? OR p.full_name ILIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (!paid && status != null && !status.isBlank()) {
            where.append(" AND i.status = ?");
            params.add(status.strip().toUpperCase());
        }
        if (paid && method != null && !method.isBlank()) {
            where.append(" AND i.paid_method = ?");
            params.add(method.strip().toUpperCase());
        }
        String dateCol = paid ? "i.paid_at" : "i.created_at";
        if (from != null) {
            where.append(" AND ").append(dateCol).append(" >= ?");
            params.add(Timestamp.from(from.atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }
        if (to != null) {
            where.append(" AND ").append(dateCol).append(" < ?");
            params.add(Timestamp.from(to.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }

        String fromClause = " FROM invoice i JOIN visit v ON v.id = i.visit_id JOIN patient p ON p.id = v.patient_id";
        Map<String, Object> totals = db.queryForMap(
                "SELECT count(*) AS \"count\", coalesce(sum(i.total), 0) AS \"totalAmount\"" + fromClause + where,
                params.toArray());

        String selectSql = "SELECT i.code, i.total, i.status, i.paid_method AS \"paidMethod\", "
                + "p.code AS \"patientCode\", p.full_name AS \"fullName\", "
                + "to_char(i.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS \"createdDate\", "
                + "to_char(i.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"createdAt\", "
                + "to_char(i.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS \"paidDate\", "
                + "to_char(i.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"paidAt\", "
                + "(SELECT c.id FROM card_command c WHERE c.code = i.code AND c.kind = 'PAY' "
                + "AND (c.status = 'CLAIMED' OR (c.status = 'PENDING' AND c.expires_at > now())) "
                + "ORDER BY c.id DESC LIMIT 1) AS \"commandId\""
                + fromClause + where + (paid ? " ORDER BY i.paid_at DESC, i.id DESC" : " ORDER BY i.created_at DESC, i.id DESC")
                + " LIMIT 200";
        List<Map<String, Object>> items = db.queryForList(selectSql, params.toArray());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", ((Number) totals.get("count")).longValue());
        result.put("totalAmount", ((Number) totals.get("totalAmount")).longValue());
        result.put("items", items);
        return result;
    }

    public Map<String, Object> invoiceDetail(String code) {
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT i.id, i.code, i.total, i.status, i.paid_method AS \"paidMethod\", "
                        + "p.code AS \"patientCode\", p.full_name AS \"fullName\", p.birth_date::text AS \"birthDate\", p.phone, "
                        + "to_char(i.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"createdAt\", "
                        + "to_char(i.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"paidAt\", "
                        + "(SELECT c.id FROM card_command c WHERE c.code = i.code AND c.kind = 'PAY' "
                        + "AND (c.status = 'CLAIMED' OR (c.status = 'PENDING' AND c.expires_at > now())) "
                        + "ORDER BY c.id DESC LIMIT 1) AS \"commandId\" "
                        + "FROM invoice i JOIN visit v ON v.id = i.visit_id JOIN patient p ON p.id = v.patient_id "
                        + "WHERE i.code = ?", code);
        if (rows.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hóa đơn " + code);
        }
        Map<String, Object> inv = new LinkedHashMap<>(rows.get(0));
        inv.put("items", db.queryForList(
                "SELECT name, quantity, price FROM invoice_item WHERE invoice_id = ? ORDER BY id", inv.remove("id")));
        return inv;
    }

    /** Lượt khám gần đây tại quầy (để hiển thị mục thu gọn và kiểm tra lượt đang chờ). */
    public List<Map<String, Object>> recentVisits() {
        return db.queryForList(
                "SELECT v.id, p.code AS \"patientCode\", p.full_name AS \"fullName\", p.birth_date::text AS \"birthDate\", "
                        + "v.reason, v.status, to_char(v.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI DD/MM/YYYY') AS \"time\" "
                        + "FROM visit v JOIN patient p ON p.id = v.patient_id "
                        + "ORDER BY v.id DESC LIMIT 20");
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

    public List<Map<String, Object>> audit(long beforeId, String actor, String action, String target,
                                           LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, to_char(at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI:SS') AS \"time\", "
                        + "actor, action, target, detail FROM audit_log WHERE id < ?");
        List<Object> params = new ArrayList<>();
        params.add(beforeId);
        if (actor != null && !actor.isBlank()) {
            sql.append(" AND actor ILIKE ?");
            params.add("%" + actor.strip() + "%");
        }
        if (action != null && !action.isBlank()) {
            sql.append(" AND action ILIKE ?");
            params.add("%" + action.strip() + "%");
        }
        if (target != null && !target.isBlank()) {
            sql.append(" AND (target ILIKE ? OR detail ILIKE ?)");
            String like = "%" + target.strip() + "%";
            params.add(like);
            params.add(like);
        }
        if (from != null) {
            sql.append(" AND at >= ?");
            params.add(Timestamp.from(from.atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }
        if (to != null) {
            sql.append(" AND at < ?");
            params.add(Timestamp.from(to.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant()));
        }
        sql.append(" ORDER BY id DESC LIMIT 100");
        return db.queryForList(sql.toString(), params.toArray());
    }

    public List<Map<String, Object>> failedCommands() {
        return db.queryForList(
                "SELECT c.id, c.kind, "
                        + "CASE WHEN c.status = 'PENDING' AND c.expires_at <= now() THEN 'EXPIRED' ELSE c.status END AS status, "
                        + "c.note, c.code, p.code AS \"patientCode\", p.full_name AS \"fullName\", "
                        + "s.name AS \"stationName\", "
                        + "to_char(c.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"time\" "
                        + "FROM card_command c JOIN station s ON s.id = c.station_id "
                        + "LEFT JOIN patient p ON p.id = c.patient_id "
                        + "WHERE c.status IN ('FAILED', 'EXPIRED') OR (c.status = 'PENDING' AND c.expires_at <= now()) "
                        + "ORDER BY c.id DESC LIMIT 20");
    }

    public List<Map<String, Object>> cardHistory(String patientCode) {
        return db.queryForList(
                "SELECT c.code, c.status, c.moved_by AS \"movedBy\", "
                        + "to_char(c.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY HH24:MI') AS \"createdAt\" "
                        + "FROM card c JOIN patient p ON p.id = c.patient_id "
                        + "WHERE p.code = ? ORDER BY c.id DESC", patientCode);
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

    public Map<String, Object> dashboard() {
        return db.queryForMap("SELECT "
                + "(SELECT count(*) FROM patient) AS \"patients\", "
                + "(SELECT count(*) FROM card WHERE status = 'ACTIVE') AS \"activeCards\", "
                + "(SELECT count(*) FROM card WHERE status = 'LOCKED') AS \"lockedCards\", "
                + "(SELECT count(*) FROM invoice WHERE status <> 'PAID') AS \"unpaidInvoices\", "
                + "(SELECT count(*) FROM patient p WHERE NOT EXISTS (SELECT 1 FROM card c WHERE c.patient_id = p.id "
                + "AND c.status IN ('ACTIVE', 'LOCKED', 'REPLACED'))) AS \"pendingCards\", "
                + "(SELECT count(*) FROM account WHERE role <> 'PATIENT' AND active) AS \"activeStaff\", "
                + "(SELECT count(*) FROM card_command WHERE status IN ('FAILED', 'EXPIRED') "
                + "OR (status = 'PENDING' AND expires_at <= now())) AS \"failedCommands\"");
    }
}
