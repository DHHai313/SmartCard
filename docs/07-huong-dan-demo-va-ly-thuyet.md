# 07. Hướng dẫn Demo & Sổ tay Lý thuyết Vấn đáp (Java Card · APDU · AES · RSA)

Tài liệu này dùng cho cả nhóm trước khi báo cáo **Lần 1** và **Lần 2**: gồm quy trình chuẩn bị, kịch bản bấm demo từng bước (kèm lệnh APDU chạy ngầm), bản đồ **Code ↔ Lý thuyết**, và bộ câu hỏi vấn đáp thường gặp.

---

## 1. Kiểm tra nhanh trước giờ Demo (2 phút)

1. Kiểm tra môi trường chạy đúng **JDK 17**:
   ```powershell
   java -version   # 17.x (Eclipse Temurin)
   mvn -v          # Apache Maven 3.9+, Java version 17.x
   ```
2. Chạy toàn bộ bộ test tự động để chứng minh không lỗi (có thể mở cho thầy cô xem trực tiếp):
   ```powershell
   cd patient-card
   mvn clean verify
   ```
   - Kết quả chuẩn (nhánh `dev` / GĐ2): **34/34 tests PASS** (`card-applet`: 27 test, `desktop-app`: 7 test).
3. Chạy ứng dụng Desktop:
   ```powershell
   mvn -pl desktop-app exec:java
   ```
   *(Hoặc bấm nút Run ở class `com.hospital.app.Main` trong IntelliJ IDEA).*
4. **Ghi nhớ bộ thông số DemoSeeder mặc định (khi mở app ở chế độ Simulator):**
   - Mã bệnh nhân: `BN-2026-000123` (Nguyễn Thị Minh Anh)
   - **PIN Bệnh nhân (User PIN):** `123456` (sai tối đa 3 lần)
   - **PIN Quản trị (Admin PIN):** `999999` (sai tối đa 5 lần)

---

## 2. Kịch bản Demo trực tiếp (Từng bước bấm & Câu giải thích)

### A. Kịch bản Demo đầy đủ Giai đoạn 2 (AES-128 + RSA-2048 + Vòng đời thẻ)

