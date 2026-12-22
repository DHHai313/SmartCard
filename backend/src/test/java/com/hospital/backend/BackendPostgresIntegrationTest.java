package com.hospital.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.visit.VisitService;
import com.hospital.backend.web.AdminController;
import com.hospital.backend.web.AuthController;
import com.hospital.backend.web.StaffController;
import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardTx;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.ClaimRequest;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.contract.TxType;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Bộ test tích hợp đầy đủ cho Backend + PostgreSQL 16 (không cần card-host/card-station).
 * Tự động chạy khi Docker PostgreSQL đang bật và đã có database 'hospital_test':
 *   docker compose up -d
 *   docker compose exec postgres createdb -U hospital hospital_test
 *   cd backend; mvn test
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:postgresql://localhost:5432/hospital_test")
@EnabledIf("isPostgresTestDbAvailable")
class BackendPostgresIntegrationTest {

    static boolean isPostgresTestDbAvailable() {
        try (Connection c = DriverManager.getConnection(
                "jdbc:postgresql://localhost:5432/hospital_test", "hospital", "hospital")) {
            return c.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired AccountService accountService;
    @Value("${app.station-key}") String stationKey;

    long stationId;

    @BeforeEach
    void cleanPending() {
        db.update("UPDATE card_command SET status = 'EXPIRED' WHERE status = 'PENDING'");
        stationId = db.queryForObject("SELECT min(id) FROM station", Long.class);
    }

    private String loginToken(String username, String password) {
        ResponseEntity<AuthController.Session> res = http.postForEntity(
                "/api/auth/login", new AuthController.Login(username, password), AuthController.Session.class);
        assertEquals(200, res.getStatusCode().value());
        assertNotNull(res.getBody());
        return res.getBody().token();
    }

    private String loginFreshAccount(String username, String role) {
        String existing = db.queryForList("SELECT username FROM account WHERE username = ?", String.class, username)
                .stream().findFirst().orElse(null);
        String temp = (existing == null)
                ? accountService.createStaff(username, "Test " + role, role, "TEST")
                : accountService.resetPassword(username, false, "TEST");
        String firstToken = loginToken(username, temp);
        // Chưa đổi mật khẩu tạm phải bị 403
        ResponseEntity<String> blocked = exchange("/api/desk/stations", HttpMethod.GET, null, firstToken, String.class);
        assertEquals(403, blocked.getStatusCode().value());
        // Đổi mật khẩu tạm
        String permanent = "MatKhauMoi2026!";
        ResponseEntity<Void> changed = exchange("/api/auth/password", HttpMethod.POST,
                new AuthController.NewPassword(temp, permanent), firstToken, Void.class);
        assertEquals(200, changed.getStatusCode().value());
        return loginToken(username, permanent);
    }

    private <T> ResponseEntity<T> exchange(String url, HttpMethod method, Object body, String token, Class<T> type) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            h.setBearerAuth(token);
        }
        return http.exchange(url, method, new HttpEntity<>(body, h), type);
    }

