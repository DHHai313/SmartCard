package com.hospital.card;

import javacard.framework.AID;
import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Shareable;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

/** Applet Hồ sơ: vòng đời thẻ, PIN, PUK, hồ sơ mã hóa, khóa RSA của thẻ. */
public class ProfileApplet extends Applet implements CardService {
    static final byte CLA_CARD = (byte) 0x80;

    static final byte ST_BLANK = 0;
    static final byte ST_PERSO = 1;
    static final byte ST_MUST_CHANGE = 2;
    static final byte ST_ACTIVE = 3;
    static final byte ST_TERMINATED = 4;

    private static final byte INS_STATUS = 0x10;
    private static final byte INS_PERSO_BEGIN = 0x12;
    private static final byte INS_GEN_KEYS = 0x16;
    private static final byte INS_PERSO_FINISH = 0x18;
    private static final byte INS_TERMINATE = 0x1E;
    private static final byte INS_VERIFY = 0x20;
    private static final byte INS_PIN_CHALLENGE = 0x22;
    private static final byte INS_CHANGE_PIN = 0x24;
    private static final byte INS_PIN_SEALED = 0x26;
    private static final byte INS_RESET_PIN = 0x2C;
    private static final byte INS_LOGOUT = 0x2E;
    private static final byte INS_PUBKEY = 0x30;
    private static final byte INS_SIGN_AUTH = 0x32;
    private static final byte INS_WRITE = 0x40;
    private static final byte INS_READ = 0x42;
    private static final byte INS_PHOTO_WRITE = 0x44;
    private static final byte INS_PHOTO_COMMIT = 0x45;
    private static final byte INS_PHOTO_READ = 0x46;
    private static final byte INS_PHOTO_INFO = 0x47;

    private static final short SW_BLOCKED = (short) 0x6983;
    private static final short SW_MUST_CHANGE = (short) 0x6F10;
    private static final short SW_WEAK_PIN = (short) 0x6F11;
    private static final short SW_NOT_CONFIRMED = (short) 0x6F13;

    private static final byte PIN_LEN = 6;
    private static final byte PUK_LEN = 16;
    static final byte CODE_LEN = 10;
    private static final byte[] DEFAULT_PIN = {'1', '2', '3', '4', '5', '6'};
    private static final byte[] AUTH = {'A', 'U', 'T', 'H'};
    // AID của applet Ví, applet duy nhất được dùng CardService
    private static final byte[] WALLET_AID = {
        (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x02};

    // Vị trí trong mảng RAM session
    private static final short S_OPEN = 0;
    private static final short S_TICKET = 1;
    private static final short S_BOUND = 2;  // vé chỉ dùng cho đúng số tiền và mã trong mảng bound
    private static final short S_NONCE = 3;  // đang có số ngẫu nhiên chờ PIN từ web

    // Khối PIN gửi từ web, sau khi giải mã: "PN" số ngẫu nhiên(16) việc(1) PIN(6) PIN mới(6) số tiền(2) mã(8)
    private static final short PB_LEN = 41;
    private static final short PB_NONCE = 2;
    private static final short PB_OP = 18;
    private static final short PB_PIN = 19;
    private static final short PB_NEW = 25;
    private static final short PB_AMOUNT = 31;
    private static final byte OP_UNLOCK = 1;
    private static final byte OP_CHANGE = 2;

    private final OwnerPIN pin = new OwnerPIN((byte) 3, PIN_LEN);
    private final OwnerPIN puk = new OwnerPIN((byte) 5, PUK_LEN);
    private final byte[] cardCode = new byte[CODE_LEN];
    private final boolean[] session;
    private final byte[] nonce;
    private final byte[] bound;
    private final PinUnwrap unwrap;
    private final KeyVault vault;
    private final ProfileStore store;
    private final KeyPair rsa;
    private final Signature signer;
    private byte state = ST_BLANK;
    private boolean hasKeys;

    private ProfileApplet() {
        session = JCSystem.makeTransientBooleanArray((short) 4, JCSystem.CLEAR_ON_RESET);
        nonce = JCSystem.makeTransientByteArray((short) 16, JCSystem.CLEAR_ON_RESET);
        bound = JCSystem.makeTransientByteArray((short) 10, JCSystem.CLEAR_ON_RESET);
        unwrap = new PinUnwrap();
        vault = new KeyVault();
        store = new ProfileStore(vault);
        rsa = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_2048);
        signer = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
    }

