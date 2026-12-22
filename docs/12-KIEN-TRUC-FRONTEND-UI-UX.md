# 12. Kiến trúc Frontend (UI/UX) — Hệ thống Thẻ Bệnh Nhân Thông Minh

Tài liệu tóm tắt toàn bộ các thành phần cấu tạo nên tầng **Frontend (`frontend/`)** của hệ thống Smedicard v3, phục vụ thuyết trình và báo cáo.

## 1. Công nghệ & Cấu hình nền

| Hạng mục | Chi tiết | File cấu hình |
|---|---|---|
| Framework & Ngôn ngữ | React 18, TypeScript 5.8, React Router v6 | `frontend/package.json` |
| Build & Dev Server | Vite 6, cổng `5173`, proxy `/api -> http://127.0.0.1:8080` (không cần mở CORS) | `frontend/vite.config.js` |
| Nguyên tắc thư viện | Không dùng Redux, axios hay UI framework ngoài (gọn ~69 KB gzip, dễ giải thích) | `frontend/package.json` |
| Chế độ chạy | `npm run dev` (nối backend thật) · `npm run dev:demo` (dữ liệu giả) | `frontend/package.json` |
| Kiểm thử giao diện | Playwright E2E (`npm run test:e2e`) trên **desktop (1280×800)** và **mobile (390×844)** | `frontend/playwright.config.ts`, `frontend/e2e/app.spec.ts` |

## 2. Sơ đồ kiến trúc Frontend

```mermaid
flowchart TB
    APP["App.tsx (BrowserRouter + Layout + Guard)"]
    AUTH["Login.tsx (/login, /password)"]

    subgraph ROLES["Màn hình 4 vai trò (src/pages/)"]
        AD["Admin.tsx<br/>/cards · /system"]
        ST1["Desk.tsx<br/>/desk (Tiếp nhận & Thu ngân)"]
        ST2["StaffPatients.tsx<br/>/patients (Hồ sơ BN)"]
        DOC["Doctor.tsx<br/>/doctor (Phòng khám)"]
        PAT["Patient.tsx<br/>/me (Cổng bệnh nhân)"]
    end

    subgraph LIB["Tầng lõi & Component dùng chung (src/lib/)"]
        API["api.ts (JWT, 401/403, money)"]
        CMD["useCommand.ts + CommandBox.tsx<br/>(Polling lệnh thẻ + Gửi lại)"]
        PIN["cardPin.ts + CardRequests.tsx<br/>(RSA-OAEP 256B, VIEW, CHANGE_PIN)"]
        UTIL["fields.tsx · photo.ts · StationPicker.tsx"]
    end

    APP --> AUTH
    APP --> ROLES
    ROLES --> LIB
    AUTH --> API
    API <-->|"REST + JWT (/api)"| BE["Backend Spring Boot (:8080)"]
```

## 3. Hệ thống thiết kế & Bố cục (`src/style.css`)

- **Bảng màu y tế (Medical Teal):**
  - Thương hiệu & hành động chính: `#123c36` (header `.topbar`), `#125b49` (nút chính & tab active).
  - Nền & bề mặt: `#f2f6f4` (nền trang), `#ffffff` (`.card`, `.metric`), `#cfddd6` (viền).
  - Màu ngữ nghĩa: Thành công `#e2f5e8` / `#17573e`, Lỗi & nguy hiểm `#fff0ef` / `#a53b31`, Khung xác nhận PIN `#fff9e6` / `#e5c35c`.
- **Khối bố cục chuẩn:**
  - `.topbar` + `.subnav`: Header thương hiệu và thanh điều hướng phân theo vai trò (kèm tài khoản, *Đổi mật khẩu*, *Đăng xuất*).
  - `.grid.three` / `.grid.four`: Hàng thẻ chỉ số KPI (`.metric`).
  - `.form-grid` (2 cột), `.drug-row` (4 cột), `.person-box` (ảnh đại diện + thông tin), `.scroll` (cuộn ngang bảng trên màn hình nhỏ).
- **Responsive & Accessibility:**
  - Tự động co về **1 cột** khi chiều rộng màn hình `≤ 760px`.
  - Hỗ trợ đọc màn hình & bàn phím (`role="alert"`, `role="status"`, `aria-live="polite"`, `:focus-visible` viền cam `#bd7314`).

