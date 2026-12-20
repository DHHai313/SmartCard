package com.hospital.contract;

/** Các gói tin giữa trạm thẻ và máy chủ. byte[] đi trên JSON dưới dạng Base64. */
public final class StationApi {
    private StationApi() {
    }

    /** VIEW và CHANGE_PIN do bệnh nhân bấm trên web. */
    public enum Kind {
        ISSUE, CHECK_IN, TOPUP, PAY, REFUND, TRANSFER, RESET_PIN, VIEW, CHANGE_PIN;

        /** Những việc bệnh nhân có thể nhập PIN trên web thay vì ở trạm. */
        public boolean webPin() {
            return this != ISSUE && this != CHECK_IN && this != RESET_PIN;
        }
    }

    /** Phần được hiện trên màn hình trạm. amount theo đơn vị 1.000 đồng. */
    public record Command(long id, Kind kind, String patientName, String cardCode, int amount, String code) {
    }

    public record Challenge(String id, byte[] nonce) {
    }

    /** Bằng chứng thẻ thật: chữ ký của thẻ trên số ngẫu nhiên. */
    public record Proof(String cardCode, String challengeId, byte[] signature) {
    }

    public record ClaimRequest(Proof proof) {
    }

    /** Dữ liệu để thực hiện lệnh. Trường nào không liên quan tới loại lệnh thì null. */
    public record Claim(Command command, byte[] serverKey, byte[] puk, CardProfile profile,
                        byte[] order, byte[] orderSignature) {
    }

    /**
     * publicKey, pinKey chỉ dùng khi cấp thẻ. tx, signature chỉ dùng cho lệnh tiền.
     * cardProfile, balance là bản đọc từ chip cho lệnh VIEW.
     */
    public record CompleteRequest(byte[] publicKey, byte[] pinKey, Proof proof, byte[] tx, byte[] signature,
                                  Integer profileVersion, CardProfile cardProfile, Integer balance) {
        public static CompleteRequest empty() {
            return new CompleteRequest(null, null, null, null, null, null, null, null);
        }
    }

    /** Trạm báo: thẻ đúng người đang ở đầu đọc, đây là số ngẫu nhiên thẻ vừa sinh. note: ví dụ "Sai PIN, còn 2 lần". */
    public record PinRequest(Proof proof, byte[] nonce, String note) {
    }

    /** state: WAITING còn chờ, READY có bản mã, REJECTED bệnh nhân từ chối, GONE lệnh hết hạn hoặc đã hủy. */
    public record PinReply(String state, byte[] cipher) {
    }

    /** profile khác null nghĩa là hồ sơ trong thẻ đã cũ, hãy ghi lại. */
    public record CompleteResult(CardProfile profile) {
    }

    public record FailRequest(String reason) {
    }

    /** tx null nghĩa là thẻ chưa có giao dịch nào. */
    public record SyncRequest(Proof proof, byte[] tx, byte[] signature) {
    }
}
