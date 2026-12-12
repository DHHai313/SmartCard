package com.hospital.app.service;

import com.hospital.app.model.BloodType;
import com.hospital.app.model.Gender;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.util.PhotoProcessor;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.LocalDate;

/**
 * Tạo sẵn một thẻ mẫu (có hồ sơ, ảnh đại diện, mã hóa AES và khóa RSA đã đăng ký)
 * khi mở app ở chế độ mô phỏng để phục vụ demo nhanh.
 */
public final class DemoSeeder {

    public static final String DEMO_ADMIN_PIN = "999999";
    public static final String DEMO_USER_PIN = "123456";
    public static final String DEMO_PATIENT_CODE = "BN-2026-000123";

    private DemoSeeder() {
    }

    public static PatientProfile createSampleProfile() {
        PatientProfile p = new PatientProfile();
        p.setPatientCode(DEMO_PATIENT_CODE);
        p.setFullName("Nguyễn Thị Minh Anh");
        p.setBirthDate(LocalDate.of(1999, 8, 15));
        p.setGender(Gender.FEMALE);
        p.setBloodType(BloodType.O_POS);
        p.setInsuranceNumber("DN4012345678901");
        p.setPhone("0912345678");
        p.setAllergies("Penicillin, Hải sản");
        p.setChronicConditions("Viêm mũi dị ứng");
        p.setAddress("123 Nguyễn Trãi, Thanh Xuân, Hà Nội");
        p.setAllowDoctorView(true);
        p.setAllowCrossHospital(true);
        return p;
    }

    public static byte[] createSampleAvatarJpeg() {
        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setPaint(new GradientPaint(0, 0, new Color(37, 99, 235), 128, 128, new Color(14, 165, 233)));
        g.fillRect(0, 0, 128, 128);

        g.setColor(new Color(255, 255, 255, 230));
        g.fillOval(42, 24, 44, 44);
        g.fillArc(20, 74, 88, 76, 0, 180);

        g.setColor(new Color(30, 64, 175));
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.drawString("MA", 51, 52);
        g.dispose();

        try {
            return PhotoProcessor.toCardJpeg(img);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể tạo ảnh đại diện mẫu", e);
        }
    }

    /**
     * Khởi tạo thẻ mẫu đầy đủ trên Simulator, đăng ký khóa công khai vào registry,
     * rồi giả lập cắm lại thẻ để sẵn sàng cho bước xác thực RSA + nhập PIN.
     */
    public static long seedDemoCard(PatientCardService cardService, CardRegistry registry) {
        cardService.resetSimulatedBlankCard();
        long genMs = cardService.issueCardWithRsa(
                DEMO_ADMIN_PIN,
                DEMO_USER_PIN,
                createSampleProfile(),
                createSampleAvatarJpeg(),
                registry,
                null);
        cardService.reinsertSimulatedCard();
        return genMs;
    }

    /**
     * Lắp một thẻ lạ (có cặp khóa RSA-2048 riêng, KHÔNG đăng ký vào registry) để demo huy hiệu đỏ.
     */
    public static void seedUnregisteredForeignCard(PatientCardService cardService) {
        cardService.resetSimulatedBlankCard();
        PatientProfile foreign = new PatientProfile();
        foreign.setPatientCode("BN-FAKE-999999");
        foreign.setFullName("Thẻ Chưa Đăng Ký");
        cardService.issueCardWithRsa(DEMO_ADMIN_PIN, DEMO_USER_PIN, foreign, null, null, null);
        cardService.renameActiveSimulatedCard("Thẻ lạ / chưa đăng ký (RSA giả)");
        cardService.reinsertSimulatedCard();
    }
}