## 4. Định tuyến & Phân quyền (`src/App.tsx`)

- **`Layout`:** Kiểm tra phiên trong `sessionStorage`; tự động ép chuyển sang `/password` nếu `mustChangePassword === true`.
- **`Guard`:** Kiểm tra đúng `session.role` cho từng route, tự đưa về trang chủ của vai trò nếu gõ URL trái phép.
- **Lưu ý bảo mật:** Ẩn/chuyển hướng trên frontend chỉ phục vụ UX; quyền thật luôn được backend kiểm tra lại ở từng API từ CSDL (`SecurityConfig`).

| Vai trò | Đường dẫn | Màn hình |
|---|---|---|
| Chung | `/login`, `/password` | Đăng nhập, đổi mật khẩu |
| `ADMIN` | `/cards`, `/system` | Quản lý thẻ & Dashboard; Tài khoản & Nhật ký |
| `STAFF` | `/desk`, `/patients` | Quầy tiếp nhận & Thu ngân; Hồ sơ bệnh nhân |
| `DOCTOR` | `/doctor` | Hàng chờ khám, chẩn đoán & kê đơn |
| `PATIENT` | `/me` | Hồ sơ cá nhân, ví thẻ, lịch sử khám & xác nhận PIN web |

## 5. Tầng tiện ích lõi & Component tái sử dụng (`src/lib/`)

| File | Chức năng chính |
|---|---|
| `api.ts` | Gọi REST API qua `fetch`, đọc/ghi phiên `sessionStorage` (đóng tab tự đăng xuất — phù hợp máy quầy dùng chung), tự gắn `Authorization: Bearer`, xử lý `401`/`403` và lỗi kết nối thành thông báo tiếng Việt, quy đổi tiền `nghìn đồng -> đ` qua `money()`. |
| `fields.tsx` | `PasswordInput` + `EyeButton` (ẩn/hiện mật khẩu & PIN), `CopyButton` (sao chép nhanh mật khẩu tạm), `onlyPhone` (lọc tối đa 10 chữ số), `onlyInsurance` (chuẩn hóa mã BHYT chữ hoa). |
| `photo.ts` | `toCardPhoto()`: cắt vuông, thu nhỏ (`160 -> 80px`) và nén JPEG ngay trên trình duyệt bằng `<canvas>` xuống `≤ 6.144 byte` (vừa bộ nhớ chip thẻ, đồng thời xóa EXIF). |
| `StationPicker.tsx` | Hook `useStation()`: tải danh sách quầy `/desk/stations` và lưu quầy đã chọn vào `localStorage`. |
| `useCommand.ts` & `CommandBox.tsx` | Polling `GET /api/desk/commands/{id}` mỗi giây, hiển thị trạng thái `PENDING`, `CLAIMED`, `DONE`, `FAILED`, `EXPIRED`, tự reload dữ liệu khi xong, hiển thị nút **Gửi lại lệnh** (`/api/staff/commands/{id}/resend`) khi lệnh tiền thất bại/hết hạn. |
| `cardPin.ts` & `CardRequests.tsx` | Đóng khối 41 byte (`PN` + nonce 16B + action + PIN + newPin + amount + code), kiểm tra PIN yếu (`isWeakPin`), mã hóa **RSA-OAEP SHA-256 (256 byte)** bằng WebCrypto; hiển thị khung vàng xác nhận PIN (từng khoản hóa đơn, đếm ngược, báo sai PIN còn lượt, Xác nhận/Từ chối) và khung bệnh nhân tự gửi lệnh `VIEW` / `CHANGE_PIN`. |

## 6. Chi tiết các màn hình nghiệp vụ (`src/pages/`)

1. **`Login.tsx` (Xác thực):**
   - Đăng nhập theo `username` / mã bệnh nhân (`BN...`), hiện lỗi tiếng Việt khi sai hoặc tài khoản tạm khóa.
   - Đổi mật khẩu (8–64 ký tự), có cảnh báo lần đăng nhập đầu và nút *Quay lại* / *Đăng xuất*.
