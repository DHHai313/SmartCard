package com.hospital.station;

/** Đường gửi APDU. Đổi sang đầu đọc thật chỉ cần viết thêm một lớp PcscTransport. */
public interface CardTransport {
    byte[] transmit(byte[] apdu);
}