    public static void install(byte[] b, short off, byte len) {
        ProfileApplet a = new ProfileApplet();
        if (len == 0 || b[off] == 0) {
            a.register();
        } else {
            a.register(b, (short) (off + 1), b[off]);
        }
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA_CARD) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_STATUS: status(apdu); break;
            case INS_PERSO_BEGIN: persoBegin(apdu); break;
            case INS_GEN_KEYS: genKeys(); break;
            case INS_PERSO_FINISH: persoFinish(); break;
            case INS_TERMINATE: terminate(apdu); break;
            case INS_VERIFY: verify(apdu); break;
            case INS_PIN_CHALLENGE: pinChallenge(apdu); break;
            case INS_CHANGE_PIN: changePin(apdu); break;
            case INS_PIN_SEALED: pinSealed(apdu); break;
            case INS_RESET_PIN: resetPin(apdu); break;
            case INS_LOGOUT: closeSession(); break;
            case INS_PUBKEY: publicKey(apdu); break;
            case INS_SIGN_AUTH: signAuth(apdu); break;
            case INS_WRITE: writeField(apdu); break;
            case INS_READ: readField(apdu); break;
            case INS_PHOTO_WRITE: photoWrite(apdu); break;
            case INS_PHOTO_COMMIT: photoCommit(apdu); break;
            case INS_PHOTO_READ: photoRead(apdu); break;
            case INS_PHOTO_INFO: photoInfo(apdu); break;
            default: ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // ---------- Trạng thái ----------

    private void status(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        buf[0] = state;
        buf[1] = pin.getTriesRemaining();
        buf[2] = session[S_OPEN] ? (byte) 1 : (byte) 0;
        buf[3] = 3; // phiên bản giao thức
        buf[4] = (byte) ((hasKeys ? 1 : 0) | (store.photoLength() > 0 ? 2 : 0));
        Util.arrayCopyNonAtomic(cardCode, (short) 0, buf, (short) 5, CODE_LEN);
        apdu.setOutgoingAndSend((short) 0, (short) 15);
    }

    // ---------- Phát hành ----------

    private void persoBegin(APDU apdu) {
        // Cho phép làm lại từ đầu nếu lần ghi trước bị rút thẻ giữa chừng
        if (state != ST_BLANK && state != ST_PERSO) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        receive(apdu, (short) (CODE_LEN + PUK_LEN));
        byte[] buf = apdu.getBuffer();
        short pukOff = (short) (ISO7816.OFFSET_CDATA + CODE_LEN);
        state = ST_PERSO;
        hasKeys = false;
        store.erase();
        Util.arrayCopy(buf, ISO7816.OFFSET_CDATA, cardCode, (short) 0, CODE_LEN);
        puk.update(buf, pukOff, PUK_LEN);
        pin.update(DEFAULT_PIN, (short) 0, PIN_LEN);
        vault.create();
        vault.prepareWrap(DEFAULT_PIN, (short) 0, PIN_LEN);
        vault.commitWrap(KeyVault.SLOT_PIN);
        vault.prepareWrap(buf, pukOff, PUK_LEN);
        vault.commitWrap(KeyVault.SLOT_PUK);
        vault.wipeTmp();
        session[S_OPEN] = true; // mở để ghi hồ sơ, không có vé tiền
        session[S_TICKET] = false;
    }

    private void genKeys() {
        requirePerso();
        rsa.genKeyPair();
        unwrap.keys.genKeyPair();
        hasKeys = true;
    }

