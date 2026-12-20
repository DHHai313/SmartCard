package com.hospital.backend.card;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.contract.StationApi.Kind;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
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

    public CommandService(JdbcTemplate db, LedgerService ledger, Audit audit) {
        this.db = db;
        this.ledger = ledger;
        this.audit = audit;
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
