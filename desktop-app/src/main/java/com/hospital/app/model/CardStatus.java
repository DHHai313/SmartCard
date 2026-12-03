package com.hospital.app.model;

public record CardStatus(
        CardState state,
        int pinTriesRemaining,
        boolean pinValidated,
        int protocolVersion,
        boolean hasRsaKey,
        boolean hasPhoto
) {
    public static CardStatus fromBytes(byte[] raw) {
        if (raw == null || raw.length < 5) {
            throw new IllegalArgumentException("Dữ liệu GET_STATUS không hợp lệ");
        }
        CardState st = CardState.fromCode(raw[0] & 0xFF);
        int tries = raw[1] & 0xFF;
        boolean validated = (raw[2] & 0xFF) == 1;
        int version = raw[3] & 0xFF;
        int flags = raw[4] & 0xFF;
        return new CardStatus(st, tries, validated, version, (flags & 0x01) != 0, (flags & 0x02) != 0);
    }
}
