package com.hospital.app.util;

import com.hospital.app.model.BloodType;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ProfileCodec {

    public static final int TAG_PATIENT_CODE = 0x01;
    public static final int TAG_FULL_NAME = 0x02;
    public static final int TAG_BIRTH_DATE = 0x03;
    public static final int TAG_GENDER = 0x04;
    public static final int TAG_BLOOD_TYPE = 0x05;
    public static final int TAG_INSURANCE = 0x06;
    public static final int TAG_ALLERGIES = 0x07;
    public static final int TAG_CHRONIC = 0x08;
    public static final int TAG_PHONE = 0x09;
    public static final int TAG_ADDRESS = 0x0A;
    public static final int TAG_CONSENT = 0x0C;

    public static final int[] ALL_PROFILE_TAGS = {
            TAG_PATIENT_CODE, TAG_FULL_NAME, TAG_BIRTH_DATE, TAG_GENDER,
            TAG_BLOOD_TYPE, TAG_INSURANCE, TAG_ALLERGIES, TAG_CHRONIC,
            TAG_PHONE, TAG_ADDRESS, TAG_CONSENT
    };

    private ProfileCodec() {
    }

    /**
     * Cắt chuỗi UTF-8 sao cho tổng số byte không vượt maxBytes và không cắt giữa ký tự nhiều byte.
     */
    public static byte[] encodeUtf8Bounded(String value, int maxBytes) {
        if (value == null || value.isEmpty() || maxBytes <= 0) {
            return new byte[0];
        }
        byte[] full = value.getBytes(StandardCharsets.UTF_8);
        if (full.length <= maxBytes) {
            return full;
        }
        StringBuilder sb = new StringBuilder();
        int used = 0;
        int i = 0;
        while (i < value.length()) {
            int cp = value.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int len = ch.getBytes(StandardCharsets.UTF_8).length;
            if (used + len > maxBytes) {
                break;
            }
            sb.append(ch);
            used += len;
            i += Character.charCount(cp);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] encodeAsciiBounded(String value, int maxBytes) {
        if (value == null || value.isEmpty() || maxBytes <= 0) {
            return new byte[0];
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < maxBytes; i++) {
            char c = value.charAt(i);
            if (c >= 0x20 && c <= 0x7E) {
                sb.append(c);
            }
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] encodeDate(LocalDate date) {
        if (date == null) {
            return new byte[0];
        }
        int y = date.getYear();
        return new byte[]{
                (byte) ((y >> 8) & 0xFF),
                (byte) (y & 0xFF),
                (byte) date.getMonthValue(),
                (byte) date.getDayOfMonth()
        };
    }

    public static LocalDate decodeDate(byte[] raw) {
        if (raw == null || raw.length != 4) {
            return null;
        }
        int year = ((raw[0] & 0xFF) << 8) | (raw[1] & 0xFF);
        int month = raw[2] & 0xFF;
        int day = raw[3] & 0xFF;
        if (year <= 0 || month < 1 || month > 12 || day < 1 || day > 31) {
            return null;
        }
        return LocalDate.of(year, month, day);
    }

    public static Map<Integer, byte[]> encode(PatientProfile p) {
        Map<Integer, byte[]> fields = new LinkedHashMap<>();
        fields.put(TAG_PATIENT_CODE, encodeAsciiBounded(p.getPatientCode(), 16));
        fields.put(TAG_FULL_NAME, encodeUtf8Bounded(p.getFullName(), 64));
        fields.put(TAG_BIRTH_DATE, encodeDate(p.getBirthDate()));
        fields.put(TAG_GENDER, new byte[]{(byte) p.getGender().getCode()});
        fields.put(TAG_BLOOD_TYPE, new byte[]{(byte) p.getBloodType().getCode()});
        fields.put(TAG_INSURANCE, encodeAsciiBounded(p.getInsuranceNumber(), 15));
        fields.put(TAG_ALLERGIES, encodeUtf8Bounded(p.getAllergies(), 96));
        fields.put(TAG_CHRONIC, encodeUtf8Bounded(p.getChronicConditions(), 96));
        fields.put(TAG_PHONE, encodeAsciiBounded(p.getPhone(), 16));
        fields.put(TAG_ADDRESS, encodeUtf8Bounded(p.getAddress(), 96));
        fields.put(TAG_CONSENT, new byte[]{p.getConsentByte()});
        return fields;
    }

    public static PatientProfile decode(Map<Integer, byte[]> fields) {
        PatientProfile p = new PatientProfile();
        p.setPatientCode(decodeString(fields.get(TAG_PATIENT_CODE)));
        p.setFullName(decodeString(fields.get(TAG_FULL_NAME)));
        p.setBirthDate(decodeDate(fields.get(TAG_BIRTH_DATE)));

        byte[] g = fields.get(TAG_GENDER);
        if (g != null && g.length >= 1) {
            p.setGender(Gender.fromCode(g[0] & 0xFF));
        }

        byte[] b = fields.get(TAG_BLOOD_TYPE);
        if (b != null && b.length >= 1) {
            p.setBloodType(BloodType.fromCode(b[0] & 0xFF));
        }

        p.setInsuranceNumber(decodeString(fields.get(TAG_INSURANCE)));
        p.setAllergies(decodeString(fields.get(TAG_ALLERGIES)));
        p.setChronicConditions(decodeString(fields.get(TAG_CHRONIC)));
        p.setPhone(decodeString(fields.get(TAG_PHONE)));
        p.setAddress(decodeString(fields.get(TAG_ADDRESS)));

        byte[] c = fields.get(TAG_CONSENT);
        if (c != null && c.length >= 1) {
            p.applyConsentByte(c[0]);
        }
        return p;
    }

    private static String decodeString(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        return new String(raw, StandardCharsets.UTF_8);
    }
}
