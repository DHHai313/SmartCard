package com.hospital.app;

import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.model.CardState;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.service.CardAuthService;
import com.hospital.app.service.DemoSeeder;
import com.hospital.app.service.LocalCardRegistry;
import com.hospital.app.service.PatientCardService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.PublicKey;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardAuthServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void fullStage2RsaAuthLockWipeAndForeignCardRejection() throws Exception {
        LocalCardRegistry registry = new LocalCardRegistry(tempDir.resolve("reg.json"));
        SimulatorTransport transport = new SimulatorTransport();
        PatientCardService cardService = new PatientCardService(transport);
        CardAuthService authService = new CardAuthService(cardService, registry);
        cardService.connect();

        // Thẻ trắng ban đầu
        assertEquals(CardAuthService.AuthState.BLANK, authService.authenticateConnectedCard().state());

        // Seed thẻ mẫu có AES + RSA + ảnh đại diện
        long genMs = DemoSeeder.seedDemoCard(cardService, registry);
        assertTrue(genMs >= 0);

        // Chưa nhập PIN vẫn xác thực RSA thành công (cờ PIN = 0)
        CardAuthService.AuthResult res1 = authService.authenticateConnectedCard();
        assertTrue(res1.isValid());
        assertEquals(DemoSeeder.DEMO_PATIENT_CODE, res1.patientCode());
        PublicKey registeredKey = res1.publicKey();
        assertTrue(authService.verifyCard(registeredKey, false));
        assertFalse(authService.verifyCard(registeredKey, true));

        // Kiểm tra bộ nhớ thô trên Simulator không chứa họ tên rõ
        SimulatorTransport.RawCardMemory raw = cardService.inspectRawMemory().orElseThrow();
        String rawAsIso = new String(raw.store(), StandardCharsets.ISO_8859_1);
        assertFalse(rawAsIso.contains("BN-2026-000123"));

        // Sau khi nhập PIN -> cờ PIN = 1 và đọc đúng hồ sơ + ảnh
        cardService.verifyPin(DemoSeeder.DEMO_USER_PIN);
        assertTrue(authService.verifyCard(registeredKey, true));
        PatientProfile read = cardService.readProfile();
        assertEquals("Nguyễn Thị Minh Anh", read.getFullName());
        assertArrayEquals(DemoSeeder.createSampleAvatarJpeg(), cardService.readPhoto());

        // Admin khóa thẻ -> trạng thái LOCKED, mở khóa -> VALID lại
        cardService.lockCard(DemoSeeder.DEMO_ADMIN_PIN);
        assertEquals(CardState.LOCKED, cardService.getStatus().state());
        assertEquals(CardAuthService.AuthState.LOCKED, authService.authenticateConnectedCard().state());

        cardService.unblock(DemoSeeder.DEMO_ADMIN_PIN, "654321");
        assertTrue(authService.authenticateConnectedCard().isValid());

        // Thẻ khác (khóa khác) bị từ chối với khóa đã đăng ký và authenticate trả UNREGISTERED
        DemoSeeder.seedUnregisteredForeignCard(cardService);
        assertFalse(authService.verifyCard(registeredKey, false));
        assertEquals(CardAuthService.AuthState.UNREGISTERED, authService.authenticateConnectedCard().state());

        // Tạo lại thẻ mẫu, rồi thu hồi (WIPE + revoke)
        DemoSeeder.seedDemoCard(cardService, registry);
        assertTrue(authService.authenticateConnectedCard().isValid());
        registry.revoke(DemoSeeder.DEMO_PATIENT_CODE);
        assertEquals(CardAuthService.AuthState.REVOKED, authService.authenticateConnectedCard().state());

        cardService.wipeCard(DemoSeeder.DEMO_ADMIN_PIN);
        assertEquals(CardState.BLANK, cardService.getStatus().state());
    }

    @Test
    void multiVirtualCardTrayPreservesMultipleIssuedCardsAndListsRegistry() {
        LocalCardRegistry registry = new LocalCardRegistry(tempDir.resolve("multi-reg.json"));
        SimulatorTransport transport = new SimulatorTransport();
        PatientCardService cardService = new PatientCardService(transport);
        CardAuthService authService = new CardAuthService(cardService, registry);
        cardService.connect();

        // Phát hành Thẻ #1: BN-001
        PatientProfile p1 = new PatientProfile();
        p1.setPatientCode("BN-2026-0001");
        p1.setFullName("Nguyễn Văn A");
        cardService.issueCardWithRsa("999999", "111111", p1, null, registry, null);

        // Lắp thẻ trắng mới (Thẻ #2) và phát hành BN-002
        cardService.resetSimulatedBlankCard();
        PatientProfile p2 = new PatientProfile();
        p2.setPatientCode("BN-2026-0002");
        p2.setFullName("Trần Thị B");
        cardService.issueCardWithRsa("999999", "222222", p2, null, registry, null);

        assertEquals(2, cardService.listSimulatedCards().size());
        assertEquals(2, registry.listAll().size());

        // Cắm lại Thẻ #1 -> xác thực RSA đúng BN-001, nhập PIN 111111 đọc đúng Nguyễn Văn A
        cardService.selectSimulatedCard(0);
        CardAuthService.AuthResult auth1 = authService.authenticateConnectedCard();
        assertTrue(auth1.isValid());
        assertEquals("BN-2026-0001", auth1.patientCode());
        cardService.verifyPin("111111");
        assertEquals("Nguyễn Văn A", cardService.readProfile().getFullName());

        // Cắm lại Thẻ #2 -> xác thực RSA đúng BN-002, nhập PIN 222222 đọc đúng Trần Thị B
        cardService.selectSimulatedCard(1);
        CardAuthService.AuthResult auth2 = authService.authenticateConnectedCard();
        assertTrue(auth2.isValid());
        assertEquals("BN-2026-0002", auth2.patientCode());
        cardService.verifyPin("222222");
        assertEquals("Trần Thị B", cardService.readProfile().getFullName());

        // Admin xóa Thẻ #1 khỏi khay Simulator -> còn lại 1 thẻ (BN-002)
        cardService.removeSimulatedCard(0);
        assertEquals(1, cardService.listSimulatedCards().size());
        assertEquals("BN-2026-0002", authService.authenticateConnectedCard().patientCode());

        // Xóa nốt thẻ cuối -> tự thay bằng thẻ trắng BLANK
        cardService.removeSimulatedCard(0);
        assertEquals(1, cardService.listSimulatedCards().size());
        assertEquals(CardState.BLANK, cardService.getStatus().state());
    }
}
