# Công việc tiếp theo và kết quả đầu ra

Tài liệu này dùng để theo dõi phần việc sau khi frontend và backend đã được ghép vào nhánh `v3-backend`.

## 1. Trạng thái hiện tại

| Hạng mục | Trạng thái | Bằng chứng |
|---|---|---|
| Frontend React + TypeScript | Đã có | `frontend/` |
| Đăng nhập và đổi mật khẩu | Đã có | `frontend/src/pages/Login.tsx` |
| Màn hình nhân viên | Đã có | Quầy thu ngân, hồ sơ bệnh nhân, tiếp nhận |
| Màn hình admin | Đã có | Quản lý thẻ, tài khoản, nhật ký |
| Màn hình bác sĩ | Đã có | Hàng chờ, khám bệnh, kê đơn |
| Màn hình bệnh nhân | Đã có | Hồ sơ, ví, giao dịch, lịch sử khám |
| Backend Spring Boot | Đã có | `backend/` |
| PostgreSQL và Flyway | Đã có | Migration `V1`, `V2` |
| Theo dõi lệnh thẻ | Đã có | Trạng thái `PENDING`, `CLAIMED`, `DONE`, `FAILED`, `EXPIRED` |
| Build frontend | Đạt | `npm run build` |
| Test backend | Đạt | 9 test, 0 lỗi |
| Applet, card-host và card-station | Cần ghép kiểm thử | Chưa hoàn tất bài test đầu cuối với applet giả lập |
| PIN trên web | Cần hoàn thiện | Chưa có luồng mã hóa PIN đầy đủ |
| Test trình duyệt tự động | Chưa có | Cần bổ sung |

## 2. Công việc ưu tiên cao

### 2.1. Chạy kiểm thử frontend với backend thật

**Công việc**

- Chạy PostgreSQL.
- Chạy backend tại cổng `8080`.
- Chạy frontend bằng `npm run dev`.
- Tạo tài khoản admin, nhân viên và bác sĩ.
- Tạo một hồ sơ bệnh nhân.
- Kiểm tra điều hướng và phân quyền của cả bốn vai trò.

**Kết quả đầu ra**

- Có biên bản kiểm thử từng vai trò.
- Mỗi vai trò chỉ thấy đúng menu của mình.
- Truy cập URL của vai trò khác bị chuyển về trang phù hợp.
- Lỗi 401 và 403 hiển thị thành thông báo tiếng Việt.

### 2.2. Hoàn thiện luồng cấp thẻ bằng applet giả lập

**Công việc**

- Chạy `card-host` để tạo thẻ ảo bằng jCardSim.
- Kết nối card-station với backend bằng cùng `STATION_KEY`.
- Admin tạo lệnh cấp thẻ.
- Trạm nhận lệnh và ghi hồ sơ vào thẻ trắng.
- Bệnh nhân đổi PIN mặc định.
- Backend nhận khóa công khai của thẻ và kích hoạt thẻ.

**Kết quả đầu ra**

- Applet được chuyển từ `ISSUING` sang `ACTIVE`.
- Bảng `card` có mã thẻ và khóa công khai.
- PIN mặc định bị từ chối sau khi thẻ yêu cầu đổi PIN.
- Có thể đọc lại hồ sơ từ thẻ sau khi cấp.

### 2.3. Hoàn thiện PIN trên web

**Công việc**

- Hiển thị yêu cầu PIN của bệnh nhân.
- Giới hạn ô nhập đúng 6 chữ số.
- Mã hóa PIN bằng RSA-OAEP với SHA-256 trên trình duyệt.
- Cho phép xác nhận hoặc từ chối giao dịch.
- Hiển thị thông báo sai PIN và số lần còn lại.
- Xóa bản mã PIN sau khi trạm lấy.

**Kết quả đầu ra**

- PIN không xuất hiện trong log backend, trạm hoặc trình duyệt sau khi gửi.
- Bản mã có đúng độ dài 256 byte.
- PIN sai hiển thị đúng số lần thử còn lại.
- PIN đúng cho phép trạm hoàn tất nạp tiền hoặc thanh toán.
- Từ chối giao dịch chuyển lệnh sang `FAILED` với ghi chú phù hợp.

## 3. Công việc nghiệp vụ theo vai trò

### Admin

- Thêm dashboard tổng quan.
- Hiển thị số bệnh nhân, thẻ active, thẻ locked và hóa đơn chưa thanh toán.
- Quản lý tài khoản nhân viên và bác sĩ.
- Cấp lại mật khẩu tạm.
- Cấp, khóa, mở khóa, cấp lại thẻ.
- Đặt lại PIN bằng PUK.
- Xem nhật ký audit theo trang.

**Đầu ra**

- Admin hoàn tất được toàn bộ vòng đời thẻ.
- Mọi thao tác quan trọng có dòng audit tương ứng.
- Admin không đọc được PIN hoặc khóa riêng của thẻ.

### Nhân viên

- Tạo và sửa hồ sơ bệnh nhân.
- Tìm kiếm theo mã, họ tên và số điện thoại.
- Tiếp nhận bệnh nhân bằng thẻ.
- Tạo lượt khám.
- Nạp tiền, thanh toán, hoàn tiền và chuyển số dư.
- Theo dõi lệnh đến trạng thái cuối.

**Đầu ra**

- Nhân viên tạo được hồ sơ mới và nhận mật khẩu tạm.
- Hóa đơn chỉ được thu một lần.
- Không cho thu tiền mặt khi giao dịch thẻ đang ở `PROCESSING`.
- Số dư thẻ và sổ giao dịch khớp sau mỗi giao dịch.

