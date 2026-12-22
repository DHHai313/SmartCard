# 10. Bàn giao: nối backend và web vào applet + trạm thẻ



## 1. Ai giữ gì

| Thư mục | Người giữ | Hai bạn được sửa không |
|---|---|---|
| `card-contract` | Người làm thẻ | **Không.** Đây là hợp đồng chung, máy chủ dùng lại các class trong này |
| `card-applet`, `card-host`, `card-station` | Người làm thẻ | **Không.** Chỉ chạy để test |
| `backend` (cả SQL) | Người làm backend | Có |
| `frontend` | Người làm frontend | Có |

Thấy hợp đồng có chỗ không hợp lý thì báo người làm thẻ, **đừng tự sửa**: trạm sẽ không hiểu.

Đọc theo thứ tự:

- Backend: `02` (cả file) → `05` → `06` → `09` → file này.
- Frontend: `02` mục 1, 2.6, 5 → `07` → `09` → file này.

## 2. Chuẩn bị mã nguồn

1. Lấy bản mới nhất của repo. Thư mục gốc có `pom.xml` gồm 4 module `card-contract`, `card-applet`, `card-host`, `card-station`.
   `backend` có `pom.xml` riêng, `frontend` là dự án Node riêng.
2. Ở thư mục gốc chạy `mvn install -DskipTests`. Lệnh này cài `card-contract` (phiên bản `3.0.0`) vào máy, để backend dùng được:

   ```xml
   <dependency><groupId>com.hospital</groupId><artifactId>card-contract</artifactId><version>3.0.0</version></dependency>
   ```

3. Backend **không tự viết lại** các class sau mà dùng luôn từ `card-contract`:

   | Class | Dùng để |
   |---|---|
   | `StationApi.*` | Mọi gói tin JSON giữa trạm và máy chủ |
   | `CardCrypto.verify(modulus, data, signature)`, `CardCrypto.authMessage(cardCode, nonce)` | Kiểm chữ ký thẻ |
   | `CardCrypto.sign`, `CardCrypto.modulus` | Ký lệnh nạp, gửi khóa công khai máy chủ cho thẻ |
   | `Order` (25 byte), `CardTx` (27 byte), `TxType` | Lệnh nạp máy chủ ký, giao dịch thẻ ký |
   | `CardProfile`, `ProfileCodec` | Hồ sơ ghi vào thẻ |
   | `PinBlock` | Chỉ để viết test; máy chủ không giải PIN |

## 3. Điểm nối 1: trạm thẻ ↔ backend

Trạm đọc hai biến môi trường: `SERVER_URL` (mặc định `http://127.0.0.1:8080`) và `STATION_KEY`.

**Luật chung, sai một luật là trạm không chạy:**

- Mọi đường dẫn bắt đầu bằng `/api/station`, mọi lời gọi kèm header `X-Station-Key`.
  Máy chủ băm SHA-256 khóa này rồi so với `station.key_hash`. Sai thì trả **401** `{"message": "Trạm thẻ chưa được đăng ký"}`.
- JSON dùng đúng tên trường của các `record` trong `StationApi`. `byte[]` đi dạng **Base64 thường** (Jackson tự làm).
- Lỗi luôn là `{"message": "câu tiếng Việt"}` với mã 400, 401, 403, 404, 409. Trạm hiện nguyên câu này cho nhân viên.
- `amount` tính theo **nghìn đồng**, mã thẻ dạng `HC26000001`, mã lệnh 8 ký tự (`NT…`, `HD…`, `HT…`, `CS…`).
- Mỗi lệnh sống 2 phút (`expires_at`). Lệnh đã quá hạn coi như không tồn tại.

| Trạm gọi | Trạm gửi | Máy chủ phải làm | Trả về |
|---|---|---|---|
| `GET /commands/next` | | Lệnh `PENDING` chưa hết hạn, cũ nhất, của đúng quầy | `Command` hoặc **204** nếu không có |
| `POST /challenge` | | Sinh 32 byte ngẫu nhiên, lưu bảng `challenge`, sống 60 giây | `Challenge {id, nonce}` |
| `POST /commands/{id}/claim` | `ClaimRequest {proof}` (lệnh ISSUE thì `proof` null) | Xem bảng dưới | `Claim` |
| `POST /commands/{id}/complete` | `CompleteRequest` | Xem bảng dưới. Gọi lại lần hai phải **không lỗi** | `CompleteResult {profile}` |
| `POST /commands/{id}/fail` | `FailRequest {reason}` | `FAILED`, trả hóa đơn về `UNPAID`, thẻ đang cấp về `VOID` | trống |
| `POST /sync` | `SyncRequest {proof, tx, signature}` | Đối chiếu giao dịch cuối của thẻ với sổ | trống |
| `POST /commands/{id}/pin-request` | `PinRequest {proof, nonce 16 byte, note}` | Mở yêu cầu nhập PIN cho web, gia hạn lệnh thêm 2 phút | trống |
| `GET /commands/{id}/pin` | | `READY` thì trả bản mã **một lần** rồi xóa | `PinReply {state, cipher}` |
| `POST /commands/{id}/pin-local` | | Đóng yêu cầu trên web, bệnh nhân nhập tại quầy | trống |

