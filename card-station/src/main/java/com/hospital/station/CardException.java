package com.hospital.station;

/** Thẻ trả về mã khác 9000. Đổi mã thành câu tiếng Việt ở đúng một chỗ này. */
public class CardException extends RuntimeException {
    public final int sw;

    public CardException(int sw) {
        super(message(sw));
        this.sw = sw;
    }

    public boolean wrongPin() {
        return (sw & 0xFFF0) == 0x63C0;
    }

    private static String message(int sw) {
        if ((sw & 0xFFF0) == 0x63C0) {
            int left = sw & 0x0F;
            return left == 0 ? "Sai PIN 3 lần, thẻ đã tự khóa. Admin vào Quản lý thẻ, bấm Đặt lại PIN"
                    : "Sai PIN, còn " + left + " lần thử";
        }
        return switch (sw) {
            case 0x6983 -> "Thẻ đã khóa vì sai PIN 3 lần. Admin vào Quản lý thẻ, bấm Đặt lại PIN";
            case 0x6982 -> "Cần nhập PIN";
            case 0x6985 -> "Thẻ không ở trạng thái phù hợp, hoặc lệnh đã dùng rồi";
            case 0x6F01 -> "Số dư không đủ";
            case 0x6F02 -> "Vượt hạn mức ví 30 triệu đồng";
            case 0x6F10 -> "Hãy đổi PIN mặc định trước";
            case 0x6F11 -> "PIN mới quá dễ đoán hoặc trùng PIN cũ";
            case 0x6F12 -> "Lệnh nạp không phải do bệnh viện ký";
            case 0x6F13 -> "Số tiền khác với số bệnh nhân đã xác nhận trên web";
            default -> String.format("Thẻ báo lỗi %04X", sw);
        };
    }
}
