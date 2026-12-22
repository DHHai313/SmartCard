package com.hospital.card;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardTx;
import com.hospital.contract.Order;
import com.hospital.contract.PinBlock;
import com.hospital.contract.TxType;
import com.licel.jcardsim.base.Simulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HexFormat;
import javacard.framework.AID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AppletTest {
    static {
        System.setProperty("com.licel.jcardsim.randomdata.secure", "1");
    }

    static final AID PROFILE = AIDUtil.create("F050415449454E5401");
    static final AID WALLET = AIDUtil.create("F050415449454E5402");
    static final String CARD = "HC26000001";
    static final byte[] PUK = "0123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);
    static final KeyPair SERVER = rsa();

    Simulator sim;

    @BeforeEach
    void newCard() {
        sim = new Simulator();
        sim.installApplet(PROFILE, ProfileApplet.class);
        sim.installApplet(WALLET, WalletApplet.class);
        sim.reset();
    }

    // ---------- công cụ ----------

    static KeyPair rsa() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] bytes(Object... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Object p : parts) {
            out.writeBytes(p instanceof String s ? s.getBytes(StandardCharsets.UTF_8) : (byte[]) p);
        }
        return out.toByteArray();
    }

    byte[] data;

    /** Gửi lệnh, cất dữ liệu trả về vào data, trả SW dạng hex. */
    String send(int ins, int p1, byte[] body) {
        byte[] head = {(byte) 0x80, (byte) ins, (byte) p1, 0};
        byte[] apdu = body == null ? bytes(head, new byte[]{0})
                : bytes(head, new byte[]{(byte) body.length}, body, new byte[]{0});
        byte[] r = sim.transmitCommand(apdu);
        data = Arrays.copyOf(r, r.length - 2);
        return HexFormat.of().withUpperCase().formatHex(r, r.length - 2, r.length);
    }

    String send(int ins, byte[] body) {
        return send(ins, 0, body);
    }

    void select(AID aid) {
        assertTrue(sim.selectApplet(aid));
    }

    void issue() {
        select(PROFILE);
        assertEquals("9000", send(0x12, bytes(CARD, PUK)));
        assertEquals("9000", send(0x40, 2, "Nguyễn Thị Minh Anh".getBytes(StandardCharsets.UTF_8)));
        assertEquals("9000", send(0x16, null));
        select(WALLET);
        byte[] n = CardCrypto.modulus((RSAPublicKey) SERVER.getPublic());
        assertEquals("9000", send(0x14, 0, Arrays.copyOfRange(n, 0, 128)));
        assertEquals("9000", send(0x14, 1, Arrays.copyOfRange(n, 128, 256)));
        select(PROFILE);
        assertEquals("9000", send(0x18, null));
    }

    void activate() {
        issue();
        assertEquals("9000", send(0x24, bytes("123456", "839201")));
    }

    void pin(String p) {
        select(PROFILE);
        assertEquals("9000", send(0x20, p.getBytes()));
    }

    byte[] cardKey() {
        assertEquals("9000", send(0x30, null));
        return data;
    }

    String topup(Order o, KeyPair signer) {
        byte[] sig = CardCrypto.sign(signer.getPrivate(), o.encode());
        select(WALLET);
        assertEquals("9000", send(0x60, 0, Arrays.copyOfRange(sig, 0, 128)));
        assertEquals("9000", send(0x60, 1, Arrays.copyOfRange(sig, 128, 256)));
        return send(0x62, o.encode());
    }

    String debit(int type, int amount, String code) {
        select(WALLET);
        return send(0x64, type, bytes(ByteBuffer.allocate(2).putShort((short) amount).array(), code));
    }

    // ---------- test ----------

    @Test
    void kdfGiongThuVienJava() throws Exception {
        byte[] salt = "salt-16-byte-123".getBytes();
        byte[] mine = new byte[16];
        new Kdf().derive("839201".getBytes(), (short) 0, (short) 6, salt, mine, (short) 0);
        byte[] java = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec("839201".toCharArray(), salt, Kdf.ITERATIONS, 128)).getEncoded();
        assertArrayEquals(java, mine);
    }

    @Test
    void phaiDoiPinMacDinhTruoc() {
        issue();
        assertEquals("9000", send(0x20, "123456".getBytes()));
        assertEquals("6F10", send(0x42, 2, null));
        select(WALLET);
        assertEquals("6F10", send(0x50, null));
    }

    @Test
    void tuChoiPinYeu() {
        issue();
        for (String weak : new String[]{"123456", "111111", "234567", "654321", "12a456"}) {
            assertEquals("6F11", send(0x24, bytes("123456", weak)), weak);
        }
        assertEquals("9000", send(0x24, bytes("123456", "839201")));
        assertEquals("6F11", send(0x24, bytes("839201", "839201")));
        assertEquals("6F11", send(0x24, bytes("839201", "123456")));
    }

    @Test
    void doiPinKhongMatHoSo() {
        activate();
        assertEquals("6982", send(0x42, 2, null));
        pin("839201");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
        assertEquals("9000", send(0x24, bytes("839201", "550172")));
        pin("550172");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
    }

    @Test
    void saiBaLanThiKhoaVaPukMoLai() {
        activate();
        assertEquals("63C2", send(0x20, "000001".getBytes()));
        assertEquals("63C1", send(0x20, "000001".getBytes()));
        assertEquals("63C0", send(0x20, "000001".getBytes()));
        assertEquals("6983", send(0x20, "839201".getBytes()));
        sim.reset();
        select(PROFILE);
        assertEquals("6983", send(0x20, "839201".getBytes()), "rút thẻ không cứu được lượt thử");
        assertEquals("63C4", send(0x2C, new byte[16]));
        assertEquals("9000", send(0x2C, PUK));
        assertEquals("9000", send(0x24, bytes("123456", "902817")));
        pin("902817");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
    }

    @Test
    void rutTheLaMatPhien() {
        activate();
        pin("839201");
        sim.reset();
        select(PROFILE);
        assertEquals("6982", send(0x42, 2, null));
    }

    @Test
    void anhGhiVaDocLai() {
        activate();
        pin("839201");
        byte[] photo = new byte[6144];
        new java.util.Random(1).nextBytes(photo);
        for (int i = 0; i * 224 < photo.length; i++) {
            assertEquals("9000", send(0x44, i,
                    Arrays.copyOfRange(photo, i * 224, Math.min(photo.length, i * 224 + 224))));
        }
        assertEquals("9000", send(0x45, ByteBuffer.allocate(2).putShort((short) 6144).array()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i * 224 < photo.length; i++) {
            assertEquals("9000", send(0x46, i, null));
            out.writeBytes(data);
        }
        assertArrayEquals(photo, out.toByteArray());
    }

    @Test
    void kyChungMinhTheThat() {
        issue();
        byte[] key = cardKey();
        byte[] nonce = new byte[32];
        nonce[5] = 9;
        assertEquals("9000", send(0x32, nonce));
        assertTrue(CardCrypto.verify(key, CardCrypto.authMessage(CARD, nonce), data));
        nonce[5] = 8;
        assertFalse(CardCrypto.verify(key, CardCrypto.authMessage(CARD, nonce), data));
    }

    @Test
    void napVaTra() {
        activate();
        byte[] key = cardKey();
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 1, 500, "NT000001"), SERVER));
        CardTx tx = CardTx.decode(data);
        assertEquals(new CardTx(TxType.TOPUP, CARD, 1, 500, 500, "NT000001"), tx);
        assertEquals("9000", send(0x53, null));
        assertTrue(CardCrypto.verify(key, tx.encode(), data));

        assertEquals("6982", debit(2, 100, "HD000001"), "vé đã dùng cho lần nạp");
        pin("839201");
        assertEquals("9000", debit(2, 180, "HD000001"));
        assertEquals(320, CardTx.decode(data).balance());
        select(PROFILE);
        assertEquals("9000", send(0x40, 10, "Penicillin".getBytes()), "phiên vẫn mở để ghi dị ứng");
        assertEquals("6982", debit(2, 1, "HD000002"), "nhưng không trừ được lần hai");
        pin("839201");
        assertEquals("6F01", debit(2, 321, "HD000002"));
        pin("839201");
        assertEquals("9000", debit(3, 320, "HT000001"));
        assertEquals(0, CardTx.decode(data).balance());
    }

    @Test
    void lenhNapSaiBiTuChoi() {
        activate();
        pin("839201");
        Order ok = new Order(TxType.TOPUP, CARD, 1, 500, "NT000001");
        assertEquals("6F12", topup(ok, rsa()), "khóa máy chủ giả");
        pin("839201");
        assertEquals("6A80", topup(new Order(TxType.TOPUP, "HC26000002", 1, 500, "NT000001"), SERVER));
        pin("839201");
        assertEquals("9000", topup(ok, SERVER));
        pin("839201");
        assertEquals("6985", topup(ok, SERVER), "gửi lại lệnh cũ");
        pin("839201");
        assertEquals("6F02", topup(new Order(TxType.TOPUP, CARD, 2, 29501, "NT000002"), SERVER));
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 2, 29500, "NT000002"), SERVER));
    }

    @Test
    void phatHanhDoDangThiLamLaiDuoc() {
        select(PROFILE);
        assertEquals("9000", send(0x12, bytes(CARD, PUK)));
        sim.reset();
        select(PROFILE);
        assertEquals("6985", send(0x16, null));
        issue();
        assertEquals("6985", send(0x12, bytes(CARD, PUK)), "thẻ đã phát hành thì không ghi đè");
    }

    @Test
    void huyThe() {
        activate();
        assertEquals("9000", send(0x1E, PUK));
        assertEquals("6985", send(0x20, "839201".getBytes()));
        assertEquals("9000", send(0x10, null));
        assertEquals(4, data[0]);
    }

    @Test
    void haiTheKhongTrungKhoa() {
        issue();
        byte[] a = cardKey();
        newCard();
        issue();
        assertNotEquals(HexFormat.of().formatHex(a), HexFormat.of().formatHex(cardKey()));
    }

    @Test
    void boNhoTheKhongLoTen() throws Exception {
        activate();
        // Đọc thẳng vùng nhớ lâu dài bằng reflection, chỉ làm được trên thẻ ảo
        var appletField = Simulator.class.getDeclaredField("runtime");
        appletField.setAccessible(true);
        Object runtime = appletField.get(sim);
        var getApplet = com.licel.jcardsim.base.SimulatorRuntime.class.getDeclaredMethod("getApplet", AID.class);
        getApplet.setAccessible(true);
        Object applet = getApplet.invoke(runtime, PROFILE);
        var storeField = ProfileApplet.class.getDeclaredField("store");
        storeField.setAccessible(true);
        var fieldsField = ProfileStore.class.getDeclaredField("fields");
        fieldsField.setAccessible(true);
        byte[] raw = (byte[]) fieldsField.get(storeField.get(applet));
        assertFalse(new String(raw, StandardCharsets.ISO_8859_1).contains("Minh Anh"));
        assertFalse(Arrays.equals(new byte[raw.length], raw));
    }

    // ---------- PIN nhập trên web ----------

    byte[] pinKey() {
        select(PROFILE);
        assertEquals("9000", send(0x30, 1, null));
        return data;
    }

    byte[] challenge() {
        select(PROFILE);
        assertEquals("9000", send(0x22, null));
        assertEquals(16, data.length);
        return data;
    }

    String sealed(byte[] cipher) {
        select(PROFILE);
        assertEquals("9000", send(0x26, 0, Arrays.copyOfRange(cipher, 0, 128)));
        return send(0x26, 1, Arrays.copyOfRange(cipher, 128, 256));
    }

    byte[] web(byte[] key, byte[] nonce, int op, String pin, String newPin, int amount, String code) {
        return PinBlock.seal(key, PinBlock.encode(nonce, op, pin, newPin, amount, code));
    }

    @Test
    void pinTuWebChiTruDungSoTienDaXacNhan() {
        activate();
        byte[] key = pinKey();
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 1, 500, "NT000001"), SERVER));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("6F13", debit(2, 200, "HD000001"), "trạm đổi số tiền");
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("6F13", debit(2, 180, "HD000002"), "trạm đổi mã hóa đơn");
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("9000", debit(2, 180, "HD000001"));
        assertEquals(320, CardTx.decode(data).balance());
    }

    @Test
    void banMaCuKhongDungLaiDuoc() {
        activate();
        byte[] key = pinKey();
        byte[] old = web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null);
        assertEquals("9000", sealed(old));
        assertEquals("6985", sealed(old), "số ngẫu nhiên đã dùng");
        challenge();
        assertEquals("6A80", sealed(old), "số ngẫu nhiên mới không khớp");
        byte[] broken = web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null);
        broken[100] ^= 1;
        assertEquals("6A80", sealed(broken));
    }

    @Test
    void saiPinTuWebCungBiTruLuot() {
        activate();
        byte[] key = pinKey();
        assertEquals("63C2", sealed(web(key, challenge(), PinBlock.UNLOCK, "000000", null, 0, null)));
        assertEquals("63C1", sealed(web(key, challenge(), PinBlock.UNLOCK, "000000", null, 0, null)));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null)));
    }

    @Test
    void xemTuWebKhongCoVeTien() {
        activate();
        assertEquals("9000", sealed(web(pinKey(), challenge(), PinBlock.UNLOCK, "839201", null, 0, null)));
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
        assertEquals("6982", debit(2, 1, "HD000001"));
    }

    @Test
    void doiPinMacDinhTuWeb() {
        issue();
        byte[] key = pinKey();
        assertEquals("6F11", sealed(web(key, challenge(), PinBlock.CHANGE, "123456", "111111", 0, null)));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.CHANGE, "123456", "839201", 0, null)));
        pin("839201");
        assertEquals("9000", send(0x42, 2, null));
    }

    @Test
    void haiKhoaCuaTheKhacNhau() {
        issue();
        byte[] pinKey = pinKey();
        assertNotEquals(HexFormat.of().formatHex(pinKey), HexFormat.of().formatHex(cardKey()));
    }
}
