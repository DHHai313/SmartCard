package com.hospital.app.card;

import javax.smartcardio.CardTerminal;
import javax.smartcardio.TerminalFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Khung (stub) giao tiếp đầu đọc thẻ vật lý PC/SC cho GĐ1.
 * Sẽ hoàn thiện khi triển khai với đầu đọc và thẻ JCOP thật.
 */
public class PcscTransport implements CardTransport {

    private boolean connected;

    public List<String> listReaders() {
        List<String> names = new ArrayList<>();
        try {
            TerminalFactory factory = TerminalFactory.getDefault();
            for (CardTerminal terminal : factory.terminals().list()) {
                names.add(terminal.getName());
            }
        } catch (Exception ignored) {
            // Không có dịch vụ PC/SC hoặc không có đầu đọc
        }
        return names;
    }

    @Override
    public void connect() throws CardCommException {
        connected = false;
        throw new CardCommException(
                "Chế độ đầu đọc PC/SC chưa kích hoạt ở Giai đoạn 1. Vui lòng dùng JCardSim Simulator.");
    }

    @Override
    public byte[] transmit(byte[] apdu) throws CardCommException {
        throw new CardCommException("Đầu đọc PC/SC chưa được kết nối.");
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public void close() {
        connected = false;
    }
}