2. **`Admin.tsx` (Quản trị viên):**
   - **Quản lý thẻ (`AdminCards`):** 4 thẻ KPI tổng quan (`GET /api/admin/dashboard`), danh sách chờ cấp thẻ, thao tác thẻ đã cấp (*Đặt lại PIN*, *Cấp lại thẻ*, *Khóa thẻ*, *Mở khóa thẻ*), tra cứu bệnh nhân, theo dõi tiến độ lệnh qua `CommandBox`.
   - **Tài khoản & Nhật ký (`AdminSystem`):** Tạo tài khoản nhân sự, cấp lại mật khẩu tạm (kèm nút *Sao chép mật khẩu tạm*), xem nhật ký audit 5 cột có nút *Tải thêm* (`?before=<id>`).
3. **`Desk.tsx` (Nhân viên — Quầy tiếp nhận & Thu ngân):**
   - **Tiếp nhận khám:** Đọc thẻ không cần PIN (`check-in`) hoặc tìm mã BN khi quên thẻ → hiện ảnh đối chiếu → nhập lý do mở lượt khám.
   - **Ví trên thẻ:** Nạp tiền (nhắc *Đã nhận tiền mặt*), Hoàn tiền (chỉ nhắc trả tiền mặt **sau khi** thẻ trừ thành công), Chuyển số dư thẻ cũ, Khóa thẻ báo mất.
   - **Hóa đơn chưa thu:** Thu bằng thẻ (lưu `commandId` vào `sessionStorage` để không mất theo dõi khi tải lại trang), Thu tiền mặt có hộp xác nhận, **khóa thu tiền mặt khi hóa đơn đang `PROCESSING`**.
4. **`StaffPatients.tsx` (Nhân viên — Hồ sơ bệnh nhân):**
   - Tạo/sửa thông tin hành chính (họ tên, ngày sinh, giới tính, nhóm máu, quê quán, SĐT, BHYT, địa chỉ, ảnh đại diện nén ≤ 6 KB).
   - Tìm kiếm debounce `250ms`, hiện mật khẩu tạm kèm `CopyButton`, cấp lại mật khẩu BN, khóa thẻ đang hoạt động.
5. **`Doctor.tsx` (Bác sĩ — Phòng khám):**
   - Hàng chờ bệnh nhân, mở lượt khám hiển thị ảnh + thông tin + giữ nguyên dị ứng/bệnh nền cũ.
   - Chẩn đoán, kê nhiều dòng thuốc (thêm/xóa dòng), **cảnh báo dị ứng tức thì + bắt buộc nhập lý do vượt cảnh báo (`overrideReason`)**, tạm tính tổng hóa đơn (`150.000 đ` tiền khám + tiền thuốc).
6. **`Patient.tsx` (Bệnh nhân — Hồ sơ của tôi):**
   - Tải song song bằng `Promise.allSettled` để bệnh nhân chưa có thẻ (`/me/wallet` trả `404`) vẫn xem đầy đủ hồ sơ và lịch sử khám.
   - 3 thẻ tóm tắt (Số dư, Mã thẻ, Trạng thái), nút **Báo mất, khóa thẻ** (chỉ hiện khi thẻ `ACTIVE`), khung `CardRequests` (nhập PIN web, đọc hồ sơ chip, đổi PIN), hồ sơ cá nhân kèm ảnh, lịch sử giao dịch và lịch sử khám + đơn thuốc.

## 7. Điểm nổi bật về UX & An toàn

- **Tách rõ vai trò web và chip thẻ:** Web không lưu PIN, không giải mã PIN; PIN nhập trên web được mã hóa **RSA-OAEP SHA-256 (256 byte)** ngay trong trình duyệt bằng khóa công khai `pin_key` của chip.
- **Chống sai sót nghiệp vụ tại quầy:** Nhắc rõ thứ tự tiền mặt khi nạp/hoàn, chặn thu tiền mặt khi hóa đơn `PROCESSING`, hỗ trợ gửi lại lệnh hết hạn giữ nguyên mã.
- **Giảm lỗi nhập liệu:** Chuẩn hóa SĐT/BHYT tự động, nén ảnh ngay ở client (chọn ảnh 5 MB vẫn lưu xuống ≤ 6 KB), giữ nguyên tiền sử dị ứng khi bác sĩ khám lại, sao chép mật khẩu tạm bằng 1 click.
