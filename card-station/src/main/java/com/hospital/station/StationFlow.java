package com.hospital.station;

import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Kind;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import java.util.function.BooleanSupplier;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.contract.TxType;
import com.hospital.station.PatientCard.Status;

/** Các luồng ở quầy. Không có giao diện ở đây nên test được mà không cần mở cửa sổ. */
public final class StationFlow {
    /** Thẻ đã đổi số dư nhưng máy chủ chưa ghi. Không được báo lệnh thất bại. */
    public static final class NotSynced extends RuntimeException {
        NotSynced(Throwable cause) {
            super("Thẻ đã ghi giao dịch nhưng chưa gửi được lên máy chủ. "
                    + "Khi có mạng, cắm lại thẻ và bấm PIN để gửi tiếp.", cause);
        }
    }

    public record View(CardProfile profile, int balance) {
    }

    private final PatientCard card;
    private final ServerApi api;

    public StationFlow(PatientCard card, ServerApi api) {
        this.card = card;
        this.api = api;
    }

    /** Cấp thẻ mới hoặc cấp lại, lên thẻ trắng đang cắm. Trả về mã thẻ. */
    public String issue(Command cmd) {
        int state = card.status().state();
        if (state != Status.BLANK && state != Status.PERSO) {
            throw new IllegalStateException("Hãy cắm thẻ trắng");
        }
        Claim claim = api.claim(cmd.id(), null);
        String code = claim.command().cardCode();
        try {
            PatientCard.Keys keys = card.personalize(code, claim.puk(), claim.serverKey(), claim.profile());
            activate(cmd.id(), code, keys);
            return code;
        } catch (CardException e) {
            api.fail(cmd.id(), e.getMessage());
            throw e;
        }
    }

    /** Thẻ đã ghi xong mà mạng chập chờn thì thử lại, máy chủ nhận hai lần cũng không sao. */
    private void activate(long id, String code, PatientCard.Keys keys) {
        for (int i = 1; ; i++) {
            try {
                Proof proof = card.prove(code, api.challenge());
                api.complete(id, new CompleteRequest(keys.sign(), keys.pin(), proof, null, null, null, null, null));
                return;
            } catch (HttpServerApi.Offline e) {
                if (i == 3) {
                    throw new IllegalStateException("Mất mạng khi kích hoạt. Hãy cấp lại bằng thẻ trắng khác.", e);
                }
            }
        }
    }

    /** Tiếp nhận khám, không cần PIN. */
    public void checkIn(Command cmd) {
        api.claim(cmd.id(), prove());
        api.complete(cmd.id(), CompleteRequest.empty());
    }

    /** PUK đi thẳng từ máy chủ xuống thẻ, không hiện lên màn hình, không ghi log. */
    public void resetPin(Command cmd) {
        Claim claim = api.claim(cmd.id(), prove());
        try {
            card.resetPin(claim.puk());
        } catch (CardException e) {
            api.fail(cmd.id(), e.getMessage());
            throw e;
        }
        api.complete(cmd.id(), CompleteRequest.empty());
    }

    public void changePin(String oldPin, String newPin) {
        card.changePin(oldPin, newPin);
    }

    /** Nạp, thanh toán, hoàn, chuyển số dư. shown là lệnh đang hiện trên màn hình. */
    public CardTx money(Command shown, String pin) {
        return money(shown, () -> card.verifyPin(pin));
    }

    /** unlock: nhập PIN tại quầy, hoặc chuyển khối PIN đã mã hóa từ web. */
    private CardTx money(Command shown, Runnable unlock) {
        unlock.run();
        try {
            syncLast();
            Claim claim = api.claim(shown.id(), prove());
            Command now = claim.command();
            if (now.amount() != shown.amount() || now.kind() != shown.kind() || !now.code().equals(shown.code())) {
                api.fail(shown.id(), "Số tiền đã đổi so với màn hình");
                throw new IllegalStateException("Số tiền đã đổi so với màn hình, đã dừng");
            }
            CardTx tx;
            try {
                boolean add = now.kind() == Kind.TOPUP || now.kind() == Kind.TRANSFER;
                tx = add ? card.topup(claim.order(), claim.orderSignature())
                        : card.debit(TxType.valueOf(now.kind().name()).code, now.amount(), now.code());
            } catch (CardException e) {
                api.fail(shown.id(), e.getMessage()); // thẻ từ chối, số dư chưa đổi
                throw e;
            }
            CompleteResult r;
            try {
                r = api.complete(shown.id(), new CompleteRequest(null, null, null, tx.encode(),
                        card.signLastTx(), card.profileVersion(), null, null));
            } catch (RuntimeException e) {
                throw new NotSynced(e);
            }
            if (r.profile() != null) {
                card.writeProfile(r.profile()); // thẻ đang mở nhờ PIN vừa nhập
            }
            return tx;
        } finally {
            card.logout();
        }
    }