    private <T> ResponseEntity<T> stationCall(String url, HttpMethod method, Object body, Class<T> type) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Station-Key", stationKey);
        return http.exchange(url, method, new HttpEntity<>(body, h), type);
    }

    private KeyPair genCardRsa() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        return kpg.generateKeyPair();
    }

    private Proof signChallenge(String cardCode, KeyPair kp) {
        Challenge ch = stationCall("/api/station/challenge", HttpMethod.POST, Map.of(), Challenge.class).getBody();
        assertNotNull(ch);
        byte[] sig = CardCrypto.sign(kp.getPrivate(), CardCrypto.authMessage(cardCode, ch.nonce()));
        return new Proof(cardCode, ch.id(), sig);
    }

    @Test
    void securityRbacLockoutValidationAndAppendOnlyTriggers() {
        // 1. Trigger chặn xóa nhật ký & sổ giao dịch
        assertThrows(DataAccessException.class, () -> db.execute("DELETE FROM audit_log"));
        assertThrows(DataAccessException.class, () -> db.execute("DELETE FROM card_tx"));

        // 2. Chưa đăng nhập gọi /api/admin/accounts -> 401
        assertEquals(401, http.getForEntity("/api/admin/accounts", String.class).getStatusCode().value());

        // 3. Không có X-Station-Key -> 401
        assertEquals(401, http.getForEntity("/api/station/commands/next", String.class).getStatusCode().value());

        // 4. Bác sĩ gọi /api/staff/invoices -> 403
        String doctorToken = loginFreshAccount("bs.test", "DOCTOR");
        assertEquals(403, exchange("/api/staff/invoices", HttpMethod.GET, null, doctorToken, String.class)
                .getStatusCode().value());

        // 5. Nhập BHYT sai dạng -> 400 kèm câu tiếng Việt
        String staffToken = loginFreshAccount("nv.test", "STAFF");
        PatientService.Input badBhyt = new PatientService.Input(
                "Nguyễn Văn A", LocalDate.of(1995, 1, 1), "NAM", "Hà Nội",
                "SAI_BHYT", "0912345678", "Hà Nội", "O+", null);
        ResponseEntity<Map> badRes = exchange("/api/staff/patients", HttpMethod.POST, badBhyt, staffToken, Map.class);
        assertEquals(400, badRes.getStatusCode().value());
        assertNotNull(badRes.getBody().get("message"));

        // 6. Sai mật khẩu 5 lần thì lần thứ 6 dùng đúng mật khẩu vẫn bị khóa 401
        String lockUser = "nv.lock" + (System.currentTimeMillis() % 100000);
        String correctPass = accountService.createStaff(lockUser, "Nhân viên test khóa", "STAFF", "TEST");
        for (int i = 0; i < 5; i++) {
            assertEquals(401, http.postForEntity("/api/auth/login",
                    new AuthController.Login(lockUser, "wrongpass123"), String.class).getStatusCode().value());
        }
        assertEquals(401, http.postForEntity("/api/auth/login",
                new AuthController.Login(lockUser, correctPass), String.class).getStatusCode().value());
    }

    @Test
    void fullCardLifecycleIssueTopupExamPaySyncTransferAndResetPin() throws Exception {
        String adminToken = loginFreshAccount("admin.e2e", "ADMIN");
        String staffToken = loginFreshAccount("staff.e2e", "STAFF");
        String doctorToken = loginFreshAccount("doctor.e2e", "DOCTOR");

        // 1. Nhân viên tạo bệnh nhân
        PatientService.Input in = new PatientService.Input(
                "Nguyễn Thị Minh Anh", LocalDate.of(1994, 5, 2), "NU", "Nam Định",
                null, "0912345678", "Hà Nội", "O+", null);
        Map<?, ?> created = exchange("/api/staff/patients", HttpMethod.POST, in, staffToken, Map.class).getBody();
        String bn = (String) created.get("code");
        String patientTempPass = (String) created.get("tempPassword");
        assertNotNull(bn);

        // Bệnh nhân đổi mật khẩu tạm để đăng nhập /api/me
        String ptFirstToken = loginToken(bn, patientTempPass);
        exchange("/api/auth/password", HttpMethod.POST,
                new AuthController.NewPassword(patientTempPass, "BenhNhan2026!"), ptFirstToken, Void.class);
        String patientToken = loginToken(bn, "BenhNhan2026!");

        // 2. Admin tạo lệnh cấp thẻ -> Trạm claim, sinh RSA thẻ, ký challenge, complete
        Map<?, ?> issueCmd = exchange("/api/admin/cards/issue", HttpMethod.POST,
                new AdminController.CardAction(bn, stationId, null), adminToken, Map.class).getBody();
        long issueCmdId = ((Number) issueCmd.get("commandId")).longValue();

        Command next = stationCall("/api/station/commands/next", HttpMethod.GET, null, Command.class).getBody();
        assertEquals(issueCmdId, next.id());

        Claim claimedIssue = stationCall("/api/station/commands/" + issueCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(null), Claim.class).getBody();
        String cardCode1 = claimedIssue.command().cardCode();
        assertNotNull(claimedIssue.serverKey());
        assertNotNull(claimedIssue.puk());

        KeyPair card1Keys = genCardRsa();
        byte[] card1Pub = CardCrypto.modulus((RSAPublicKey) card1Keys.getPublic());
        Proof issueProof = signChallenge(cardCode1, card1Keys);
        ResponseEntity<CompleteResult> issueDone = stationCall("/api/station/commands/" + issueCmdId + "/complete",
                HttpMethod.POST, new CompleteRequest(card1Pub, null, issueProof, null, null, null, null, null), CompleteResult.class);
        assertEquals(200, issueDone.getStatusCode().value());

        // 3. Nhân viên nạp 500 nghìn đồng
        long topupCmdId = ((Number) exchange("/api/staff/topup", HttpMethod.POST,
                new StaffController.Money(bn, 500, stationId), staffToken, Map.class).getBody().get("commandId")).longValue();
        Claim topupClaim = stationCall("/api/station/commands/" + topupCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(signChallenge(cardCode1, card1Keys)), Claim.class).getBody();
        assertTrue(CardCrypto.verify(claimedIssue.serverKey(), topupClaim.order(), topupClaim.orderSignature()));

        byte[] topupTx = new CardTx(TxType.TOPUP, cardCode1, 1, 500, 500, topupClaim.command().code()).encode();
        byte[] topupSig = CardCrypto.sign(card1Keys.getPrivate(), topupTx);
        stationCall("/api/station/commands/" + topupCmdId + "/complete", HttpMethod.POST,
                new CompleteRequest(null, null, null, topupTx, topupSig, 1, null, null), CompleteResult.class);

        // 4. Tiếp nhận & Bác sĩ khám, kiểm tra cảnh báo dị ứng nhóm Penicillin
        long visitId = ((Number) exchange("/api/staff/visits", HttpMethod.POST,
                new StaffController.Visit(bn, "Đau họng"), staffToken, Map.class).getBody().get("id")).longValue();
        assertEquals(200, exchange("/api/doctor/visits/" + visitId, HttpMethod.GET, null, doctorToken, String.class)
                .getStatusCode().value());

        long amoxId = db.queryForObject("SELECT id FROM medicine WHERE name LIKE 'Amoxicillin%'", Long.class);
        VisitService.Exam riskyWithoutReason = new VisitService.Exam("Viêm họng",
                List.of(new VisitService.Drug(amoxId, 10, "Ngày 2 viên", null)), "Penicillin", "");
        assertEquals(409, exchange("/api/doctor/visits/" + visitId + "/finish", HttpMethod.POST,
                riskyWithoutReason, doctorToken, String.class).getStatusCode().value());

        long paraId = db.queryForObject("SELECT id FROM medicine WHERE name LIKE 'Paracetamol%'", Long.class);
        VisitService.Exam safeExam = new VisitService.Exam("Viêm họng",
                List.of(new VisitService.Drug(paraId, 10, "Ngày 2 viên", null)), "Penicillin", "");
        String invoiceCode = (String) exchange("/api/doctor/visits/" + visitId + "/finish", HttpMethod.POST,
                safeExam, doctorToken, Map.class).getBody().get("invoiceCode");

        // 5. Thanh toán thẻ (150 + 10 = 160), mô phỏng mất mạng trước complete -> khóa payCash -> sync hồi phục!
        long payCmdId = ((Number) exchange("/api/staff/pay-card", HttpMethod.POST,
                new StaffController.AtStation(invoiceCode, stationId), staffToken, Map.class).getBody().get("commandId")).longValue();
        assertEquals(payCmdId, listedPayment(invoiceCode, staffToken));
        stationCall("/api/station/commands/" + payCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(signChallenge(cardCode1, card1Keys)), Claim.class);

        assertEquals(payCmdId, listedPayment(invoiceCode, staffToken));

        // Hóa đơn đang PROCESSING, không cho thu tiền mặt
        assertEquals(409, exchange("/api/staff/pay-cash/" + invoiceCode, HttpMethod.POST,
                Map.of(), staffToken, String.class).getStatusCode().value());

        // Thẻ đã trừ tiền nhưng mất mạng -> gọi /api/station/sync
        byte[] payTx = new CardTx(TxType.PAY, cardCode1, 2, 160, 340, invoiceCode).encode();
        byte[] paySig = CardCrypto.sign(card1Keys.getPrivate(), payTx);
        ResponseEntity<Void> syncRes = stationCall("/api/station/sync", HttpMethod.POST,
                new SyncRequest(signChallenge(cardCode1, card1Keys), payTx, paySig), Void.class);
        assertEquals(200, syncRes.getStatusCode().value());
        assertEquals("PAID", db.queryForObject("SELECT status FROM invoice WHERE code = ?", String.class, invoiceCode));

        // 6. Quên PIN -> Admin tạo RESET_PIN -> Trạm nhận đúng PUK
        long resetCmdId = ((Number) exchange("/api/admin/cards/reset-pin", HttpMethod.POST,
                new AdminController.CardAction(bn, stationId, "Bệnh nhân quên PIN đã kiểm CCCD"),
                adminToken, Map.class).getBody().get("commandId")).longValue();
        Claim resetClaim = stationCall("/api/station/commands/" + resetCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(signChallenge(cardCode1, card1Keys)), Claim.class).getBody();
        assertEquals(16, resetClaim.puk().length);
        stationCall("/api/station/commands/" + resetCmdId + "/complete", HttpMethod.POST,
                CompleteRequest.empty(), CompleteResult.class);

        // 7. Mất thẻ -> Bệnh nhân tự khóa -> Admin cấp lại thẻ 2 -> Nhân viên chuyển 340k sang thẻ 2 -> Thẻ 1 bị từ chối
        assertEquals(200, exchange("/api/me/card/lock", HttpMethod.POST, Map.of(), patientToken, Void.class)
                .getStatusCode().value());

        long reissueCmdId = ((Number) exchange("/api/admin/cards/issue", HttpMethod.POST,
                new AdminController.CardAction(bn, stationId, "Bệnh nhân báo mất thẻ"),
                adminToken, Map.class).getBody().get("commandId")).longValue();
        Claim reissueClaim = stationCall("/api/station/commands/" + reissueCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(null), Claim.class).getBody();
        String cardCode2 = reissueClaim.command().cardCode();
        assertNotEquals(cardCode1, cardCode2);

        KeyPair card2Keys = genCardRsa();
        byte[] card2Pub = CardCrypto.modulus((RSAPublicKey) card2Keys.getPublic());
        stationCall("/api/station/commands/" + reissueCmdId + "/complete", HttpMethod.POST,
                new CompleteRequest(card2Pub, null, signChallenge(cardCode2, card2Keys), null, null, null, null, null), CompleteResult.class);

        long transferCmdId = ((Number) exchange("/api/staff/transfer", HttpMethod.POST,
                new StaffController.AtStation(bn, stationId), staffToken, Map.class).getBody().get("commandId")).longValue();
        Claim transferClaim = stationCall("/api/station/commands/" + transferCmdId + "/claim",
                HttpMethod.POST, new ClaimRequest(signChallenge(cardCode2, card2Keys)), Claim.class).getBody();
        assertEquals(340, transferClaim.command().amount());

        byte[] transferTx = new CardTx(TxType.TRANSFER, cardCode2, 1, 340, 340, transferClaim.command().code()).encode();
        byte[] transferSig = CardCrypto.sign(card2Keys.getPrivate(), transferTx);
        stationCall("/api/station/commands/" + transferCmdId + "/complete", HttpMethod.POST,
                new CompleteRequest(null, null, null, transferTx, transferSig, 1, null, null), CompleteResult.class);

        // Thẻ cũ bị từ chối 403 khi gọi sync
        assertEquals(403, stationCall("/api/station/sync", HttpMethod.POST,
                new SyncRequest(signChallenge(cardCode1, card1Keys), null, null), String.class).getStatusCode().value());

        // Bệnh nhân xem ví của mình trên /api/me/wallet thấy thẻ mới số dư 340
        Map<?, ?> wallet = exchange("/api/me/wallet", HttpMethod.GET, null, patientToken, Map.class).getBody();
        assertEquals(cardCode2, wallet.get("cardCode"));
        assertEquals(340, wallet.get("balance"));
    }

    private long listedPayment(String code, String token) {
        Map[] rows = exchange("/api/staff/invoices", HttpMethod.GET, null, token, Map[].class).getBody();
        return java.util.Arrays.stream(rows).filter(row -> code.equals(row.get("code")))
                .mapToLong(row -> ((Number) row.get("commandId")).longValue()).findFirst().orElseThrow();
    }
}