| Bước | Thao tác trên giao diện | Kết quả thấy ngay trên màn hình | Chuyện gì chạy ngầm bên dưới (APDU & Mật mã) |
| --- | --- | --- | --- |
| **1. Mở app & Xác thực RSA tự động** | Mở app (mặc định đang ở vai trò **Bệnh nhân**). | `DemoSeeder` tự nạp sẵn thẻ mẫu có ảnh. Thanh trạng thái hiện **huy hiệu xanh `[OK] Thẻ hợp lệ`**, `ACTIVE · Có ảnh`, `PIN: Chưa nhập (3/3)`. | App gửi `GET_STATUS (0x10)` → `GET_PUBKEY (0x30)` lấy `(n, e)` → tra `LocalCardRegistry` → sinh challenge 32B gửi `SIGN_AUTH (0x32)` → xác minh `SHA256withRSA` thành công mà **chưa cần nhập PIN** (`cờ PIN = 0`). |
| **2. Chứng minh dữ liệu đã mã hóa AES** | Bấm nút **Bản mã AES** trên thanh trạng thái. | Mở cửa sổ `RawMemoryDialog` hiển thị hex mảng `store[]` (640B) và `photo[]` (512B đầu) + `photoNonce` (12B). Không thấy tên tiếng Việt, không thấy dị ứng, không thấy header JPEG `FF D8 FF`. | Đọc trực tiếp mảng EEPROM của `PatientCardApplet` trên Simulator bằng reflection (không giải mã). Mỗi trường lưu dạng `IV (16B) ‖ Bản mã AES-128-CBC`. |
| **3. Xác thực PIN & Đọc hồ sơ + Ảnh** | Bấm **Xác thực & Đọc thẻ** → nhập PIN `123456`. | Hiện banner xanh xác thực RSA, hiển thị đầy đủ hồ sơ tiếng Việt, cảnh báo đỏ dị ứng `Penicillin, Hải sản` và ảnh đại diện vuông 128×128. | `VERIFY_PIN (0x20)` kiểm tra `OwnerPIN`, sau đó `SecureStore.unlock()` dẫn xuất `KEK = SHA-256(saltU ‖ PIN)` mở khóa **DEK** vào RAM tạm → `READ_FIELD (0x42)` giải mã từng trường, `PHOTO_INFO (0x47)` + `PHOTO_READ (0x46)` giải mã từng mảnh ảnh 240B. |
| **4. Đổi PIN vẫn giữ nguyên dữ liệu mã hóa** | Vào menu **Đổi mã PIN** → nhập cũ `123456`, mới `246810` → bấm **Đổi mã PIN**. Sau đó bấm **Rút / Cắm lại thẻ** → sang **Hồ sơ trên thẻ** → nhập `246810`. | Đổi PIN thành công. Sau khi rút/cắm lại thẻ (xóa RAM), nhập PIN mới `246810` vẫn đọc ra đúng toàn bộ hồ sơ và ảnh cũ. | `CHANGE_PIN (0x24)` kiểm tra PIN cũ, sau đó `SecureStore.rewrapUser()` chỉ sinh `saltU` mới và **bọc lại đúng 16 byte DEK** trong transaction — không cần giải mã/mã hóa lại 7 KB dữ liệu trên EEPROM! |
| **5. Khóa thẻ & Admin mở khóa giữ dữ liệu** | Đổi vai trò sang **Quản trị viên (Admin)** → **Quản trị thẻ**: <br>• Tab **Khóa thẻ**: nhập Admin PIN `999999` → **Khóa thẻ ngay**. <br>• Tab **Mở khóa thẻ**: nhập Admin PIN `999999`, PIN mới `654321`. | Thẻ chuyển sang `LOCKED` (không verify được nữa, trả `6983`). Sau khi Admin mở khóa, thẻ về `ACTIVE`, quay lại đọc bằng `654321` dữ liệu cũ vẫn còn nguyên! | `LOCK_CARD (0x14)` xóa `DEK` khỏi RAM và đặt `state = LOCKED`. `UNBLOCK_PIN (0x2C)` kiểm tra `adminPin`, dùng bản bọc `wrapA` mở lại `DEK`, bọc lại sang `wrapU` bằng PIN mới `654321`, rồi reset `userPin`. |
| **6. Demo chống thẻ giả (Huy hiệu ĐỎ)** | Ở vai trò **Admin** → **Cài đặt kết nối & Demo** → bấm nút đỏ **Lắp thẻ lạ / giả (Demo huy hiệu đỏ)**. Quay lại **Hồ sơ trên thẻ** bấm **Xác thực & Đọc thẻ**. | Huy hiệu trên thanh trạng thái lập tức chuyển **ĐỎ `[!] Thẻ không xác thực được`**. Màn hình Hồ sơ cảnh báo và từ chối đọc thẻ. | Thẻ lạ tự sinh cặp khóa RSA-2048 khác, không khớp trong `LocalCardRegistry` → `CardAuthService` trả `UNREGISTERED`. |
| **7. Phát hành thẻ mới từ thẻ trắng** | Vào **Cài đặt kết nối & Demo** → **Lắp thẻ trắng mới (BLANK)**. Chuyển vai trò **Nhân viên tiếp nhận** → **Phát hành thẻ mới** → bấm **Điền dữ liệu mẫu** (hoặc chọn ảnh riêng từ máy) → bấm **Phát hành thẻ (AES + RSA)**. | Hiện hộp thoại tiến trình sinh khóa RSA-2048 (~120 ms trên Simulator), thông báo thành công, thanh trạng thái thành `ACTIVE · Có ảnh` và **huy hiệu xanh `[OK] Thẻ hợp lệ`**. | Chạy đủ chuỗi 5 bước: `ISSUE_CARD (0x11)` → `GEN_KEYS (0x12)` → `GET_PUBKEY (0x30)` → `registry.register()` → `WRITE_FIELD (0x40)` + `PHOTO_WRITE/COMMIT (0x44/0x45)`. |
| **8. Thu hồi & xóa trắng thẻ** | Chuyển sang **Admin** → **Quản trị thẻ** → Tab **Thu hồi & Xóa trắng thẻ (WIPE)** → nhập `999999` → xác nhận. | Thẻ quay về `BLANK`, toàn bộ hồ sơ/ảnh/khóa bị xóa sạch, mã BN trong `card-registry.json` chuyển `REVOKED`. | `WIPE_CARD (0x13)` điền `0` toàn bộ `store`, `photo`, `photoNonce`, xóa khóa RSA & `SecureStore.erase()`, đặt `state = BLANK` ở bước cuối; Desktop gọi `registry.revoke()`. |