    /** Xem thẻ bằng PIN. Có mạng thì tiện thể gửi giao dịch còn treo, mất mạng vẫn xem được. */
    public View view(String pin, boolean online) {
        card.verifyPin(pin);
        try {
            if (online) {
                syncLast();
            }
            return new View(card.readProfile(), card.wallet().balance());
        } finally {
            card.logout();
        }
    }

    // ---------- Bệnh nhân nhập PIN trên web ----------

    /** Kết quả lệnh làm qua web. tx có khi là lệnh tiền, view có khi là lệnh xem thẻ. */
    public record Remote(CardTx tx, View view) {
    }

    /**
     * Chờ bệnh nhân nhập PIN trên web rồi làm lệnh. Sai PIN thì xin số ngẫu nhiên mới và mời nhập lại.
     * Trả null nếu stop() báo bệnh nhân muốn nhập tại quầy.
     */
    public Remote remote(Command cmd, BooleanSupplier stop) throws InterruptedException {
        String note = null;
        while (true) {
            byte[] nonce = card.pinChallenge();
            api.pinRequest(cmd.id(), new PinRequest(prove(), nonce, note));
            PinReply reply;
            do {
                if (stop.getAsBoolean()) {
                    api.pinLocal(cmd.id());
                    return null;
                }
                Thread.sleep(1000);
                reply = api.pinPoll(cmd.id());
            } while ("WAITING".equals(reply.state()));
            if ("REJECTED".equals(reply.state())) {
                api.fail(cmd.id(), "Bệnh nhân từ chối trên web");
                throw new IllegalStateException("Bệnh nhân đã từ chối trên điện thoại");
            }
            if (!"READY".equals(reply.state())) {
                throw new IllegalStateException("Yêu cầu đã hết hạn hoặc bị hủy");
            }
            byte[] cipher = reply.cipher();
            try {
                return switch (cmd.kind()) {
                    case VIEW -> new Remote(null, viewSealed(cmd, cipher));
                    case CHANGE_PIN -> {
                        card.sealedPin(cipher); // đổi xong thẻ tự đóng phiên
                        api.claim(cmd.id(), prove());
                        api.complete(cmd.id(), CompleteRequest.empty());
                        yield new Remote(null, null);
                    }
                    default -> new Remote(money(cmd, () -> card.sealedPin(cipher)), null);
                };
            } catch (CardException e) {
                int left = e.sw & 0x0F;
                if (e.wrongPin() && left > 0) {
                    note = "Sai PIN, còn " + left + " lần thử";
                    continue;
                }
                if (e.sw == 0x6F11) {
                    note = "PIN mới quá dễ đoán hoặc trùng PIN cũ, hãy chọn PIN khác";
                    continue;
                }
                api.fail(cmd.id(), e.getMessage());
                throw e;
            }
        }
    }

    private View viewSealed(Command cmd, byte[] cipher) {
        card.sealedPin(cipher);
        try {
            syncLast();
            api.claim(cmd.id(), prove());
            View v = new View(card.readProfile(), card.wallet().balance());
            api.complete(cmd.id(), new CompleteRequest(null, null, null, null, null, null, v.profile(), v.balance()));
            return v;
        } finally {
            card.logout();
        }
    }

    private Proof prove() {
        Status s = card.status();
        if (s.state() != Status.MUST_CHANGE && s.state() != Status.ACTIVE) {
            throw new IllegalStateException("Thẻ chưa phát hành hoặc đã hủy");
        }
        return card.prove(s.cardCode(), api.challenge());
    }

    private void syncLast() {
        boolean empty = card.wallet().seq() == 0;
        byte[] tx = empty ? null : card.lastTx();
        byte[] sig = empty ? null : card.signLastTx();
        api.sync(new SyncRequest(prove(), tx, sig));
    }
}
