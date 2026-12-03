package com.hospital.app.card;

public class WrongPinException extends CardException {
    private final int triesLeft;

    public WrongPinException(int triesLeft) {
        super(0x63C0 | (triesLeft & 0x0F),
                triesLeft > 0
                        ? "Mã PIN không chính xác. Còn " + triesLeft + " lần thử."
                        : "Mã PIN không chính xác. Đã hết số lần thử và thẻ đã bị khóa.");
        this.triesLeft = triesLeft;
    }

    public int getTriesLeft() {
        return triesLeft;
    }
}
