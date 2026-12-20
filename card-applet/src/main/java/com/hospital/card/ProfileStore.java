package com.hospital.card;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;

/** Vùng nhớ lâu dài chứa hồ sơ và ảnh. Mọi thứ ở đây đều là bản mã. */
final class ProfileStore {
    // Chỉ số là mã trường (tag). Giá trị là độ dài tối đa, tính bằng byte.
    private static final short[] MAX = {0, 10, 64, 4, 96, 15, 1, 1, 12, 128, 160, 160, 4};
    static final byte TAG_LAST = 12;

    static final short CHUNK = 224;          // 14 khối AES
    private static final short CHUNK_ENC = 240; // IV 16 + 224
    private static final short CHUNKS = 28;  // 28 x 224 = 6272 >= 6144
    static final short PHOTO_MAX = 6144;

    private final KeyVault vault;
    private final short[] offsets = new short[(short) (TAG_LAST + 1)];
    private final short[] lengths = new short[(short) (TAG_LAST + 1)];
    private final byte[] fields;
    private final byte[] photo = new byte[(short) (CHUNKS * CHUNK_ENC)];
    private final byte[] ram;
    private short photoLen;

    ProfileStore(KeyVault vault) {
        this.vault = vault;
        short off = 0;
        for (short t = 1; t <= TAG_LAST; t++) {
            offsets[t] = off;
            off = (short) (off + KeyVault.BLK + KeyVault.padLen(MAX[t]));
        }
        fields = new byte[off];
        ram = JCSystem.makeTransientByteArray(CHUNK_ENC, JCSystem.CLEAR_ON_RESET);
    }

    void writeField(byte tag, byte[] buf, short off, short len) {
        checkTag(tag);
        if (len > MAX[tag]) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short encLen = 0;
        if (len > 0) {
            encLen = vault.encrypt(buf, off, len, ram, (short) 0);
        }
        JCSystem.beginTransaction();
        if (encLen > 0) {
            Util.arrayCopy(ram, (short) 0, fields, offsets[tag], encLen);
        }
        lengths[tag] = len;
        JCSystem.commitTransaction();
    }

    short readField(byte tag, byte[] out) {
        checkTag(tag);
        short len = lengths[tag];
        if (len > 0) {
            vault.decrypt(fields, offsets[tag], len, out, (short) 0);
        }
        return len;
    }

    void writePhotoChunk(short index, byte[] buf, short off, short len) {
        checkChunk(index);
        if (len <= 0 || len > CHUNK) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        photoLen = 0; // ảnh chỉ hợp lệ lại sau khi chốt
        short encLen = vault.encrypt(buf, off, len, ram, (short) 0);
        Util.arrayCopyNonAtomic(ram, (short) 0, photo, (short) (index * CHUNK_ENC), encLen);
    }

    void commitPhoto(short total) {
        if (total < 0 || total > PHOTO_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        photoLen = total;
    }

    short photoLength() {
        return photoLen;
    }

    short readPhotoChunk(short index, byte[] out) {
        checkChunk(index);
        short left = (short) (photoLen - (short) (index * CHUNK));
        if (left <= 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short len = left < CHUNK ? left : CHUNK;
        vault.decrypt(photo, (short) (index * CHUNK_ENC), len, out, (short) 0);
        return len;
    }

    void erase() {
        photoLen = 0;
        for (short t = 1; t <= TAG_LAST; t++) {
            lengths[t] = 0;
        }
        Util.arrayFillNonAtomic(fields, (short) 0, (short) fields.length, (byte) 0);
        Util.arrayFillNonAtomic(photo, (short) 0, (short) photo.length, (byte) 0);
    }

    private static void checkTag(byte tag) {
        if (tag < 1 || tag > TAG_LAST) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }

    private static void checkChunk(short index) {
        if (index < 0 || index >= CHUNKS) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }
}
