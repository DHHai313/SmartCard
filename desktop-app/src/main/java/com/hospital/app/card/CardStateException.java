package com.hospital.app.card;

public class CardStateException extends CardException {
    public CardStateException() {
        super(0x6985, "Trạng thái thẻ hiện tại không cho phép thực hiện thao tác này.");
    }
}
