package com.hospital.app;

import com.hospital.app.card.CardBlockedException;
import com.hospital.app.card.NotAuthenticatedException;
import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.card.WrongPinException;
import com.hospital.app.model.BloodType;
import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.util.PhotoProcessor;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatientCardServiceIntegrationTest {

    // Checklist mục 12: phát hành, ghi hồ sơ cùng ảnh, đọc lại giống hệt (so từng byte của JPEG)
    @Test
    void issueWriteProfileAndPhotoThenReadBackByteForByte() throws Exception {
        SimulatorTransport transport = new SimulatorTransport();
        PatientCardService service = new PatientCardService(transport);
        service.connect();

        assertEquals(CardState.BLANK, service.getStatus().state());

        BufferedImage src = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = src.createGraphics();
        g.setColor(new Color(40, 120, 200));
        g.fillRect(0, 0, 320, 240);
        g.setColor(Color.WHITE);
        g.fillOval(80, 40, 160, 160);
        g.dispose();
        byte[] expectedJpeg = PhotoProcessor.toCardJpeg(src);

        PatientProfile expected = new PatientProfile();
        expected.setPatientCode("BN-2026-000001");
        expected.setFullName("Trần Hoàng Minh Quân");
        expected.setBirthDate(LocalDate.of(1995, 8, 15));
        expected.setGender(Gender.MALE);
        expected.setBloodType(BloodType.O_POS);
        expected.setInsuranceNumber("HS4791234567890");
        expected.setAllergies("Amoxicillin, Đậu phộng");
        expected.setChronicConditions("Tăng huyết áp nhẹ");
        expected.setPhone("0987654321");
        expected.setAddress("45 Lê Lợi, Quận 1, TP. Hồ Chí Minh");
        expected.setAllowDoctorView(true);
        expected.setAllowCrossHospital(true);

        service.issueCard("999999", "123456", expected, expectedJpeg);

        // Giả lập rút thẻ và cắm lại
        service.reinsertSimulatedCard();
        assertThrows(NotAuthenticatedException.class, service::readProfile);

        // Xác thực PIN và đọc lại hồ sơ + ảnh
        service.verifyPin("123456");
        CardStatus status = service.getStatus();
        assertEquals(CardState.ACTIVE, status.state());
        assertTrue(status.hasPhoto());

        PatientProfile actualProfile = service.readProfile();
        byte[] actualJpeg = service.readPhoto();

        assertEquals(expected, actualProfile);
        assertArrayEquals(expectedJpeg, actualJpeg, "Byte JPEG đọc từ thẻ phải trùng khớp hoàn toàn");

        // Đổi PIN -> sai 3 lần -> khóa -> Admin mở khóa -> đọc lại bình thường
        service.changePin("123456", "246810");
        service.reinsertSimulatedCard();

        assertThrows(WrongPinException.class, () -> service.verifyPin("111111"));
        assertThrows(WrongPinException.class, () -> service.verifyPin("111111"));
        assertThrows(WrongPinException.class, () -> service.verifyPin("111111"));
        assertThrows(CardBlockedException.class, () -> service.verifyPin("246810"));

        service.unblock("999999", "654321");
        service.verifyPin("654321");
        assertEquals(expected, service.readProfile());
        assertArrayEquals(expectedJpeg, service.readPhoto());
    }
}
