package com.hospital.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.card.CommandService;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.visit.VisitService;
import com.hospital.backend.web.AuthController;
import com.hospital.backend.web.MeController;
import com.hospital.contract.CardTx;
import com.hospital.contract.PinBlock;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.host.CardHost;
import com.hospital.station.CardException;
import com.hospital.station.HostTransport;
import com.hospital.station.HttpServerApi;
import com.hospital.station.PatientCard;
import com.hospital.station.ServerApi;
import com.hospital.station.StationFlow;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Kiểm thử End-to-End thật qua đủ 5 tầng:
 * Java Card Applet (jCardSim) <-> CardHost (TCP) <-> PatientCard / StationFlow <-> HttpServerApi <-> Spring Boot <-> PostgreSQL.
 * Bao gồm cả luồng PIN trên web (RSA-OAEP SHA-256 256 byte) với backend thật.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:postgresql://localhost:5432/hospital_test")
@EnabledIf("isPostgresTestDbAvailable")
class EndToEndTest {
    static ServerSocket cardServer;
    static int cardPort;

    @Autowired PatientService patients;
    @Autowired AccountService accounts;
    @Autowired CommandService commands;
    @Autowired VisitService visits;
    @Autowired JdbcTemplate db;
    @Autowired TestRestTemplate http;
    @LocalServerPort int httpPort;
    @Value("${app.station-key}") String stationKey;

    HostTransport host;
    PatientCard card;
    StationFlow flow;
    ServerApi api;
    boolean cutNetwork;
    long station;
    long user;

