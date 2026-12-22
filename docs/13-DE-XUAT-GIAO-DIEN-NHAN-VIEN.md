# Giao diện nhân viên Smedicard

Tài liệu đề xuất bốn trang cho nhân viên. Có thể ghép phần “Prompt chung” với prompt của từng trang để giao thiết kế hoặc triển khai riêng.

## Prompt chung

Thiết kế cổng nhân viên bằng React và TypeScript theo phong cách Smedicard hiện có. Dùng tiếng Việt, nền sáng, xanh teal cho hành động chính. Tạo bốn trang có đường dẫn riêng. Trên desktop, hiển thị bốn mục ở thanh bên. Trên điện thoại, đặt dropdown “Nghiệp vụ” ở đầu màn hình, hiển thị trang đang mở. Giữ tên quầy đang chọn ở nơi dễ thấy. Mỗi ô nhập có nhãn hiển thị thường trực. Thể hiện trạng thái bằng chữ và màu. Hỗ trợ bàn phím, báo đang tải, lỗi có nút thử lại và danh sách trống.

## 1. Tiếp nhận khám

**Prompt giao diện**

> Mở trang bằng hai cách tiếp nhận: “Đọc thẻ bệnh nhân” và ô “Tìm bằng tên, mã bệnh nhân hoặc số điện thoại”. Với kết quả trùng tên, hiện ngày sinh và mã bệnh nhân để đối chiếu. Khi chọn một người, hiển thị ảnh nếu có, họ tên, ngày sinh và mã bệnh nhân ngay trên ô “Lý do khám”. Nút chính là “Đưa vào hàng chờ”. Nếu chưa có hồ sơ, cho mở “Tạo hồ sơ” và quay lại với người vừa tạo đã được chọn. Sau khi tiếp nhận, báo tên người và giờ tiếp nhận. Đặt “Lượt vừa tiếp nhận tại quầy” trong mục thu gọn. Nếu người này đã có lượt đang chờ, hiển thị lượt đó trước khi cho tạo mới.

## 2. Thu ngân

**Prompt giao diện**

> Tạo hai mục “Cần thu” và “Đã thu”. Đầu trang có ô tìm mã hóa đơn, mã bệnh nhân hoặc họ tên. Ngay bên dưới là thanh lọc thời gian. Dùng nhãn “Ngày lập hóa đơn” ở mục Cần thu và “Ngày thanh toán” ở mục Đã thu. Hiển thị số hóa đơn và tổng tiền khớp bộ lọc trên toàn bộ kết quả. Trong bảng, đặt họ tên và mã BN cùng một ô, tiếp theo là mã hóa đơn, ngày tương ứng, số tiền và trạng thái. Trên điện thoại, dùng danh sách gọn và nút “Bộ lọc” mở bảng chọn. Khi đóng bảng chọn, khoảng ngày đang áp dụng vẫn nhìn thấy được.
>
> Khi chọn hóa đơn, mở chi tiết gồm người bệnh, các khoản phí và tổng tiền. Với hóa đơn chưa thu, cho chọn “Thu bằng thẻ” hoặc “Thu tiền mặt”. Với hóa đơn đang xử lý, hiện “Đang chờ xác nhận” và “Theo dõi giao dịch”. Với hóa đơn đã thu, hiện giờ thu và phương thức thanh toán. Quay lại danh sách sẽ giữ nguyên bộ lọc và vị trí đang xem.

### Cách chọn ngày, tháng, năm

| Lựa chọn | Điều khiển | Phạm vi áp dụng |
|---|---|---|
| Ngày | Chọn một ngày trên lịch | Trọn ngày đó |
| Tháng | Chọn tháng và năm | Từ ngày đầu đến ngày cuối tháng |
| Năm | Chọn năm | Từ 01/01 đến 31/12 |
| Khoảng tùy chọn | Hai ô “Từ ngày” và “Đến ngày” | Bao gồm cả hai ngày |