### B. Lưu ý nếu Demo riêng Lần 1 (nhánh `main` / tag `v1`)
- Lần 1 chưa có `DemoSeeder` tự động và chưa có AES/RSA: bắt đầu từ thẻ `BLANK` → **Nhân viên tiếp nhận** phát hành thẻ (chọn ảnh nén ≤ 6 KB) → **Rút / Cắm lại thẻ** → **Bệnh nhân** đọc hồ sơ + ảnh → **Đổi PIN** → cố ý nhập sai PIN **3 lần** cho thẻ tự khóa (`63C2 → 63C1 → 63C0 → 6983`) → **Admin** mở khóa → đọc lại hồ sơ → lướt qua 4 màn hình mockup có biểu ngữ vàng.

---

## 3. Bản đồ Code ↔ Lý thuyết Java Card, APDU, Thẻ ảo & Mật mã

### 3.1 Thẻ ảo (JCardSim) nằm ở đâu và dùng thế nào?
- **Bản chất:** Thư viện **JCardSim** (`com.klinec:jcardsim:3.0.5.11`) mô phỏng **JCRE** (Java Card Runtime Environment) và **JCVM** ngay trong bộ nhớ RAM máy tính, giúp biên dịch và chạy thật `PatientCardApplet` (mã bytecode Java 8) mà chưa cần mua đầu đọc + thẻ vật lý JCOP.
- **Nằm ở đâu trong code:**
  - `desktop-app/.../card/CardTransport.java`: interface trung gian duy nhất (`connect`, `transmit`, `isConnected`, `close`).
  - `desktop-app/.../card/SimulatorTransport.java`: hiện thực thẻ ảo bằng `CardSimulator`, tạo AID `F050415449454E5401`, cài applet (`installApplet`), chọn applet (`selectApplet`), truyền APDU (`transmitCommand`).
  - `desktop-app/.../card/PcscTransport.java`: khung giao tiếp chuẩn **PC/SC** (`javax.smartcardio.TerminalFactory`) để khi có thẻ thật chỉ việc đổi transport mà **không phải sửa Applet hay UI**.
- **Phân biệt "Rút / Cắm lại thẻ" vs "Tắt ứng dụng":**
  - `reinsertCard()` gọi `simulator.reset()` + `selectApplet(aid)` → mô phỏng rút thẻ khỏi đầu đọc: **xóa RAM tạm (mất trạng thái PIN và khóa DEK)**, nhưng dữ liệu trên **EEPROM** (`store`, `photo`, `userPin`, `rsa`, `state`) vẫn còn nguyên.
  - Khi tắt hẳn app Desktop, tiến trình JVM kết thúc nên RAM máy tính bị giải phóng (nhược điểm của Simulator — được giải quyết ở GĐ2 bằng `DemoSeeder` và GĐ3 bằng tính năng **Cấp lại thẻ** từ bản sao lưu Backend).

### 3.2 Lý thuyết Java Card trong `PatientCardApplet.java` và `SecureStore.java`

