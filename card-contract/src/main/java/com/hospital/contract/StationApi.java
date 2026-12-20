package com.hospital.contract;

/** Các gói tin giữa trạm thẻ và máy chủ. byte[] đi trên JSON dưới dạng Base64. */
public final class StationApi {
    private StationApi() {
    }

    public enum Kind { ISSUE, CHECK_IN, TOPUP, PAY, REFUND, TRANSFER, RESET_PIN }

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

    /** publicKey chỉ dùng khi cấp thẻ. tx và signature chỉ dùng cho lệnh tiền. */
    public record CompleteRequest(byte[] publicKey, Proof proof, byte[] tx, byte[] signature,
                                  Integer profileVersion) {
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