### Bác sĩ

- Xem hàng chờ khám.
- Mở lượt khám.
- Xem dị ứng và bệnh nền cần thiết.
- Nhập chẩn đoán.
- Kê thuốc và số lượng.
- Bắt buộc nhập lý do khi bỏ qua cảnh báo dị ứng.
- Hoàn tất lượt khám và tạo hóa đơn.

**Đầu ra**

- Lượt khám chuyển đúng trạng thái sau khi hoàn tất.
- Hóa đơn có tiền khám và tiền thuốc.
- Thuốc thuộc nhóm dị ứng bị chặn nếu không có lý do hợp lệ.
- Bác sĩ không gọi được API quản trị hoặc API thu tiền.

### Bệnh nhân

- Xem hồ sơ cá nhân.
- Xem số dư và lịch sử giao dịch.
- Xem lượt khám, chẩn đoán và đơn thuốc.
- Nhận yêu cầu nhập PIN.
- Xác nhận hoặc từ chối thanh toán.
- Đổi PIN.
- Khóa thẻ khi mất.

**Đầu ra**

- Bệnh nhân chỉ đọc được dữ liệu của chính mình.
- Gọi API của bệnh nhân khác trả về 403 hoặc 404 phù hợp.
- Khóa thẻ cập nhật trạng thái `LOCKED`.
- Sau khi đổi PIN, PIN cũ không còn sử dụng được.

## 4. Kiểm thử bắt buộc

| Mã | Tình huống | Kết quả cần đạt |
|---|---|---|
| T01 | Đăng nhập sai mật khẩu | Hiện lỗi, không tạo phiên |
| T02 | Đăng nhập lần đầu | Chuyển thẳng tới trang đổi mật khẩu |
| T03 | Sai quyền truy cập | Trả 403 và không lộ dữ liệu |
| T04 | Tạo hồ sơ bệnh nhân | Sinh mã bệnh nhân và mật khẩu tạm |
| T05 | Cấp thẻ lần đầu | Thẻ chuyển sang `ACTIVE` |
| T06 | PIN mặc định | Bắt buộc đổi trước khi dùng thẻ |
| T07 | Sai PIN ba lần | Thẻ bị khóa |
| T08 | Đặt lại PIN | Hồ sơ và số dư vẫn còn |
| T09 | Nạp tiền | Số dư tăng đúng một lần |
| T10 | Thanh toán thiếu số dư | Giao dịch bị từ chối |
| T11 | Mất mạng sau khi trừ tiền | Hóa đơn giữ `PROCESSING`, không thu tiền mặt lần hai |
| T12 | Đồng bộ lại sau mất mạng | Hóa đơn thành `PAID`, không trừ lặp |
| T13 | Mất thẻ | Thẻ cũ bị khóa hoặc thay thế |
| T14 | Cấp lại thẻ | Số dư được chuyển đúng một lần |
| T15 | Lệnh quá hạn | Lệnh thành `EXPIRED`, không được thực thi |
| T16 | Kê thuốc có cảnh báo dị ứng | Bắt nhập lý do hoặc từ chối |
| T17 | Xóa sổ giao dịch | Database từ chối vì sổ chỉ được ghi thêm |
| T18 | Tắt backend | Frontend hiện lỗi kết nối, không trắng trang |

## 5. Kiểm thử frontend tự động

Nên dùng Playwright cho các luồng sau:

1. Đăng nhập admin và tạo tài khoản nhân viên.
2. Đăng nhập nhân viên và tạo hồ sơ bệnh nhân.
3. Đăng nhập bác sĩ, mở lượt khám và tạo hóa đơn.
4. Đăng nhập nhân viên, gửi lệnh thanh toán và theo dõi trạng thái.
5. Đăng nhập bệnh nhân và khóa thẻ.
6. Kiểm tra điều hướng trái phép giữa bốn vai trò.
7. Kiểm tra giao diện ở màn hình desktop và mobile.

**Đầu ra**

- Bộ test chạy được bằng một lệnh.
- Test không phụ thuộc vào dữ liệu tồn từ lần chạy trước.
- Khi test lỗi, có screenshot và log để tìm nguyên nhân.

## 6. Điều kiện nghiệm thu cuối

Dự án được xem là hoàn thành khi đáp ứng đủ các điều kiện sau:

- `npm run build` thành công.
- Toàn bộ test backend đạt.
- Test Playwright của bốn vai trò đạt.
- Cấp thẻ, đổi PIN, đọc hồ sơ và giao dịch tiền chạy được với applet trên card-host/jCardSim.
- Có thể xử lý mất mạng, mất thẻ, quên PIN và lệnh hết hạn.
- API kiểm tra quyền ở backend, không chỉ ẩn menu ở frontend.
- Không ghi PIN, PUK, khóa riêng hoặc bản mã PIN vào log.
- Có tài liệu chạy hệ thống và kịch bản demo.
- Có tag Git cho bản chạy ổn định trước khi báo cáo.

## 7. Lệnh kiểm tra nhanh

```powershell
# Frontend
cd frontend
npm install
npm run build

# PostgreSQL
cd ..
docker compose up -d

# Backend
cd backend
mvn test
mvn spring-boot:run

# Frontend nối backend
cd ../frontend
npm run dev

# Frontend demo dữ liệu giả
npm run dev:demo
```

