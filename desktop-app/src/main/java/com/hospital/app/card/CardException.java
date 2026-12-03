package com.hospital.app.card;

public class CardException extends RuntimeException {
    private final int statusWord;

    public CardException(String message) {
        super(message);
        this.statusWord = 0;
    }

    public CardException(String message, Throwable cause) {
        super(message, cause);
        this.statusWord = 0;
    }

    public CardException(int statusWord, String message) {
        super(message);
        this.statusWord = statusWord;
    }

    public int getStatusWord() {
        return statusWord;
    }
}