    static boolean isPostgresTestDbAvailable() {
        try (Connection c = DriverManager.getConnection(
                "jdbc:postgresql://localhost:5432/hospital_test", "hospital", "hospital")) {
            return c.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }

    @BeforeAll
    static void startReader() throws Exception {
        cardServer = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        cardPort = cardServer.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                new CardHost().serve(cardServer);
            } catch (Exception ignored) {
                // dừng server khi xong test
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @AfterAll
    static void stopReader() throws Exception {
        if (cardServer != null) {
            cardServer.close();
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        db.update("UPDATE card_command SET status = 'EXPIRED' WHERE status = 'PENDING'");
        station = db.queryForObject("SELECT min(id) FROM station", Long.class);
        user = db.queryForObject("SELECT min(id) FROM account", Long.class);
        cutNetwork = false;
        host = new HostTransport(cardPort);
        card = new PatientCard(host);
        api = cuttable(new HttpServerApi("http://localhost:" + httpPort, stationKey));
        flow = new StationFlow(card, api);
    }

    ServerApi cuttable(ServerApi real) {
        return new ServerApi() {
            @Override public Command next() { return real.next(); }
            @Override public Challenge challenge() { return real.challenge(); }
            @Override public Claim claim(long id, Proof p) { return real.claim(id, p); }
            @Override public void fail(long id, String why) { real.fail(id, why); }
            @Override public void sync(SyncRequest r) { real.sync(r); }
            @Override public void pinRequest(long id, PinRequest r) { real.pinRequest(id, r); }
            @Override public PinReply pinPoll(long id) { return real.pinPoll(id); }
            @Override public void pinLocal(long id) { real.pinLocal(id); }
            @Override
            public CompleteResult complete(long id, CompleteRequest r) {
                if (cutNetwork) {
                    throw new RuntimeException("mất mạng");
                }
                return real.complete(id, r);
            }
        };
    }

    private <T> ResponseEntity<T> exchange(String path, HttpMethod method, Object body, String token, Class<T> type) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            h.setBearerAuth(token);
        }
        return http.exchange(path, method, new HttpEntity<>(body, h), type);
    }

    private String loginAndChange(String username, String tempPass, String newPass) {
        String t1 = exchange("/api/auth/login", HttpMethod.POST,
                new AuthController.Login(username, tempPass), null, AuthController.Session.class).getBody().token();
        assertEquals(200, exchange("/api/auth/password", HttpMethod.POST,
                new AuthController.NewPassword(tempPass, newPass), t1, Void.class).getStatusCode().value());
        return exchange("/api/auth/login", HttpMethod.POST,
                new AuthController.Login(username, newPass), null, AuthController.Session.class).getBody().token();
    }

    record CreatedPatient(String code, String token) {
    }

    CreatedPatient newPatientWithAccount() {
        String bn = patients.create(new PatientService.Input("  Nguyễn  Thị Minh Anh ", LocalDate.of(1994, 5, 2),
                "NU", "Nam Định", null, "0912345678", "Hà Nội", "O+", null), "test");
        String temp = accounts.createForPatient(bn, "test");
        String token = loginAndChange(bn, temp, "PatientPass123");
        return new CreatedPatient(bn, token);
    }

    int issue(String patient, String pin) {
        commands.issue(patient, station, "Bệnh nhân báo mất thẻ", user, "test");
        int index = host.newBlankCard();
        host.insert(index);
        flow.issue(api.next());
        flow.changePin("123456", pin);
        return index;
    }

    CardTx topup(String patient, int amount, String pin) {
        commands.topup(patient, amount, station, user, "test");
        return flow.money(api.next(), pin);
    }

    String exam(String patient, String allergies) {
        long visit = visits.open(patient, "Đau họng", "test");
        long medicine = db.queryForObject("SELECT id FROM medicine WHERE name LIKE 'Paracetamol%'", Long.class);
        return visits.finish(visit, new VisitService.Exam("Viêm họng",
                List.of(new VisitService.Drug(medicine, 10, "Ngày 2 viên", null)), allergies, ""), user, "test");
    }

    String invoiceStatus(String code) {
        return db.queryForObject("SELECT status FROM invoice WHERE code = ?", String.class, code);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> waitForPinRequest(String patientToken, String expectedNoteSubstr) throws Exception {
        for (int i = 0; i < 40; i++) {
            List<Map<String, Object>> list = exchange("/api/me/requests", HttpMethod.GET, null, patientToken, List.class).getBody();
            if (list != null && !list.isEmpty()) {
                Map<String, Object> req = list.get(0);
                if (expectedNoteSubstr == null
                        || (req.get("note") != null && req.get("note").toString().contains(expectedNoteSubstr))) {
                    return req;
                }
            }
            Thread.sleep(150);
        }
        throw new AssertionError("Không thấy yêu cầu PIN trên /api/me/requests");
    }

    @Test
    void capTheNapTienKhamVaThanhToan() {
        CreatedPatient p = newPatientWithAccount();
        issue(p.code(), "839201");

        // Cả public_key và pin_key (256 byte) đều đã được lưu vào bảng card
        Map<String, Object> keys = db.queryForMap(
                "SELECT octet_length(public_key) AS pub, octet_length(pin_key) AS pin FROM card WHERE status = 'ACTIVE' "
                        + "AND patient_id = (SELECT id FROM patient WHERE code = ?)", p.code());
        assertEquals(256, ((Number) keys.get("pub")).intValue());
        assertEquals(256, ((Number) keys.get("pin")).intValue());

        // Tiếp nhận bằng thẻ không cần PIN
        commands.checkIn(station, user);
        flow.checkIn(api.next());

        // Nạp 500k -> khám (150k + 10k thuốc) -> thanh toán thẻ -> đồng bộ dị ứng ngược vào chip
        assertEquals(500, topup(p.code(), 500, "839201").balance());
        String invoice = exam(p.code(), "Penicillin");
        commands.pay(invoice, station, user);
        assertEquals(340, flow.money(api.next(), "839201").balance());
        assertEquals("PAID", invoiceStatus(invoice));

        StationFlow.View v = flow.view("839201", true);
        assertEquals("Nguyễn Thị Minh Anh", v.profile().fullName());
        assertEquals("Penicillin", v.profile().allergies());
        assertEquals(340, v.balance());
    }

    @Test
    @SuppressWarnings("unchecked")
    void pinTrenWebVoiBackendThatVaChipThat() throws Exception {
        CreatedPatient p = newPatientWithAccount();
        issue(p.code(), "839201");
        assertEquals(500, topup(p.code(), 500, "839201").balance());

        // 1. Bác sĩ khám -> lập hóa đơn 160k -> Nhân viên gửi lệnh PAY -> Bệnh nhân xác nhận PIN trên web
        String invoice = exam(p.code(), "Penicillin");
        long payCmdId = commands.pay(invoice, station, user);
        Command payCmd = api.next();

        CompletableFuture<StationFlow.Remote> payFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return flow.remote(payCmd, () -> false);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });

        // 1a. Bệnh nhân nhập SAI PIN trước -> chip trừ lượt, mở lại yêu cầu kèm "Sai PIN, còn 2 lần thử"
        Map<String, Object> req1 = waitForPinRequest(p.token(), null);
        assertEquals(invoice, req1.get("code"));
        assertEquals(160, ((Number) req1.get("amount")).intValue());
        byte[] pinKey = Base64.getDecoder().decode((String) req1.get("pinKey"));
        byte[] nonce1 = Base64.getDecoder().decode((String) req1.get("nonce"));
        byte[] wrongCipher = PinBlock.seal(pinKey, PinBlock.encode(nonce1, PinBlock.UNLOCK, "000000", null, 160, invoice));
        assertEquals(256, wrongCipher.length);
        assertEquals(200, exchange("/api/me/requests/" + payCmdId + "/pin", HttpMethod.POST,
                new MeController.PinCipher(Base64.getEncoder().encodeToString(wrongCipher)), p.token(), Void.class)
                .getStatusCode().value());

        // 1b. Nhận yêu cầu mới báo "Sai PIN, còn 2 lần thử" -> nhập ĐÚNG PIN
        Map<String, Object> req2 = waitForPinRequest(p.token(), "Sai PIN, còn 2 lần thử");
        byte[] nonce2 = Base64.getDecoder().decode((String) req2.get("nonce"));
        byte[] rightCipher = PinBlock.seal(pinKey, PinBlock.encode(nonce2, PinBlock.UNLOCK, "839201", null, 160, invoice));
        assertEquals(200, exchange("/api/me/requests/" + payCmdId + "/pin", HttpMethod.POST,
                new MeController.PinCipher(Base64.getEncoder().encodeToString(rightCipher)), p.token(), Void.class)
                .getStatusCode().value());

        StationFlow.Remote payRes = payFuture.get(15, TimeUnit.SECONDS);
        assertNotNull(payRes);
        assertEquals(340, payRes.tx().balance());
        assertEquals("PAID", invoiceStatus(invoice));
        // Bản mã PIN phải bị xóa khỏi DB sau khi trạm lấy
        assertNull(db.queryForObject("SELECT pin_cipher FROM card_command WHERE id = ?", byte[].class, payCmdId));

        // 2. Từ chối giao dịch trên web -> lệnh chuyển FAILED với ghi chú đúng
        long topupCmdId = commands.topup(p.code(), 200, station, user, "test");
        Command topupCmd = api.next();
        CompletableFuture<Throwable> rejectFuture = CompletableFuture.supplyAsync(() -> {
            try {
                flow.remote(topupCmd, () -> false);
                return null;
            } catch (Throwable t) {
                return t;
            }
        });
        waitForPinRequest(p.token(), null);
        assertEquals(200, exchange("/api/me/requests/" + topupCmdId + "/reject", HttpMethod.POST,
                Map.of(), p.token(), Void.class).getStatusCode().value());
        assertNotNull(rejectFuture.get(10, TimeUnit.SECONDS));
        assertEquals("FAILED", db.queryForObject("SELECT status FROM card_command WHERE id = ?", String.class, topupCmdId));

        // 3. Bệnh nhân tự bấm Đọc hồ sơ trong thẻ (VIEW) -> trả dữ liệu chip đúng 1 lần rồi xóa result_json
        long viewCmdId = ((Number) exchange("/api/me/card/requests", HttpMethod.POST,
                new MeController.CardSelfRequest("VIEW", station), p.token(), Map.class)
                .getBody().get("commandId")).longValue();
        Command viewCmd = api.next();
        CompletableFuture<StationFlow.Remote> viewFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return flow.remote(viewCmd, () -> false);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        Map<String, Object> viewReq = waitForPinRequest(p.token(), null);
        byte[] viewNonce = Base64.getDecoder().decode((String) viewReq.get("nonce"));
        byte[] viewCipher = PinBlock.seal(pinKey, PinBlock.encode(viewNonce, PinBlock.UNLOCK, "839201", null, 0, null));
        assertEquals(200, exchange("/api/me/requests/" + viewCmdId + "/pin", HttpMethod.POST,
                new MeController.PinCipher(Base64.getEncoder().encodeToString(viewCipher)), p.token(), Void.class)
                .getStatusCode().value());
        assertNotNull(viewFuture.get(10, TimeUnit.SECONDS).view());

        Map<String, Object> viewStatus = exchange("/api/me/card/requests/" + viewCmdId, HttpMethod.GET,
                null, p.token(), Map.class).getBody();
        assertEquals("DONE", viewStatus.get("status"));
        assertNotNull(viewStatus.get("card"));
        assertNull(db.queryForObject("SELECT result_json FROM card_command WHERE id = ?", String.class, viewCmdId));

        // 4. Bệnh nhân tự Đổi PIN trên web (CHANGE_PIN) -> PIN cũ sai, PIN mới mở được thẻ
        long changeCmdId = ((Number) exchange("/api/me/card/requests", HttpMethod.POST,
                new MeController.CardSelfRequest("CHANGE_PIN", station), p.token(), Map.class)
                .getBody().get("commandId")).longValue();
        Command changeCmd = api.next();
        CompletableFuture<StationFlow.Remote> changeFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return flow.remote(changeCmd, () -> false);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        Map<String, Object> changeReq = waitForPinRequest(p.token(), null);
        byte[] changeNonce = Base64.getDecoder().decode((String) changeReq.get("nonce"));
        byte[] changeCipher = PinBlock.seal(pinKey,
                PinBlock.encode(changeNonce, PinBlock.CHANGE, "839201", "550172", 0, null));
        assertEquals(200, exchange("/api/me/requests/" + changeCmdId + "/pin", HttpMethod.POST,
                new MeController.PinCipher(Base64.getEncoder().encodeToString(changeCipher)), p.token(), Void.class)
                .getStatusCode().value());
        changeFuture.get(10, TimeUnit.SECONDS);

        assertThrows(CardException.class, () -> flow.view("839201", false));
        assertEquals(340, flow.view("550172", false).balance());
    }

