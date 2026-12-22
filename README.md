# Thẻ bệnh nhân thông minh

Hệ thống thẻ bệnh nhân dùng Java Card: xác thực bằng PIN, hồ sơ mã hóa AES trong thẻ, nạp tiền và trả viện phí có chữ ký RSA. Thẻ được giả lập bằng jCardSim.

```text
Web (React) --REST--> Máy chủ (Spring Boot + PostgreSQL) <--REST-- Phần mềm đọc thẻ (Swing) --APDU--> Thẻ ảo
```

## Cài đặt

Cần có: JDK 17 hoặc 21, Maven 3.9, Node.js 20 trở lên, Docker Desktop (phải đang mở).

1. Giải nén vào đường dẫn ngắn, không dấu, ví dụ `D:\smart-patient-card`.
2. Bấm đúp `cai-dat.bat`. Lần đầu tải thư viện mất vài phút.
3. Bấm đúp `chay.bat`. Bốn cửa sổ mở ra, trình duyệt tự vào `http://localhost:5173`.

Mật khẩu tạm của `admin` in ở cửa sổ "2 - May chu", chỉ ở lần chạy đầu. Đăng nhập xong phải đổi ngay.

**Đừng tắt cửa sổ 1.** Thẻ ảo sống trong đó, tắt là mất thẻ, phải cấp lại.

## Dùng thử một vòng

| # | Ai | Ở đâu | Làm |
|---|---|---|---|
| 1 | admin | Web, Tài khoản | Tạo một nhân viên y tế và một bác sĩ |
| 2 | Nhân viên | Web, Hồ sơ | Thêm bệnh nhân, ghi lại mật khẩu tạm |
| 3 | admin | Web, Quản lý thẻ | Bấm Cấp thẻ |
| 4 | | Phần mềm đọc thẻ | Thẻ trắng mới, Cắm thẻ, Xác nhận, đổi PIN từ `123456` |
| 5 | Nhân viên | Web, Quầy | Đọc thẻ bệnh nhân (bên trạm bấm Xác nhận), ghi lý do, tiếp nhận |
| 6 | Bác sĩ | Web | Khám, kê đơn, hoàn tất |
| 7 | Nhân viên | Web, Quầy | Nạp tiền, rồi Thu bằng thẻ. Mỗi lần bệnh nhân bấm PIN ở trạm |
| 8 | Bệnh nhân | Web | Đăng nhập bằng mã `BN...`, xem hồ sơ và giao dịch |

Mỗi lệnh chỉ sống 2 phút. Để dùng nhiều vai cùng lúc, mở mỗi vai ở một tab riêng.

## Cấu trúc

| Thư mục | Nội dung | Hướng dẫn |
|---|---|---|
| `card-contract` | Khuôn byte, kiểm chữ ký, gói tin dùng chung | `docs/02` |
| `card-applet` | Hai applet trong thẻ | `docs/03` |
| `card-host` | Đầu đọc và hộp thẻ ảo | `docs/04` |
| `card-station` | Phần mềm đọc thẻ | `docs/04` |
| `backend` | Máy chủ và CSDL | `docs/05`, `docs/06` |
| `frontend` | Web 4 vai trò | `docs/07` |
| `docs` | Giải thích từng bước, kịch bản demo, câu hỏi vấn đáp | Đọc từ `docs/00` |

## Test

```powershell
mvn test                       # 20 test của thẻ, không cần gì khác
docker compose exec postgres createdb -U hospital hospital_test
cd backend; mvn test           # 4 luồng đi từ thẻ tới CSDL
```

## Lỗi hay gặp

| Hiện tượng | Cách xử lý |
|---|---|
| Docker báo cổng 5432 đã dùng | Tắt PostgreSQL khác, ví dụ `docker stop smartcard-healthcare-postgres` |
| Trạm báo "Trạm thẻ chưa được đăng ký" | `backend/.env` bị tạo lại sau khi đã có dữ liệu. Chạy `xoa-du-lieu.bat` |
| Quên mật khẩu admin | Chạy `xoa-du-lieu.bat` để làm lại từ đầu |
| Web báo "đang có một lệnh tiền chưa xong" | Cắm thẻ ở trạm, bấm Xem thẻ của tôi và nhập PIN để đồng bộ |
| Sửa code applet mà không thấy đổi | Chạy `mvn install`, rồi mở lại cửa sổ 1 |

`backend/.env` và `backend/server-key.pem` là khóa bí mật, không đưa lên Git.