**Kiểm `proof` (bằng chứng thẻ thật):** lấy và **xóa luôn** số ngẫu nhiên theo `challengeId` (chỉ dùng một lần, còn hạn, đúng quầy),
rồi `CardCrypto.verify(card.public_key, CardCrypto.authMessage(cardCode, nonce), signature)`. Thẻ phải `ACTIVE`.
Lệnh đã gắn thẻ (`card_id`) mà thẻ đang cắm là thẻ khác thì trả 409 `"Thẻ đang cắm không phải thẻ của lệnh này"`.

**`claim` theo loại lệnh:**

| Loại | Máy chủ điền vào `Claim` | Việc khác |
|---|---|---|
| `ISSUE` | `command.cardCode` = mã thẻ mới, `serverKey` = modulus khóa công khai máy chủ, `puk` = 16 byte đầu của HMAC-SHA256(`APP_PUK_MASTER`, `"PUK|" + mã thẻ`), `profile` | Tạo dòng `card` trạng thái `ISSUING` |
| `RESET_PIN` | `puk` | |
| `TOPUP`, `TRANSFER` | `order` = `Order(...).encode()` với `seq` = số thứ tự cuối + 1, `orderSignature` ký bằng `server-key.pem` | Ghi `order_seq` vào lệnh |
| `PAY` | | Hóa đơn `UNPAID` → `PROCESSING`, số tiền phải khớp |
| `CHECK_IN`, `REFUND`, `VIEW`, `CHANGE_PIN` | | |

Mọi loại: lệnh chuyển `CLAIMED`, gắn `card_id`, `patient_id`.

**`complete` theo loại lệnh:**

| Loại | Trạm gửi | Máy chủ làm |
|---|---|---|
| `ISSUE` | `publicKey`, **`pinKey`**, `proof` | Kiểm `proof` bằng chính `publicKey` vừa nhận, lưu `public_key` và **`pin_key`**, thẻ `ACTIVE`, thẻ cũ `LOCKED` → `REPLACED` |
| Lệnh tiền | `tx` 27 byte, `signature`, `profileVersion` | Ghi sổ qua `LedgerService` (5 cửa kiểm, xem `06` mục 8.1). `profileVersion` khác bản trong CSDL thì trả `profile` để trạm ghi lại vào thẻ |
| `VIEW` | `cardProfile`, `balance` | Lưu tạm thành JSON ở `card_command.result` để web bệnh nhân lấy một lần |
| `CHECK_IN`, `RESET_PIN`, `CHANGE_PIN` | trống | `DONE` |

Code mẫu đầy đủ: `06-BACKEND.md` mục 8.2 (`StationService`) và `StationController` ở mục 10.

## 4. Điểm nối 2: web bệnh nhân ↔ thẻ (nhập PIN trên điện thoại)

Đọc `09-PIN-TREN-WEB.md`. Tóm tắt luồng:

```text
Trạm: thẻ cắm vào → PIN_CHALLENGE → POST pin-request ──► CSDL: pin_state = WAITING
Web:  GET /api/me/requests (mỗi 2 giây) → thấy yêu cầu → mã hóa PIN → POST /api/me/requests/{id}/pin
Trạm: GET pin → READY + bản mã → chuyển nguyên vào thẻ → làm lệnh → complete
```

**Backend** trả cho `GET /api/me/requests` một mảng, mỗi phần tử:

```json
{ "id": 12, "kind": "PAY", "amount": 180, "code": "HD000001", "note": "Sai PIN, còn 2 lần thử",
  "station": "Quầy 1", "cardCode": "HC26000001", "nonce": "<Base64 16 byte>", "pinKey": "<Base64 256 byte>",
  "seconds": 97, "lines": [ { "name": "Khám nội", "quantity": 1, "price": 150 } ] }
```

`lines` chỉ có với `PAY`. Chỉ trả yêu cầu của **chính bệnh nhân đang đăng nhập**, đang `PENDING`, `pin_state = WAITING`, chưa hết hạn.
`POST .../pin` nhận `{"cipher": "<Base64 256 byte>"}`, độ dài khác 256 thì 400. Máy chủ **không giải, không ghi log** bản mã.