    private void persoFinish() {
        requirePerso();
        if (!hasKeys) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        state = ST_MUST_CHANGE;
        closeSession();
    }

    // ---------- PIN và PUK ----------

    private void verify(APDU apdu) {
        requireIssued();
        receive(apdu, PIN_LEN);
        checkPin(apdu.getBuffer(), ISO7816.OFFSET_CDATA);
        session[S_OPEN] = true;
        session[S_TICKET] = state == ST_ACTIVE;
        session[S_BOUND] = false; // nhập tại quầy: bệnh nhân thấy số tiền trên màn hình trạm
    }

    private void changePin(APDU apdu) {
        requireIssued();
        receive(apdu, (short) (2 * PIN_LEN));
        short oldOff = ISO7816.OFFSET_CDATA;
        doChangePin(apdu.getBuffer(), oldOff, (short) (oldOff + PIN_LEN));
    }

    private void doChangePin(byte[] buf, short oldOff, short newOff) {
        checkPin(buf, oldOff); // PIN cũ sai thì dừng ở đây, đúng thì DEK đã mở
        if (isWeak(buf, newOff)
                || Util.arrayCompare(buf, oldOff, buf, newOff, PIN_LEN) == 0
                || Util.arrayCompare(buf, newOff, DEFAULT_PIN, (short) 0, PIN_LEN) == 0) {
            closeSession();
            ISOException.throwIt(SW_WEAK_PIN);
        }
        vault.prepareWrap(buf, newOff, PIN_LEN);
        JCSystem.beginTransaction();
        vault.commitWrap(KeyVault.SLOT_PIN);
        pin.update(buf, newOff, PIN_LEN);
        state = ST_ACTIVE;
        JCSystem.commitTransaction();
        closeSession(); // muốn làm tiếp phải nhập PIN mới
    }

    private void resetPin(APDU apdu) {
        requireIssued();
        receive(apdu, PUK_LEN);
        byte[] buf = apdu.getBuffer();
        checkPuk(buf);
        if (!vault.open(KeyVault.SLOT_PUK, buf, ISO7816.OFFSET_CDATA, PUK_LEN)) {
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        }
        vault.prepareWrap(DEFAULT_PIN, (short) 0, PIN_LEN);
        JCSystem.beginTransaction();
        vault.commitWrap(KeyVault.SLOT_PIN);
        pin.update(DEFAULT_PIN, (short) 0, PIN_LEN); // đồng thời đặt lại 3 lần thử
        state = ST_MUST_CHANGE;
        JCSystem.commitTransaction();
        puk.reset();
        closeSession();
    }

    private void terminate(APDU apdu) {
        requireIssued();
        receive(apdu, PUK_LEN);
        checkPuk(apdu.getBuffer());
        state = ST_TERMINATED; // đổi trạng thái trước, xóa dữ liệu sau
        store.erase();
        vault.destroy();
        rsa.getPrivate().clearKey();
        unwrap.destroy();
        hasKeys = false;
        closeSession();
    }

    // ---------- PIN nhập trên web ----------

    /** Số ngẫu nhiên dùng một lần. Web phải gói nó cùng PIN, nên bản mã cũ gửi lại không dùng được. */
    private void pinChallenge(APDU apdu) {
        requireIssued();
        requireKeys();
        byte[] buf = apdu.getBuffer();
        unwrap.random(nonce);
        session[S_NONCE] = true;
        Util.arrayCopyNonAtomic(nonce, (short) 0, buf, (short) 0, (short) 16);
        apdu.setOutgoingAndSend((short) 0, (short) 16);
    }

