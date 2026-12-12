package com.hospital.card;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PatientCardAppletTest {

    private static final int CLA = 0x80;
    private static final int INS_GET_STATUS = 0x10;
    private static final int INS_ISSUE = 0x11;
    private static final int INS_VERIFY = 0x20;
    private static final int INS_CHANGE_PIN = 0x24;
    private static final int INS_UNBLOCK = 0x2C;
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
        ResponseAPDU r = send(INS_ISSUE, 0, 0, packTwoPins("999999", "123456"));
        assertEquals(0x9000, r.getSW());
    }

    private void deselectAndReselect() {
        sim.reset();
        sim.selectApplet(aid);
    }

    // 1. Phát hành thẻ BLANK: state thành ACTIVE. Phát hành lần hai: 6985.
    @Test
    void test01_issueBlankCardAndRejectSecondIssue() {
        ResponseAPDU st0 = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(0x9000, st0.getSW());
        assertEquals(0, st0.getData()[0]); // BLANK

        issueDefault();

        ResponseAPDU st1 = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(0x9000, st1.getSW());
        assertEquals(1, st1.getData()[0]); // ACTIVE
        assertEquals(3, st1.getData()[1]); // 3 tries
        assertEquals(1, st1.getData()[2]); // validated
        assertEquals(2, st1.getData()[3]); // version 2 (GĐ2)

        ResponseAPDU second = send(INS_ISSUE, 0, 0, packTwoPins("999999", "123456"));
        assertEquals(0x6985, second.getSW());
    }

    // 2. Verify đúng: 9000. Verify sai ba lần: 63C2, 63C1, 63C0 rồi thẻ LOCKED. Verify khi khóa: 6983.
    @Test
    void test02_verifyPinAndLockAfterThreeFailures() {
        issueDefault();
        deselectAndReselect();

        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());

        assertEquals(0x63C2, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());
        assertEquals(0x63C1, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());
        assertEquals(0x63C0, send(INS_VERIFY, 0, 0, ascii("000000")).getSW());

        ResponseAPDU st = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(2, st.getData()[0]); // LOCKED
        assertEquals(0, st.getData()[1]);

        assertEquals(0x6983, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
    }

    // 3. Admin mở khóa với PIN mới: verify bằng PIN mới thành công.
    @Test
    void test03_adminUnblockWithNewPin() {
        issueDefault();
        deselectAndReselect();
        assertEquals(0x63C2, send(INS_VERIFY, 0, 0, ascii("1111")).getSW());
        assertEquals(0x63C1, send(INS_VERIFY, 0, 0, ascii("1111")).getSW());
        assertEquals(0x63C0, send(INS_VERIFY, 0, 0, ascii("1111")).getSW());

        // Sai PIN Admin
        assertEquals(0x63C4, send(INS_UNBLOCK, 0, 0, packTwoPins("000000", "654321")).getSW());

        // Đúng PIN Admin
        assertEquals(0x9000, send(INS_UNBLOCK, 0, 0, packTwoPins("999999", "654321")).getSW());

        ResponseAPDU st = send(INS_GET_STATUS, 0, 0, null);
        assertEquals(1, st.getData()[0]); // ACTIVE
        assertEquals(3, st.getData()[1]); // reset tries
        assertEquals(0, st.getData()[2]); // chưa xác thực sẵn

        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("654321")).getSW());
    }

    // 4. Đổi PIN với PIN cũ sai: 63Cx. Đổi đúng: PIN mới dùng được, PIN cũ không.
    @Test
    void test04_changePinFlow() {
        issueDefault();

        assertEquals(0x63C2, send(INS_CHANGE_PIN, 0, 0, packTwoPins("000000", "222222")).getSW());
        // Cần verify lại vì check PIN cũ sai làm mất trạng thái validated
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());

        // PIN mới trùng PIN cũ phải bị từ chối (6A80)
        assertEquals(0x6A80, send(INS_CHANGE_PIN, 0, 0, packTwoPins("123456", "123456")).getSW());

        assertEquals(0x9000, send(INS_CHANGE_PIN, 0, 0, packTwoPins("123456", "222222")).getSW());

        deselectAndReselect();
        assertEquals(0x63C2, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("222222")).getSW());
    }

    // 5. PIN không phải chữ số hoặc quá ngắn: 6A80.
    @Test
    void test05_rejectInvalidPinFormat() {
        assertEquals(0x6A80, send(INS_ISSUE, 0, 0, packTwoPins("999999", "12a4")).getSW());
        assertEquals(0x6A80, send(INS_ISSUE, 0, 0, packTwoPins("999999", "123")).getSW());
        assertEquals(0x6A80, send(INS_ISSUE, 0, 0, packTwoPins("ab12", "1234")).getSW());
        assertEquals(0x6A80, send(INS_ISSUE, 0, 0, packTwoPins("123", "1234")).getSW());
    }

    // 6. Đọc hoặc ghi khi chưa xác thực: 6982.
    @Test
    void test06_requirePinForReadAndWrite() {
        issueDefault();
        deselectAndReselect();

        assertEquals(0x6982, send(INS_WRITE, 0x01, 0, ascii("BN-001")).getSW());
        assertEquals(0x6982, send(INS_READ, 0x01, 0, null).getSW());
        assertEquals(0x6982, send(INS_CHANGE_PIN, 0, 0, packTwoPins("123456", "654321")).getSW());
    }

    // 7. Ghi trường vượt độ dài tối đa: 6700. Tag sai hoặc tag 0B qua WRITE_FIELD: 6A86.
    @Test
    void test07_fieldLengthAndTagValidation() {
        issueDefault();

        // Tag 01 tối đa 16 byte
        assertEquals(0x6700, send(INS_WRITE, 0x01, 0, new byte[17]).getSW());
        // Tag 00, 0B (ảnh), 0D (không tồn tại)
        assertEquals(0x6A86, send(INS_WRITE, 0x00, 0, ascii("x")).getSW());
        assertEquals(0x6A86, send(INS_WRITE, 0x0B, 0, ascii("x")).getSW());
        assertEquals(0x6A86, send(INS_WRITE, 0x0D, 0, ascii("x")).getSW());
        assertEquals(0x6A86, send(INS_READ, 0x0B, 0, null).getSW());
    }

    // 8. Ghi hồ sơ, deselect, select lại, xác thực PIN lại, đọc ra đúng dữ liệu.
    @Test
    void test08_writeProfilePersistAcrossDeselect() {
        issueDefault();

        byte[] code = ascii("BN-2026-000123");
        byte[] name = "Nguyễn Văn An".getBytes(StandardCharsets.UTF_8);
        byte[] dob = {(byte) 0x07, (byte) 0xCB, 5, 20}; // 1995-05-20
        byte[] blood = {7}; // O+

        assertEquals(0x9000, send(INS_WRITE, 0x01, 0, code).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x02, 0, name).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x03, 0, dob).getSW());
        assertEquals(0x9000, send(INS_WRITE, 0x05, 0, blood).getSW());

        deselectAndReselect();
        assertEquals(0x9000, send(INS_VERIFY, 0, 0, ascii("123456")).getSW());

        assertArrayEquals(code, send(INS_READ, 0x01, 0, null).getData());
        assertArrayEquals(name, send(INS_READ, 0x02, 0, null).getData());
        assertArrayEquals(dob, send(INS_READ, 0x03, 0, null).getData());
        assertArrayEquals(blood, send(INS_READ, 0x05, 0, null).getData());
        assertArrayEquals(new byte[]{3}, send(INS_READ, 0x0C, 0, null).getData());
    }

    private void writePhotoBytes(byte[] data) {
        int chunks = (data.length + 239) / 240;
        for (int i = 0; i < chunks; i++) {
            int from = i * 240;
            int to = Math.min(from + 240, data.length);
            ResponseAPDU r = send(INS_PHOTO_WRITE, i >> 8, i & 0xFF, Arrays.copyOfRange(data, from, to));
            assertEquals(0x9000, r.getSW());
        }
        ResponseAPDU commit = send(INS_PHOTO_COMMIT, 0, 0,
                new byte[]{(byte) (data.length >> 8), (byte) data.length});
        assertEquals(0x9000, commit.getSW());
    }

    private byte[] readPhotoBytes() {
        ResponseAPDU info = send(INS_PHOTO_INFO, 0, 0, null);
        assertEquals(0x9000, info.getSW());
        int len = ((info.getData()[0] & 0xFF) << 8) | (info.getData()[1] & 0xFF);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; out.size() < len; i++) {
            ResponseAPDU r = send(INS_PHOTO_READ, i >> 8, i & 0xFF, null);
            assertEquals(0x9000, r.getSW());
            byte[] part = r.getData();
            out.write(part, 0, Math.min(part.length, len - out.size()));
        }
        return out.toByteArray();
    }

    // 9. Ảnh: 5000 byte và 6144 byte (đủ 26 mảnh) ghi theo từng mảnh, commit, đọc lại bằng nhau từng byte.
    @Test
    void test09_photoWriteAndRead5000And6144Bytes() {
        issueDefault();
        Random rnd = new Random(42);

        byte[] p5000 = new byte[5000];
        rnd.nextBytes(p5000);
        writePhotoBytes(p5000);
        assertArrayEquals(p5000, readPhotoBytes());
        assertEquals(2, send(INS_GET_STATUS, 0, 0, null).getData()[4]);

        byte[] p6144 = new byte[6144];
        rnd.nextBytes(p6144);
        writePhotoBytes(p6144);
        assertArrayEquals(p6144, readPhotoBytes());
    }

    // 10. Ảnh: commit 6145 -> 6700, mảnh 26 -> 6A86, chưa có ảnh mà PHOTO_READ -> 6A83, chưa PIN -> 6982.
    @Test
    void test10_photoBoundaryAndErrorConditions() {
        issueDefault();

        assertEquals(0x6A83, send(INS_PHOTO_READ, 0, 0, null).getSW());
        assertEquals(0x6A86, send(INS_PHOTO_WRITE, 0, 26, new byte[10]).getSW());
        assertEquals(0x6700, send(INS_PHOTO_COMMIT, 0, 0, new byte[]{(byte) (6145 >> 8), (byte) 6145}).getSW());

        deselectAndReselect();
        assertEquals(0x6982, send(INS_PHOTO_INFO, 0, 0, null).getSW());
        assertEquals(0x6982, send(INS_PHOTO_WRITE, 0, 0, new byte[10]).getSW());
        assertEquals(0x6982, send(INS_PHOTO_READ, 0, 0, null).getSW());
    }

    // 11. Ghi ảnh mới lên ảnh cũ: ảnh cũ bị thay hoàn toàn, độ dài mới đúng.
    @Test
    void test11_overwriteExistingPhoto() {
        issueDefault();
        Random rnd = new Random(99);

        byte[] first = new byte[4500];
        rnd.nextBytes(first);
        writePhotoBytes(first);
        assertArrayEquals(first, readPhotoBytes());

        byte[] second = new byte[1234];
        rnd.nextBytes(second);
        writePhotoBytes(second);

        byte[] readBack = readPhotoBytes();
        assertEquals(1234, readBack.length);
        assertArrayEquals(second, readBack);
        // Mảnh nằm ngoài ảnh mới phải bị từ chối
        assertEquals(0x6A86, send(INS_PHOTO_READ, 0, 6, null).getSW());
    }
}