**Frontend** mã hóa bằng `cardPin.ts` (`07` Bước 8). Ba điều không được đổi:

1. Thuật toán: `RSA-OAEP`, `hash: SHA-256`, khóa nhập dạng JWK với `n` = `pinKey` (bỏ byte 0 ở đầu, đổi sang base64url) và `e = "AQAB"`.
2. Khuôn 41 byte ở `02` mục 2.6. Lệnh có tiền thì phải đưa **đúng** `amount` và `code` máy chủ gửi, không thì thẻ trả `6F13`.
3. Chỉ chạy được khi mở web bằng `http://localhost:5173` hoặc HTTPS. Mở bằng địa chỉ IP thì `crypto.subtle` không có.

**Mẫu để tự kiểm khuôn byte** (số ngẫu nhiên là `00 01 … 0f`), `block()` phải ra đúng:

| Gọi | Kết quả (hex) |
|---|---|
| `block(n, 1, "839201", null, 180, "HD000001")` | `504e000102030405060708090a0b0c0d0e0f0138333932303100000000000000b44844303030303031` |
| `block(n, 2, "839201", "550172", 0, null)` | `504e000102030405060708090a0b0c0d0e0f0238333932303135353031373200000000000000000000` |

Bản mã RSA-OAEP mỗi lần một khác, nên không so được bản mã. Muốn chắc chắn thì làm bài test ở mục 8.

## 5. Điểm nối 3: web nhân viên, admin ↔ lệnh cho trạm

Web **không bao giờ** nói chuyện trực tiếp với trạm. Web tạo lệnh, trạm lấy lệnh:

1. Web gọi API tạo lệnh (`/api/admin/cards/issue`, `/api/staff/topup`, `/pay-card`, `/check-in`…), nhận `commandId`.
2. Web hỏi `GET /api/desk/commands/{id}` mỗi giây cho tới khi `status` là `DONE`, `FAILED` hoặc `EXPIRED` (`CommandBox.tsx`, `useCommand.ts`).
3. Mỗi lệnh gắn với một quầy (`stationId`). Quầy chọn trên web phải là quầy có trạm đang chạy, nếu không lệnh nằm chờ rồi hết hạn.

Bệnh nhân tự bấm thì dùng `POST /api/me/card/requests` `{kind, stationId}` và `GET /api/me/card/requests/{id}` (có `card` khi lệnh `VIEW` xong).

## 6. Điểm nối 4: CSDL

Đủ 4 file migration, **không sửa file đã chạy**, muốn đổi thì thêm `V5__...sql`:

| File | Nội dung trạm cần |
|---|---|
| `V1__init.sql` | `station`, `card`, `card_command`, `challenge`, `card_tx` (sổ chỉ ghi thêm), `invoice` |
| `V2__demo_data.sql` | Dữ liệu mẫu |
| `V3__chi_tiet.sql` | Thông tin khám chi tiết (không liên quan trạm) |
| `V4__pin_tren_web.sql` | `card.pin_key`, `card_command.pin_state`, `pin_nonce`, `pin_cipher`, `result`, hai loại lệnh `VIEW`, `CHANGE_PIN` |

Không đổi tên hay giá trị của: trạng thái thẻ (`ISSUING`, `ACTIVE`, `LOCKED`, `REPLACED`, `VOID`), trạng thái lệnh
(`PENDING`, `CLAIMED`, `DONE`, `FAILED`, `EXPIRED`), loại lệnh (9 loại trong `StationApi.Kind`), `pin_state`
(`WAITING`, `READY`, `USED`, `REJECTED`, `LOCAL`). Trạm gửi và nhận đúng các chữ này.


## 8. Tự test kết nối

1. Chạy PostgreSQL và backend của mình (có `.env` với `STATION_KEY`, có `server-key.pem`, xem `06` mục 2).
2. Chạy **CardHost**: `card-host/.../CardHost.java`. Không tắt cửa sổ này, tắt là mất thẻ ảo.
3. Chạy **trạm**: `card-station/.../StationFrame.java`, đặt biến môi trường `STATION_KEY` **giống hệt** bên backend
   (trong IDEA: Run → Edit Configurations → Environment variables).
4. Chạy web `npm run dev`, mở `http://localhost:5173`.
5. Đi đủ các bước, mỗi bước đúng kết quả mới sang bước sau:

