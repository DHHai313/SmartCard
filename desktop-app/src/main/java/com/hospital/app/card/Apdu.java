package com.hospital.app.card;

public final class Apdu {

    private Apdu() {
    }

    /**
     * Tạo mảng byte lệnh APDU chuẩn ngắn (ISO 7816-4):
     * - Nếu data == null: CLA INS P1 P2 00 (Case 2, Le = 256)
     * - Nếu data.length == 0: CLA INS P1 P2 (Case 1, không có dữ liệu)
     * - Ngược lại: CLA INS P1 P2 Lc data (Case 3)
     */
    public static byte[] build(int cla, int ins, int p1, int p2, byte[] data) {
        if (data == null) {
            return new byte[]{(byte) cla, (byte) ins, (byte) p1, (byte) p2, 0x00};
        }
        if (data.length == 0) {
            return new byte[]{(byte) cla, (byte) ins, (byte) p1, (byte) p2};
        }
        if (data.length > 255) {
            throw new IllegalArgumentException("Độ dài APDU vượt quá 255 byte: " + data.length);
        }
        byte[] apdu = new byte[5 + data.length];
        apdu[0] = (byte) cla;
        apdu[1] = (byte) ins;
        apdu[2] = (byte) p1;
        apdu[3] = (byte) p2;
        apdu[4] = (byte) data.length;
        System.arraycopy(data, 0, apdu, 5, data.length);
        return apdu;
    }

    /**
     * Tạo lệnh Case 4 (có cả dữ liệu gửi đi và nhận dữ liệu trả về tối đa 256 byte, Le = 0x00),
     * dùng cho lệnh như SIGN_AUTH (gửi challenge 16..64 byte, nhận chữ ký RSA 256 byte).
     */
    public static byte[] buildCase4(int cla, int ins, int p1, int p2, byte[] data) {
        if (data == null || data.length == 0) {
            return build(cla, ins, p1, p2, null);
        }
        if (data.length > 255) {
            throw new IllegalArgumentException("Độ dài APDU vượt quá 255 byte: " + data.length);
        }
        byte[] apdu = new byte[6 + data.length];
        apdu[0] = (byte) cla;
        apdu[1] = (byte) ins;
        apdu[2] = (byte) p1;
        apdu[3] = (byte) p2;
        apdu[4] = (byte) data.length;
        System.arraycopy(data, 0, apdu, 5, data.length);
        apdu[5 + data.length] = 0x00; // Le = 256
        return apdu;
    }
}
