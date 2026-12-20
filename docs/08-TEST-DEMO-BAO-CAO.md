# 08. Ghép nối, demo và báo cáo

## 1. Thứ tự ghép

Ghép từng cặp, không ghép tất cả một lúc:

1. **Trạm + thẻ:** "Thẻ trắng mới", "Cắm thẻ" hiện "Thẻ trắng".
2. **Trạm + máy chủ:** tắt thẻ, chỉ chạy hai bên. Trạm hết báo mất kết nối là khóa trạm đúng.
3. **Web + máy chủ:** đăng nhập, tạo hồ sơ.
4. **Cả bốn:** cấp thẻ đầu tiên. Đây là lúc lỗi hiện ra nhiều nhất, đọc console của trạm (có APDU) và của máy chủ.
5. Nạp, khám, trả, hoàn.
6. Các tình huống lỗi ở mục 3.

## 2. Test tự động từ thẻ tới CSDL

`backend/src/test/java/com/hospital/backend/EndToEndTest.java`. Test này chạy applet thật trên jCardSim, đi qua HTTP thật, ghi vào PostgreSQL thật. Nội dung các luồng đã được chạy thử. Riêng phần khởi động bằng `@SpringBootTest` thì chưa chạy, vì lý do nêu ở file `00`.

Tạo CSDL riêng cho test: `docker compose exec postgres createdb -U hospital hospital_test`

`EndToEndTest.java`:

```java
package com.hospital.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hospital.backend.card.CommandService;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.visit.VisitService;
import com.hospital.contract.CardTx;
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
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:postgresql://localhost:5432/hospital_test")
class EndToEndTest {
    static int cardPort;

    @Autowired PatientService patients;
    @Autowired CommandService commands;
    @Autowired VisitService visits;
    @Autowired JdbcTemplate db;
    @LocalServerPort int httpPort;
    @Value("${app.station-key}") String stationKey;

    HostTransport host;
    PatientCard card;
    StationFlow flow;
    ServerApi api;
    boolean cutNetwork;
    long station;
    long user;

    @BeforeAll
    static void startReader() throws Exception {
        ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        cardPort = server.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                new CardHost().serve(server);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        t.setDaemon(true);
        t.start();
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

    /** Bọc API thật, cho phép "rút dây mạng" đúng lúc báo kết quả. */
    ServerApi cuttable(ServerApi real) {
        return new ServerApi() {
            public Command next() { return real.next(); }
            public Challenge challenge() { return real.challenge(); }
            public Claim claim(long id, Proof p) { return real.claim(id, p); }
            public void fail(long id, String why) { real.fail(id, why); }
            public void sync(SyncRequest r) { real.sync(r); }
            public void pinRequest(long id, PinRequest r) { real.pinRequest(id, r); }
            public PinReply pinPoll(long id) { return real.pinPoll(id); }
            public void pinLocal(long id) { real.pinLocal(id); }
            public CompleteResult complete(long id, CompleteRequest r) {
                if (cutNetwork) {
                    throw new RuntimeException("mất mạng");
                }
                return real.complete(id, r);
            }
        };
    }

    String newPatient() {
        return patients.create(new PatientService.Input("  Nguyễn  Thị Minh Anh ", LocalDate.of(1994, 5, 2),
                "NU", "Nam Định", null, "0912345678", "Hà Nội", "O+", null), "test");
    }

    int issue(String patient, String pin) {
        commands.issue(patient, station, "Bệnh nhân báo mất", user, "test");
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

    @Test
    void khamVaTraTien() {
        String bn = newPatient();
        issue(bn, "839201");
        assertEquals(500, topup(bn, 500, "839201").balance());
        String invoice = exam(bn, "Penicillin");           // 150 tiền khám + 10 tiền thuốc
        commands.pay(invoice, station, user);
        assertEquals(340, flow.money(api.next(), "839201").balance());
        assertEquals("PAID", invoiceStatus(invoice));
        StationFlow.View v = flow.view("839201", true);
        assertEquals("Nguyễn Thị Minh Anh", v.profile().fullName());
        assertEquals("Penicillin", v.profile().allergies()); // đã tự ghi vào thẻ
    }

    @Test
    void matMangSauKhiTheDaTru() {
        String bn = newPatient();
        issue(bn, "839201");
        topup(bn, 500, "839201");
        String invoice = exam(bn, "");
        commands.pay(invoice, station, user);
        cutNetwork = true;
        assertThrows(StationFlow.NotSynced.class, () -> flow.money(api.next(), "839201"));
        cutNetwork = false;
        assertEquals("PROCESSING", invoiceStatus(invoice));
        assertThrows(ApiException.class, () -> commands.payCash(invoice, "test"));
        assertEquals(340, flow.view("839201", true).balance());
        assertEquals("PAID", invoiceStatus(invoice));
    }

    @Test
    void matTheThiChuyenDuSoDu() {
        String bn = newPatient();
        int oldCard = issue(bn, "839201");
        topup(bn, 700, "839201");
        String oldCode = card.status().cardCode();
        issue(bn, "482915");
        assertNotEquals(oldCode, card.status().cardCode());
        commands.transfer(bn, station, user, "test");
        assertEquals(700, flow.money(api.next(), "482915").balance());
        host.insert(oldCard);
        assertThrows(HttpServerApi.Rejected.class, () -> flow.view("839201", true));
    }

    @Test
    void quenPin() {
        String bn = newPatient();
        issue(bn, "839201");
        for (int i = 0; i < 3; i++) {
            assertThrows(CardException.class, () -> flow.view("000000", true));
        }
        commands.resetPin(bn, station, "Quên PIN, đã xem giấy tờ", user, "test");
        flow.resetPin(api.next());
        flow.changePin("123456", "290175");
        assertEquals("Nam Định", flow.view("290175", true).profile().hometown());
    }
}
```

