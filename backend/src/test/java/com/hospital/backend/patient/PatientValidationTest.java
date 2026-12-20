package com.hospital.backend.patient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hospital.backend.common.ApiException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PatientValidationTest {

    private static PatientService.Input validInput() {
        return new PatientService.Input(
                "  Nguyễn   Thị Minh Anh ",
                LocalDate.of(1998, 5, 20),
                "NU",
                "Nam Định",
                "dn4012345678901",
                "0912 345 678",
                "123 Nguyễn Trãi, Hà Nội",
                "O+",
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
    }

    @Test
    void cleansValidInputAndNormalizesWhitespace() {
        PatientService.Input cleaned = PatientService.clean(validInput());
        assertEquals("Nguyễn Thị Minh Anh", cleaned.fullName());
        assertEquals("DN4012345678901", cleaned.insuranceNo());
        assertEquals("0912345678", cleaned.phone());
    }

    @Test
    void allowsEmptyInsuranceAndDefaultBloodType() {
        PatientService.Input in = new PatientService.Input(
                "Trần Văn An", LocalDate.of(1990, 1, 1), "NAM", "Hà Nội",
                "", "0987654321", "", null, null);
        PatientService.Input cleaned = PatientService.clean(in);
        assertNull(cleaned.insuranceNo());
        assertEquals("?", cleaned.bloodType());
    }

    @Test
    void rejectsInvalidInsurancePhonePhotoAndBirthDate() {
        PatientService.Input badBhyt = new PatientService.Input(
                "Trần Văn An", LocalDate.of(1990, 1, 1), "NAM", "Hà Nội",
                "ABC123", "0987654321", "", "A+", null);
        ApiException e1 = assertThrows(ApiException.class, () -> PatientService.clean(badBhyt));
        assertEquals(400, e1.status);

        PatientService.Input badPhone = new PatientService.Input(
                "Trần Văn An", LocalDate.of(1990, 1, 1), "NAM", "Hà Nội",
                null, "12345", "", "A+", null);
        assertEquals(400, assertThrows(ApiException.class, () -> PatientService.clean(badPhone)).status);

        PatientService.Input badPhoto = new PatientService.Input(
                "Trần Văn An", LocalDate.of(1990, 1, 1), "NAM", "Hà Nội",
                null, "0987654321", "", "A+", new byte[]{0x01, 0x02, 0x03, 0x04});
        assertEquals(400, assertThrows(ApiException.class, () -> PatientService.clean(badPhoto)).status);

        PatientService.Input futureDob = new PatientService.Input(
                "Trần Văn An", LocalDate.now().plusDays(1), "NAM", "Hà Nội",
                null, "0987654321", "", "A+", null);
        assertEquals(400, assertThrows(ApiException.class, () -> PatientService.clean(futureDob)).status);
    }
}
