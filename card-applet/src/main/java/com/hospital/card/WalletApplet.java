package com.hospital.card;

import javacard.framework.AID;
import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

/** Applet Ví: số dư, nạp, thanh toán, hoàn. PIN và chữ ký nhờ applet Hồ sơ. */
public class WalletApplet extends Applet {
    private static final byte INS_SERVER_KEY = 0x14;
    private static final byte INS_BALANCE = 0x50;
    private static final byte INS_LAST = 0x52;
    private static final byte INS_SIGN_LAST = 0x53;
    private static final byte INS_LOAD_SIG = 0x60;
    private static final byte INS_TOPUP = 0x62;
    private static final byte INS_DEBIT = 0x64;

    private static final byte TYPE_TOPUP = 1;
    private static final byte TYPE_PAY = 2;
    private static final byte TYPE_REFUND = 3;
    private static final byte TYPE_TRANSFER = 4;

    private static final short LIMIT = 30000; // đơn vị 1.000 đồng
    private static final short SW_NOT_ENOUGH = (short) 0x6F01;
    private static final short SW_OVER_LIMIT = (short) 0x6F02;
    private static final short SW_MUST_CHANGE = (short) 0x6F10;
    private static final short SW_BAD_SERVER_SIG = (short) 0x6F12;

    // Giao dịch: "TX" loại(1) mã thẻ(10) số thứ tự(2) số tiền(2) số dư sau(2) mã giao dịch(8)
    private static final short TX_LEN = 27;
    // Lệnh nạp: "OD" loại(1) mã thẻ(10) số thứ tự(2) số tiền(2) mã giao dịch(8)
    private static final short OD_LEN = 25;
    private static final short P_TYPE = 2;
    private static final short P_CARD = 3;
    private static final short P_SEQ = 13;
    private static final short P_AMOUNT = 15;
    private static final short OD_CODE = 17;
    private static final short TX_BALANCE = 17;
    private static final short TX_CODE = 19;

