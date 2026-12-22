# 01. Kiến trúc tổng thể

## 1. Bức tranh chung

```mermaid
flowchart LR
    subgraph WEB["Trình duyệt"]
        FE["Frontend React<br/>Admin, nhân viên, bác sĩ, bệnh nhân"]
    end
    subgraph SERVER["Máy chủ bệnh viện"]
        BE["Backend Spring Boot<br/>phân quyền, hóa đơn, sổ giao dịch"]
        DB[("PostgreSQL")]
        K["Khóa máy chủ<br/>.env và server-key.pem"]
        BE --- DB
        BE --- K
    end
    subgraph DESK["Máy tính ở quầy"]
        ST["Phần mềm đọc thẻ<br/>Java Swing"]
        CH["Đầu đọc ảo<br/>jCardSim"]
        subgraph CARD["Thẻ"]
            P["Applet Hồ sơ<br/>PIN, PUK, AES, RSA"]
            W["Applet Ví<br/>số dư"]
            W -. "Shareable" .-> P
        end
        ST -->|"APDU"| CH --> CARD
    end
    FE -->|"REST + JWT"| BE
    ST -->|"REST + khóa trạm"| BE
```

Bốn điều quyết định cả thiết kế:

1. **Web ra lệnh, trạm thẻ thực hiện.** Web không bao giờ nói chuyện trực tiếp với thẻ và không bao giờ thấy PIN.
2. **Thẻ không tin trạm, máy chủ không tin trạm.** Muốn cộng tiền thì thẻ đòi chữ ký của máy chủ. Muốn ghi sổ thì máy chủ đòi chữ ký của thẻ.
3. **Bản chính thức của hồ sơ nằm ở bệnh viện.** Thẻ chỉ giữ bản rút gọn để xem khi mất mạng.
4. **Số dư để tiêu nằm trong thẻ.** Sổ ở bệnh viện dùng để đối chiếu và để cứu số dư khi mất thẻ.

## 2. Vai trò của từng phần

| Phần | Làm | Không làm |
|---|---|---|
| Applet Hồ sơ | Kiểm PIN và PUK, mã hóa hồ sơ, giữ khóa riêng RSA, ký | Không biết ai là bác sĩ hay admin |
| Applet Ví | Giữ số dư, kiểm chữ ký máy chủ, trừ và cộng tiền | Không tự kiểm PIN, không có khóa riêng |
| Trạm thẻ | Hiện số tiền, nhận PIN, chuyển dữ liệu giữa thẻ và máy chủ | Không lưu PIN, không quyết định số tiền |
| Backend | Phân quyền, tính tiền, ký lệnh nạp, ghi sổ | Không biết PIN, không có khóa riêng của thẻ |
| Frontend | Màn hình cho 4 vai trò | Không tự quyết định quyền, chỉ ẩn hiện cho dễ dùng |

## 3. Cơ chế "lệnh": cầu nối giữa web và trạm thẻ

Mọi việc cần thẻ đều đi qua bảng `card_command`.

```mermaid
stateDiagram-v2
    [*] --> PENDING: nhân viên bấm trên web
    PENDING --> CLAIMED: thẻ chứng minh là thật, trạm nhận lệnh
    PENDING --> EXPIRED: quá 2 phút
    PENDING --> FAILED: bệnh nhân không đồng ý
    CLAIMED --> DONE: máy chủ nhận được chữ ký của thẻ
    CLAIMED --> FAILED: thẻ từ chối, hoặc thẻ chứng minh chưa làm
```

`CLAIMED` là trạng thái "chưa biết chắc": có thể thẻ đã trừ tiền nhưng mạng đứt trước khi báo về. Vì vậy `CLAIMED` **không tự hết hạn**. Nó chỉ được giải quyết khi thẻ cắm lại và đưa ra giao dịch cuối cùng có chữ ký.

## 4. Ba luồng chính

### 4.1. Cấp thẻ

```mermaid
sequenceDiagram
    actor A as Admin
    participant W as Web
    participant B as Máy chủ
    participant T as Trạm
    participant C as Thẻ trắng
    A->>W: bấm Cấp thẻ
    W->>B: tạo lệnh ISSUE
    T->>B: hỏi có lệnh không
    B-->>T: lệnh ISSUE
    T->>B: nhận lệnh
    B-->>T: mã thẻ, PUK, khóa công khai máy chủ, hồ sơ
    T->>C: PERSO_BEGIN (mã thẻ, PUK)
    Note over C: sinh DEK, bọc bằng PIN mặc định và PUK
    T->>C: ghi hồ sơ và ảnh (thẻ tự mã hóa)
    T->>C: sinh cặp khóa RSA
    C-->>T: khóa công khai
    T->>C: ký số ngẫu nhiên của máy chủ
    T->>B: khóa công khai + chữ ký
    Note over B: kiểm chữ ký rồi mới kích hoạt thẻ
    T->>C: bệnh nhân đổi PIN mặc định
```

