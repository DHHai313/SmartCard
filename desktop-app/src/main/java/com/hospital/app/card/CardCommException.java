package com.hospital.app.card;

public class CardCommException extends CardException {
    public CardCommException(String message) {
        super(message);
    }

    public CardCommException(String message, Throwable cause) {
        super(message, cause);
    }
}
