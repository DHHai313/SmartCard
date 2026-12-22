package com.hospital.backend.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.Order;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Kind;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.contract.TxType;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Phía trạm thẻ: lấy lệnh, chứng minh thẻ thật, nhận dữ liệu, báo kết quả. */
@Service
public class StationService {
    record CardRow(long id, long patientId, String code, byte[] publicKey, String status) {
    }

    record Row(long id, Kind kind, Long patientId, Long cardId, int amount, String code, String status,
               boolean expired) {
    }

    private final JdbcTemplate db;
    private final SecretBox box;
    private final LedgerService ledger;
    private final PatientService patients;
    private final Audit audit;
    private final ObjectMapper json;

    public StationService(JdbcTemplate db, SecretBox box, LedgerService ledger,
                          PatientService patients, Audit audit, ObjectMapper json) {
        this.db = db;
        this.box = box;
        this.ledger = ledger;
        this.patients = patients;
        this.audit = audit;
        this.json = json;
    }

    /** Lệnh đang chờ lâu nhất của quầy này, hoặc null. */
    public Command next(long stationId) {
        List<Command> r = db.query("SELECT c.id, c.kind, p.full_name, d.code, c.amount, c.code FROM card_command c "
                        + "LEFT JOIN patient p ON p.id = c.patient_id LEFT JOIN card d ON d.id = c.card_id "
                        + "WHERE c.station_id = ? AND c.status = 'PENDING' AND c.expires_at > now() ORDER BY c.id LIMIT 1",
                (rs, i) -> new Command(rs.getLong(1), Kind.valueOf(rs.getString(2)), rs.getString(3),
                        rs.getString(4), rs.getInt(5), rs.getString(6)), stationId);
        return r.isEmpty() ? null : r.get(0);
    }

    @Transactional
    public Challenge challenge(long stationId) {
        byte[] nonce = SecretBox.random(32);
        db.update("DELETE FROM challenge WHERE expires_at <= now()");
        String id = db.queryForObject("INSERT INTO challenge (station_id, nonce) VALUES (?, ?) RETURNING id::text",
                String.class, stationId, nonce);
        return new Challenge(id, nonce);
    }

