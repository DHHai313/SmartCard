package com.hospital.backend.card;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardTx;
import com.hospital.contract.TxType;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Sổ giao dịch: chỉ nhận giao dịch có chữ ký đúng và nối tiếp giao dịch trước. */
@Service
public class LedgerService {
    public record Last(int seq, int balance) {
    }

    private final JdbcTemplate db;
    private final Audit audit;

    public LedgerService(JdbcTemplate db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    public Last last(long cardId) {
        List<Last> r = db.query("SELECT seq, balance FROM card_tx WHERE card_id = ? ORDER BY seq DESC LIMIT 1",
                (rs, i) -> new Last(rs.getInt(1), rs.getInt(2)), cardId);
        return r.isEmpty() ? new Last(0, 0) : r.get(0);
    }

    /** Gọi trong transaction. Trả true nếu ghi mới, false nếu giao dịch này đã có trong sổ. */
    public boolean record(long cardId, String cardCode, byte[] publicKey, byte[] payload, byte[] signature) {
        // Khóa dòng thẻ để hai yêu cầu cùng lúc phải xếp hàng
        db.queryForObject("SELECT id FROM card WHERE id = ? FOR UPDATE", Long.class, cardId);
        if (payload == null || signature == null || !CardCrypto.verify(publicKey, payload, signature)) {
            throw ApiException.badRequest("Chữ ký giao dịch của thẻ không đúng");
        }
        CardTx tx = CardTx.decode(payload);
        if (!tx.cardCode().equals(cardCode)) {
            throw ApiException.badRequest("Giao dịch không thuộc thẻ này");
        }
        Last last = last(cardId);
        if (tx.seq() <= last.seq()) {
            byte[] old = db.queryForObject("SELECT payload FROM card_tx WHERE card_id = ? AND seq = ?",
                    byte[].class, cardId, tx.seq());
            if (!Arrays.equals(old, payload)) {
                throw ApiException.conflict("Thẻ có giao dịch khác với sổ, cần kiểm tra thủ công");
            }
            return false;
        }
        if (tx.seq() != last.seq() + 1
                || tx.balance() != last.balance() + tx.type().sign * tx.amount()) {
            throw ApiException.conflict("Giao dịch không khớp sổ, cần kiểm tra thủ công");
        }
        Long commandId = findCommand(cardId, tx);
        db.update("INSERT INTO card_tx (card_id, seq, type, amount, balance, code, payload, signature) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                cardId, tx.seq(), tx.type().name(), tx.amount(), tx.balance(), tx.code(), payload, signature);
        db.update("UPDATE card_command SET status = 'DONE' WHERE id = ?", commandId);
        applyEffect(cardId, tx);
        audit.log("THE " + cardCode, tx.type().name(), tx.code(),
                "số tiền " + tx.amount() + ", số dư " + tx.balance());
        return true;
    }

    private Long findCommand(long cardId, CardTx tx) {
        List<Long> ids = db.queryForList("SELECT id FROM card_command WHERE card_id = ? AND kind = ? "
                        + "AND code = ? AND amount = ? AND status IN ('CLAIMED', 'FAILED') ORDER BY id DESC LIMIT 1",
                Long.class, cardId, tx.type().name(), tx.code(), tx.amount());
        if (ids.isEmpty()) {
            throw ApiException.conflict("Không có lệnh nào ứng với giao dịch " + tx.code());
        }
        return ids.get(0);
    }

    private void applyEffect(long cardId, CardTx tx) {
        if (tx.type() == TxType.PAY) {
            int n = db.update("UPDATE invoice SET status = 'PAID', paid_method = 'CARD', paid_at = now() "
                    + "WHERE code = ? AND total = ? AND status <> 'PAID'", tx.code(), tx.amount());
            if (n == 0) { // ví dụ nhân viên đã thu tiền mặt trong lúc chờ
                audit.log("HE THONG", "TRA_HAI_LAN", tx.code(), "Hóa đơn đã trả trước đó, cần hoàn tiền");
            }
            db.update("UPDATE visit SET status = 'DONE' WHERE status = 'WAIT_PAY' "
                    + "AND id = (SELECT visit_id FROM invoice WHERE code = ?)", tx.code());
        } else if (tx.type() == TxType.TRANSFER) {
            db.update("UPDATE card SET moved_by = ? WHERE status = 'REPLACED' AND moved_by IS NULL "
                    + "AND patient_id = (SELECT patient_id FROM card WHERE id = ?)", tx.code(), cardId);
        }
    }

    /** Thẻ vừa chứng minh không còn giao dịch treo, nên các lệnh dang dở chắc chắn chưa trừ tiền. */
    public void releaseUnfinished(long cardId, String note) {
        db.update("UPDATE invoice SET status = 'UNPAID' WHERE status = 'PROCESSING' AND code IN "
                + "(SELECT code FROM card_command WHERE card_id = ? AND kind = 'PAY' AND status = 'CLAIMED')", cardId);
        db.update("UPDATE card_command SET status = 'FAILED', note = ? WHERE card_id = ? AND status = 'CLAIMED' "
                + "AND kind IN ('TOPUP', 'PAY', 'REFUND', 'TRANSFER')", note, cardId);
    }
}
