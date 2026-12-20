package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Lệnh cộng tiền do máy chủ ký, đúng 25 byte. */
public record Order(TxType type, String cardCode, int seq, int amount, String code) {
    public static final int LENGTH = 25;

    public byte[] encode() {
        return ByteBuffer.allocate(LENGTH).put((byte) 'O').put((byte) 'D').put((byte) type.code)
                .put(ascii(cardCode, 10)).putShort((short) seq).putShort((short) amount)
                .put(ascii(code, 8)).array();
    }

    static byte[] ascii(String s, int len) {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        if (b.length != len) {
            throw new IllegalArgumentException("Cần đúng " + len + " ký tự: " + s);
        }
        return b;
    }
}
