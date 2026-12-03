package com.hospital.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.CryptoException;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

final class SecureStore {
    static final short BLK = 16;
    static final short CHUNK = 240;

    private final AESKey dek;
    private final AESKey kek;
    private final Cipher cbc;
    private final Cipher ecb;
    private final MessageDigest sha;
    private final RandomData rnd;
    private final byte[] tmp;
    private final boolean[] loaded;
    private final byte[] saltU;
    private final byte[] wrapU;
    private final byte[] saltA;
    private final byte[] wrapA;

    SecureStore() {
        dek = buildAesKey();
        kek = buildAesKey();
        cbc = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        ecb = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        tmp = JCSystem.makeTransientByteArray((short) 48, JCSystem.CLEAR_ON_DESELECT);
        loaded = JCSystem.makeTransientBooleanArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        saltU = new byte[BLK];
        wrapU = new byte[BLK];
        saltA = new byte[BLK];
        wrapA = new byte[BLK];
    }

    private static AESKey buildAesKey() {
        try {
            return (AESKey) KeyBuilder.buildKey(
                    KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
        } catch (CryptoException ex) {
            return (AESKey) KeyBuilder.buildKey(
                    KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false);
        }
    }

    static short padLen(short len) {
        return (short) ((short) (len + 15) & (short) 0xFFF0);
    }

    boolean isLoaded() {
        return loaded[0];
    }

    void randomBytes(byte[] b, short off, short len) {
        rnd.generateData(b, off, len);
    }

    /** Sinh DEK mới, bọc bằng PIN Admin và PIN người dùng (cả hai nằm trong buffer b). */
    void create(byte[] b, short aOff, short aLen, short uOff, short uLen) {
        rnd.generateData(tmp, (short) 32, BLK);
        dek.setKey(tmp, (short) 32);
        wrapWith(b, aOff, aLen, saltA, wrapA);
        wrapWith(b, uOff, uLen, saltU, wrapU);
        loaded[0] = true;
        wipeTmp();
    }

    /** Gọi sau khi PIN đã được OwnerPIN xác nhận đúng. user = true dùng bản bọc của PIN người dùng. */
    void unlock(byte[] pin, short off, short len, boolean user) {
        derive(pin, off, len, user ? saltU : saltA);
        ecb.init(kek, Cipher.MODE_DECRYPT);
        ecb.doFinal(user ? wrapU : wrapA, (short) 0, BLK, tmp, (short) 32);
        dek.setKey(tmp, (short) 32);
        loaded[0] = true;
        wipeTmp();
    }

    /** Bọc lại DEK đang mở bằng PIN người dùng mới. */
    void rewrapUser(byte[] pin, short off, short len) {
        wrapWith(pin, off, len, saltU, wrapU);
        wipeTmp();
    }

    void lock() {
        dek.clearKey();
        kek.clearKey();
        loaded[0] = false;
        wipeTmp();
    }

    void erase() {
        Util.arrayFillNonAtomic(saltU, (short) 0, BLK, (byte) 0);
        Util.arrayFillNonAtomic(wrapU, (short) 0, BLK, (byte) 0);
        Util.arrayFillNonAtomic(saltA, (short) 0, BLK, (byte) 0);
        Util.arrayFillNonAtomic(wrapA, (short) 0, BLK, (byte) 0);
        lock();
    }

    /** Mã hóa len byte (len > 0) tại in[inOff], đệm số 0 ngay trong in. Ghi IV || bản mã vào out. */
    short encrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        short padded = padLen(len);
        Util.arrayFillNonAtomic(in, (short) (inOff + len), (short) (padded - len), (byte) 0);
        rnd.generateData(out, outOff, BLK);
        cbc.init(dek, Cipher.MODE_ENCRYPT, out, outOff, BLK);
        cbc.doFinal(in, inOff, padded, out, (short) (outOff + BLK));
        return (short) (padded + BLK);
    }

    /** Giải mã trường có độ dài thật len. Kết quả (đã đệm) nằm ở out[outOff ..]. */
    void decrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        cbc.init(dek, Cipher.MODE_DECRYPT, in, inOff, BLK);
        cbc.doFinal(in, (short) (inOff + BLK), padLen(len), out, outOff);
    }

    void encryptChunk(byte[] nonce, short idx, byte[] in, short inOff, byte[] out, short outOff) {
        chunkIv(nonce, idx);
        cbc.init(dek, Cipher.MODE_ENCRYPT, tmp, (short) 16, BLK);
        cbc.doFinal(in, inOff, CHUNK, out, outOff);
    }

    void decryptChunk(byte[] nonce, short idx, byte[] in, short inOff, byte[] out, short outOff) {
        chunkIv(nonce, idx);
        cbc.init(dek, Cipher.MODE_DECRYPT, tmp, (short) 16, BLK);
        cbc.doFinal(in, inOff, CHUNK, out, outOff);
    }

    private void chunkIv(byte[] nonce, short idx) {
        Util.arrayCopyNonAtomic(nonce, (short) 0, tmp, (short) 0, (short) 12);
        Util.setShort(tmp, (short) 12, (short) 0);
        Util.setShort(tmp, (short) 14, idx);
        ecb.init(dek, Cipher.MODE_ENCRYPT);
        ecb.doFinal(tmp, (short) 0, BLK, tmp, (short) 16);
    }

    private void derive(byte[] pin, short off, short len, byte[] salt) {
        sha.reset();
        sha.update(salt, (short) 0, BLK);
        sha.doFinal(pin, off, len, tmp, (short) 0);
        kek.setKey(tmp, (short) 0);
    }

    private void wrapWith(byte[] pin, short off, short len, byte[] salt, byte[] wrap) {
        rnd.generateData(salt, (short) 0, BLK);
        derive(pin, off, len, salt);
        dek.getKey(tmp, (short) 32);
        ecb.init(kek, Cipher.MODE_ENCRYPT);
        ecb.doFinal(tmp, (short) 32, BLK, wrap, (short) 0);
    }

    private void wipeTmp() {
        Util.arrayFillNonAtomic(tmp, (short) 0, (short) 48, (byte) 0);
    }
}