    /** Nhận khối PIN đã mã hóa, P1 = 0 rồi 1. Đủ hai nửa thì giải mã và làm. */
    private void pinSealed(APDU apdu) {
        requireIssued();
        receive(apdu, (short) 128);
        byte[] buf = apdu.getBuffer();
        byte half = buf[ISO7816.OFFSET_P1];
        if (half != 0 && half != 1) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        unwrap.receive(half, buf, ISO7816.OFFSET_CDATA);
        if (half == 0) {
            return;
        }
        if (!session[S_NONCE]) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        session[S_NONCE] = false; // dùng một lần, kể cả khi sai
        short len = unwrap.decode(buf);
        if (len != PB_LEN || buf[0] != 'P' || buf[1] != 'N'
                || Util.arrayCompare(buf, PB_NONCE, nonce, (short) 0, (short) 16) != 0) {
            Util.arrayFillNonAtomic(buf, (short) 0, PB_LEN, (byte) 0);
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        try {
            if (buf[PB_OP] == OP_CHANGE) {
                doChangePin(buf, PB_PIN, PB_NEW);
            } else if (buf[PB_OP] == OP_UNLOCK) {
                checkPin(buf, PB_PIN);
                session[S_OPEN] = true;
                // Số tiền 0 là chỉ xem hồ sơ, không có vé tiền
                session[S_TICKET] = state == ST_ACTIVE && Util.getShort(buf, PB_AMOUNT) != 0;
                session[S_BOUND] = true;
                Util.arrayCopyNonAtomic(buf, PB_AMOUNT, bound, (short) 0, (short) 10);
            } else {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        } finally {
            Util.arrayFillNonAtomic(buf, (short) 0, PB_LEN, (byte) 0); // xóa PIN khỏi bộ đệm
        }
    }

    /** PIN nằm ở buf[off]. Đúng thì mở DEK, sai thì đóng phiên và trả 63Cx. */
    private void checkPin(byte[] buf, short off) {
        if (pin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_BLOCKED);
        }
        if (!pin.check(buf, off, PIN_LEN)) {
            closeSession();
            ISOException.throwIt((short) (0x63C0 | pin.getTriesRemaining()));
        }
        if (!vault.open(KeyVault.SLOT_PIN, buf, off, PIN_LEN)) {
            closeSession();
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        }
    }

    private void checkPuk(byte[] buf) {
        if (puk.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_BLOCKED);
        }
        if (!puk.check(buf, ISO7816.OFFSET_CDATA, PUK_LEN)) {
            ISOException.throwIt((short) (0x63C0 | puk.getTriesRemaining()));
        }
    }

    private void closeSession() {
        session[S_OPEN] = false;
        session[S_TICKET] = false;
        session[S_BOUND] = false;
        pin.reset();
        vault.close();
    }

    /** Yếu: có ký tự không phải số, toàn một số, hoặc dãy tăng/giảm đều 1. */
    private static boolean isWeak(byte[] b, short off) {
        short step = (short) (b[(short) (off + 1)] - b[off]);
        boolean run = step == 0 || step == 1 || step == -1;
        for (short i = 0; i < PIN_LEN; i++) {
            byte c = b[(short) (off + i)];
            if (c < '0' || c > '9') {
                return true;
            }
            if (i > 0 && (short) (c - b[(short) (off + i - 1)]) != step) {
                run = false;
            }
        }
        return run;
    }

    // ---------- RSA ----------

