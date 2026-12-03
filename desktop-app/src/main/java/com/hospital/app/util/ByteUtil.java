package com.hospital.app.util;

import java.nio.charset.StandardCharsets;

public final class ByteUtil {

    private ByteUtil() {
    }

    public static byte[] ascii(String text) {
        return text == null ? new byte[0] : text.getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] packTwoPins(String firstPin, String secondPin) {
        byte[] p1 = ascii(firstPin);
        byte[] p2 = ascii(secondPin);
        byte[] data = new byte[2 + p1.length + p2.length];
        data[0] = (byte) p1.length;
        System.arraycopy(p1, 0, data, 1, p1.length);
        data[1 + p1.length] = (byte) p2.length;
        System.arraycopy(p2, 0, data, 2 + p1.length, p2.length);
        return data;
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02X", bytes[i] & 0xFF));
        }
        return sb.toString();
    }
}
