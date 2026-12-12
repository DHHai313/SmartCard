package com.hospital.card;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

public class PatientCardApplet extends Applet {

    private static final byte CLA_PROP = (byte) 0x80;
    private static final byte INS_GET_STATUS = 0x10;
    private static final byte INS_ISSUE = 0x11;
    private static final byte INS_GEN_KEYS = 0x12;
    private static final byte INS_WIPE = 0x13;
    private static final byte INS_LOCK = 0x14;
    private static final byte INS_VERIFY = 0x20;
    private static final byte INS_CHANGE_PIN = 0x24;
    private static final byte INS_UNBLOCK = 0x2C;
    private static final byte INS_GET_PUBKEY = 0x30;
    private static final byte INS_SIGN_AUTH = 0x32;
    private static final byte INS_WRITE = 0x40;
    private static final byte INS_READ = 0x42;
    private static final byte INS_PHOTO_WRITE = 0x44;
    private static final byte INS_PHOTO_COMMIT = 0x45;
    private static final byte INS_PHOTO_READ = 0x46;
    private static final byte INS_PHOTO_INFO = 0x47;

    private static final byte STATE_BLANK = 0;
    private static final byte STATE_ACTIVE = 1;
    private static final byte STATE_LOCKED = 2;

    private static final byte PIN_TRY_LIMIT = 3;
    private static final byte ADMIN_TRY_LIMIT = 5;
    private static final byte PIN_MIN = 4;
    private static final byte PIN_MAX = 8;
    private static final byte VERSION = 2;

    private static final short SW_PIN_BLOCKED = (short) 0x6983;

    private static final byte TAG_COUNT = 12;
    private static final byte TAG_PHOTO = 11;
    private static final byte TAG_CONSENT = 12;
    private static final byte[] MAX_LEN = {0, 16, 64, 4, 1, 1, 15, 96, 96, 16, 96, 0, 1};

    private static final short CHUNK = SecureStore.CHUNK;
    private static final short PHOTO_CHUNKS = 26;
    private static final short PHOTO_MAX = 6144;
    private static final byte[] PFX_AUTH = {0x41, 0x55, 0x54, 0x48};

    private final OwnerPIN userPin;
    private final OwnerPIN adminPin;
    private final SecureStore sec;
    private final byte[] store;
    private final byte[] fieldLen;
    private final byte[] photo;
    private final byte[] photoNonce;
    private final short[] fieldOff;
    private final short[] pos;
    private final KeyPair rsa;
    private final Signature sig;
    private final byte[] flag;
    private short photoLen;
    private byte state;
    private boolean keysReady;

