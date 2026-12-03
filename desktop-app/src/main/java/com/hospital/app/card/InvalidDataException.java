package com.hospital.app.card;

public class InvalidDataException extends CardException {
    public InvalidDataException(int sw, String message) {
        super(sw, message);
    }
}
