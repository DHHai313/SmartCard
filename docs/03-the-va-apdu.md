# Hợp đồng thẻ v2

Đây là bản cuối cùng cho cả 3 giai đoạn. Mỗi giai đoạn chỉ cài một phần, cột GĐ cho biết lệnh nào làm ở đâu.

**AID gói:** `F0 50 41 54 49 45 4E 54`. **AID applet:** `F0 50 41 54 49 45 4E 54 01`. **CLA** riêng là `0x80`.

**Trạng thái thẻ:** `0 = BLANK` (chưa phát hành), `1 = ACTIVE`, `2 = LOCKED`.

**Chính sách PIN:** PIN người dùng 4–8 chữ số, sai 3 lần thì thẻ LOCKED. PIN Admin 4–8 chữ số, sai tối đa 5 lần, hết lượt thì không mở khóa hay thu hồi được nữa (hành vi chủ ý, phải ghi trong báo cáo).

## 1. Trường dữ liệu (tag)

| Tag | Trường | Tối đa (byte) | Ghi chú |
| --- | --- | --- | --- |
| 01 | Mã bệnh nhân | 16 | ASCII, do backend cấp |
| 02 | Họ tên | 64 | UTF-8 |
| 03 | Ngày sinh | 4 | năm (2 byte), tháng, ngày |
| 04 | Giới tính | 1 | 0 nam, 1 nữ, 2 khác |
| 05 | Nhóm máu | 1 | 0 chưa rõ, 1 A+, 2 A−, 3 B+, 4 B−, 5 AB+, 6 AB−, 7 O+, 8 O− |
| 06 | Số BHYT | 15 | ASCII |
| 07 | Dị ứng | 96 | UTF-8, các mục cách nhau dấu phẩy |
| 08 | Bệnh mãn tính | 96 | UTF-8 |
| 09 | Số điện thoại | 16 | ASCII |
| 0A | Địa chỉ | 96 | UTF-8 |
| 0B | Ảnh đại diện | 6144 | Không đọc ghi qua `WRITE_FIELD`, dùng lệnh 44–47 |
| 0C | Cờ cấp quyền | 1 | bit0 cho bác sĩ xem hồ sơ y tế, bit1 cho xem lịch sử khám liên viện. Mặc định `0x03` |

## 2. Lệnh APDU

| INS | Lệnh | Dữ liệu và tham số | Điều kiện | Trả về | GĐ |
| --- | --- | --- | --- | --- | --- |
| 10 | GET_STATUS | - | Không cần PIN | 5 byte: state, số lần PIN còn lại, đã xác thực (0/1), phiên bản giao thức, cờ (bit0 có khóa RSA, bit1 có ảnh) | 1 |
| 11 | ISSUE_CARD | `[lenA][adminPIN][lenU][userPIN]` | BLANK | Thẻ thành ACTIVE, PIN người dùng đã xác thực sẵn | 1 |
| 12 | GEN_KEYS | - | Đã xác thực, chưa có khóa | Sinh cặp khóa RSA-2048 | 2 |
| 13 | WIPE_CARD (thu hồi) | `[adminPIN]` | Không BLANK | Xóa sạch dữ liệu, về BLANK | 2 |
| 14 | LOCK_CARD | `[adminPIN]` | ACTIVE | Về LOCKED | 2 |
| 20 | VERIFY_PIN | PIN | ACTIVE | `9000` hoặc `63Cx` (x là số lần còn lại) | 1 |
| 24 | CHANGE_PIN | `[lenOld][old][lenNew][new]` | Đã xác thực | `9000` | 1 |
| 2C | UNBLOCK_PIN | `[lenA][adminPIN][lenU][newUserPIN]` | Không BLANK | `9000`, thẻ về ACTIVE | 1 |
| 30 | GET_PUBKEY | P1=0 modulus (256 byte), P1=1 exponent | Đã có khóa, không cần PIN | Byte của khóa | 2 |
| 32 | SIGN_AUTH | challenge 16 đến 64 byte | Đã có khóa, không cần PIN | Chữ ký 256 byte | 2 |
| 40 | WRITE_FIELD | P1=tag, dữ liệu | Đã xác thực | `9000` | 1 |
| 42 | READ_FIELD | P1=tag | Đã xác thực | Giá trị | 1 |
| 44 | PHOTO_WRITE | P1P2=số thứ tự mảnh 0..25, tối đa 240 byte, ghi tuần tự từ 0 | Đã xác thực | `9000` | 1 |
| 45 | PHOTO_COMMIT | 2 byte tổng độ dài ảnh | Đã xác thực | `9000` | 1 |
| 46 | PHOTO_READ | P1P2=số thứ tự mảnh, Le=00 | Đã xác thực | Tối đa 240 byte | 1 |
| 47 | PHOTO_INFO | - | Đã xác thực | 2 byte độ dài ảnh (0 là chưa có) | 1 |
| 50 | WALLET_TOPUP | 2 byte số tiền (đơn vị 1.000 VND) | Đã xác thực, có khóa | `[counter 2][balance 2]` | 3 |
| 51 | WALLET_DEBIT | 2 byte số tiền | Đã xác thực, có khóa | `[counter 2][balance 2]` | 3 |
| 52 | WALLET_BALANCE | - | Đã xác thực | `[balance 2][counter 2]` | 3 |
| 53 | WALLET_SIGN_LAST | - | Đã xác thực, có khóa | Chữ ký 256 byte của biên lai giao dịch gần nhất | 3 |

## 3. Status Word

| SW | Ý nghĩa |
| --- | --- |
| `9000` | Thành công |
| `63Cx` | PIN sai, còn x lần thử |
| `6983` | PIN bị khóa |
| `6982` | Chưa xác thực PIN |
| `6985` | Sai trạng thái thẻ |
| `6A80` | Dữ liệu sai (PIN không phải chữ số, số tiền không hợp lệ) |
| `6A83` | Chưa có ảnh |
| `6A86` | Tag hoặc số thứ tự mảnh không hợp lệ |
| `6700` | Sai độ dài |
| `6F01` | Không đủ số dư |
| `6F02` | Vượt hạn mức ví |
| `6D00`, `6E00` | INS hoặc CLA không hỗ trợ |

## 4. Cấu trúc thông điệp được ký (big-endian)

- **AUTH:** `41 55 54 48` (chữ AUTH) ‖ cờ PIN (1 byte, `01` nếu PIN đã xác thực trong phiên, ngược lại `00`) ‖ challenge.
- **TX:** `54 58` (chữ TX) ‖ loại (1 byte, `01` nạp, `02` trừ) ‖ counter (2 byte) ‖ số tiền (2 byte) ‖ số dư sau giao dịch (2 byte).

Thuật toán ký: `SHA256withRSA` (PKCS#1 v1.5). Thẻ tự băm bằng `Signature.ALG_RSA_SHA_256_PKCS1`, backend và app xác minh bằng `Signature.getInstance("SHA256withRSA")` của Java.
