package com.hospital.backend.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.contract.StationApi.Kind;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Phía web: nhân viên và admin tạo lệnh. Trạm thẻ sẽ lấy lệnh về làm. */
@Service
public class CommandService {
    public record Status(long id, String kind, String status, String note, String patientCode, String code) {
    }

    private record CardRow(long id, long patientId, String code, String status) {
    }

    private final JdbcTemplate db;
    private final LedgerService ledger;
    private final Audit audit;
    private final ObjectMapper json;

    public CommandService(JdbcTemplate db, LedgerService ledger, Audit audit, ObjectMapper json) {
        this.db = db;
        this.ledger = ledger;
        this.audit = audit;
        this.json = json;
    }

    // ---------- Admin ----------

    /** Cấp lần đầu và cấp lại dùng chung. Thẻ cũ bị khóa ngay, và thành REPLACED khi thẻ mới xong. */
    @Transactional
    public long issue(String patientCode, long stationId, String reason, long accountId, String actor) {
        long patientId = patientId(patientCode);
        Integer used = db.queryForObject("SELECT count(*) FROM card WHERE patient_id = ? "
                + "AND status IN ('ACTIVE', 'LOCKED', 'REPLACED')", Integer.class, patientId);
        if (used != null && used > 0) {
            requireReason(reason);
        }
        db.update("UPDATE card SET status = 'LOCKED' WHERE patient_id = ? AND status = 'ACTIVE'", patientId);
        audit.log(actor, (used != null && used > 0) ? "CAP_LAI_THE" : "CAP_THE", patientCode, reason);
        return insert(Kind.ISSUE, stationId, patientId, null, 0, null, accountId);
    }

    @Transactional
    public long resetPin(String patientCode, long stationId, String reason, long accountId, String actor) {
        requireReason(reason);
        CardRow card = activeCard(patientCode);
        audit.log(actor, "DAT_LAI_PIN", card.code(), reason);
        return insert(Kind.RESET_PIN, stationId, card.patientId(), card.id(), 0, null, accountId);
    }

    @Transactional
    public void setLocked(String patientCode, boolean locked, String actor) {
        int n = db.update("UPDATE card SET status = ? WHERE status = ? AND patient_id = ?",
                locked ? "LOCKED" : "ACTIVE", locked ? "ACTIVE" : "LOCKED", patientId(patientCode));
        if (n == 0) {
            throw ApiException.conflict(locked ? "Không có thẻ nào đang hoạt động" : "Không có thẻ nào đang khóa");
        }
        audit.log(actor, locked ? "KHOA_THE" : "MO_KHOA_THE", patientCode, null);
    }

    // ---------- Nhân viên y tế ----------

    @Transactional
    public long checkIn(long stationId, long accountId) {
        return insert(Kind.CHECK_IN, stationId, null, null, 0, null, accountId);
    }