| Khái niệm lý thuyết | Vị trí trong code | Giải thích ngắn gọn để trả lời vấn đáp |
| --- | --- | --- |
| **Vòng đời Applet** (`install → select → process → deselect`) | `PatientCardApplet`: `install()`, `selectingApplet()`, `process()`, `deselect()` | `install()` chạy 1 lần lúc nạp thẻ để cấp phát và `register()`. Lệnh `SELECT AID` kích hoạt `selectingApplet() == true` trả `9000`. Mọi lệnh nghiệp vụ đi qua `process()`. Khi ngắt kết nối, `deselect()` xóa phiên PIN và khóa DEK. |
| **Cấp phát tĩnh (No Garbage Collector)** | Constructor `PatientCardApplet()` & `SecureStore()` | Java Card không có GC tự động; cấp phát `new` trong `process()` sẽ làm tràn EEPROM. Do đó toàn bộ mảng (`store`, `photo`, `pos`, `flag`, `tmp`) và đối tượng mật mã (`Cipher`, `MessageDigest`, `KeyPair`, `Signature`) đều cấp phát 1 lần duy nhất trong constructor. |
| **EEPROM (Persistent) vs RAM (Transient)** | `new byte[...]` (EEPROM) vs `JCSystem.makeTransientByteArray(..., CLEAR_ON_DESELECT)` & `TYPE_AES_TRANSIENT_DESELECT` (RAM) | **EEPROM** lưu lâu dài nhưng ghi chậm & giới hạn ~100.000 chu kỳ ghi. **RAM (transient)** ghi cực nhanh, không mòn chip và **tự động xóa về 0 khi rút thẻ/deselect** — rất quan trọng để lưu `DEK`, bộ đệm băm `tmp[]`, cờ `loaded[]` và `pos[]`. |
| **Giới hạn kiểu dữ liệu (8/16-bit)** | Toàn bộ `card-applet` biên dịch `release 8`, chỉ dùng `byte`, `short`, `boolean`, mảng 1 chiều | Vi điều khiển thẻ thông minh tối giản: **không có** `String`, `float`, `double`, `long`, `Thread`, thường tắt `int`. Mọi phép cộng viết `x = (short)(x + y)` vì Java tự nâng kiểu biểu thức lên `int`. |
| **Giao dịch nguyên tử (Atomic Transaction)** | `JCSystem.beginTransaction()` / `commitTransaction()` trong `writeField`, `changePin`, `unblockPin` | Chống lỗi **rút thẻ đột ngột / rớt nguồn (Card Tear)**: nếu mất điện giữa lúc đang ghi dữ liệu và độ dài (hoặc bọc lại DEK và đổi PIN), JCRE tự **rollback** về trạng thái trước giao dịch để không bị hỏng dữ liệu. |
| **`Util.arrayCopy` vs `Util.arrayCopyNonAtomic`** | `arrayCopy` khi ghi vào EEPROM; `arrayCopyNonAtomic` khi đọc ra APDU buffer / xóa `tmp` | `arrayCopy` có log rollback (an toàn cho EEPROM); `arrayCopyNonAtomic` nhanh hơn, không tốn bộ đệm giao dịch, dùng cho RAM tạm và buffer trả về Host. |
| **Bảo mật `OwnerPIN`** | `userPin = new OwnerPIN(3, 8)`, `adminPin = new OwnerPIN(5, 8)` | Không tự lưu PIN bằng `byte[]` vì `OwnerPIN` của JCRE tự giảm bộ đếm sai **trước** khi so sánh PIN (chống tấn công đoán PIN rồi rút điện — power-tear attack), và tự giữ cờ `isValidated()` trong transient memory. |

### 3.3 Lý thuyết APDU (ISO/IEC 7816-4) & Luồng đẩy dữ liệu LÊN / XUỐNG thẻ

Giao tiếp giữa Desktop (Host/CAD) và Thẻ luôn theo mô hình **Master–Slave (Hỏi–Đáp)**:
- **Command APDU** (đóng gói tại `desktop-app/.../card/Apdu.java`):
  - Header 4 byte: `CLA (0x80: lớp lệnh riêng)` · `INS (mã lệnh)` · `P1` · `P2`.
  - **Case 2** (`data == null`, ví dụ `GET_STATUS`, `READ_FIELD`, `GET_PUBKEY`): `CLA INS P1 P2 00` (`Le = 0x00` nghĩa là mong nhận tối đa **256 byte**).
  - **Case 3** (`data != null`, ví dụ `VERIFY_PIN`, `WRITE_FIELD`, `PHOTO_WRITE`): `CLA INS P1 P2 Lc Data` (Short APDU chở tối đa **255 byte**).
  - **Case 4** (`Apdu.buildCase4`, dùng cho `SIGN_AUTH`): `CLA INS P1 P2 Lc Data 00` — vừa gửi `challenge` (16..64 byte) lên thẻ, vừa xin nhận lại **256 byte** chữ ký RSA!