    private void publicKey(APDU apdu) {
        requireKeys();
        byte[] buf = apdu.getBuffer();
        // P1 = 0: khóa ký, P1 = 1: khóa nhận PIN từ web
        KeyPair which = buf[ISO7816.OFFSET_P1] == 1 ? unwrap.keys : rsa;
        short len = ((RSAPublicKey) which.getPublic()).getModulus(buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    /** Ký "AUTH" + mã thẻ + 32 byte ngẫu nhiên của máy chủ. Không cần PIN. */
    private void signAuth(APDU apdu) {
        requireKeys();
        receive(apdu, (short) 32);
        byte[] buf = apdu.getBuffer();
        signer.init(rsa.getPrivate(), Signature.MODE_SIGN);
        signer.update(AUTH, (short) 0, (short) 4);
        signer.update(cardCode, (short) 0, CODE_LEN);
        short len = signer.sign(buf, ISO7816.OFFSET_CDATA, (short) 32, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    // ---------- Hồ sơ và ảnh ----------

    private void writeField(APDU apdu) {
        requireSession();
        short len = receiveAny(apdu);
        byte[] buf = apdu.getBuffer();
        store.writeField(buf[ISO7816.OFFSET_P1], buf, ISO7816.OFFSET_CDATA, len);
    }

    private void readField(APDU apdu) {
        requireSession();
        byte[] buf = apdu.getBuffer();
        apdu.setOutgoingAndSend((short) 0, store.readField(buf[ISO7816.OFFSET_P1], buf));
    }

    private void photoWrite(APDU apdu) {
        requireSession();
        short len = receiveAny(apdu);
        byte[] buf = apdu.getBuffer();
        store.writePhotoChunk(buf[ISO7816.OFFSET_P1], buf, ISO7816.OFFSET_CDATA, len);
    }

    private void photoCommit(APDU apdu) {
        requireSession();
        receive(apdu, (short) 2);
        store.commitPhoto(Util.getShort(apdu.getBuffer(), ISO7816.OFFSET_CDATA));
    }

    private void photoRead(APDU apdu) {
        requireSession();
        byte[] buf = apdu.getBuffer();
        apdu.setOutgoingAndSend((short) 0, store.readPhotoChunk(buf[ISO7816.OFFSET_P1], buf));
    }

    private void photoInfo(APDU apdu) {
        requireSession();
        Util.setShort(apdu.getBuffer(), (short) 0, store.photoLength());
        apdu.setOutgoingAndSend((short) 0, (short) 2);
    }

    // ---------- Điều kiện chung ----------

    private void requirePerso() {
        if (state != ST_PERSO || !session[S_OPEN]) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireIssued() {
        if (state != ST_MUST_CHANGE && state != ST_ACTIVE) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireKeys() {
        if (!hasKeys) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireSession() {
        if (state == ST_MUST_CHANGE) {
            ISOException.throwIt(SW_MUST_CHANGE);
        }
        if (!session[S_OPEN]) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
    }

    private static short receiveAny(APDU apdu) {
        short len = apdu.setIncomingAndReceive();
        if (len != (short) (apdu.getBuffer()[ISO7816.OFFSET_LC] & 0xFF)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return len;
    }

    private static void receive(APDU apdu, short expected) {
        if (receiveAny(apdu) != expected) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
    }

    // ---------- Phần chia sẻ cho applet Ví ----------

    public Shareable getShareableInterfaceObject(AID client, byte parameter) {
        if (client != null && client.equals(WALLET_AID, (short) 0, (byte) WALLET_AID.length)) {
            return this;
        }
        return null;
    }

    public byte getCardState() {
        return state;
    }

    public boolean isSessionOpen() {
        return state == ST_ACTIVE && session[S_OPEN];
    }

    public short takeMoneyTicket(byte[] buf, short amountOff, short codeOff) {
        boolean ok = isSessionOpen() && session[S_TICKET];
        session[S_TICKET] = false;
        if (!ok) {
            return ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED;
        }
        if (session[S_BOUND] && (Util.arrayCompare(buf, amountOff, bound, (short) 0, (short) 2) != 0
                || Util.arrayCompare(buf, codeOff, bound, (short) 2, (short) 8) != 0)) {
            return SW_NOT_CONFIRMED; // trạm gửi số tiền khác số bệnh nhân đã xác nhận
        }
        return ISO7816.SW_NO_ERROR;
    }

    public void copyCardCode(byte[] buf, short off) {
        Util.arrayCopyNonAtomic(cardCode, (short) 0, buf, off, CODE_LEN);
    }

    public short signTx(byte[] buf, short off, short len) {
        if (!isSessionOpen() || buf[off] != 'T' || buf[(short) (off + 1)] != 'X') {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        signer.init(rsa.getPrivate(), Signature.MODE_SIGN);
        return signer.sign(buf, off, len, buf, (short) 0);
    }
}
