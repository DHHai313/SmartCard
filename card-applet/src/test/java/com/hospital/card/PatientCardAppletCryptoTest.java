package com.hospital.card;

import com.licel.jcardsim.base.Simulator;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatientCardAppletCryptoTest {

    private static final int CLA = 0x80;
    private static final int INS_GET_STATUS = 0x10;
    private static final int INS_ISSUE = 0x11;
    private static final int INS_GEN_KEYS = 0x12;
    private static final int INS_WIPE = 0x13;
    private static final int INS_LOCK = 0x14;
    private static final int INS_VERIFY = 0x20;
    private static final int INS_CHANGE_PIN = 0x24;
    private static final int INS_UNBLOCK = 0x2C;
    private static final int INS_GET_PUBKEY = 0x30;
    private static final int INS_SIGN_AUTH = 0x32;
    private static final int INS_WRITE = 0x40;
    private static final int INS_READ = 0x42;
    private static final int INS_PHOTO_WRITE = 0x44;
    private static final int INS_PHOTO_COMMIT = 0x45;
    private static final int INS_PHOTO_READ = 0x46;
    private static final int INS_PHOTO_INFO = 0x47;

    private CardSimulator sim;
    private AID aid;

    @BeforeEach
    void setUp() {
        sim = new CardSimulator();
        aid = AIDUtil.create("F050415449454E5401");
        sim.installApplet(aid, PatientCardApplet.class);
        sim.selectApplet(aid);
    }

    private ResponseAPDU send(int ins, int p1, int p2, byte[] data) {
        if (data == null) {
            return sim.transmitCommand(new CommandAPDU(CLA, ins, p1, p2, 256));
        }
        return sim.transmitCommand(new CommandAPDU(CLA, ins, p1, p2, data));
    }

    private ResponseAPDU sendCase4(int ins, int p1, int p2, byte[] data) {
        return sim.transmitCommand(new CommandAPDU(CLA, ins, p1, p2, data, 256));
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] packTwoPins(String p1, String p2) {
        byte[] a = ascii(p1);
        byte[] b = ascii(p2);
        byte[] out = new byte[2 + a.length + b.length];
        out[0] = (byte) a.length;
        System.arraycopy(a, 0, out, 1, a.length);
        out[1 + a.length] = (byte) b.length;
        System.arraycopy(b, 0, out, 2 + a.length, b.length);
        return out;
    }

    private void issueDefault() {
        assertEquals(0x9000, send(INS_ISSUE, 0, 0, packTwoPins("999999", "123456")).getSW());
    }

    private void deselectAndReselect() {
        sim.reset();
        sim.selectApplet(aid);
    }

    private PublicKey readPublicKey(CardSimulator target) throws Exception {
        ResponseAPDU m = target.transmitCommand(new CommandAPDU(CLA, INS_GET_PUBKEY, 0, 0, 256));
        ResponseAPDU e = target.transmitCommand(new CommandAPDU(CLA, INS_GET_PUBKEY, 1, 0, 256));
        assertEquals(0x9000, m.getSW());
        assertEquals(0x9000, e.getSW());
        assertEquals(256, m.getData().length);
        return KeyFactory.getInstance("RSA").generatePublic(
                new RSAPublicKeySpec(new BigInteger(1, m.getData()), new BigInteger(1, e.getData())));
    }

    private static boolean verifyAuthSignature(PublicKey key, boolean pinFlag, byte[] challenge, byte[] sigBytes)
            throws Exception {
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(key);
        v.update(new byte[]{0x41, 0x55, 0x54, 0x48, (byte) (pinFlag ? 1 : 0)});
        v.update(challenge);
        return v.verify(sigBytes);
    }

    private byte[] readRawStoreField(String fieldName) throws Exception {
        Field rtField = Simulator.class.getDeclaredField("runtime");
        rtField.setAccessible(true);
        Object runtime = rtField.get(sim);
        Method getApplet = runtime.getClass().getDeclaredMethod("getApplet", AID.class);
        getApplet.setAccessible(true);
        Object applet = getApplet.invoke(runtime, aid);
        Field f = PatientCardApplet.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        byte[] raw = (byte[]) f.get(applet);
        return Arrays.copyOf(raw, raw.length);
    }

    private static boolean containsSubarray(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    // Checklist 2: Ghi hồ sơ, deselect, select, verify PIN, đọc đúng dữ liệu (DEK mở lại từ PIN).
    @Test
    void test02_encryptedProfileSurvivesDeselectAndVerify() {
        issueDefault();
        byte[] name = "Nguyễn Thị Phương Thảo".getBytes(StandardCharsets.UTF_8);
        byte[] allergy = "Penicillin, Hải sản".getBytes(StandardCharsets.UTF_8);
        assertEquals(0x9000, send(INS_WRITE, 0x02, 0, name).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x07, 0, allergy).getSW());

        deselectAndReselect();
        assertEquals(0x6982, send(INS_READ, 0x02, 0, null).getSW());

        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
        assertArrayEquals(name, send(INS_READ, 0x02, 0, null).getData());
        assertArrayEquals(allergy, send(INS_READ, 0x07, 0, null).getData());
    }

    // Checklist 3: Đổi PIN -> PIN mới đọc được dữ liệu cũ, PIN cũ bị từ chối.
    @Test
    void test03_changePinPreservesEncryptedData() {
        issueDefault();
        byte[] secret = "Bệnh nhân tăng huyết áp".getBytes(StandardCharsets.UTF_8);
        assertEquals(0x9000, send(INS_WRITE, 0x08, 0, secret).getSW());

        assertEquals(0x9000, send(INS_CHANGE_PIN, 0, 0, packTwoPins("123456", "246810")).getSW());
        deselectAndReselect();

        assertEquals(0x63C2, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("246810")).getSW());
        assertArrayEquals(secret, send(INS_READ, 0x08, 0, null).getData());
    }

    // Checklist 4: Sai PIN 3 lần, Admin mở khóa với PIN mới, đọc lại dữ liệu cũ (DEK lấy qua PIN Admin).
    @Test
    void test04_adminUnblockRecoversDekAndEncryptedData() {
        issueDefault();
        byte[] code = ascii("BN-2026-000777");
        byte[] name = "Trần Hoàng Minh Quân".getBytes(StandardCharsets.UTF_8);
        assertEquals(0x9000, send(INS_WRITE, 0x01, 0, code).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x02, 0, name).getSW());

        deselectAndReselect();
        assertEquals(0x63C2, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());
        assertEquals(0x63C1, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());
        assertEquals(0x63C0, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());
        assertEquals(0x6983, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());

        assertEquals(0x9000, send(INS_UNBLOCK, 0, 0, packTwoPins("999999", "654321")).getSW());
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("654321")).getSW());

        assertArrayEquals(code, send(INS_READ, 0x01, 0, null).getData());
        assertArrayEquals(name, send(INS_READ, 0x02, 0, null).getData());
    }

    // Checklist 5: Ảnh 5000 byte ghi mã hóa, deselect, verify, đọc giống hệt; ghi ảnh thứ 2 thay hoàn toàn.
    @Test
    void test05_encryptedPhotoRoundTripAndOverwrite() throws Exception {
        issueDefault();
        byte[] p1 = new byte[5000];
        new Random(123).nextBytes(p1);
        // Đặt magic header JPEG ở đầu để kiểm tra không lộ bản rõ trong EEPROM
        p1[0] = (byte) 0xFF;
        p1[1] = (byte) 0xD8;
        p1[2] = (byte) 0xFF;
        p1[3] = (byte) 0xE0;
        writePhoto(p1);

        byte[] rawPhoto = readRawStoreField("photo");
        assertFalse(containsSubarray(rawPhoto, Arrays.copyOf(p1, 32)),
                "Bộ nhớ ảnh thô trên thẻ không được chứa byte ảnh rõ");

        deselectAndReselect();
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
        assertArrayEquals(p1, readPhoto());

        byte[] p2 = new byte[1700];
        new Random(456).nextBytes(p2);
        writePhoto(p2);
        assertArrayEquals(p2, readPhoto());
    }

    // Checklist 6: Dữ liệu thô trên thẻ không chứa bản rõ; ghi cùng giá trị 2 lần ra 2 bản mã khác nhau do IV ngẫu nhiên.
    @Test
    void test06_rawMemoryHidesPlaintextAndUsesRandomIv() throws Exception {
        issueDefault();
        byte[] plain = "NguyenVanAn-SecretAllergy-Penicillin".getBytes(StandardCharsets.UTF_8);

        assertEquals(0x9000, send(INS_WRITE, 0x07, 0, plain).getSW());
        byte[] raw1 = readRawStoreField("store");
        assertFalse(containsSubarray(raw1, plain), "store[] không được chứa chuỗi bản rõ");

        assertEquals(0x9000, send(INS_WRITE, 0x07, 0, plain).getSW());
        byte[] raw2 = readRawStoreField("store");
        assertFalse(containsSubarray(raw2, plain), "store[] không được chứa chuỗi bản rõ sau lần ghi thứ 2");
        assertFalse(Arrays.equals(raw1, raw2), "Ghi cùng giá trị 2 lần phải tạo ra bản mã khác nhau do IV ngẫu nhiên");
    }

    // Checklist 7: GEN_KEYS lần hai -> 6985; chưa PIN -> 6982; GET_PUBKEY & SIGN_AUTH khi chưa có khóa -> 6985.
    @Test
    void test07_genKeysPreconditionsAndErrors() {
        issueDefault();
        assertEquals(0x6985, send(INS_GET_PUBKEY, 0, 0, null).getSW());
        assertEquals(0x6985, sendCase4(INS_SIGN_AUTH, 0, 0, new byte[32]).getSW());

        deselectAndReselect();
        assertEquals(0x6982, send(INS_GEN_KEYS, 0, 0, null).getSW());

        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        assertEquals(0x6985, send(INS_GEN_KEYS, 0, 0, null).getSW());

        // Cờ trạng thái bit0 = 1 (đã có khóa RSA)
        ResponseAPDU st = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(1, st.getData()[4] & 0x01);
    }

    // Checklist 8: SIGN_AUTH xác minh đúng với khóa công khai, đổi 1 byte challenge sai, cờ PIN 0/1 chính xác.
    @Test
    void test08_signAuthVerificationAndPinFlag() throws Exception {
        issueDefault();
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        PublicKey pub = readPublicKey(sim);

        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);

        // Đang validated (cờ PIN = 1)
        ResponseAPDU sigValidated = sendCase4(INS_SIGN_AUTH, 0, 0, challenge);
        assertEquals(0x9000, sigValidated.getSW());
        assertEquals(256, sigValidated.getData().length);
        assertTrue(verifyAuthSignature(pub, true, challenge, sigValidated.getData()));
        assertFalse(verifyAuthSignature(pub, false, challenge, sigValidated.getData()));

        // Đổi 1 byte challenge thì xác minh thất bại
        byte[] tampered = Arrays.copyOf(challenge, challenge.length);
        tampered[0] ^= 0x01;
        assertFalse(verifyAuthSignature(pub, true, tampered, sigValidated.getData()));

        // Sau deselect (chưa xác thực PIN -> cờ PIN = 0)
        deselectAndReselect();
        ResponseAPDU sigUnvalidated = sendCase4(INS_SIGN_AUTH, 0, 0, challenge);
        assertEquals(0x9000, sigUnvalidated.getSW());
        assertTrue(verifyAuthSignature(pub, false, challenge, sigUnvalidated.getData()));
        assertFalse(verifyAuthSignature(pub, true, challenge, sigUnvalidated.getData()));
    }

    // Checklist 9: Thẻ khác (khóa khác) ký thì không xác minh được bằng khóa đã đăng ký.
    @Test
    void test09_foreignCardRejectedByRegisteredPublicKey() throws Exception {
        issueDefault();
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        PublicKey registeredKey = readPublicKey(sim);

        CardSimulator foreign = new CardSimulator();
        foreign.installApplet(aid, PatientCardApplet.class);
        foreign.selectApplet(aid);
        assertEquals(0x9000, foreign.transmitCommand(
                new CommandAPDU(CLA, INS_ISSUE, 0, 0, packTwoPins("999999", "123456"))).getSW());
        assertEquals(0x9000, foreign.transmitCommand(
                new CommandAPDU(CLA, INS_GEN_KEYS, 0, 0, 256)).getSW());

        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);
        ResponseAPDU foreignSig = foreign.transmitCommand(
                new CommandAPDU(CLA, INS_SIGN_AUTH, 0, 0, challenge, 256));
        assertEquals(0x9000, foreignSig.getSW());

        assertFalse(verifyAuthSignature(registeredKey, true, challenge, foreignSig.getData()));
    }

    // Checklist 10: WIPE_CARD sai PIN Admin -> 63Cx; đúng -> về BLANK, phát hành lại được, dữ liệu cũ mất, khóa mới khác khóa cũ.
    @Test
    void test10_wipeCardResetsToBlankAndGeneratesDifferentKeyOnReissue() throws Exception {
        issueDefault();
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x02, 0, "Nguyễn Văn Cũ".getBytes(StandardCharsets.UTF_8)).getSW());
        byte[] oldModulus = send(INS_GET_PUBKEY, 0, 0, null).getData();

        // Sai PIN Admin
        assertEquals(0x63C4, send(INS_WIPE, 0, 0, ascii("000000")).getSW());

        // Đúng PIN Admin
        assertEquals(0x9000, send(INS_WIPE, 0, 0, ascii("999999")).getSW());
        ResponseAPDU st = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(0, st.getData()[0]); // BLANK
        assertEquals(0, st.getData()[4]); // không khóa, không ảnh

        // Phát hành lại được
        issueDefault();
        assertEquals(0, send(INS_READ, 0x02, 0, null).getData().length);
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        byte[] newModulus = send(INS_GET_PUBKEY, 0, 0, null).getData();
        assertFalse(Arrays.equals(oldModulus, newModulus), "Khóa RSA mới sau thu hồi phải khác khóa cũ");
    }

    // Checklist 11: LOCK_CARD -> verify trả 6983, mở khóa bằng PIN Admin dùng lại được.
    @Test
    void test11_lockCardAndUnblockByAdmin() {
        issueDefault();
        byte[] name = "Lê Minh Khoa".getBytes(StandardCharsets.UTF_8);
        assertEquals(0x9000, send(INS_WRITE, 0x02, 0, name).getSW());

        assertEquals(0x63C4, send(INS_LOCK, 0, 0, ascii("111111")).getSW());
        assertEquals(0x9000, send(INS_LOCK, 0, 0, ascii("999999")).getSW());
        assertEquals(2, send(INS_GET_STATUS, 0, 0, null).getData()[0]); // LOCKED
        assertEquals(0x6983, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());

        assertEquals(0x9000, send(INS_UNBLOCK, 0, 0, packTwoPins("999999", "888888")).getSW());
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("888888")).getSW());
        assertArrayEquals(name, send(INS_READ, 0x02, 0, null).getData());
    }

    // Checklist 12: Đo thời gian GEN_KEYS trên JCardSim để ghi vào báo cáo.
    @Test
    void test12_genKeysTimingAcceptable() {
        issueDefault();
        long start = System.nanoTime();
        assertEquals(0x9000, send(INS_GEN_KEYS, 0, 0, null).getSW());
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        System.out.println("GEN_KEYS RSA-2048 elapsed on JCardSim: " + elapsedMs + " ms");
        assertTrue(elapsedMs < 15_000, "GEN_KEYS mất quá lâu: " + elapsedMs + " ms");
    }

    private void writePhoto(byte[] data) {
        int chunks = (data.length + 239) / 240;
        for (int i = 0; i < chunks; i++) {
            int from = i * 240;
            int to = Math.min(from + 240, data.length);
            assertEquals(0x9000, send(INS_PHOTO_WRITE, i >> 8, i & 0xFF, Arrays.copyOfRange(data, from, to)).getSW());
        }
        assertEquals(0x9000, send(INS_PHOTO_COMMIT, 0, 0,
                new byte[]{(byte) (data.length >> 8), (byte) data.length}).getSW());
    }

    private byte[] readPhoto() {
        ResponseAPDU info = send(INS_PHOTO_INFO, 0, 0, null);
        assertEquals(0x9000, info.getSW());
        int len = ((info.getData()[0] & 0xFF) << 8) | (info.getData()[1] & 0xFF);
        ByteArrayOutputStream out = new ByteArrayOutputStream(len);
        for (int i = 0; out.size() < len; i++) {
            ResponseAPDU r = send(INS_PHOTO_READ, i >> 8, i & 0xFF, null);
            assertEquals(0x9000, r.getSW());
            byte[] part = r.getData();
            out.write(part, 0, Math.min(part.length, len - out.size()));
        }
        return out.toByteArray();
    }
}