- **Response APDU** (tách tại `PatientCardService.transmitAndCheck()`):
  - `[Data (0..256 byte)] [SW1] [SW2]`
  - 2 byte cuối là **Status Word**: `9000` (OK), `63Cx` (sai PIN còn `x` lần), `6982` (chưa nhập PIN), `6983` (khóa), `6985` (sai trạng thái), `6A80` (dữ liệu sai), `6A83` (chưa có ảnh), `6A86` (sai tag/mảnh), `6700` (sai độ dài). `StatusWord.toException()` đổi thành Exception tiếng Việt nên giao diện không phải đọc mã hex.

**Luồng ĐẨY dữ liệu LÊN thẻ (Desktop → Card):**
1. **Hồ sơ:** `PatientProfile` → `ProfileCodec.encode()` nén từng trường (UTF-8 cắt không làm vỡ ký tự tiếng Việt nhiều byte; ngày sinh nén thành 4 byte Big-Endian `[yearHi, yearLo, month, day]`; giới tính & nhóm máu còn 1 byte) → gửi từng `INS 0x40` với `P1 = tag` → trên thẻ, `receive()` gọi `apdu.setIncomingAndReceive()` kéo dữ liệu vào APDU buffer (từ `OFFSET_CDATA = 5`) → `SecureStore.encrypt()` mã hóa AES-128-CBC + IV ngẫu nhiên 16B → ghi vào `store[]`.
2. **Ảnh đại diện (Nén + Chia mảnh / Chunking):**
   - `PhotoProcessor.toCardJpeg()` cắt vuông từ tâm, hạ dần `128 → 112 → 96 → 80 px` và chất lượng `0.80 → 0.30` đến khi **≤ 6.144 byte** (đồng thời loại bỏ EXIF).
   - `PatientCardService.writePhoto()` cắt thành tối đa **26 mảnh × 240 byte** gửi bằng `INS 0x44` (`P1P2 = chỉ số mảnh 0..25`), cuối cùng gửi `INS 0x45 (PHOTO_COMMIT)` chốt tổng độ dài 2 byte.
   - **Tại sao chọn đúng 240 byte?** Vì `240 ≤ 255` (vừa 1 gói Short APDU) **và** `240 = 15 × 16` (chia hết cho kích thước khối AES 128-bit nên mã hóa từng mảnh không tốn thêm byte padding!).

**Luồng LẤY dữ liệu XUỐNG máy tính (Card → Desktop):**
1. Desktop gửi `INS 0x42` (đọc từng tag) hoặc `INS 0x47` (hỏi độ dài ảnh) rồi lặp `INS 0x46` (đọc từng mảnh).
2. Trên thẻ, `readField()` / `photoRead()` kiểm tra `requireValidated()` (đã nhập PIN & đã mở DEK) → giải mã AES ra đầu APDU buffer `buf[0..]` → gọi `apdu.setOutgoingAndSend((short) 0, len)` đẩy dữ liệu + `9000` về máy tính.
3. Desktop cắt 2 byte `9000`, dựng lại `PatientProfile` (`ProfileCodec.decode()`) hoặc ghép mảnh ảnh trong `ByteArrayOutputStream` rồi vẽ lên `AvatarPanel`.

### 3.4 Lý thuyết Mật mã GĐ2 (AES-128 + Key Wrapping + RSA-2048)
1. **AES-128-CBC + IV ngẫu nhiên:** Mỗi trường hồ sơ lưu `IV (16B) ‖ Ciphertext`. Nhờ sinh IV ngẫu nhiên mỗi lần ghi, ghi cùng 1 giá trị hai lần sẽ ra 2 bản mã khác nhau (chống tấn công phân tích thống kê / phát hiện trùng lặp).
2. **IV dẫn xuất cho ảnh (`IV_i = AES-ECB(DEK, nonce ‖ i)`):** Chỉ cần lưu 12 byte `photoNonce` duy nhất thay vì tốn `26 × 16 = 416 byte` IV cho 26 mảnh ảnh, nhưng mỗi mảnh vẫn có IV duy nhất không lặp lại (và khi tải ảnh mới sẽ sinh `photoNonce` mới hoàn toàn).
3. **Phân cấp khóa (Key Wrapping: PIN → KEK → DEK):**
   - Không dùng thẳng PIN làm khóa AES vì mỗi lần đổi PIN sẽ phải giải mã & mã hóa lại toàn bộ ~7 KB dữ liệu trên EEPROM (chậm, mòn thẻ, nguy cơ hỏng dữ liệu nếu rớt điện).
   - Lưu 2 bản bọc của DEK (`wrapU` bọc bằng User PIN, `wrapA` bọc bằng Admin PIN) giúp **đổi PIN** và **Admin mở khóa** đều giữ nguyên 100% dữ liệu cũ mà chỉ bọc lại đúng 16 byte.
   - *(Lý do chấp nhận AES-ECB khi bọc DEK)*: DEK dài đúng 1 khối 16 byte ngẫu nhiên (không lặp mẫu) và mỗi lần bọc lại đều sinh `salt` 16 byte mới nên `KEK` luôn đổi.
