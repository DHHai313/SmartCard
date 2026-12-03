# 01. Mô tả bài toán & Kiến trúc hệ thống Thẻ bệnh nhân Smart Card

## 1. Bối cảnh và mục tiêu
Trong thực tế khám chữa bệnh tại Việt Nam, hồ sơ bệnh nhân thường bị phân tán giữa các bệnh viện, bệnh nhân phải mang nhiều giấy tờ (sổ khám, thẻ BHYT, đơn thuốc cũ) và dễ gặp rủi ro quên khai báo dị ứng thuốc trong tình huống cấp cứu.

Đồ án xây dựng hệ thống **Thẻ bệnh nhân thông minh (Java Card Smart Card)** nhằm:
- Lưu trữ hồ sơ y tế cốt lõi và ảnh đại diện ngay trên thẻ thông minh có bảo vệ bằng mã PIN (GĐ1) và mã hóa AES-128-CBC (GĐ2).
- Xác thực thẻ chính hãng bằng chữ ký số RSA-2048 trực tiếp từ thẻ, khóa riêng không bao giờ rời thẻ (GĐ2).
- Hỗ trợ khám bệnh liên viện có kiểm soát quyền đồng ý (consent) của bệnh nhân, cảnh báo dị ứng thuốc, ví điện tử y tế có ký giao dịch và nhật ký truy cập chống giả mạo bằng chuỗi băm HMAC-SHA256 (GĐ3).

## 2. Kiến trúc tổng thể 3 thành phần

```mermaid
flowchart LR
    subgraph Desktop["Desktop App (Java 17 · Swing + FlatLaf)"]
        UI["Giao diện 4 vai trò"]
        SVC["PatientCardService / CardAuthService"]
        TR["CardTransport (JCardSim / PC-SC)"]
        UI --> SVC --> TR
    end

    subgraph Card["Thẻ thông minh (Java Card Applet)"]
        PIN["OwnerPIN (User & Admin)"]
        STORE["Hồ sơ + Ảnh 128x128 (AES ở GĐ2)"]
        CRYPTO["RSA-2048 & Ví (GĐ2–GĐ3)"]
    end

    subgraph Backend["Backend (Spring Boot 3 + PostgreSQL — GĐ3)"]
        API["REST API (HTTPS + JWT)"]
        DB["PostgreSQL (AES-256-GCM + Audit HMAC)"]
        API --> DB
    end

    TR <-->|"APDU (ISO 7816-4)"| Card
    SVC <-->|"HTTPS + JWT (GĐ3)"| API
```

## 3. Phân chia dữ liệu giữa Thẻ và Backend

Bộ nhớ EEPROM trên thẻ thông minh thật rất hạn chế (chỉ từ vài chục đến vài trăm KB), đồng thời tốc độ đọc/ghi qua APDU thấp. Do đó hệ thống tách rõ hai tầng dữ liệu:

| Nơi lưu | Nội dung | Lý do |
| --- | --- | --- |
| **Trên thẻ Smart Card** | Hồ sơ cốt lõi (mã BN, họ tên, ngày sinh, giới tính, nhóm máu, số BHYT, dị ứng, bệnh mãn tính, SĐT, địa chỉ), ảnh đại diện vuông 128×128 JPEG (≤ 6.144 byte, chia 26 mảnh 240 byte), cờ cấp quyền (`0x0C`), PIN User & Admin, khóa DEK đã bọc (GĐ2), cặp khóa RSA-2048 (GĐ2), số dư ví & bộ đếm giao dịch (GĐ3). | Gọn nhẹ (~7 KB tổng dung lượng dữ liệu), dùng được ngay khi tiếp nhận/cấp cứu, bảo vệ phần cứng đối với khóa bí mật. |
| **Trên Backend & CSDL (GĐ3)** | Tài khoản nhân viên & phân quyền, bản sao lưu mã hóa hồ sơ + ảnh để cấp lại thẻ khi mất, lịch sử khám liên viện, đơn thuốc, kết quả xét nghiệm, danh mục thuốc & nhóm hoạt chất, khóa công khai RSA của thẻ, sổ cái giao dịch ví, nhật ký truy cập chuỗi băm. | Dữ liệu tăng trưởng dài hạn không phù hợp lưu trên thẻ; hỗ trợ sao lưu, cấp lại thẻ, đối soát và truy vết. |

## 4. Lộ trình 3 giai đoạn
- **Giai đoạn 1 (Lần 1):** Giao diện Desktop 4 vai trò (phát hành, hồ sơ + ảnh, đổi PIN, mở khóa chạy thật; khám bệnh, lịch sử, ví, quản trị là mockup), Applet `OwnerPIN` + lưu hồ sơ & ảnh chia mảnh trên JCardSim.
- **Giai đoạn 2 (Lần 2):** Mã hóa AES-128-CBC toàn bộ hồ sơ và ảnh trên thẻ (DEK bọc bằng KEK dẫn xuất từ PIN), xác thực thẻ chính hãng bằng RSA-2048 challenge–response, lệnh khóa/thu hồi thẻ.
- **Giai đoạn 3 (Lần 3):** Backend Spring Boot 3 + PostgreSQL + HTTPS/JWT, khám bệnh & cảnh báo dị ứng, lịch sử liên viện theo consent, ví điện tử ký số RSA, chuỗi băm nhật ký HMAC-SHA256, cấp lại thẻ.
