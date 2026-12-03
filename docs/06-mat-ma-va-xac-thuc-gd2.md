# 06. Thiết kế Mật mã AES-128 & Xác thực RSA-2048 trên thẻ (Giai đoạn 2)

## 1. Tổng hợp thuật toán mật mã toàn hệ thống

| Mục đích | Thuật toán | Nơi thực hiện | Ghi chú |
| --- | --- | --- | --- |
| Xác thực chủ thẻ | PIN 4–8 chữ số, `OwnerPIN`, sai 3 lần khóa | Thẻ (`PatientCardApplet`) | Admin mở khóa bằng PIN Admin (tối đa 5 lần thử) |
| Mã hóa dữ liệu trên thẻ | **AES-128-CBC (NoPad)**, IV ngẫu nhiên 16 byte mỗi lần ghi | Thẻ (`SecureStore`) | Khóa dữ liệu **DEK** sinh ngẫu nhiên khi phát hành |
| Mã hóa ảnh đại diện trên thẻ | **AES-128-CBC**, chia 26 mảnh 240 byte (15 block) | Thẻ (`SecureStore`) | `IV(i) = AES-ECB(DEK, nonce ‖ i)`, `nonce` 12 byte sinh mới mỗi lần tải ảnh |
| Bảo vệ khóa dữ liệu (Key Wrapping) | **KEK = 16 byte đầu SHA-256(salt ‖ PIN)**, bọc DEK bằng AES-ECB | Thẻ (`SecureStore`) | Lưu 2 bản bọc (`wrapU` cho PIN User, `wrapA` cho PIN Admin) |
| Chứng minh thẻ chính hãng (Challenge–Response) | **RSA-2048 CRT**, ký **SHA256withRSA (PKCS#1 v1.5)** | Thẻ ký, App/Backend xác minh | Khóa riêng không bao giờ rời thẻ; thông điệp: `"AUTH" ‖ cờ PIN ‖ challenge` |
| Lưu khóa công khai GĐ2 | `CardRegistry` → `LocalCardRegistry` (JSON) | Desktop App | GĐ3 thay bằng Backend API không cần sửa UI |

---

## 2. Sơ đồ phân cấp khóa (Key Hierarchy)

```mermaid
flowchart TD
    DEK["DEK (AES-128 ngẫu nhiên, chỉ nằm trong RAM khi đã nhập PIN)"]
    UPIN["User PIN (4–8 số) + saltU (16B)"] --> SHA1["SHA-256 -> lấy 16B đầu = KEK_User"]
    APIN["Admin PIN (4–8 số) + saltA (16B)"] --> SHA2["SHA-256 -> lấy 16B đầu = KEK_Admin"]

    SHA1 -->|"AES-ECB Wrap/Unwrap"| WRU["wrapU (16B trên EEPROM)"]
    SHA2 -->|"AES-ECB Wrap/Unwrap"| WRA["wrapA (16B trên EEPROM)"]
    DEK -.-> WRU
    DEK -.-> WRA

    DEK -->|"AES-128-CBC + IV ngẫu nhiên 16B"| FIELDS["store[] trên EEPROM (Hồ sơ: IV ‖ Bản mã)"]
    DEK -->|"IV_i = AES-ECB(DEK, nonce ‖ i)"| PHOTO["photo[] trên EEPROM (26 mảnh x 240B)"]
```

**Lợi ích của mô hình bọc khóa DEK bằng KEK:**
- **Đổi PIN (`CHANGE_PIN`)**: chỉ cần sinh `saltU` mới và bọc lại đúng 16 byte `DEK` → không phải giải mã & mã hóa lại toàn bộ ~7 KB dữ liệu trên EEPROM (nhanh, tránh mòn bộ nhớ, an toàn nếu rớt điện).
- **Admin mở khóa (`UNBLOCK_PIN`)**: Admin dùng `PIN Admin` mở `DEK` từ `wrapA`, rồi bọc lại `DEK` vào `wrapU` bằng PIN người dùng mới → toàn bộ hồ sơ và ảnh cũ vẫn giữ nguyên 100%.
- **Bảo vệ RAM (`deselect`)**: khi rút thẻ hoặc khóa thẻ, `DEK` bị xóa sạch khỏi RAM (`dek.clearKey()`, `loaded[0] = false`).

---

## 3. Sơ đồ tuần tự xác thực thẻ chính hãng (RSA-2048 Challenge–Response)

```mermaid
sequenceDiagram
    participant App as Desktop App (CardAuthService)
    participant Reg as CardRegistry (JSON / Backend)
    participant Card as PatientCardApplet (v2)

    App->>Card: GET_STATUS (80 10 00 00)
    Card-->>App: state=ACTIVE, flags(hasRsaKey=1), pinValidated=0
    App->>Card: GET_PUBKEY P1=0 (modulus 256B) & P1=1 (exponent)
    Card-->>App: PublicKey (n, e)
    App->>Reg: findByPublicKey(n, e)
    alt Không có hoặc status = REVOKED
        Reg-->>App: Không hợp lệ / Đã thu hồi
        App-->>App: Hiện huy hiệu ĐỎ "Thẻ không xác thực được"
    else status = ACTIVE (patientCode)
        Reg-->>App: PublicKey đã đăng ký
        App->>App: Sinh challenge ngẫu nhiên 32 byte (SecureRandom)
        App->>Card: SIGN_AUTH (80 32 00 00 20 [challenge 32B] 00)
        Card->>Card: Ký SHA256withRSA("AUTH" ‖ pinFlag ‖ challenge) bằng PrivateKey
        Card-->>App: Chữ ký RSA (256 byte) + 9000
        App->>App: Verify("SHA256withRSA", registeredPubKey)
        App-->>App: Hiện huy hiệu XANH "Thẻ hợp lệ (BN-...)"
    end
```

---

## 4. Giới hạn bảo mật cần nêu trong báo cáo
- **Entropy của mã PIN ngắn:** PIN chỉ gồm 4–8 chữ số (`10^4` đến `10^8` tổ hợp). Trên kênh giao tiếp chuẩn, `OwnerPIN` chống đoán trực tuyến hiệu quả nhờ giới hạn sai 3 lần (User) và 5 lần (Admin). Tuy nhiên, nếu kẻ tấn công có thiết bị phần cứng trích xuất trực tiếp nội dung chip EEPROM (`saltU`, `wrapU`, bản mã), chúng có thể thử mọi tổ hợp PIN ngoại tuyến (offline brute-force). Đây là giới hạn vốn có của mô hình khóa bọc bằng PIN ngắn và phù hợp phạm vi đồ án (có thể giảm thiểu thêm bằng KDF băm lặp nhiều vòng hoặc thẻ phần cứng chống đọc vật lý).
- **Tính nguyên tử của `WIPE_CARD`:** Do mảng ảnh 6.240 byte lớn hơn bộ đệm giao dịch của thẻ thật, `WIPE_CARD` xóa tuần tự rồi mới đặt `state = BLANK` ở dòng cuối cùng; nếu mất điện giữa chừng thẻ vẫn chưa về `BLANK` và Admin chỉ cần chạy lại lệnh.

---

## 5. Kết quả kiểm thử & Đo hiệu năng (JCardSim / JDK 17)
- Toàn bộ test hồi quy GĐ1 (12 test) + test đơn vị `SecureStore` (4 test) + test mật mã GĐ2 (11 test) + test Desktop (`LocalCardRegistry`, `CardAuthService`, `ProfileCodec`, `PhotoProcessor`, `PatientCardServiceIntegration`) đều đạt 100%.
- **Thời gian sinh cặp khóa RSA-2048 (`GEN_KEYS`) trên JCardSim:** ~**120–150 ms** (trên thẻ JCOP vật lý thật thường mất từ 2–6 giây; giao diện đã trang bị `ProgressDialog` để không treo luồng EDT).