- Thêm lựa chọn nhanh “Hôm nay”, “Tháng này” và “Toàn bộ thời gian”. Mặc định **Cần thu** dùng toàn bộ thời gian để nhân viên thấy cả hóa đơn còn nợ từ hôm trước. **Đã thu** mặc định hôm nay để tiện đối chiếu cuối ngày.
- Cho kết hợp thời gian với trạng thái “Chưa thu / Đang chờ xác nhận” ở mục Cần thu, hoặc phương thức “Tiền mặt / Thẻ” ở mục Đã thu. Nút “Đặt lại” khôi phục mặc định của mục đang mở.
- Hiển thị ngày theo `dd/MM/yyyy`. Nếu ngày kết thúc sớm hơn ngày bắt đầu, báo lỗi ngay dưới ô ngày và giữ nguyên kết quả trước đó. Khi không có kết quả, hiển thị khoảng ngày đã chọn cùng nút đặt lại.

**Dữ liệu cần cho triển khai.** API hiện tại `GET /staff/invoices` phục vụ danh sách hóa đơn chưa thanh toán. Bảng `invoice` có `paid_at` và `paid_method`, còn thời điểm lập hóa đơn cần được bổ sung hoặc lấy từ nguồn xác thực. Với hóa đơn cũ thiếu mốc này, hiển thị “Chưa rõ ngày lập” và giữ trong chế độ “Toàn bộ thời gian”. Mở rộng truy vấn phía máy chủ cho lịch sử đã thu, bộ lọc, phân trang và tổng tiền. Tính khoảng lọc theo múi giờ bệnh viện, từ đầu ngày bắt đầu tới trước đầu ngày kế tiếp sau ngày kết thúc.

**Tình huống nghiệm thu.** Một hóa đơn lập ngày 31/12 và thanh toán ngày 01/01 phải xuất hiện khi tra tiền đã thu của ngày 01/01 hoặc tháng 1 năm mới. Một hóa đơn còn nợ từ tháng trước vẫn xuất hiện khi mở mục Cần thu mặc định.

## 3. Ví & thẻ

**Prompt giao diện**

> Bắt đầu bằng tìm bệnh nhân. Sau khi chọn, giữ họ tên, mã bệnh nhân, mã thẻ và trạng thái thẻ ngay trên vùng thao tác. Cho chọn “Nạp tiền”, “Hoàn tiền” hoặc “Chuyển số dư thẻ cũ”. Chỉ hiện các trường cần cho nghiệp vụ đang chọn. Định dạng số tiền dễ đọc và ghi số tiền trên nút xác nhận. Với nạp tiền, nhắc xác nhận đã nhận tiền mặt. Với hoàn tiền, chỉ hướng dẫn giao tiền mặt sau khi nhận được kết quả trừ tiền thành công. Trong lúc chờ, hiện trạng thái lệnh và khóa nút gửi lặp. Đặt “Báo mất, khóa thẻ” trong khu vực riêng, xác nhận bằng họ tên và mã thẻ trước khi thực hiện.

## 4. Hồ sơ bệnh nhân

**Prompt giao diện**

> Đặt ô tìm kiếm và nút “Tạo hồ sơ” ở đầu trang, ngay sau đó là danh sách bệnh nhân. Mỗi dòng có họ tên, mã bệnh nhân, ngày sinh, trạng thái thẻ và hai thao tác “Xem hồ sơ”, “Tiếp nhận người này”. Mở chi tiết ở chế độ xem, chia thành thông tin định danh và thông tin liên hệ. Nút “Chỉnh sửa” mở biểu mẫu có nhãn, đánh dấu trường bắt buộc và hiển thị lỗi ngay cạnh trường. Đưa “Cấp lại mật khẩu” vào menu “Thao tác khác” trong hồ sơ đã chọn, xác nhận đúng bệnh nhân trước khi thực hiện. Sau khi lưu hoặc hủy, giữ từ khóa tìm kiếm để nhân viên tiếp tục công việc.