    @Transactional
    public long topup(String patientCode, int amount, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        if (amount <= 0 || ledger.last(card.id()).balance() + amount > 30000) {
            throw ApiException.badRequest("Số tiền không hợp lệ hoặc vượt hạn mức ví 30 triệu đồng");
        }
        String code = nextCode("NT", "seq_topup");
        audit.log(actor, "LAP_LENH_NAP", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.TOPUP, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    @Transactional
    public long refund(String patientCode, int amount, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        if (amount <= 0 || amount > ledger.last(card.id()).balance()) {
            throw ApiException.badRequest("Số tiền hoàn không hợp lệ hoặc vượt số dư");
        }
        String code = nextCode("HT", "seq_refund");
        audit.log(actor, "LAP_PHIEU_HOAN", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.REFUND, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    @Transactional
    public long pay(String invoiceCode, long stationId, long accountId) {
        List<Map<String, Object>> r = db.queryForList("SELECT i.total, i.status, p.code AS patient FROM invoice i "
                + "JOIN visit v ON v.id = i.visit_id JOIN patient p ON p.id = v.patient_id WHERE i.code = ?", invoiceCode);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hóa đơn " + invoiceCode);
        }
        if (!"UNPAID".equals(r.get(0).get("status"))) {
            throw ApiException.conflict("Hóa đơn đã trả hoặc đang xử lý");
        }
        CardRow card = activeCard((String) r.get(0).get("patient"));
        int total = (Integer) r.get(0).get("total");
        if (total > ledger.last(card.id()).balance()) {
            throw ApiException.conflict("Số dư không đủ, hãy nạp thêm hoặc thu tiền mặt");
        }
        return insert(Kind.PAY, stationId, card.patientId(), card.id(), total, invoiceCode, accountId);
    }

    /** Thu tiền mặt. Hóa đơn PROCESSING thì không cho, vì thẻ có thể đã bị trừ. */
    @Transactional
    public void payCash(String invoiceCode, String actor) {
        Integer waiting = db.queryForObject("SELECT count(*) FROM card_command WHERE code = ? AND kind = 'PAY' "
                + "AND status = 'PENDING' AND expires_at > now()", Integer.class, invoiceCode);
        if (waiting != null && waiting > 0) {
            throw ApiException.conflict("Đang chờ bệnh nhân bấm PIN tại quầy");
        }
        int n = db.update("UPDATE invoice SET status = 'PAID', paid_method = 'CASH', paid_at = now() "
                + "WHERE code = ? AND status = 'UNPAID'", invoiceCode);
        if (n == 0) {
            throw ApiException.conflict("Hóa đơn đã trả hoặc đang chờ thẻ xác nhận");
        }
        db.update("UPDATE visit SET status = 'DONE' WHERE id = (SELECT visit_id FROM invoice WHERE code = ?)", invoiceCode);
        audit.log(actor, "THU_TIEN_MAT", invoiceCode, null);
    }

    /** Chuyển số dư các thẻ đã bị thay sang thẻ mới. Số tiền do máy chủ tính từ sổ. */
    @Transactional
    public long transfer(String patientCode, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        Integer amountObj = db.queryForObject("SELECT coalesce(sum(t.balance), 0) FROM card c JOIN LATERAL "
                + "(SELECT balance FROM card_tx WHERE card_id = c.id ORDER BY seq DESC LIMIT 1) t ON TRUE "
                + "WHERE c.patient_id = ? AND c.status = 'REPLACED' AND c.moved_by IS NULL", Integer.class, card.patientId());
        int amount = amountObj == null ? 0 : amountObj;
        if (amount == 0) {
            throw ApiException.conflict("Không có số dư nào cần chuyển");
        }
        String code = nextCode("CS", "seq_transfer");
        audit.log(actor, "CHUYEN_SO_DU", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.TRANSFER, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    /** Gửi lại lệnh đã thất bại hoặc hết hạn, giữ nguyên mã. Tiền mặt đã nhận không phải thu lần nữa. */
    @Transactional
    public long resend(long id, long accountId) {
        List<Map<String, Object>> r = db.queryForList("SELECT * FROM card_command c WHERE id = ? "
                + "AND kind IN ('TOPUP', 'REFUND', 'TRANSFER') AND (status IN ('FAILED', 'EXPIRED') "
                + "OR status = 'PENDING' AND expires_at <= now()) "
                + "AND NOT EXISTS (SELECT 1 FROM card_tx t WHERE t.code = c.code) "
                + "AND NOT EXISTS (SELECT 1 FROM card_command n WHERE n.code = c.code AND n.id > c.id)", id);
        if (r.isEmpty()) {
            throw ApiException.conflict("Lệnh này không gửi lại được");
        }
        Map<String, Object> c = r.get(0);
        return insert(Kind.valueOf((String) c.get("kind")), ((Number) c.get("station_id")).longValue(),
                ((Number) c.get("patient_id")).longValue(), ((Number) c.get("card_id")).longValue(),
                (Integer) c.get("amount"), (String) c.get("code"), accountId);
    }

    public Status status(long id) {
        List<Status> r = db.query("SELECT c.id, c.kind, CASE WHEN c.status = 'PENDING' AND c.expires_at <= now() "
                        + "THEN 'EXPIRED' ELSE c.status END, c.note, p.code, c.code FROM card_command c "
                        + "LEFT JOIN patient p ON p.id = c.patient_id WHERE c.id = ?",
                (rs, i) -> new Status(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6)), id);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy lệnh");
        }
        return r.get(0);
    }

    // ---------- Bệnh nhân (PIN trên web) ----------

    /** Các yêu cầu đang chờ chính bệnh nhân này nhập PIN trên web. */
    public List<Map<String, Object>> myPinRequests(long patientId) {
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT c.id, c.kind, c.amount, c.code, c.note, s.name AS station, d.code AS card_code, "
                        + "c.pin_nonce, d.pin_key, GREATEST(0, EXTRACT(EPOCH FROM (c.expires_at - now()))::int) AS seconds "
                        + "FROM card_command c JOIN station s ON s.id = c.station_id JOIN card d ON d.id = c.card_id "
                        + "WHERE c.patient_id = ? AND c.status = 'PENDING' AND c.pin_state = 'WAITING' "
                        + "AND c.expires_at > now() ORDER BY c.id", patientId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.get("id"));
            item.put("kind", r.get("kind"));
            item.put("amount", r.get("amount"));
            item.put("code", r.get("code"));
            item.put("note", r.get("note"));
            item.put("station", r.get("station"));
            item.put("cardCode", r.get("card_code"));
            byte[] nonce = (byte[]) r.get("pin_nonce");
            byte[] pinKey = (byte[]) r.get("pin_key");
            item.put("nonce", nonce == null ? null : Base64.getEncoder().encodeToString(nonce));
            item.put("pinKey", pinKey == null ? null : Base64.getEncoder().encodeToString(pinKey));
            item.put("seconds", r.get("seconds"));
            if ("PAY".equals(r.get("kind")) && r.get("code") != null) {
                item.put("lines", db.queryForList(
                        "SELECT ii.name, ii.quantity, ii.price FROM invoice_item ii "
                                + "JOIN invoice i ON i.id = ii.invoice_id WHERE i.code = ? ORDER BY ii.id",
                        r.get("code")));
            }
            out.add(item);
        }
        return out;
    }

    /** Nhận bản mã PIN 256 byte từ trình duyệt. Không giải mã, không ghi log. */
    @Transactional
    public void submitWebPin(long patientId, long id, String cipherBase64) {
        if (cipherBase64 == null || cipherBase64.isBlank()) {
            throw ApiException.badRequest("Thiếu bản mã PIN");
        }
        byte[] cipher;
        try {
            cipher = Base64.getDecoder().decode(cipherBase64);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Bản mã PIN không đúng định dạng Base64");
        }
        if (cipher.length != 256) {
            throw ApiException.badRequest("Bản mã PIN phải đúng 256 byte");
        }
        int n = db.update("UPDATE card_command SET pin_state = 'READY', pin_cipher = ? "
                        + "WHERE id = ? AND patient_id = ? AND status = 'PENDING' AND pin_state = 'WAITING' "
                        + "AND expires_at > now()",
                new SqlParameterValue(Types.BINARY, cipher), id, patientId);
        if (n == 0) {
            throw ApiException.conflict("Yêu cầu nhập PIN đã hết hạn hoặc không còn chờ");
        }
    }

    @Transactional
    public void rejectWebPin(long patientId, long id) {
        int n = db.update("UPDATE card_command SET pin_state = 'REJECTED', status = 'FAILED', "
                        + "note = 'Bệnh nhân từ chối trên web', pin_cipher = NULL "
                        + "WHERE id = ? AND patient_id = ? AND status = 'PENDING' AND pin_state = 'WAITING'",
                id, patientId);
        if (n == 0) {
            throw ApiException.conflict("Yêu cầu không còn chờ xác nhận");
        }
    }

    /** Bệnh nhân tự tạo lệnh đọc hồ sơ trong thẻ (VIEW) hoặc đổi PIN (CHANGE_PIN). */
    @Transactional
    public long createPatientCardRequest(long patientId, long accountId, String kindName, long stationId) {
        if (!"VIEW".equals(kindName) && !"CHANGE_PIN".equals(kindName)) {
            throw ApiException.badRequest("Chỉ hỗ trợ lệnh VIEW hoặc CHANGE_PIN");
        }
        List<Long> cardIds = db.queryForList(
                "SELECT id FROM card WHERE patient_id = ? AND status = 'ACTIVE'", Long.class, patientId);
        if (cardIds.isEmpty()) {
            throw ApiException.conflict("Bạn chưa có thẻ đang hoạt động");
        }
        return insert(Kind.valueOf(kindName), stationId, patientId, cardIds.get(0), 0, null, accountId);
    }

    /** Trả tiến độ lệnh bệnh nhân tự tạo; với lệnh VIEW, xóa result_json ngay sau khi đọc 1 lần. */
    @Transactional
    public Map<String, Object> patientCardRequestStatus(long patientId, long id) {
        List<Map<String, Object>> r = db.queryForList(
                "SELECT id, kind, CASE WHEN status = 'PENDING' AND expires_at <= now() THEN 'EXPIRED' ELSE status END AS status, "
                        + "note, result_json FROM card_command WHERE id = ? AND patient_id = ?",
                id, patientId);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy yêu cầu");
        }
        Map<String, Object> row = r.get(0);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", row.get("id"));
        out.put("kind", row.get("kind"));
        out.put("status", row.get("status"));
        out.put("note", row.get("note"));
        String resultJson = (String) row.get("result_json");
        if (resultJson != null) {
            db.update("UPDATE card_command SET result_json = NULL WHERE id = ?", id);
            try {
                out.put("card", json.readValue(resultJson, Map.class));
            } catch (Exception ignored) {
                out.put("card", null);
            }
        }
        return out;
    }