    @Transactional
    public Claim claim(long stationId, long id, Proof proof) {
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) || c.expired()) {
            throw ApiException.conflict("Lệnh đã dùng hoặc đã hết hạn");
        }
        if (c.kind() == Kind.ISSUE) {
            return claimIssue(c);
        }
        CardRow card = prove(stationId, proof);
        if (c.cardId() != null && c.cardId() != card.id()) {
            throw ApiException.conflict("Thẻ đang cắm không phải thẻ của lệnh này");
        }
        byte[] puk = null;
        byte[] order = null;
        byte[] signature = null;
        switch (c.kind()) {
            case RESET_PIN -> puk = box.puk(card.code());
            case TOPUP, TRANSFER -> {
                int seq = ledger.last(card.id()).seq() + 1;
                order = new Order(TxType.valueOf(c.kind().name()), card.code(), seq, c.amount(), c.code()).encode();
                signature = box.signOrder(order);
                db.update("UPDATE card_command SET order_seq = ? WHERE id = ?", seq, id);
            }
            case PAY -> {
                int n = db.update("UPDATE invoice SET status = 'PROCESSING' WHERE code = ? AND status = 'UNPAID' "
                        + "AND total = ?", c.code(), c.amount());
                if (n == 0) {
                    throw ApiException.conflict("Hóa đơn đã trả hoặc đã đổi số tiền");
                }
            }
            default -> { }
        }
        db.update("UPDATE card_command SET status = 'CLAIMED', card_id = ?, patient_id = ? WHERE id = ?",
                card.id(), card.patientId(), id);
        return new Claim(view(c, card), null, puk, null, order, signature);
    }

    private Claim claimIssue(Row c) {
        // Lần cấp trước bị bỏ dở thì hủy mã cũ, không dùng lại
        db.update("UPDATE card SET status = 'VOID' WHERE patient_id = ? AND status = 'ISSUING'", c.patientId());
        String code = db.queryForObject("SELECT 'HC' || to_char(now(), 'YY') || lpad(nextval('seq_card')::text, 6, '0')",
                String.class);
        Long cardId = db.queryForObject("INSERT INTO card (code, patient_id, status, replaces_id) VALUES (?, ?, 'ISSUING', "
                        + "(SELECT id FROM card WHERE patient_id = ? AND status = 'LOCKED' ORDER BY id DESC LIMIT 1)) "
                        + "RETURNING id", Long.class, code, c.patientId(), c.patientId());
        db.update("UPDATE card_command SET status = 'CLAIMED', card_id = ? WHERE id = ?", cardId, c.id());
        CardProfile p = patients.profile(c.patientId());
        return new Claim(new Command(c.id(), c.kind(), p.fullName(), code, 0, null),
                box.serverPublicKey(), box.puk(code), p, null, null);
    }

    @Transactional
    public CompleteResult complete(long stationId, long id, CompleteRequest r) {
        Row c = lock(stationId, id);
        if (!"CLAIMED".equals(c.status()) && !"DONE".equals(c.status())) {
            throw ApiException.conflict("Lệnh không ở trạng thái đang làm");
        }
        if (c.kind() == Kind.ISSUE) {
            finishIssue(stationId, c, r);
            return new CompleteResult(null);
        }
        if (c.kind() == Kind.CHECK_IN || c.kind() == Kind.RESET_PIN || c.kind() == Kind.CHANGE_PIN) {
            db.update("UPDATE card_command SET status = 'DONE', pin_cipher = NULL WHERE id = ?", id);
            return new CompleteResult(null);
        }
        if (c.kind() == Kind.VIEW) {
            String resultJson = null;
            if (r != null && r.cardProfile() != null) {
                try {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("profile", r.cardProfile());
                    payload.put("balance", r.balance());
                    resultJson = json.writeValueAsString(payload);
                } catch (Exception e) {
                    throw new IllegalStateException("Không thể mã hóa JSON hồ sơ thẻ", e);
                }
            }
            db.update("UPDATE card_command SET status = 'DONE', pin_cipher = NULL, result_json = ? WHERE id = ?",
                    resultJson, id);
            return new CompleteResult(null);
        }
        CardRow card = cardById(c.cardId());
        ledger.record(card.id(), card.code(), card.publicKey(), r.tx(), r.signature());
        CardProfile p = patients.profile(card.patientId());
        boolean stale = r.profileVersion() == null || r.profileVersion() != p.version();
        return new CompleteResult(stale ? p : null);
    }

    private void finishIssue(long stationId, Row c, CompleteRequest r) {
        if ("DONE".equals(c.status())) {
            return; // trạm gửi lại vì lần trước mất mạng
        }
        CardRow card = cardById(c.cardId());
        if (!"ISSUING".equals(card.status()) || r.proof() == null || !card.code().equals(r.proof().cardCode())) {
            throw ApiException.conflict("Thẻ không khớp lệnh cấp");
        }
        // Thẻ phải ký được bằng đúng khóa riêng ứng với khóa công khai nó vừa đưa
        checkSignature(stationId, r.proof(), r.publicKey());
        db.update("UPDATE card SET status = 'REPLACED' WHERE patient_id = ? AND status = 'LOCKED'", c.patientId());
        db.queryForList("SELECT id FROM card WHERE patient_id = ? AND status = 'REPLACED'", Long.class, c.patientId())
                .forEach(old -> ledger.releaseUnfinished(old, "Thẻ đã bị thay"));
        db.update("UPDATE card SET status = 'ACTIVE', public_key = ?, pin_key = ? WHERE id = ?",
                new SqlParameterValue(Types.BINARY, r.publicKey()),
                new SqlParameterValue(Types.BINARY, r.pinKey()), card.id());
        db.update("UPDATE card_command SET status = 'DONE' WHERE id = ?", c.id());
        audit.log("QUAY " + stationId, "THE_KICH_HOAT", card.code(), null);
    }

    /** Trạm chỉ gọi khi chắc chắn thẻ CHƯA đổi số dư (thẻ từ chối, bệnh nhân bấm hủy). */
    @Transactional
    public void fail(long stationId, long id, String reason) {
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) && !"CLAIMED".equals(c.status())) {
            return;
        }
        if (c.kind() == Kind.PAY) {
            db.update("UPDATE invoice SET status = 'UNPAID' WHERE code = ? AND status = 'PROCESSING'", c.code());
        }
        if (c.kind() == Kind.ISSUE && c.cardId() != null) {
            db.update("UPDATE card SET status = 'VOID' WHERE id = ? AND status = 'ISSUING'", c.cardId());
        }
        db.update("UPDATE card_command SET status = 'FAILED', note = left(?, 200) WHERE id = ?", reason, id);
    }

    /** Gửi giao dịch cuối của thẻ lên đối chiếu, làm trước mọi lệnh tiền. */
    @Transactional
    public void sync(long stationId, SyncRequest r) {
        CardRow card = prove(stationId, r.proof());
        LedgerService.Last last = ledger.last(card.id());
        if (r.tx() == null) {
            if (last.seq() != 0) {
                throw ApiException.conflict("Thẻ báo chưa có giao dịch nhưng sổ đã có, cần kiểm tra thủ công");
            }
        } else if (!ledger.record(card.id(), card.code(), card.publicKey(), r.tx(), r.signature())
                && CardTx.decode(r.tx()).seq() != last.seq()) {
            throw ApiException.conflict("Thẻ có số thứ tự cũ hơn sổ, cần kiểm tra thủ công");
        }
        ledger.releaseUnfinished(card.id(), "Thẻ chưa thực hiện lệnh này");
    }

    /** Trạm gửi bằng chứng thẻ thật + số ngẫu nhiên 16 byte để mở khung nhập PIN trên web bệnh nhân. */
    @Transactional
    public void pinRequest(long stationId, long id, PinRequest r) {
        if (r == null || r.nonce() == null || r.nonce().length != 16) {
            throw ApiException.badRequest("Thiếu số ngẫu nhiên 16 byte từ thẻ");
        }
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) || c.expired()) {
            throw ApiException.conflict("Lệnh đã dùng hoặc đã hết hạn");
        }
        CardRow card = prove(stationId, r.proof());
        if (c.cardId() != null && c.cardId() != card.id()) {
            throw ApiException.conflict("Thẻ đang cắm không phải thẻ của lệnh này");
        }
        db.update("UPDATE card_command SET pin_state = 'WAITING', pin_nonce = ?, pin_cipher = NULL, "
                        + "note = left(?, 200), card_id = coalesce(card_id, ?), patient_id = coalesce(patient_id, ?), "
                        + "expires_at = now() + INTERVAL '2 minutes' WHERE id = ?",
                new SqlParameterValue(Types.BINARY, r.nonce()), r.note(), card.id(), card.patientId(), id);
    }

    /** Trạm hỏi web bệnh nhân đã gửi bản mã PIN chưa. Bản mã chỉ trả đúng 1 lần rồi xóa. */
    @Transactional
    public PinReply pinPoll(long stationId, long id) {
        Row c = lock(stationId, id);
        Map<String, Object> row = db.queryForMap(
                "SELECT pin_state, pin_cipher FROM card_command WHERE id = ?", id);
        String state = (String) row.get("pin_state");
        byte[] cipher = (byte[]) row.get("pin_cipher");
        if ("REJECTED".equals(state)) {
            return new PinReply("REJECTED", null);
        }
        if (!"PENDING".equals(c.status()) || c.expired()) {
            return new PinReply("GONE", null);
        }
        if ("READY".equals(state) && cipher != null) {
            db.update("UPDATE card_command SET pin_state = 'USED', pin_cipher = NULL WHERE id = ?", id);
            return new PinReply("READY", cipher);
        }
        if ("WAITING".equals(state)) {
            return new PinReply("WAITING", null);
        }
        return new PinReply("GONE", null);
    }

    /** Bệnh nhân không dùng web, chuyển sang nhập PIN trực tiếp tại quầy. */
    @Transactional
    public void pinLocal(long stationId, long id) {
        lock(stationId, id);
        db.update("UPDATE card_command SET pin_state = 'LOCAL', pin_nonce = NULL, pin_cipher = NULL WHERE id = ?", id);
    }

    // ---------- Phần chung ----------

    private CardRow prove(long stationId, Proof proof) {
        if (proof == null) {
            throw ApiException.badRequest("Thiếu bằng chứng thẻ thật");
        }
        List<CardRow> r = cards("code = ?", proof.cardCode());
        if (r.isEmpty()) {
            throw ApiException.forbidden("Thẻ không do bệnh viện phát hành");
        }
        CardRow card = r.get(0);
        checkSignature(stationId, proof, card.publicKey());
        if (!"ACTIVE".equals(card.status())) {
            throw ApiException.forbidden("Thẻ đã bị khóa hoặc đã bị thay bằng thẻ khác");
        }
        return card;
    }

    /** DELETE ... RETURNING vừa lấy vừa xóa, nên một số ngẫu nhiên không dùng được hai lần. */
    private void checkSignature(long stationId, Proof p, byte[] publicKey) {
        if (p.challengeId() == null) {
            throw ApiException.badRequest("Thiếu mã số ngẫu nhiên (challengeId)");
        }
        try {
            UUID.fromString(p.challengeId());
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("Mã số ngẫu nhiên không hợp lệ");
        }
        List<byte[]> nonce = db.query("DELETE FROM challenge WHERE id = ?::uuid AND station_id = ? "
                + "AND expires_at > now() RETURNING nonce", (rs, i) -> rs.getBytes(1), p.challengeId(), stationId);
        if (nonce.isEmpty()) {
            throw ApiException.conflict("Số ngẫu nhiên đã dùng hoặc hết hạn, hãy thử lại");
        }
        if (publicKey == null || p.signature() == null || !CardCrypto.verify(publicKey,
                CardCrypto.authMessage(p.cardCode(), nonce.get(0)), p.signature())) {
            throw ApiException.forbidden("Thẻ giả hoặc chữ ký sai");
        }
    }

    private Row lock(long stationId, long id) {
        List<Row> r = db.query("SELECT *, expires_at <= now() AS expired FROM card_command "
                        + "WHERE id = ? AND station_id = ? FOR UPDATE",
                (rs, i) -> new Row(rs.getLong("id"), Kind.valueOf(rs.getString("kind")),
                        (Long) rs.getObject("patient_id"), (Long) rs.getObject("card_id"), rs.getInt("amount"),
                        rs.getString("code"), rs.getString("status"), rs.getBoolean("expired")), id, stationId);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy lệnh ở quầy này");
        }
        return r.get(0);
    }

    private CardRow cardById(long id) {
        return cards("id = ?", id).get(0);
    }

    private List<CardRow> cards(String where, Object value) {
        return db.query("SELECT id, patient_id, code, public_key, status FROM card WHERE " + where,
                (rs, i) -> new CardRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBytes(4),
                        rs.getString(5)), value);
    }

    private Command view(Row c, CardRow card) {
        String name = db.queryForObject("SELECT full_name FROM patient WHERE id = ?", String.class, card.patientId());
        return new Command(c.id(), c.kind(), name, card.code(), c.amount(), c.code());
    }
}