Chạy: `cd backend; mvn test`

## 3. Bảng kiểm tra bằng tay

| # | Tình huống | Làm | Phải thấy |
|---|---|---|---|
| 1 | PIN mặc định | Cấp thẻ, bỏ qua đổi PIN, bấm "Xem thẻ" với `123456` | "Hãy đổi PIN mặc định trước" |
| 2 | PIN yếu | Đặt `111111`, `234567`, `123456` | Bị từ chối |
| 3 | Sai 3 lần | Nhập sai 3 lần | Còn 2, còn 1, khóa. Rút cắm lại vẫn khóa |
| 4 | Quên PIN | Admin đặt lại PIN | PIN về mặc định, hồ sơ và tiền còn nguyên |
| 5 | Không đủ tiền | Trả hóa đơn lớn hơn số dư | Web chặn từ lúc tạo lệnh |
| 6 | Mất mạng lúc trả | Đặt điểm dừng trong `StationFlow.money` trước `api.complete`, tắt máy chủ, chạy tiếp | Trạm báo chưa gửi được, hóa đơn "Đang chờ thẻ xác nhận" |
| 7 | Có mạng lại | Bật máy chủ, "Xem thẻ của tôi" | Hóa đơn thành đã trả, chỉ trừ một lần |
| 8 | Mất thẻ | Bệnh nhân khóa trên web, admin cấp lại, đổi PIN, chuyển số dư | Số dư về đủ, mã thẻ tăng 1, thẻ cũ bị từ chối |
| 9 | Dị ứng | Ghi `Penicillin`, kê Amoxicillin | Bắt ghi lý do |
| 10 | Cập nhật thẻ | Sửa địa chỉ trên web, trả một hóa đơn, xem thẻ | Địa chỉ mới nằm trong thẻ |
| 11 | Xem trộm | Đăng nhập bệnh nhân A, gọi API của nhân viên | 403 |
| 12 | Quá giờ | Tạo lệnh, chờ 2 phút | Hết hạn, trạm không hiện nữa |

## 4. Kịch bản demo 10 phút

**Chuẩn bị trước giờ:** 4 cửa sổ đã chạy, có sẵn một bệnh nhân đã có thẻ và 500.000 đồng, mở sẵn cửa sổ `psql`. Không tắt `card-host` từ lúc này.