| # | Làm | Đúng khi |
|---|---|---|
| 1 | Admin cấp thẻ cho một bệnh nhân. Trạm: Thẻ trắng mới, Cắm thẻ, Xác nhận, đổi PIN từ `123456` | Web báo xong; trong CSDL thẻ `ACTIVE`, `public_key` và `pin_key` đều có 256 byte |
| 2 | Nhân viên: Đọc thẻ bệnh nhân (tiếp nhận) | Không hỏi PIN, web báo xong |
| 3 | Đăng nhập web bệnh nhân ở cửa sổ ẩn danh. Nhân viên nạp 300.000 đ | Điện thoại hiện khung vàng đúng số tiền |
| 4 | Nhập sai PIN | Khung báo "Sai PIN, còn 2 lần thử", yêu cầu hiện lại |
| 5 | Nhập đúng PIN | Trạm báo xong, `card_tx` có dòng mới, số dư web tăng |
| 6 | Bác sĩ khám xong, nhân viên Thu bằng thẻ, bệnh nhân nhập PIN | Web hiện từng khoản; hóa đơn `PAID` |
| 7 | Nạp lần nữa, bệnh nhân bấm Từ chối | Lệnh `FAILED`, ghi chú "Bệnh nhân từ chối trên web" |
| 8 | Bệnh nhân: Đọc hồ sơ trong thẻ | Cửa sổ hồ sơ hiện ra, `card_command.result` trống lại sau khi xem |
| 9 | Bệnh nhân: Đổi PIN | Báo đã đổi; lần sau PIN cũ sai |
| 10 | Nạp tiền, trên trạm bấm Xác nhận để nhập tại quầy | Khung trên web biến mất, nhập tại trạm vẫn xong |

Backend còn có test tự động `backend/src/test/.../EndToEndTest.java` dùng thẻ ảo thật (cần CSDL `hospital_test`, xem `README.md`).

## 9. Lỗi hay gặp khi ghép

| Hiện tượng | Nguyên nhân |
|---|---|
| Trạm: "Trạm thẻ chưa được đăng ký" | `STATION_KEY` hai bên khác nhau, hoặc `.env` sinh lại sau khi đã có dòng `station` |
| Trạm đứng im, không thấy lệnh | Web tạo lệnh cho quầy khác, hoặc `/commands/next` trả `null` mà không trả 204 |
| Trạm: lỗi đọc JSON | Đổi tên trường, hoặc trả `byte[]` dạng mảng số thay vì Base64 |
| Trạm: "Thiếu bằng chứng thẻ thật" | Lệnh khác `ISSUE` mà `claim` không nhận `proof` |
| Cấp thẻ xong trạm báo lỗi | Thiếu cột `pin_key` (chưa có `V4`) hoặc `complete` không lưu `pinKey` |
| Web: "Thẻ cấp trước khi có chức năng…" | Thẻ cấp lúc chưa có `V4`. Cấp lại thẻ |
| Web không hiện khung nhập PIN | `/api/me/requests` lọc sai bệnh nhân, hoặc `pin_state` không phải `WAITING` |
| Thẻ trả `6A80` sau khi nhập PIN web | Khuôn 41 byte sai, hoặc OAEP không dùng SHA-256 cho cả MGF1 |
| Thẻ trả `6F13` | Web gửi số tiền hoặc mã lệnh khác số máy chủ đưa |
| Web: "chỉ cho mã hóa khi mở trang bằng localhost hoặc HTTPS" | Đang mở bằng IP, đổi sang `localhost` |
| Nạp tiền: "Chữ ký máy chủ trên lệnh nạp sai" (`6F12`) | `server-key.pem` đổi sau khi cấp thẻ. Cấp lại thẻ |

## 10. Xong việc khi

Backend:

- [ ] Backend biên dịch với `card-contract` 3.0.0, không chép lại class nào của nó.
- [ ] Có đủ `V1` đến `V4`; 9 API trạm đúng bảng mục 3; 6 API bệnh nhân đúng mục 4.
- [ ] Bản mã PIN không nằm trong log, bị xóa ngay sau khi trạm lấy; `result` bị xóa sau khi bệnh nhân xem.
- [ ] Đi hết 10 bước ở mục 8 không lỗi.

Frontend:

- [ ] `block()` ra đúng hai dòng mẫu ở mục 4.
- [ ] Màn hình chờ lệnh dừng đúng khi `DONE`, `FAILED`, `EXPIRED`.
- [ ] Khung nhập PIN chỉ cho 6 số, có con mắt, có Từ chối; đổi PIN chặn PIN dễ đoán và hai lần nhập khác nhau.
- [ ] Đi hết 10 bước ở mục 8 không lỗi.