### 4.2. Nạp tiền

```mermaid
sequenceDiagram
    actor N as Nhân viên
    actor P as Bệnh nhân
    participant B as Máy chủ
    participant T as Trạm
    participant C as Thẻ
    N->>B: đã nhận tiền mặt, tạo lệnh nạp
    T-->>P: hiện số tiền
    P->>T: bấm PIN
    T->>C: VERIFY_PIN
    Note over C: mở DEK, phát 1 vé giao dịch
    T->>B: gửi giao dịch cuối của thẻ để đối chiếu
    T->>B: nhận lệnh, kèm chữ ký chứng minh thẻ thật
    B-->>T: lệnh nạp có chữ ký máy chủ và số thứ tự
    T->>C: TOPUP
    Note over C: dùng vé, kiểm chữ ký, mã thẻ, số thứ tự, hạn mức<br/>rồi cộng tiền
    C-->>T: giao dịch + chữ ký của thẻ
    T->>B: gửi giao dịch
    Note over B: kiểm chữ ký, kiểm nối tiếp sổ, ghi sổ
```

### 4.3. Thanh toán

Giống nạp tiền, khác ba chỗ: lệnh không cần chữ ký máy chủ (trừ tiền thì chủ thẻ đồng ý bằng PIN là đủ), hóa đơn chuyển `UNPAID → PROCESSING → PAID`, và cuối cùng trạm ghi hồ sơ mới vào thẻ nếu bản trong thẻ đã cũ.

## 5. Đối chiếu yêu cầu của cô

| Yêu cầu trong đề | Làm ở đâu | Cho cô xem bằng gì |
|---|---|---|
| Xác thực bằng PIN, đổi được PIN, giới hạn số lần sai | `ProfileApplet.verify`, `changePin`; `OwnerPIN(3, 6)` | Sai 3 lần: `63 C2`, `63 C1`, `63 C0`, rồi `69 83` |
| Lưu maBN, hoten, ngaysinh, quequan, matheBH, ảnh | `ProfileStore`, trường 1 đến 5 và ảnh | Nút "Xem thẻ của tôi" |
| Mã hóa AES trước khi lưu, khóa tạo từ PIN | `Kdf`, `KeyVault`, `ProfileStore` | Nút "Xem bộ nhớ" chỉ thấy bản mã |
| Đổi được thông tin người dùng | Sửa trên web, thẻ tự cập nhật ở lần trả tiền sau | Sửa địa chỉ, trả tiền, xem lại thẻ |
| Nạp tiền và thanh toán, mỗi lần cần PIN | Vé giao dịch: `takeMoneyTicket` | Gửi lệnh trừ lần hai không nhập PIN, thẻ trả `69 82` |
| Dùng mật mã khóa công khai RSA | Thẻ ký giao dịch, máy chủ ký lệnh nạp | Sửa một byte thì chữ ký sai |
| Phần mềm máy tính giao tiếp với thẻ | `card-station` | Chạy trực tiếp, có in APDU |
| PIN mặc định, bắt đổi lần đầu, admin không đặt hộ | Trạng thái `MUST_CHANGE` | Chưa đổi PIN thì thẻ trả `6F 10` |
| Mã thẻ có thứ tự | `seq_card`, dạng `HC26000001` | Cấp hai thẻ liên tiếp |
| CSDL lưu mã thẻ cùng khóa công khai | Bảng `card` | `SELECT code, left(encode(public_key,'hex'),32) FROM card` |
| Khóa AES được bọc bằng khóa sinh từ PIN qua KDF | PBKDF2-HMAC-SHA256, 1.000 vòng | Test `kdfGiongThuVienJava` so với thư viện Java |
| Quên PIN | PUK | Khóa thẻ rồi mở lại, hồ sơ còn nguyên |

