package com.hospital.contract;

/** Loại giao dịch, trùng với hằng số TYPE_... trong WalletApplet. */
public enum TxType {
    TOPUP(1, "NT", +1),      // nạp tiền
    PAY(2, "HD", -1),        // thanh toán
    REFUND(3, "HT", -1),     // hoàn tiền mặt
    TRANSFER(4, "CS", +1);   // chuyển số dư từ thẻ cũ

    public final int code;
    public final String prefix;
    public final int sign;

    TxType(int code, String prefix, int sign) {
        this.code = code;
        this.prefix = prefix;
        this.sign = sign;
    }

    public static TxType of(int code) {
        for (TxType t : values()) {
            if (t.code == code) {
                return t;
            }
        }
        throw new IllegalArgumentException("Loại giao dịch lạ: " + code);
    }
}