| Phút | Làm | Nói |
|---|---|---|
| 0 đến 1 | Chiếu sơ đồ ở file `01` | Web ra lệnh, trạm thực hiện, hai bên không tin nhau |
| 1 đến 3 | Tạo hồ sơ, cấp thẻ, đổi PIN | Chỉ vào APDU `12`, `16`, `18`, `24`. PIN bị che |
| 3 đến 4 | Bấm "Xem bộ nhớ", rồi "Xem thẻ" | Trong thẻ là bản mã, có PIN mới ra chữ |
| 4 đến 5 | Tiếp nhận bằng thẻ | Thẻ ký số ngẫu nhiên, chưa cần PIN |
| 5 đến 6 | Bác sĩ khám, kê thuốc dị ứng | Cảnh báo, rồi đổi thuốc |
| 6 đến 8 | Nạp tiền, trả tiền | Máy chủ ký lệnh nạp, thẻ ký giao dịch |
| 8 đến 9 | Sai PIN 3 lần, admin đặt lại | Dữ liệu còn nguyên nhờ bản bọc thứ hai |
| 9 đến 10 | `SELECT` bảng `card`, thử `DELETE FROM card_tx` | Khóa công khai theo mã thẻ, sổ không xóa được |

Chạy test thay cho demo khi máy trục trặc: `mvn -pl card-applet -am test` mất vài giây và chứng minh được toàn bộ phần thẻ.

## 5. Câu hỏi vấn đáp

1. **Thẻ lưu PIN ở đâu?** Trong `OwnerPIN`. Không có lệnh đọc ra. Máy chủ và trạm đều không lưu.
2. **Đổi PIN có phải mã hóa lại hồ sơ không?** Không. Chỉ bọc lại 16 byte DEK.
3. **Rút thẻ thì mất gì?** Mất DEK trong RAM, cờ phiên và vé giao dịch. Còn hồ sơ đã mã hóa, số dư, khóa RSA.
4. **Vì sao tiếp nhận không cần PIN?** Lúc đó chỉ cần biết thẻ thật, không mở hồ sơ, không động tới tiền. Nhân viên so ảnh để biết đúng người.
5. **Nhặt được thẻ thì làm gì được?** Tiếp nhận được nếu nhân viên không so ảnh. Không xem được hồ sơ, không tiêu được tiền vì cần PIN. Chủ thẻ khóa trên web là vô hiệu ngay.
6. **Sao không ai sửa được số dư?** Cộng tiền cần chữ ký máy chủ, trừ tiền cần PIN. Không có lệnh "đặt số dư".
7. **Gửi lại lệnh nạp cũ thì sao?** Số thứ tự đã cũ, thẻ trả `69 85`.
8. **Mất mạng ngay sau khi trừ tiền?** Thẻ nhớ giao dịch cuối. Lần nhập PIN sau gửi lại, máy chủ thấy trùng thì bỏ qua.
9. **AES khác RSA ở đâu trong bài này?** AES giấu dữ liệu vì nhanh. RSA chứng minh ai ra lệnh, vì bên kiểm không cần giữ bí mật.
10. **Vì sao RSA mà không ECC?** Đề cho chọn. RSA kiểm chữ ký nhanh trên thẻ và nhiều dòng thẻ hỗ trợ sẵn. Đổi lại khóa và chữ ký dài 256 byte, phải chia đôi khi gửi lên thẻ.
11. **Vì sao cần hai applet?** Tách phần tiền khỏi phần y tế. Ví không đọc được hồ sơ, chỉ nhờ đúng năm việc trong `CardService`.
12. **Admin có xem được hồ sơ bệnh án không?** Không. API của admin chỉ có phần hành chính, thẻ, tài khoản, nhật ký.
13. **Giả lập có khác thẻ thật không?** Có, xem mục 7 file `01`. Nói thẳng trước khi cô hỏi.

## 6. Chia phần trình bày

| Người | Trình bày | Phải trả lời được |
|---|---|---|
| A | Applet, trạm thẻ | Câu 1, 2, 3, 6, 7, 11, 13 |
| B | Database, backend | Câu 5, 8, 9, 10 và phần phân quyền |
| C | Web, luồng nghiệp vụ, demo | Câu 4, 12 và bảng đối chiếu yêu cầu |

Một tuần trước báo cáo, đổi chéo: A hỏi B, B hỏi C, C hỏi A bằng danh sách trên.
