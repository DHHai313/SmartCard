# 04. Thiết kế giao diện ứng dụng Desktop (Giai đoạn 1)

## 1. Công nghệ và nguyên tắc giao diện
- **Thư viện:** Java Swing + **FlatLaf 3.5.4** (giao diện phẳng hiện đại) + **MigLayout 11.4.2**.
- **Ngôn ngữ & mã hóa:** Tiếng Việt có dấu đầy đủ, tệp nguồn UTF-8, font `Segoe UI` cỡ 13pt.
- **Tách luồng giao tiếp:** Giao diện chỉ gọi qua `PatientCardService`, không thao tác trực tiếp với APDU hay Status Word. Mọi thao tác đọc/ghi thẻ và nén ảnh đều chạy ngoài EDT bằng `SwingWorker` để tránh đơ giao diện.

## 2. Bố cục khung chính (`MainFrame`)
- **Thanh tiêu đề (trên cùng):** Tên hệ thống, huy hiệu *"Demo GĐ1 — Chưa đăng nhập Backend"* và hộp chọn vai trò (`Nhân viên tiếp nhận`, `Bệnh nhân`, `Bác sĩ`, `Quản trị viên`). Khi đổi vai trò, menu bên trái tự động cập nhật đúng theo bảng phân quyền.
- **Thanh trạng thái thẻ:** Hiển thị trực quan 3 nhãn màu:
  1. Trạng thái kết nối (`Simulator` / `PC/SC`)
  2. Trạng thái thẻ (`BLANK`, `ACTIVE · Có ảnh`, `LOCKED`)
  3. Trạng thái PIN (`Chưa thiết lập`, `Chưa xác thực (còn x/3)`, `Đã xác thực`, `Đã khóa (0/3)`)
  Kèm nút nhanh **"Rút / Cắm lại thẻ"** (giả lập xóa phiên PIN khi demo) và **"Làm mới"**.
- **Thanh điều hướng bên trái:** Liệt kê các màn hình tương ứng vai trò hiện tại, phân biệt rõ các mục chạy thật và các mục Mockup.

## 3. Danh sách màn hình & Trạng thái hoàn thiện GĐ1

| Màn hình | Vai trò | Trạng thái GĐ1 | Mô tả chính |
| --- | --- | --- | --- |
| Chọn vai trò & Thanh trạng thái thẻ | Tất cả | **Chạy thật** | Đổi vai trò tức thì, cập nhật trạng thái thẻ từ `GET_STATUS` |
| Phát hành thẻ mới (`IssueCardPanel`) | Nhân viên tiếp nhận | **Chạy thật** | Nhập hồ sơ, chọn & nén ảnh `AvatarPanel`, đặt PIN Admin & PIN BN, gọi `ISSUE_CARD` + `GEN_KEYS` + `WRITE_FIELD` + `PHOTO_WRITE/COMMIT` |
| Hộp thoại nhập PIN (`PinDialog`) | Tất cả | **Chạy thật** | Hiển thị số lần còn lại, báo lỗi thân thiện khi sai hoặc khóa thẻ |
| Hồ sơ trên thẻ (`ProfilePanel`) | Bệnh nhân, Nhân viên, Bác sĩ | **Chạy thật** | Xác thực RSA, yêu cầu PIN, đọc hồ sơ + ảnh, cảnh báo dị ứng, cho sửa đúng phạm vi từng vai trò |
| Đổi mã PIN (`ChangePinPanel`) | Bệnh nhân | **Chạy thật** | Kiểm tra PIN cũ, cập nhật PIN mới 4–8 chữ số |
| Mở khóa thẻ (`UnblockPinPanel`) | Admin | **Chạy thật** | Dùng PIN Admin khôi phục thẻ `LOCKED` về `ACTIVE` với PIN mới |
| Cài đặt kết nối (`ConnectionSettingsPanel`) | Admin | **Chạy thật (Sim) / Stub (PC/SC)** | Chọn JCardSim hoặc quét đầu đọc PC/SC, có nút lắp thẻ trắng mới để demo |
| Khám bệnh & Kê đơn | Bác sĩ | **Mockup** | Có biểu ngữ vàng, minh họa cảnh báo dị ứng nhóm Penicillin và bảng đơn thuốc |
| Lịch sử khám liên viện | Bác sĩ, Bệnh nhân | **Mockup** | Có biểu ngữ vàng, minh họa lịch sử khám tại Bệnh viện A & B |
| Ví điện tử y tế | Nhân viên, Bệnh nhân | **Mockup** | Có biểu ngữ vàng, minh họa số dư & sổ cái giao dịch ký RSA |
| Quản trị tài khoản & Nhật ký | Admin | **Mockup** | Có biểu ngữ vàng, 2 tab tài khoản nhân viên & chuỗi băm nhật ký |

## 4. Thành phần xử lý ảnh đại diện (`AvatarPanel` + `PhotoProcessor`)
- Khung hiển thị vuông **128×128** bo góc, nút **"Chọn ảnh..."** lọc tệp `.jpg`, `.jpeg`, `.png`.
- Khi chọn ảnh, `PhotoProcessor.toCardJpeg()` tự động cắt vuông từ tâm, thu nhỏ dần (`128 → 112 → 96 → 80`) và giảm chất lượng JPEG (`0.80 → 0.30`) cho tới khi dung lượng ≤ **6.144 byte**, đồng thời loại bỏ hoàn toàn metadata EXIF.
- Hiển thị ngay ảnh xem trước sau khi nén cùng dung lượng (ví dụ `4,2 KB / 6 KB`).