    private static final byte[] PROFILE_AID = {
        (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x01};
    private static final byte[] EXPONENT = {0x01, 0x00, 0x01}; // 65537

    private final byte[] modulus = new byte[256];
    private final RSAPublicKey serverKey;
    private final Signature verifier;
    private final byte[] orderSig;
    private final byte[] work;
    private final byte[] last = new byte[TX_LEN];
    private short balance;
    private short seq;

    private WalletApplet() {
        serverKey = (RSAPublicKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_RSA_PUBLIC, KeyBuilder.LENGTH_RSA_2048, false);
        verifier = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
        orderSig = JCSystem.makeTransientByteArray((short) 256, JCSystem.CLEAR_ON_RESET);
        work = JCSystem.makeTransientByteArray(TX_LEN, JCSystem.CLEAR_ON_RESET);
    }

    public static void install(byte[] b, short off, byte len) {
        WalletApplet a = new WalletApplet();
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
        if (buf[ISO7816.OFFSET_CLA] != ProfileApplet.CLA_CARD) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        CardService card = cardService();
        if (buf[ISO7816.OFFSET_INS] == INS_SERVER_KEY) {
            loadServerKey(apdu, card);
            return;
        }
        if (card.getCardState() == ProfileApplet.ST_MUST_CHANGE) {
            ISOException.throwIt(SW_MUST_CHANGE);
        }
        if (!card.isSessionOpen()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_BALANCE:
                Util.setShort(buf, (short) 0, balance);
                Util.setShort(buf, (short) 2, seq);
                apdu.setOutgoingAndSend((short) 0, (short) 4);
                break;
            case INS_LAST: sendLast(apdu); break;
            case INS_SIGN_LAST: signLast(apdu, card); break;
            case INS_LOAD_SIG: loadOrderSig(apdu); break;
            case INS_TOPUP: topup(apdu, card); break;
            case INS_DEBIT: debit(apdu, card); break;
            default: ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    /** Hỏi JCRE lấy đối tượng chia sẻ của applet Hồ sơ. */
    private static CardService cardService() {
        AID aid = JCSystem.lookupAID(PROFILE_AID, (short) 0, (byte) PROFILE_AID.length);
        if (aid == null) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        CardService s = (CardService) JCSystem.getAppletShareableInterfaceObject(aid, (byte) 0);
        if (s == null) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        return s;
    }

    /** Khóa công khai 256 byte không vừa một APDU nên gửi làm hai nửa, P1 = 0 rồi 1. */
    private void loadServerKey(APDU apdu, CardService card) {
        if (card.getCardState() != ProfileApplet.ST_PERSO) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte half = receiveHalf(apdu);
        Util.arrayCopy(apdu.getBuffer(), ISO7816.OFFSET_CDATA, modulus, (short) (half * 128), (short) 128);
        if (half == 1) {
            serverKey.setModulus(modulus, (short) 0, (short) 256);
            serverKey.setExponent(EXPONENT, (short) 0, (short) 3);
            balance = 0;
            seq = 0;
            Util.arrayFillNonAtomic(last, (short) 0, TX_LEN, (byte) 0);
        }
    }

    private void loadOrderSig(APDU apdu) {
        byte half = receiveHalf(apdu);
        Util.arrayCopyNonAtomic(apdu.getBuffer(), ISO7816.OFFSET_CDATA,
                orderSig, (short) (half * 128), (short) 128);
    }

    // ---------- Nạp tiền ----------

    private void topup(APDU apdu, CardService card) {
        receive(apdu, OD_LEN);
        byte[] buf = apdu.getBuffer();
        short od = ISO7816.OFFSET_CDATA;
        useTicket(card, buf, (short) (od + P_AMOUNT), (short) (od + OD_CODE));

        verifier.init(serverKey, Signature.MODE_VERIFY);
        if (!verifier.verify(buf, od, OD_LEN, orderSig, (short) 0, (short) 256)) {
            ISOException.throwIt(SW_BAD_SERVER_SIG);
        }
        byte type = buf[(short) (od + P_TYPE)];
        if (buf[od] != 'O' || buf[(short) (od + 1)] != 'D'
                || (type != TYPE_TOPUP && type != TYPE_TRANSFER)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        // Mã thẻ của chính thẻ này, chép tạm ra sau phần dữ liệu để so
        short mine = (short) (od + OD_LEN);
        card.copyCardCode(buf, mine);
        if (Util.arrayCompare(buf, (short) (od + P_CARD), buf, mine, ProfileApplet.CODE_LEN) != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (Util.getShort(buf, (short) (od + P_SEQ)) != (short) (seq + 1)) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED); // lệnh cũ gửi lại
        }
        short amount = checkAmount(Util.getShort(buf, (short) (od + P_AMOUNT)));
        if (amount > (short) (LIMIT - balance)) {
            ISOException.throwIt(SW_OVER_LIMIT);
        }
        apply(apdu, card, type, amount, (short) (balance + amount), (short) (od + OD_CODE));
    }

    // ---------- Thanh toán (P1 = 2) và hoàn tiền (P1 = 3) ----------

    private void debit(APDU apdu, CardService card) {
        receive(apdu, (short) 10); // số tiền 2 byte + mã giao dịch 8 byte
        byte[] buf = apdu.getBuffer();
        byte type = buf[ISO7816.OFFSET_P1];
        if (type != TYPE_PAY && type != TYPE_REFUND) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        useTicket(card, buf, ISO7816.OFFSET_CDATA, (short) (ISO7816.OFFSET_CDATA + 2));
        short amount = checkAmount(Util.getShort(buf, ISO7816.OFFSET_CDATA));
        if (amount > balance) {
            ISOException.throwIt(SW_NOT_ENOUGH);
        }
        apply(apdu, card, type, amount, (short) (balance - amount), (short) (ISO7816.OFFSET_CDATA + 2));
    }

    // ---------- Phần chung ----------

    private static void useTicket(CardService card, byte[] buf, short amountOff, short codeOff) {
        short sw = card.takeMoneyTicket(buf, amountOff, codeOff);
        if (sw != ISO7816.SW_NO_ERROR) {
            ISOException.throwIt(sw);
        }
    }

    private static short checkAmount(short amount) {
        if (amount <= 0 || amount > LIMIT) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        return amount;
    }

    /** Dựng giao dịch trong RAM, rồi đổi số dư, số thứ tự và giao dịch cuối cùng một lúc. */
    private void apply(APDU apdu, CardService card, byte type, short amount, short newBalance, short codeOff) {
        byte[] buf = apdu.getBuffer();
        short newSeq = (short) (seq + 1);
        if (newSeq <= 0) { // quá 32.767 giao dịch, phải đổi thẻ
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        work[0] = 'T';
        work[1] = 'X';
        work[P_TYPE] = type;
        Util.setShort(work, P_SEQ, newSeq);
        Util.setShort(work, P_AMOUNT, amount);
        Util.setShort(work, TX_BALANCE, newBalance);
        Util.arrayCopyNonAtomic(buf, codeOff, work, TX_CODE, (short) 8);
        card.copyCardCode(buf, (short) 0);
        Util.arrayCopyNonAtomic(buf, (short) 0, work, P_CARD, ProfileApplet.CODE_LEN);

        JCSystem.beginTransaction();
        balance = newBalance;
        seq = newSeq;
        Util.arrayCopy(work, (short) 0, last, (short) 0, TX_LEN);
        JCSystem.commitTransaction();
        sendLast(apdu);
    }

    private void sendLast(APDU apdu) {
        requireLast();
        Util.arrayCopyNonAtomic(last, (short) 0, apdu.getBuffer(), (short) 0, TX_LEN);
        apdu.setOutgoingAndSend((short) 0, TX_LEN);
    }

    private void signLast(APDU apdu, CardService card) {
        requireLast();
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(last, (short) 0, buf, (short) 0, TX_LEN);
        apdu.setOutgoingAndSend((short) 0, card.signTx(buf, (short) 0, TX_LEN));
    }

    private void requireLast() {
        if (seq == 0) {
            ISOException.throwIt(ISO7816.SW_RECORD_NOT_FOUND);
        }
    }

    private static byte receiveHalf(APDU apdu) {
        receive(apdu, (short) 128);
        byte p1 = apdu.getBuffer()[ISO7816.OFFSET_P1];
        if (p1 != 0 && p1 != 1) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        return p1;
    }

    private static void receive(APDU apdu, short expected) {
        if (apdu.setIncomingAndReceive() != expected) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
    }
}
