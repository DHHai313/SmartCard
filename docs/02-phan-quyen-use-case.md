# 02. Phân quyền, Use Case & Vòng đời thẻ

## 1. Bảng phân quyền theo 4 vai trò

| Chức năng | Quản trị viên (Admin) | Nhân viên tiếp nhận | Bác sĩ | Bệnh nhân |
| --- | :---: | :---: | :---: | :---: |
| Phát hành, cấp lại thẻ | ✔ | ✔ | | |
| Khóa, mở khóa, thu hồi thẻ | ✔ | | | |
| Đổi mã PIN chủ thẻ | | | | ✔ |
| Ghi/sửa hồ sơ và ảnh lên thẻ | ✔ | ✔ | | ✔ (SĐT, địa chỉ, ảnh, quyền) |
| Xem hồ sơ trên thẻ (cần PIN) | ✔ | ✔ | ✔ (khi được cho phép) | ✔ |
| Khám bệnh, kê đơn, cảnh báo dị ứng | | | ✔ | |
| Xem lịch sử khám liên viện | | | ✔ (khi được cho phép) | ✔ |
| Nạp tiền, thanh toán viện phí (Ví) | | ✔ | | ✔ |
| Bật / tắt quyền bác sĩ xem hồ sơ | | | | ✔ |
| Quản lý tài khoản & Nhật ký truy cập | ✔ | | | |

> **Nguyên tắc thiết kế:** Thẻ Smart Card không tự biết vai trò đăng nhập — thẻ chỉ thực thi xác thực chủ thẻ (`OwnerPIN`), cờ cấp quyền (`tag 0x0C`) và chữ ký chứng minh hiện diện (GĐ2–GĐ3). Quyền theo vai trò được thực thi ở Desktop App và Backend.

## 2. Vòng đời thẻ Smart Card

```mermaid
stateDiagram-v2
    [*] --> BLANK : Thẻ mới / Cài Applet
    BLANK --> ACTIVE : ISSUE_CARD (Đặt PIN Admin + PIN User)
    ACTIVE --> LOCKED : Nhập sai PIN User 3 lần liên tiếp
    ACTIVE --> LOCKED : LOCK_CARD (Admin - GĐ2)
    LOCKED --> ACTIVE : UNBLOCK_PIN (Admin xác thực & cấp PIN mới)
    ACTIVE --> BLANK : WIPE_CARD (Thu hồi - GĐ2)
    LOCKED --> BLANK : WIPE_CARD (Thu hồi - GĐ2)
```

## 3. Luồng tuần tự xác thực PIN và mở khóa thẻ

```mermaid
sequenceDiagram
    actor User as Bệnh nhân / Nhân viên
    participant App as Desktop App (PinDialog)
    participant Card as PatientCardApplet

    User->>App: Mở màn hình Hồ sơ & nhấn Đọc thẻ
    App->>Card: GET_STATUS (80 10 00 00)
    Card-->>App: state=ACTIVE, tries=3, validated=0
    App->>User: Hiện hộp thoại nhập PIN (còn 3/3 lần)
    User->>App: Nhập PIN
    App->>Card: VERIFY_PIN (80 20 00 00 Lc PIN)
    alt PIN đúng
        Card-->>App: 9000 (validated=1, tries=3)
        App->>Card: READ_FIELD (01..0C) & PHOTO_INFO / PHOTO_READ
        Card-->>App: Dữ liệu hồ sơ + các mảnh JPEG
        App-->>User: Hiển thị hồ sơ & ảnh đại diện
    else PIN sai (còn lượt)
        Card-->>App: 63Cx (còn x lần thử)
        App-->>User: Cảnh báo sai PIN, cập nhật số lần còn lại
    else Sai lần thứ 3
        Card-->>App: 63C0 (state chuyển sang LOCKED)
        App-->>User: Thông báo thẻ bị khóa, hướng dẫn gặp Admin
    end
```

## 4. Chính sách PIN
- **PIN người dùng:** 4–8 chữ số ASCII (`'0'`–`'9'`), sai tối đa **3 lần** thì khóa thẻ (`state = LOCKED`, trả `6983`).
- **PIN Admin:** 4–8 chữ số ASCII (`'0'`–`'9'`), sai tối đa **5 lần**. Hết lượt thử PIN Admin thì thẻ không thể mở khóa hoặc thu hồi được nữa (chủ ý bảo mật chống dò mã quản trị).
- Khi rút thẻ / deselect applet, trạng thái xác thực PIN (`validated`) tự động đặt lại về `0`.