**Nếu cô hỏi "đề bảo AES với khóa tạo từ PIN, sao lại có DEK?"** Trả lời: khóa tạo từ PIN vẫn là khóa AES và vẫn là thứ duy nhất mở được dữ liệu. Nó bọc một khóa dữ liệu ở giữa. Nhờ vậy đổi PIN chỉ phải mã hóa lại 16 byte thay vì cả 7 KB hồ sơ và ảnh, và quên PIN vẫn cứu được dữ liệu bằng PUK.

## 6. Những chỗ trong đặc tả cần chỉnh

Khi viết và chạy thử, có vài chỗ trong đặc tả không làm được y nguyên hoặc còn hở. Tài liệu này đã chỉnh như sau, hãy cập nhật vào báo cáo:

| Chỗ trong đặc tả | Vấn đề | Cách làm trong bộ tài liệu này |
|---|---|---|
| 5.3: chuyển số dư (bước 3) trước khi đặt PIN (bước 5) | Thẻ chưa đổi PIN mặc định thì từ chối mọi việc, nên không nhận tiền được | Đổi PIN trước, rồi nhân viên bấm "Chuyển số dư", bệnh nhân bấm PIN |
| 4.4: gửi lệnh nạp kèm chữ ký máy chủ | Chữ ký RSA-2048 dài 256 byte, một APDU thường chỉ chở được 255 byte | Gửi chữ ký làm hai nửa 128 byte, rồi mới gửi lệnh nạp |
| 5.5: "lần nhập PIN sau tự gửi lại" | Thẻ chỉ nhớ một giao dịch cuối. Làm thêm giao dịch nữa khi cái trước chưa gửi là mất bằng chứng | Trước mọi lệnh tiền, trạm bắt buộc gửi giao dịch cuối lên đối chiếu |
| 4.5 và 5.5: mất mạng sau khi thẻ đã trừ | Nhân viên có thể thu thêm tiền mặt, bệnh nhân trả hai lần | Hóa đơn chuyển `PROCESSING` và khóa thu tiền mặt tới khi thẻ xác nhận |
| 4.4: nhận tiền mặt trước rồi tạo lệnh | Lệnh hết hạn 2 phút thì tiền đã nhận, lệnh thì mất | Có nút gửi lại, giữ nguyên mã `NT`. Hai lệnh cùng mã không thể cùng vào sổ |
| 4.5 bước 7: chỉ ghi dị ứng, bệnh nền | Nhân viên sửa địa chỉ trên web thì thẻ không bao giờ được cập nhật | Hồ sơ có số phiên bản. Khác phiên bản thì ghi lại cả bản rút gọn |
| Trạm không cần đăng nhập | Ai trong mạng cũng giả làm trạm để lấy PUK được | Người dùng không đăng nhập, nhưng máy trạm có khóa riêng (`STATION_KEY`) |
| Chưa nói PIN dài bao nhiêu | Các ví dụ đều 6 số | Chốt đúng 6 số, code đơn giản hơn |
| Mật khẩu web của bệnh nhân | Tên đăng nhập là mã `BN00000001`, ai cũng đoán được | Sai 5 lần khóa 15 phút |
| 4.3 bước 4: hóa đơn lấy giá từ bảng thuốc | Không kê thuốc thì hóa đơn 0 đồng | Thêm tiền khám cố định 150.000 đồng, đổi ở một hằng số |

## 7. Giới hạn phải nói thẳng khi báo cáo

- **jCardSim không có hoàn tác transaction.** Lệnh `abortTransaction` của nó chỉ đặt lại bộ đếm. Code vẫn viết đúng chuẩn Java Card, nhưng không thể trình diễn "rút thẻ giữa chừng thì số dư tự quay lại". Đừng hứa phần này khi demo.
- **jCardSim không kiểm tường lửa giữa hai applet.** Code đã tuân thủ (chỉ truyền bộ đệm APDU qua lại), nhưng không chứng minh được trên giả lập.
- **PIN 6 số chỉ có một triệu khả năng.** Trên thẻ thật, `OwnerPIN` chặn sau 3 lần nên không dò được. Nếu ai đó phá chip và chép được cả bộ nhớ thì 1.000 vòng PBKDF2 chỉ làm chậm, không chặn được. Đây là giới hạn chung của mọi hệ thống dùng PIN ngắn.
- **Thẻ ảo nằm trong RAM của `card-host`.** Tắt tiến trình đó là mất thẻ. Khi ấy dùng đúng luồng "cấp lại thẻ" để lấy lại số dư từ sổ.
- **Chạy trên một máy qua HTTP.** Triển khai thật phải có HTTPS, vì PUK đi từ máy chủ xuống trạm.