    // ---------- Phần chung ----------

    private long insert(Kind kind, long stationId, Long patientId, Long cardId, int amount, String code, long by) {
        db.update("UPDATE card_command SET status = 'EXPIRED' WHERE status = 'PENDING' AND expires_at <= now()");
        try {
            return db.queryForObject("INSERT INTO card_command (kind, station_id, patient_id, card_id, amount, code, "
                            + "created_by) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class,
                    kind.name(), stationId, patientId, cardId, amount, code, by);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Thẻ này đang có một lệnh tiền chưa xong");
        }
    }

    private String nextCode(String prefix, String sequence) {
        return prefix + String.format("%06d", db.queryForObject("SELECT nextval(?::regclass)", Long.class, sequence));
    }

    private long patientId(String code) {
        List<Long> r = db.queryForList("SELECT id FROM patient WHERE code = ?", Long.class, code);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + code);
        }
        return r.get(0);
    }

    private CardRow activeCard(String patientCode) {
        List<CardRow> r = db.query("SELECT id, patient_id, code, status FROM card WHERE patient_id = ? "
                        + "AND status = 'ACTIVE'", (rs, i) -> new CardRow(rs.getLong(1), rs.getLong(2),
                        rs.getString(3), rs.getString(4)), patientId(patientCode));
        if (r.isEmpty()) {
            throw ApiException.conflict("Bệnh nhân chưa có thẻ hoạt động, hoặc thẻ đang bị khóa");
        }
        return r.get(0);
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.strip().length() < 5) {
            throw ApiException.badRequest("Phải ghi lý do");
        }
    }
}
