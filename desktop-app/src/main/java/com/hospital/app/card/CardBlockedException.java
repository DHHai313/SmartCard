package com.hospital.app.card;

public class CardBlockedException extends CardException {
    public CardBlockedException() {
        super(0x6983, "Thẻ đã bị khóa do nhập sai PIN quá số lần quy định. Vui lòng liên hệ Quản trị viên để mở khóa.");
    }
}
