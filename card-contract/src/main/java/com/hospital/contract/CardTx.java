package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Giao dịch do thẻ ký, đúng 27 byte. Tiền tính theo đơn vị 1.000 đồng. */
public record CardTx(TxType type, String cardCode, int seq, int amount, int balance, String code) {
    public static final int LENGTH = 27;

    public static CardTx decode(byte[] b) {
        if (b == null || b.length != LENGTH || b[0] != 'T' || b[1] != 'X') {
            throw new IllegalArgumentException("Không phải giao dịch của thẻ");
        }
        ByteBuffer in = ByteBuffer.wrap(b, 2, LENGTH - 2);
        TxType type = TxType.of(in.get());
        String card = text(in, 10);
        int seq = in.getShort();
        int amount = in.getShort();
        int balance = in.getShort();
        return new CardTx(type, card, seq, amount, balance, text(in, 8));
    }

    public byte[] encode() {
        return ByteBuffer.allocate(LENGTH).put((byte) 'T').put((byte) 'X').put((byte) type.code)
                .put(Order.ascii(cardCode, 10)).putShort((short) seq).putShort((short) amount)
                .putShort((short) balance).put(Order.ascii(code, 8)).array();
    }

    private static String text(ByteBuffer in, int len) {
        byte[] b = new byte[len];
        in.get(b);
        return new String(b, StandardCharsets.US_ASCII);
    }
}
