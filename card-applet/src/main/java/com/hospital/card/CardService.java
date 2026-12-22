package com.hospital.card;

import javacard.framework.Shareable;

/** Những gì applet Ví được phép nhờ applet Hồ sơ làm hộ. */
public interface CardService extends Shareable {
    /** Trạng thái thẻ, xem hằng số ST_... trong ProfileApplet. */
    byte getCardState();

    /** true nếu PIN đã được nhập đúng trong lần cắm thẻ này. */
    boolean isSessionOpen();

    /**
     * Lấy vé giao dịch tiền. Mỗi lần nhập PIN chỉ có đúng một vé.
     * PIN nhập trên web gắn với đúng số tiền và mã giao dịch bệnh nhân đã thấy, nên phải đưa hai thứ đó vào so.
     * Trả về 9000 nếu được, không thì là mã lỗi để ném ra.
     */
    short takeMoneyTicket(byte[] buf, short amountOff, short codeOff);

    /** Chép 10 byte mã thẻ vào buf (phải là bộ đệm APDU). */
    void copyCardCode(byte[] buf, short off);

    /** Ký len byte tại buf[off], ghi chữ ký 256 byte vào buf[0]. */
    short signTx(byte[] buf, short off, short len);
}