4. **Xác thực thẻ RSA-2048 (Challenge–Response):**
   - Khóa sinh bằng `KeyPair.ALG_RSA_CRT` (thuật toán Định lý Thặng dư Trung Hoa — CRT giúp ký nhanh gấp ~4 lần trên chip Smart Card). **Private Key không bao giờ xuất ra khỏi thẻ**.
   - Thông điệp ký: `"AUTH" (4B) ‖ cờ PIN (1B: 0 hoặc 1) ‖ challenge (16..64B)`.
   - Tiền tố `"AUTH"` tạo **tách miền (domain separation)** để chữ ký đăng nhập không thể bị tái sử dụng làm chữ ký giao dịch ví (`"TX"`) ở GĐ3.
   - `challenge` ngẫu nhiên 32 byte dùng 1 lần giúp **chống tấn công phát lại (replay attack)**.
   - Cờ PIN nằm ngay trong dữ liệu được ký để Backend/App kiểm chứng chắc chắn chủ thẻ vừa bấm PIN thật trên thẻ hay chưa.

---

## 4. Bộ 12 câu hỏi vấn đáp cô hay hỏi & Trả lời ngắn gọn ăn điểm

1. **Hỏi: Vì sao phải tách dữ liệu: hồ sơ cơ bản trên thẻ, lịch sử khám trên Backend?**
   → EEPROM thẻ thật chỉ vài chục–vài trăm KB và APDU chậm. Thẻ chỉ giữ hồ sơ cốt lõi + ảnh (~7 KB) để tiếp nhận/cấp cứu nhanh và giữ khóa bí mật; dữ liệu tăng dài hạn (lịch sử khám, đơn thuốc, xét nghiệm, sao lưu cấp lại thẻ) nằm ở Backend/PostgreSQL.
2. **Hỏi: Tại sao applet không dùng `int` hay `String`?**
   → JCVM trên thẻ thông minh là vi điều khiển 8/16-bit tối giản, không hỗ trợ `String`, `float`, `long`, `Thread` và nhiều thẻ không bật tùy chọn `int`. Chuỗi tiếng Việt được mã hóa thành `byte[]` UTF-8 ở Desktop trước khi gửi qua APDU.
3. **Hỏi: Đang ghi dữ liệu mà rút thẻ đột ngột thì sao?**
   → Với trường hồ sơ, đổi PIN, mở khóa: bọc trong `JCSystem.beginTransaction()` / `commitTransaction()` nên JCRE tự rollback. Với ảnh (lớn hơn transaction buffer): dùng 2 pha `PHOTO_WRITE` (mảnh 0 đặt `photoLen = 0`) rồi cuối cùng mới `PHOTO_COMMIT` chốt độ dài.
4. **Hỏi: Tại sao chọn kích thước mảnh ảnh là 240 byte mà không phải 255 byte?**
   → Vì 240 vừa nhỏ hơn giới hạn Short APDU (255 byte), vừa chia hết cho 16 byte (`240 = 15 × 16`) để mã hóa AES-128-CBC trọn khối không dư padding.
