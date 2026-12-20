package com.hospital.station;

import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.ProfileCodec;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Proof;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mỗi hàm là một việc của thẻ. Bên ngoài lớp này không ai phải biết APDU. */
public final class PatientCard {
    private static final byte[] PROFILE = HexFormat.of().parseHex("F050415449454E5401");
    private static final byte[] WALLET = HexFormat.of().parseHex("F050415449454E5402");
    private static final int CHUNK = 224;

    public record Status(int state, int pinTries, boolean open, boolean hasPhoto, String cardCode) {
        public static final int BLANK = 0;
        public static final int PERSO = 1;
        public static final int MUST_CHANGE = 2;
        public static final int ACTIVE = 3;
        public static final int TERMINATED = 4;
    }

    private final CardTransport transport;

    public PatientCard(CardTransport transport) {
        this.transport = transport;
    }

    // ---------- Gửi APDU ----------

    private byte[] raw(byte[] apdu) {
        byte[] r = transport.transmit(apdu);
        int sw = ((r[r.length - 2] & 0xFF) << 8) | (r[r.length - 1] & 0xFF);
        if (sw != 0x9000) {
            throw new CardException(sw);
        }
        return Arrays.copyOf(r, r.length - 2);
    }

    private void select(byte[] aid) {
        raw(join(new byte[]{0x00, (byte) 0xA4, 0x04, 0x00, (byte) aid.length}, aid));
    }

    /** body null thì chỉ có Le. Có body thì gửi Lc, dữ liệu rồi Le = 00 (nhận tối đa 256 byte). */
    private byte[] send(int ins, int p1, byte[] body) {
        byte[] head = {(byte) 0x80, (byte) ins, (byte) p1, 0x00};
        return raw(body == null ? join(head, new byte[]{0})
                : join(head, new byte[]{(byte) body.length}, body, new byte[]{0}));
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    // ---------- Applet Hồ sơ ----------

    public Status status() {
        select(PROFILE);
        byte[] b = send(0x10, 0, null);
        return new Status(b[0], b[1], b[2] == 1, (b[4] & 2) != 0,
                new String(b, 5, 10, StandardCharsets.US_ASCII));
    }

    /** sign: khóa ký của thẻ. pin: khóa nhận PIN từ web. */
    public record Keys(byte[] sign, byte[] pin) {
    }

    /** Phát hành trọn gói. Trả về hai khóa công khai của thẻ. */
    public Keys personalize(String cardCode, byte[] puk, byte[] serverKey, CardProfile profile) {
        select(PROFILE);
        send(0x12, 0, join(ascii(cardCode), puk));
        writeProfile(profile);
        send(0x16, 0, null);
        Keys keys = new Keys(send(0x30, 0, null), send(0x30, 1, null));
        select(WALLET);
        send(0x14, 0, Arrays.copyOfRange(serverKey, 0, 128));
        send(0x14, 1, Arrays.copyOfRange(serverKey, 128, 256));
        select(PROFILE);
        send(0x18, 0, null);
        return keys;
    }

    public Proof prove(String cardCode, Challenge c) {
        select(PROFILE);
        return new Proof(cardCode, c.id(), send(0x32, 0, c.nonce()));
    }

    public void verifyPin(String pin) {
        select(PROFILE);
        send(0x20, 0, ascii(pin));
    }

    /** Số ngẫu nhiên 16 byte, web phải gói vào cùng PIN. */
    public byte[] pinChallenge() {
        select(PROFILE);
        return send(0x22, 0, null);
    }

    /** Khối PIN 256 byte đã mã hóa trên web, gửi làm hai nửa. */
    public void sealedPin(byte[] cipher) {
        select(PROFILE);
        send(0x26, 0, Arrays.copyOfRange(cipher, 0, 128));
        send(0x26, 1, Arrays.copyOfRange(cipher, 128, 256));
    }

    public void changePin(String oldPin, String newPin) {
        select(PROFILE);
        send(0x24, 0, ascii(oldPin + newPin));
    }

    public void resetPin(byte[] puk) {
        select(PROFILE);
        send(0x2C, 0, puk);
    }

    public void logout() {
        select(PROFILE);
        send(0x2E, 0, null);
    }

    public void writeProfile(CardProfile p) {
        select(PROFILE);
        if (p.photo() != null) {
            for (int i = 0; i * CHUNK < p.photo().length; i++) {
                send(0x44, i, Arrays.copyOfRange(p.photo(), i * CHUNK,
                        Math.min(p.photo().length, (i + 1) * CHUNK)));
            }
            send(0x45, 0, ByteBuffer.allocate(2).putShort((short) p.photo().length).array());
        }
        for (Map.Entry<Integer, byte[]> f : ProfileCodec.encode(p).entrySet()) {
            writeField(f.getKey(), f.getValue());
        }
    }

    private void writeField(int tag, byte[] value) {
        // Trường rỗng: gửi Lc = 0 sẽ bị hiểu thành APDU không có dữ liệu, nên gửi một dấu cách
        send(0x40, tag, value.length == 0 ? new byte[]{' '} : value);
    }

    public int profileVersion() {
        select(PROFILE);
        return ByteBuffer.wrap(send(0x42, ProfileCodec.TAG_VERSION, null)).getInt();
    }

    public CardProfile readProfile() {
        select(PROFILE);
        Map<Integer, byte[]> m = new LinkedHashMap<>();
        for (int tag = 1; tag <= ProfileCodec.TAG_VERSION; tag++) {
            byte[] v = send(0x42, tag, null);
            m.put(tag, v.length == 1 && v[0] == ' ' ? new byte[0] : v);
        }
        int len = ByteBuffer.wrap(send(0x47, 0, null)).getShort();
        ByteArrayOutputStream photo = new ByteArrayOutputStream();
        for (int i = 0; i * CHUNK < len; i++) {
            photo.writeBytes(send(0x46, i, null));
        }
        return ProfileCodec.decode(m, len == 0 ? null : photo.toByteArray());
    }

    // ---------- Applet Ví ----------

    public record Wallet(int balance, int seq) {
    }

    public Wallet wallet() {
        select(WALLET);
        ByteBuffer b = ByteBuffer.wrap(send(0x50, 0, null));
        return new Wallet(b.getShort(), b.getShort());
    }

    public byte[] lastTx() {
        select(WALLET);
        return send(0x52, 0, null);
    }

    public byte[] signLastTx() {
        select(WALLET);
        return send(0x53, 0, null);
    }

    public CardTx topup(byte[] order, byte[] signature) {
        select(WALLET);
        send(0x60, 0, Arrays.copyOfRange(signature, 0, 128));
        send(0x60, 1, Arrays.copyOfRange(signature, 128, 256));
        return CardTx.decode(send(0x62, 0, order));
    }

    public CardTx debit(int type, int amount, String code) {
        select(WALLET);
        return CardTx.decode(send(0x64, type,
                join(ByteBuffer.allocate(2).putShort((short) amount).array(), ascii(code))));
    }
}
