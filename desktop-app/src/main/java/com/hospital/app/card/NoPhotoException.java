package com.hospital.app.card;

public class NoPhotoException extends CardException {
    public NoPhotoException() {
        super(0x6A83, "Thẻ chưa có ảnh đại diện.");
    }
}
