package com.hospital.app.card;

public final class StatusWord {

    private StatusWord() {
    }

    public static CardException toException(int sw) {
        if ((sw & 0xFFF0) == 0x63C0) {
            return new WrongPinException(sw & 0x0F);
        }
        return switch (sw) {
            case 0x6983 -> new CardBlockedException();
            case 0x6982 -> new NotAuthenticatedException();
            case 0x6985 -> new CardStateException();
            case 0x6A80 -> new InvalidDataException(sw, "Dữ liệu không hợp lệ (PIN phải gồm 4–8 chữ số).");
            case 0x6A83 -> new NoPhotoException();
            case 0x6A86 -> new InvalidDataException(sw, "Mã trường hoặc chỉ số mảnh ảnh không hợp lệ.");
            case 0x6700 -> new InvalidDataException(sw, "Độ dài dữ liệu không hợp lệ hoặc vượt giới hạn của thẻ.");
            case 0x6F01 -> new InvalidDataException(sw, "Số dư ví trên thẻ không đủ.");
            case 0x6F02 -> new InvalidDataException(sw, "Số tiền vượt hạn mức ví trên thẻ.");
            case 0x6D00 -> new CardException(sw, "Lệnh APDU chưa được thẻ hỗ trợ (INS không hợp lệ).");
            case 0x6E00 -> new CardException(sw, "Lớp lệnh CLA không được hỗ trợ.");
            default -> new CardException(sw, String.format("Lỗi thẻ không xác định (SW=%04X).", sw));
        };
    }
}
