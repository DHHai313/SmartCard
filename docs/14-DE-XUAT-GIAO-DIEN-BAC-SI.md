# Portal bác sĩ Smedicard

## Bố cục chung

Thiết kế ba trang tiếng Việt gồm **Hàng chờ**, **Lượt đang khám** và **Lịch sử khám**. Trên desktop dùng thanh bên; trên điện thoại dùng dropdown “Phòng khám”. Trong lượt đang khám, dùng hai mục “Ghi nhận khám” và “Đơn thuốc”. Khi chuyển mục, giữ nguyên mã lượt, bệnh nhân và nội dung đang nhập. Mỗi trạng thái tải, lưu thành công hay lỗi đều có thông báo bằng chữ.

## Prompt 1 — Hàng chờ

> Hiển thị giờ tiếp nhận, họ tên, mã bệnh nhân, lý do khám và nút “Mở lượt khám” trên cùng một dòng. Cho tìm theo tên hoặc mã. Trên điện thoại, nhóm các thông tin này trong một thẻ bệnh nhân. Phân biệt “Đang tải hàng chờ”, “Hàng chờ đang trống” và lỗi tải có nút “Thử lại”. Nếu bác sĩ có lượt nháp, đặt “Tiếp tục khám” kèm tên và mã bệnh nhân ngay đầu trang.

## Prompt 2 — Ghi nhận khám

> Đầu trang hiển thị họ tên, mã bệnh nhân, ngày sinh và lý do đến khám. Bên dưới là dị ứng và bệnh nền đã ghi nhận, có nút “Cập nhật”. Giữ dữ liệu cũ khi mở lượt. Đặt ô “Chẩn đoán” trước nút “Sang đơn thuốc”. Cho phép hoàn tất lượt khám không kê thuốc. Hiển thị trạng thái nháp theo kết quả lưu thực tế. Khi người dùng rời trang lúc còn thay đổi chưa lưu, cho phép ở lại hoặc xác nhận bỏ thay đổi.

## Prompt 3 — Đơn thuốc và hoàn tất

> Giữ tên và mã bệnh nhân ở đầu mục “Đơn thuốc”. Nút “Thêm thuốc” tạo dòng trống với ô “Chọn thuốc…”, hỗ trợ tìm theo tên. Mỗi dòng có số lượng, đơn vị và cách dùng. Đặt cảnh báo dị ứng và ô lý do vượt cảnh báo cạnh đúng thuốc. Khi đổi thuốc, xóa lý do gắn với lựa chọn trước. Trước nút “Hoàn tất khám & tạo hóa đơn”, hiển thị chẩn đoán, danh sách thuốc và tổng tiền dự kiến. Khi đang gửi, khóa nút gửi lặp. Khi thất bại, giữ nội dung để bác sĩ xử lý tiếp. Khi thành công, hiện tên bệnh nhân, mã hóa đơn và nút “Về hàng chờ”.

## Prompt 4 — Lịch sử khám

> Mở từ lượt đang khám bằng nút “Xem lần khám trước”, lọc sẵn theo đúng bệnh nhân. Liệt kê lần gần nhất trước, gồm ngày khám, lý do, chẩn đoán và đơn thuốc. Cho lọc theo khoảng ngày và đọc chi tiết trong phạm vi quyền bác sĩ. Nút “Trở lại lượt đang khám” đưa bác sĩ về đúng phần đang nhập và giữ nguyên bản nháp.

## Triển khai và kiểm tra

- **Giao diện hiện tại:** ưu tiên chỉnh dòng thuốc mặc định, lý do vượt cảnh báo và xác nhận rời trang. Điểm tích hợp hiện có là `frontend/src/pages/Doctor.tsx`.
- **Lưu nháp và lịch sử:** bổ sung API cho bản nháp theo bác sĩ và mã lượt, cùng API đọc lịch sử theo quyền bác sĩ. Chỉ báo “Đã lưu” sau khi máy chủ xác nhận. Lưu nháp và hoàn tất tạo hóa đơn là hai thao tác riêng.
- **Tình huống nghiệm thu:** mở lượt A, nhập chẩn đoán, lưu nháp rồi tải lại. Mở lượt B để kiểm tra dữ liệu hai người tách biệt. Quay về A, xem lịch sử rồi tiếp tục kê đơn. Kiểm tra cả lượt có thuốc và lượt không kê thuốc. Mỗi lượt hoàn tất thành công tạo đúng một hóa đơn.
