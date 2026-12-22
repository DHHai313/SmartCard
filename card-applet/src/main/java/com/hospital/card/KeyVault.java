package com.hospital.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/** Giữ khóa dữ liệu DEK: sinh, bọc bằng PIN và PUK, mở, bọc lại, mã hóa, giải mã. */
final class KeyVault {
    static final short BLK = 16;
    static final byte SLOT_PIN = 0;
    static final byte SLOT_PUK = 1;

    // Một ngăn 32 byte = salt 16 byte + DEK đã bọc 16 byte
    private static final short SLOT = 32;
    // Vị trí trong mảng RAM tmp
    private static final short T_KEK = 0;
    private static final short T_DEK = 16;
    private static final short T_SLOT = 32;
    private static final short T_HASH = 64;
    private static final short T_SIZE = 96;

    private final AESKey dek;
    private final AESKey kek;
    private final Cipher cbc;
    private final Cipher ecb;
    private final MessageDigest sha;
    private final RandomData rnd;
    private final Kdf kdf;
    private final byte[] tmp;
    private final byte[] saltTmp;

    private final byte[] slots = new byte[(short) (2 * SLOT)];
    private final byte[] check = new byte[4];

    KeyVault() {
        dek = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        kek = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        cbc = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        ecb = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        kdf = new Kdf();
        tmp = JCSystem.makeTransientByteArray(T_SIZE, JCSystem.CLEAR_ON_RESET);
        saltTmp = JCSystem.makeTransientByteArray(BLK, JCSystem.CLEAR_ON_RESET);
    }

    /** Phát hành: sinh DEK mới và lưu 4 byte kiểm tra. DEK đang mở trong RAM. */
    void create() {
        rnd.generateData(tmp, T_DEK, BLK);
        dek.setKey(tmp, T_DEK);
        sha.reset();
        sha.doFinal(tmp, T_DEK, BLK, tmp, T_HASH);
        Util.arrayCopy(tmp, T_HASH, check, (short) 0, (short) 4);
        wipeTmp();
    }

    /** Chuẩn bị bản bọc mới trong RAM. Gọi commitWrap trong transaction để lưu. */
    void prepareWrap(byte[] secret, short off, short len) {
        rnd.generateData(saltTmp, (short) 0, BLK);
        kdf.derive(secret, off, len, saltTmp, tmp, T_KEK);
        kek.setKey(tmp, T_KEK);
        dek.getKey(tmp, T_DEK);
        Util.arrayCopyNonAtomic(saltTmp, (short) 0, tmp, T_SLOT, BLK);
        ecb.init(kek, Cipher.MODE_ENCRYPT);
        ecb.doFinal(tmp, T_DEK, BLK, tmp, (short) (T_SLOT + BLK));
        kek.clearKey();
    }

    void commitWrap(byte slot) {
        Util.arrayCopy(tmp, T_SLOT, slots, (short) (slot * SLOT), SLOT);
    }

    /** Mở DEK vào RAM. Trả về false nếu 4 byte kiểm tra không khớp. */
    boolean open(byte slot, byte[] secret, short off, short len) {
        short base = (short) (slot * SLOT);
        Util.arrayCopyNonAtomic(slots, base, saltTmp, (short) 0, BLK);
        kdf.derive(secret, off, len, saltTmp, tmp, T_KEK);
        kek.setKey(tmp, T_KEK);
        ecb.init(kek, Cipher.MODE_DECRYPT);
        ecb.doFinal(slots, (short) (base + BLK), BLK, tmp, T_DEK);
        kek.clearKey();
        sha.reset();
        sha.doFinal(tmp, T_DEK, BLK, tmp, T_HASH);
        boolean ok = Util.arrayCompare(tmp, T_HASH, check, (short) 0, (short) 4) == 0;
        if (ok) {
            dek.setKey(tmp, T_DEK);
        }
        wipeTmp();
        return ok;
    }

    void close() {
        dek.clearKey();
        wipeTmp();
    }

    void wipeTmp() {
        Util.arrayFillNonAtomic(tmp, (short) 0, T_SIZE, (byte) 0);
    }

    void destroy() {
        Util.arrayFillNonAtomic(slots, (short) 0, (short) slots.length, (byte) 0);
        Util.arrayFillNonAtomic(check, (short) 0, (short) 4, (byte) 0);
        close();
    }

    static short padLen(short len) {
        return (short) ((short) (len + 15) & (short) 0xFFF0);
    }

    /** Mã hóa in[inOff..] (tự đệm số 0). Ghi IV ngẫu nhiên rồi tới bản mã vào out. */
    short encrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        short padded = padLen(len);
        Util.arrayFillNonAtomic(in, (short) (inOff + len), (short) (padded - len), (byte) 0);
        rnd.generateData(saltTmp, (short) 0, BLK);
        Util.arrayCopyNonAtomic(saltTmp, (short) 0, out, outOff, BLK);
        cbc.init(dek, Cipher.MODE_ENCRYPT, saltTmp, (short) 0, BLK);
        return (short) (BLK + cbc.doFinal(in, inOff, padded, out, (short) (outOff + BLK)));
    }

    /** Ngược lại với encrypt. len là độ dài thật của dữ liệu. */
    void decrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        cbc.init(dek, Cipher.MODE_DECRYPT, in, inOff, BLK);
        cbc.doFinal(in, (short) (inOff + BLK), padLen(len), out, outOff);
    }
}