    private PatientCardApplet() {
        userPin = new OwnerPIN(PIN_TRY_LIMIT, PIN_MAX);
        adminPin = new OwnerPIN(ADMIN_TRY_LIMIT, PIN_MAX);
        sec = new SecureStore();
        photoNonce = new byte[12];
        rsa = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_2048);
        sig = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
        flag = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);

        fieldOff = new short[(short) (TAG_COUNT + 1)];
        short off = 0;
        for (short t = 1; t <= TAG_COUNT; t = (short) (t + 1)) {
            fieldOff[t] = off;
            if (MAX_LEN[t] != 0) {
                off = (short) (off + SecureStore.BLK + SecureStore.padLen(MAX_LEN[t]));
            }
        }
        store = new byte[off];
        fieldLen = new byte[(short) (TAG_COUNT + 1)];
        photo = new byte[(short) (PHOTO_CHUNKS * CHUNK)];
        pos = JCSystem.makeTransientShortArray((short) 4, JCSystem.CLEAR_ON_DESELECT);
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        PatientCardApplet applet = new PatientCardApplet();
        if (bArray == null || bLength == 0 || bArray[bOffset] == 0) {
            applet.register();
        } else {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        }
    }

    public void deselect() {
        userPin.reset();
        adminPin.reset();
        sec.lock();
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA_PROP) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_GET_STATUS:
                getStatus(apdu);
                break;
            case INS_ISSUE:
                issueCard(apdu);
                break;
            case INS_GEN_KEYS:
                genKeys(apdu);
                break;
            case INS_WIPE:
                wipeCard(apdu);
                break;
            case INS_LOCK:
                lockCard(apdu);
                break;
            case INS_VERIFY:
                verifyPin(apdu);
                break;
            case INS_CHANGE_PIN:
                changePin(apdu);
                break;
            case INS_UNBLOCK:
                unblockPin(apdu);
                break;
            case INS_GET_PUBKEY:
                getPubKey(apdu);
                break;
            case INS_SIGN_AUTH:
                signAuth(apdu);
                break;
            case INS_WRITE:
                writeField(apdu);
                break;
            case INS_READ:
                readField(apdu);
                break;
            case INS_PHOTO_WRITE:
                photoWrite(apdu);
                break;
            case INS_PHOTO_COMMIT:
                photoCommit(apdu);
                break;
            case INS_PHOTO_READ:
                photoRead(apdu);
                break;
            case INS_PHOTO_INFO:
                photoInfo(apdu);
                break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    private void getStatus(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        buf[0] = state;
        buf[1] = userPin.getTriesRemaining();
        buf[2] = userPin.isValidated() ? (byte) 1 : (byte) 0;
        buf[3] = VERSION;
        buf[4] = (byte) ((photoLen > 0 ? 2 : 0) | (keysReady ? 1 : 0));
        apdu.setOutgoingAndSend((short) 0, (short) 5);
    }

    private void issueCard(APDU apdu) {
        if (state != STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receive(apdu);
        byte[] buf = apdu.getBuffer();
        parseTwoPins(buf, lc);
        checkPinFormat(buf, pos[0], pos[1]);
        checkPinFormat(buf, pos[2], pos[3]);
        adminPin.update(buf, pos[0], (byte) pos[1]);
        userPin.update(buf, pos[2], (byte) pos[3]);
        userPin.check(buf, pos[2], (byte) pos[3]);
        sec.create(buf, pos[0], pos[1], pos[2], pos[3]);
        buf[0] = (byte) 3;
        sec.encrypt(buf, (short) 0, (short) 1, store, fieldOff[TAG_CONSENT]);
        fieldLen[TAG_CONSENT] = (byte) 1;
        state = STATE_ACTIVE;
    }

    private void genKeys(APDU apdu) {
        requireValidated();
        if (keysReady) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        rsa.genKeyPair();
        keysReady = true;
    }

    private void requireKeys() {
        if (state != STATE_ACTIVE || !keysReady) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void getPubKey(APDU apdu) {
        requireKeys();
        byte[] buf = apdu.getBuffer();
        RSAPublicKey pub = (RSAPublicKey) rsa.getPublic();
        short n;
        if (buf[ISO7816.OFFSET_P1] == 0) {
            n = pub.getModulus(buf, (short) 0);
        } else if (buf[ISO7816.OFFSET_P1] == 1) {
            n = pub.getExponent(buf, (short) 0);
        } else {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
            return;
        }
        apdu.setOutgoingAndSend((short) 0, n);
    }

    private void signAuth(APDU apdu) {
        requireKeys();
        short lc = receive(apdu);
        if (lc < 16 || lc > 64) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] buf = apdu.getBuffer();
        flag[0] = userPin.isValidated() ? (byte) 1 : (byte) 0;
        sig.init(rsa.getPrivate(), Signature.MODE_SIGN);
        sig.update(PFX_AUTH, (short) 0, (short) 4);
        sig.update(flag, (short) 0, (short) 1);
        sig.update(buf, ISO7816.OFFSET_CDATA, lc);
        short n = sig.sign(PFX_AUTH, (short) 0, (short) 0, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, n);
    }

    private void checkAdmin(APDU apdu) {
        if (state == STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (adminPin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        short lc = receive(apdu);
        if (lc > PIN_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] buf = apdu.getBuffer();
        if (!adminPin.check(buf, ISO7816.OFFSET_CDATA, (byte) lc)) {
            pinFailed(adminPin, false);
        }
    }

    private void lockCard(APDU apdu) {
        if (state != STATE_ACTIVE) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        checkAdmin(apdu);
        userPin.reset();
        adminPin.reset();
        sec.lock();
        state = STATE_LOCKED;
    }

    private void wipeCard(APDU apdu) {
        checkAdmin(apdu);
        Util.arrayFillNonAtomic(store, (short) 0, (short) store.length, (byte) 0);
        Util.arrayFillNonAtomic(fieldLen, (short) 0, (short) fieldLen.length, (byte) 0);
        Util.arrayFillNonAtomic(photo, (short) 0, (short) photo.length, (byte) 0);
        Util.arrayFillNonAtomic(photoNonce, (short) 0, (short) photoNonce.length, (byte) 0);
        photoLen = 0;
        if (keysReady) {
            rsa.getPrivate().clearKey();
            rsa.getPublic().clearKey();
            keysReady = false;
        }
        sec.erase();
        userPin.reset();
        adminPin.reset();
        state = STATE_BLANK;
    }

    private void verifyPin(APDU apdu) {
        if (state == STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (state == STATE_LOCKED || userPin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        short lc = receive(apdu);
        byte[] buf = apdu.getBuffer();
        if (lc > PIN_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!userPin.check(buf, ISO7816.OFFSET_CDATA, (byte) lc)) {
            sec.lock();
            pinFailed(userPin, true);
        }
        sec.unlock(buf, ISO7816.OFFSET_CDATA, lc, true);
    }

    private void changePin(APDU apdu) {
        requireValidated();
        short lc = receive(apdu);
        byte[] buf = apdu.getBuffer();
        parseTwoPins(buf, lc);
        checkPinFormat(buf, pos[2], pos[3]);
        if (pos[1] == pos[3] && Util.arrayCompare(buf, pos[0], buf, pos[2], pos[1]) == 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (!userPin.check(buf, pos[0], (byte) pos[1])) {
            sec.lock();
            pinFailed(userPin, true);
        }
        JCSystem.beginTransaction();
        sec.rewrapUser(buf, pos[2], pos[3]);
        userPin.update(buf, pos[2], (byte) pos[3]);
        JCSystem.commitTransaction();
        userPin.check(buf, pos[2], (byte) pos[3]);
    }

    private void unblockPin(APDU apdu) {
        if (state == STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (adminPin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        short lc = receive(apdu);
        byte[] buf = apdu.getBuffer();
        parseTwoPins(buf, lc);
        checkPinFormat(buf, pos[2], pos[3]);
        if (!adminPin.check(buf, pos[0], (byte) pos[1])) {
            pinFailed(adminPin, false);
        }
        JCSystem.beginTransaction();
        sec.unlock(buf, pos[0], pos[1], false);
        sec.rewrapUser(buf, pos[2], pos[3]);
        userPin.update(buf, pos[2], (byte) pos[3]);
        state = STATE_ACTIVE;
        JCSystem.commitTransaction();
        sec.lock();
        adminPin.reset();
    }

    private void writeField(APDU apdu) {
        requireValidated();
        byte[] buf = apdu.getBuffer();
        short tag = (short) (buf[ISO7816.OFFSET_P1] & 0xFF);
        checkTag(tag);
        short lc = receive(apdu);
        if (lc > MAX_LEN[tag]) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        JCSystem.beginTransaction();
        if (lc == 0) {
            fieldLen[tag] = (byte) 0;
        } else {
            sec.encrypt(buf, ISO7816.OFFSET_CDATA, lc, store, fieldOff[tag]);
            fieldLen[tag] = (byte) lc;
        }
        JCSystem.commitTransaction();
    }

    private void readField(APDU apdu) {
        requireValidated();
        byte[] buf = apdu.getBuffer();
        short tag = (short) (buf[ISO7816.OFFSET_P1] & 0xFF);
        checkTag(tag);
        short len = (short) (fieldLen[tag] & 0xFF);
        if (len == 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        sec.decrypt(store, fieldOff[tag], len, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    private void photoWrite(APDU apdu) {
        requireValidated();
        byte[] buf = apdu.getBuffer();
        short idx = Util.getShort(buf, ISO7816.OFFSET_P1);
        if (idx < 0 || idx >= PHOTO_CHUNKS) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short lc = receive(apdu);
        if (lc == 0 || lc > CHUNK) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (idx == 0) {
            photoLen = 0;
            sec.randomBytes(photoNonce, (short) 0, (short) 12);
        }
        if (lc < CHUNK) {
            Util.arrayFillNonAtomic(buf, (short) (ISO7816.OFFSET_CDATA + lc), (short) (CHUNK - lc), (byte) 0);
        }
        sec.encryptChunk(photoNonce, idx, buf, ISO7816.OFFSET_CDATA, photo, (short) (idx * CHUNK));
    }

    private void photoCommit(APDU apdu) {
        requireValidated();
        short lc = receive(apdu);
        byte[] buf = apdu.getBuffer();
        if (lc != 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short len = Util.getShort(buf, ISO7816.OFFSET_CDATA);
        if (len < 1 || len > PHOTO_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        photoLen = len;
    }

    private void photoRead(APDU apdu) {
        requireValidated();
        byte[] buf = apdu.getBuffer();
        if (photoLen == 0) {
            ISOException.throwIt(ISO7816.SW_RECORD_NOT_FOUND);
        }
        short idx = Util.getShort(buf, ISO7816.OFFSET_P1);
        if (idx < 0 || idx >= PHOTO_CHUNKS) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short start = (short) (idx * CHUNK);
        if (start >= photoLen) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short n = (short) (photoLen - start);
        if (n > CHUNK) {
            n = CHUNK;
        }
        sec.decryptChunk(photoNonce, idx, photo, start, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, n);
    }

    private void photoInfo(APDU apdu) {
        requireValidated();
        byte[] buf = apdu.getBuffer();
        Util.setShort(buf, (short) 0, photoLen);
        apdu.setOutgoingAndSend((short) 0, (short) 2);
    }

    private short receive(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short lc = (short) (buf[ISO7816.OFFSET_LC] & 0xFF);
        if (apdu.setIncomingAndReceive() != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return lc;
    }

    private void parseTwoPins(byte[] buf, short lc) {
        short base = ISO7816.OFFSET_CDATA;
        short end = (short) (base + lc);
        if (lc < 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short l1 = (short) (buf[base] & 0xFF);
        short p2 = (short) (base + 1 + l1);
        if (l1 > PIN_MAX || p2 >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short l2 = (short) (buf[p2] & 0xFF);
        if (l2 > PIN_MAX || (short) (p2 + 1 + l2) != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        pos[0] = (short) (base + 1);
        pos[1] = l1;
        pos[2] = (short) (p2 + 1);
        pos[3] = l2;
    }

    private void checkPinFormat(byte[] b, short off, short len) {
        if (len < PIN_MIN || len > PIN_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        for (short i = 0; i < len; i = (short) (i + 1)) {
            byte c = b[(short) (off + i)];
            if (c < 0x30 || c > 0x39) {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        }
    }

    private void pinFailed(OwnerPIN pin, boolean isUser) {
        short left = pin.getTriesRemaining();
        if (left == 0 && isUser) {
            state = STATE_LOCKED;
        }
        ISOException.throwIt((short) (0x63C0 | left));
    }

    private void requireValidated() {
        if (state == STATE_LOCKED) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        if (state != STATE_ACTIVE) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!userPin.isValidated()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        if (!sec.isLoaded()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
    }

    private void checkTag(short tag) {
        if (tag < 1 || tag > TAG_COUNT || tag == TAG_PHOTO) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }
}
