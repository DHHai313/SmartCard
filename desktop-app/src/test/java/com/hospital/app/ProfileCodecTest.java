package com.hospital.app;

import com.hospital.app.model.BloodType;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.util.ProfileCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileCodecTest {

    @Test
    void roundTripFullVietnameseProfile() {
        PatientProfile p = new PatientProfile();
        p.setPatientCode("BN-2026-000123");
        p.setFullName("Nguyễn Thị Phương Thảo");
        p.setBirthDate(LocalDate.of(1998, 11, 25));
        p.setGender(Gender.FEMALE);
        p.setBloodType(BloodType.AB_NEG);
        p.setInsuranceNumber("DN4012345678901");
        p.setAllergies("Penicillin, Hải sản, Phấn hoa");
        p.setChronicConditions("Hen phế quản nhẹ");
        p.setPhone("0912345678");
        p.setAddress("123 Đường Nguyễn Trãi, Thanh Xuân, Hà Nội");
        p.setAllowDoctorView(true);
        p.setAllowCrossHospital(false);

        Map<Integer, byte[]> encoded = ProfileCodec.encode(p);
        PatientProfile decoded = ProfileCodec.decode(encoded);

        assertEquals(p, decoded);
    }

    @Test
    void truncateLongVietnameseUtf8WithoutSplittingCharacters() {
        String longName = "Nguyễn Trần Hoàng Minh Quân Đặng Thị Phương Thảo Bảo Ngọc Khánh Linh";
        byte[] bytes = ProfileCodec.encodeUtf8Bounded(longName, 64);

        assertTrue(bytes.length <= 64);
        String decoded = new String(bytes, StandardCharsets.UTF_8);
        assertFalse(decoded.contains("\uFFFD"), "Không được xuất hiện ký tự vỡ UTF-8");
        assertTrue(longName.startsWith(decoded));
    }
}