5. **Hỏi: Vì sao không lấy trực tiếp PIN (hoặc băm PIN) làm khóa mã hóa dữ liệu AES?**
   → Vì khi bệnh nhân đổi PIN hoặc quên PIN nhờ Admin mở khóa, nếu lấy trực tiếp PIN làm khóa sẽ phải giải mã & mã hóa lại toàn bộ ~7 KB trên EEPROM (rất chậm, mòn chip, hoặc mất sạch dữ liệu khi quên PIN). Bọc DEK thành 2 bản (`wrapU`, `wrapA`) giải quyết gọn cả hai bài toán.
6. **Hỏi: Vì sao dùng `AES-CBC` cho dữ liệu mà lại dùng `AES-ECB` khi bọc DEK?**
   → Dữ liệu hồ sơ/ảnh gồm nhiều khối nên bắt buộc dùng `CBC` kèm IV ngẫu nhiên để ẩn mẫu lặp. Còn DEK chỉ có đúng **1 khối 16 byte hoàn toàn ngẫu nhiên** và mỗi lần bọc lại dùng `salt` mới (KEK mới) nên ECB cho 1 khối khóa là hợp lệ và gọn nhẹ trên Java Card.
7. **Hỏi: Ghi cùng một tên bệnh nhân hai lần liên tiếp, dữ liệu trong EEPROM có giống nhau không?**
   → **Không**, vì mỗi lần gọi `SecureStore.encrypt()` đều sinh 16 byte IV ngẫu nhiên mới bằng `RandomData.ALG_SECURE_RANDOM`, nên bản mã khác hoàn toàn (đã có test #6 kiểm chứng).
8. **Hỏi: Làm sao chống giả mạo thẻ nếu kẻ xấu copy code applet sang một thẻ khác?**
   → Khi phát hành, thẻ tự sinh cặp khóa RSA-2048 bên trong chip (`GEN_KEYS`) và khóa riêng không bao giờ rời thẻ; hệ thống lưu khóa công khai vào `CardRegistry`. Khi đọc thẻ, hệ thống gửi `challenge` ngẫu nhiên 32 byte cho thẻ ký (`SIGN_AUTH`) — thẻ copy không có khóa riêng tương ứng nên không ký được và bị báo đỏ ngay.
9. **Hỏi: Tại sao trong `SIGN_AUTH` lại ký thêm `"AUTH"` và `cờ PIN`?**
   → `"AUTH"` để tách miền chữ ký (chống dùng chéo chữ ký xác thực sang giao dịch ví `"TX"` ở GĐ3). `cờ PIN` giúp App/Backend biết chắc thẻ đã được chủ nhân mở khóa bằng PIN trong phiên hiện tại hay chưa.
10. **Hỏi: Nhập sai PIN 3 lần thì thế nào? Còn nhập sai PIN Admin 5 lần thì sao?**
    → Sai PIN User 3 lần: thẻ chuyển `LOCKED`, khóa DEK bị xóa, mọi lệnh đọc/ghi/verify trả `6983`, cần Admin dùng `UNBLOCK_PIN`. Sai PIN Admin 5 lần: `adminPin` bị khóa cứng (hành vi chủ ý chống dò PIN quản trị), không mở khóa hay thu hồi được thẻ đó nữa — phải cấp lại thẻ mới từ Backend (GĐ3).
11. **Hỏi: Điểm yếu bảo mật lớn nhất của mô hình hiện tại là gì?**
    → PIN chỉ 4–8 chữ số nên entropy thấp. `OwnerPIN` chống đoán online rất tốt (chỉ được 3 lần), nhưng nếu kẻ tấn công dùng thiết bị phần cứng đọc trực tiếp chip EEPROM thì có thể brute-force PIN ngoại tuyến để mở `wrapU`. Đây là giới hạn vốn có của khóa bọc bằng PIN ngắn (có thể tăng cường bằng KDF băm lặp nhiều vòng nhưng sẽ làm chậm thẻ thật).
12. **Hỏi: Tại sao giao diện Desktop phải dùng `SwingWorker` khi gọi thẻ?**
    → Các thao tác nén ảnh, truyền nhiều gói APDU hay sinh khóa RSA-2048 tốn thời gian; nếu gọi trực tiếp trên Event Dispatch Thread (EDT) sẽ làm đơ giao diện. `SwingWorker` đẩy toàn bộ thao tác thẻ xuống luồng nền rồi mới cập nhật UI và `ProgressDialog`.