    @Test
    void matMangMatTheVaQuenPin() {
        CreatedPatient p = newPatientWithAccount();
        int oldCard = issue(p.code(), "839201");
        topup(p.code(), 500, "839201");

        // Mất mạng ngay sau khi thẻ đã trừ -> PROCESSING -> khóa thu tiền mặt -> cắm lại sync về PAID
        String invoice = exam(p.code(), "");
        commands.pay(invoice, station, user);
        cutNetwork = true;
        assertThrows(StationFlow.NotSynced.class, () -> flow.money(api.next(), "839201"));
        cutNetwork = false;
        assertEquals("PROCESSING", invoiceStatus(invoice));
        assertThrows(ApiException.class, () -> commands.payCash(invoice, "test"));
        assertEquals(340, flow.view("839201", true).balance());
        assertEquals("PAID", invoiceStatus(invoice));

        // Quên PIN (sai 3 lần khóa thẻ) -> Admin đặt lại PIN bằng PUK -> dữ liệu và 340k còn nguyên
        for (int i = 0; i < 3; i++) {
            assertThrows(CardException.class, () -> flow.view("000000", false));
        }
        commands.resetPin(p.code(), station, "Quên PIN, đã kiểm CCCD", user, "test");
        flow.resetPin(api.next());
        flow.changePin("123456", "290175");
        assertEquals(340, flow.view("290175", true).balance());

        // Mất thẻ -> cấp lại thẻ mới -> chuyển đủ 340k -> thẻ cũ bị từ chối
        String oldCode = card.status().cardCode();
        issue(p.code(), "482915");
        assertNotEquals(oldCode, card.status().cardCode());
        commands.transfer(p.code(), station, user, "test");
        assertEquals(340, flow.money(api.next(), "482915").balance());
        host.insert(oldCard);
        assertThrows(HttpServerApi.Rejected.class, () -> flow.view("290175", true));
        assertTrue(true);
    }
}
