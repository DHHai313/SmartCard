package com.hospital.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.MessageDigest;

/** PBKDF2-HMAC-SHA256, lấy 16 byte đầu làm khóa AES-128. */
final class Kdf {
    static final short ITERATIONS = 1000;

    private static final short BLOCK = 64;
    private static final short HASH = 32;
    // Vị trí trong mảng RAM w: khóa đã đệm | U | T
    private static final short U = 64;
    private static final short T = 96;

    private final MessageDigest sha;
    private final byte[] w;
    private final byte[] pad;

    Kdf() {
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        w = JCSystem.makeTransientByteArray((short) 128, JCSystem.CLEAR_ON_RESET);
        pad = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_RESET);
    }

    void derive(byte[] secret, short off, short len, byte[] salt, byte[] out, short outOff) {
        Util.arrayFillNonAtomic(w, (short) 0, (short) 128, (byte) 0);
        Util.arrayCopyNonAtomic(secret, off, w, (short) 0, len);

        // U1 = HMAC(secret, salt || 00 00 00 01)
        Util.arrayCopyNonAtomic(salt, (short) 0, w, U, (short) 16);
        w[(short) (U + 19)] = 1;
        hmac((short) 20);
        Util.arrayCopyNonAtomic(w, U, w, T, HASH);

        // Ui = HMAC(secret, Ui-1), T = U1 xor U2 xor ...
        for (short i = 1; i < ITERATIONS; i++) {
            hmac(HASH);
            for (short j = 0; j < HASH; j++) {
                w[(short) (T + j)] ^= w[(short) (U + j)];
            }
        }
        Util.arrayCopyNonAtomic(w, T, out, outOff, (short) 16);
        Util.arrayFillNonAtomic(w, (short) 0, (short) 128, (byte) 0);
        Util.arrayFillNonAtomic(pad, (short) 0, BLOCK, (byte) 0);
    }

    /** w[U..U+32] = HMAC-SHA256(khóa, w[U..U+len]) */
    private void hmac(short len) {
        xorKey((byte) 0x36);
        sha.reset();
        sha.update(pad, (short) 0, BLOCK);
        sha.doFinal(w, U, len, w, U);
        xorKey((byte) 0x5C);
        sha.reset();
        sha.update(pad, (short) 0, BLOCK);
        sha.doFinal(w, U, HASH, w, U);
    }

    private void xorKey(byte value) {
        for (short i = 0; i < BLOCK; i++) {
            pad[i] = (byte) (w[i] ^ value);
        }
    }
}
