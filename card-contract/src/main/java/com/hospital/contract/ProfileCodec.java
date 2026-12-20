package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Đổi hồ sơ thành các trường (tag) trên thẻ và ngược lại. */
public final class ProfileCodec {
    public static final List<String> GENDERS = List.of("NAM", "NU", "KHAC");
    public static final List<String> BLOOD = List.of("?", "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");
    public static final int TAG_VERSION = 12;

    private ProfileCodec() {
    }

    public static Map<Integer, byte[]> encode(CardProfile p) {
        Map<Integer, byte[]> m = new LinkedHashMap<>();
        m.put(1, text(p.patientCode(), 10));
        m.put(2, text(p.fullName(), 64));
        LocalDate d = p.birthDate();
        m.put(3, new byte[]{(byte) (d.getYear() >> 8), (byte) d.getYear(),
                (byte) d.getMonthValue(), (byte) d.getDayOfMonth()});
        m.put(4, text(p.hometown(), 96));
        m.put(5, text(p.insuranceNo(), 15));
        m.put(6, index(GENDERS, p.gender()));
        m.put(7, index(BLOOD, p.bloodType()));
        m.put(8, text(p.phone(), 12));
        m.put(9, text(p.address(), 128));
        m.put(10, text(p.allergies(), 160));
        m.put(11, text(p.chronic(), 160));
        // Phiên bản ghi cuối cùng: rút thẻ giữa chừng thì lần sau còn biết mà ghi lại
        m.put(TAG_VERSION, ByteBuffer.allocate(4).putInt(p.version()).array());
        return m;
    }

    public static CardProfile decode(Map<Integer, byte[]> m, byte[] photo) {
        byte[] d = m.get(3);
        return new CardProfile(str(m, 1), str(m, 2),
                LocalDate.of(((d[0] & 0xFF) << 8) | (d[1] & 0xFF), d[2], d[3]),
                str(m, 4), str(m, 5), GENDERS.get(m.get(6)[0]), BLOOD.get(m.get(7)[0]),
                str(m, 8), str(m, 9), str(m, 10), str(m, 11),
                ByteBuffer.wrap(m.get(TAG_VERSION)).getInt(), photo);
    }

    private static byte[] text(String s, int max) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        if (b.length > max) {
            throw new IllegalArgumentException("Dài quá " + max + " byte: " + s);
        }
        return b;
    }

    private static byte[] index(List<String> values, String v) {
        int i = values.indexOf(v);
        if (i < 0) {
            throw new IllegalArgumentException("Giá trị không hợp lệ: " + v);
        }
        return new byte[]{(byte) i};
    }

    private static String str(Map<Integer, byte[]> m, int tag) {
        return new String(m.get(tag), StandardCharsets.UTF_8);
    }
}
