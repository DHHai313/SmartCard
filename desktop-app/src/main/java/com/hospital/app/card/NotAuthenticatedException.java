package com.hospital.app.card;

public class NotAuthenticatedException extends CardException {
    public NotAuthenticatedException() {
        super(0x6982, "Chưa xác thực mã PIN. Vui lòng nhập mã PIN để tiếp tục.");
    }
}
