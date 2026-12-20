package com.hospital.card;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/**
 * Nhận PIN gõ trên web bệnh nhân. Trình duyệt mã hóa bằng RSA-OAEP (SHA-256) với khóa công khai này,
 * nên chỉ chip giải mã được, máy chủ và trạm thẻ chỉ chuyển byte.
 * Dùng cặp khóa RIÊNG, không dùng chung khóa ký: một khóa chỉ làm một việc.
 * Nhiều thẻ không có sẵn OAEP nên tự bóc lớp OAEP theo RFC 8017 mục 7.1.2.
 */
final class PinUnwrap {
    private static final short K = 256;   // độ dài khối RSA-2048
    private static final short H = 32;    // độ dài SHA-256
    private static final short DB = K - H - 1;
    // SHA-256 của nhãn rỗng
    private static final byte[] LHASH = {
        (byte) 0xe3, (byte) 0xb0, (byte) 0xc4, 0x42, (byte) 0x98, (byte) 0xfc, 0x1c, 0x14,
        (byte) 0x9a, (byte) 0xfb, (byte) 0xf4, (byte) 0xc8, (byte) 0x99, 0x6f, (byte) 0xb9, 0x24,
        0x27, (byte) 0xae, 0x41, (byte) 0xe4, 0x64, (byte) 0x9b, (byte) 0x93, 0x4c,
        (byte) 0xa4, (byte) 0x95, (byte) 0x99, 0x1b, 0x78, 0x52, (byte) 0xb8, 0x55};

    final KeyPair keys = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_2048);
    private final Cipher rsa = Cipher.getInstance(Cipher.ALG_RSA_NOPAD, false);
    private final RandomData rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
    private final MessageDigest sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
    private final byte[] in = JCSystem.makeTransientByteArray(K, JCSystem.CLEAR_ON_RESET);
    private final byte[] em = JCSystem.makeTransientByteArray(K, JCSystem.CLEAR_ON_RESET);
    private final byte[] mask = JCSystem.makeTransientByteArray((short) (4 + H), JCSystem.CLEAR_ON_RESET);

    /** Bản mã 256 byte không vừa một APDU nên gửi làm hai nửa. */
    void receive(byte half, byte[] buf, short off) {
        Util.arrayCopyNonAtomic(buf, off, in, (short) (half * 128), (short) 128);
    }

    /** Giải mã, bỏ lớp OAEP, chép phần nội dung vào out[0..]. Trả về độ dài nội dung. */
    short decode(byte[] out) {
        rsa.init(keys.getPrivate(), Cipher.MODE_DECRYPT);
        short n = rsa.doFinal(in, (short) 0, K, em, (short) 0);
        Util.arrayFillNonAtomic(in, (short) 0, K, (byte) 0);
        if (n < K) { // một số bộ giải mã bỏ các byte 0 ở đầu, dồn về cho đủ 256 byte
            Util.arrayCopyNonAtomic(em, (short) 0, em, (short) (K - n), n);
            Util.arrayFillNonAtomic(em, (short) 0, (short) (K - n), (byte) 0);
        }
        mgf1((short) (1 + H), DB, (short) 1, H);   // seed = maskedSeed xor MGF1(maskedDB)
        mgf1((short) 1, H, (short) (1 + H), DB);   // DB = maskedDB xor MGF1(seed)
        short i = (short) (1 + 2 * H);
        while (i < K && em[i] == 0) {
            i++;
        }
        boolean bad = em[0] != 0 || i == K || em[i] != 1
                || Util.arrayCompare(em, (short) (1 + H), LHASH, (short) 0, H) != 0;
        if (bad) {
            Util.arrayFillNonAtomic(em, (short) 0, K, (byte) 0);
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        i++;
        short len = (short) (K - i);
        Util.arrayCopyNonAtomic(em, i, out, (short) 0, len);
        Util.arrayFillNonAtomic(em, (short) 0, K, (byte) 0);
        return len;
    }

    /** XOR MGF1-SHA256(em[seedOff..]) vào em[tOff..]. */
    private void mgf1(short seedOff, short seedLen, short tOff, short tLen) {
        short done = 0;
        for (short counter = 0; done < tLen; counter++) {
            Util.arrayFillNonAtomic(mask, (short) 0, (short) 4, (byte) 0);
            Util.setShort(mask, (short) 2, counter);
            sha.reset();
            sha.update(em, seedOff, seedLen);
            sha.doFinal(mask, (short) 0, (short) 4, mask, (short) 4);
            for (short j = 0; j < H && done < tLen; j++, done++) {
                em[(short) (tOff + done)] ^= mask[(short) (4 + j)];
            }
        }
    }

    void random(byte[] out) {
        rnd.generateData(out, (short) 0, (short) out.length);
    }

    void destroy() {
        keys.getPrivate().clearKey();
    }
}
