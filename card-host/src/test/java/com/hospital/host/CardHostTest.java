package com.hospital.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Kiểm thử độc lập cho đầu đọc ảo CardHost + VirtualCard qua TCP loopback. */
class CardHostTest {
    private static ServerSocket server;
    private static int port;

    @BeforeAll
    static void startHost() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        port = server.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                new CardHost().serve(server);
            } catch (Exception ignored) {
                // đóng server khi kết thúc test
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @AfterAll
    static void stopHost() throws Exception {
        if (server != null) {
            server.close();
        }
    }

    private static byte[] send(char op, byte[] data) throws Exception {
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());
            out.writeByte(op);
            out.writeShort(data.length);
            out.write(data);
            out.flush();
            int len = in.readUnsignedShort();
            return in.readNBytes(len);
        }
    }

    private static int sw(byte[] resp) {
        return ((resp[resp.length - 2] & 0xFF) << 8) | (resp[resp.length - 1] & 0xFF);
    }

    @Test
    void taoTheCamTheChonHaiAppletVaRutThe() throws Exception {
        // Tạo thẻ trắng mới ('N') -> trả 1 byte chỉ số thẻ
        byte[] created = send('N', new byte[0]);
        assertEquals(1, created.length);
        byte cardIndex = created[0];
        assertTrue(cardIndex >= 0);

        // Kiểm số thẻ trong hộp ('C')
        assertTrue(send('C', new byte[0])[0] >= 1);

        // Cắm thẻ vào khe đọc ('I') -> trả 1 nếu hợp lệ
        assertEquals(1, send('I', new byte[]{cardIndex})[0]);

        // Chọn ProfileApplet (AID F0 50 41 54 49 45 4E 54 01) qua 'A' (APDU)
        byte[] selectProfile = {0x00, (byte) 0xA4, 0x04, 0x00, 0x09,
                (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x01};
        assertEquals(0x9000, sw(send('A', selectProfile)));

        // GET_STATUS trả trạng thái BLANK (0)
        byte[] status = send('A', new byte[]{(byte) 0x80, 0x10, 0x00, 0x00, 0x00});
        assertEquals(0x9000, sw(status));
        assertEquals(0, status[0]);

        // Chọn WalletApplet (AID ... 02)
        byte[] selectWallet = {0x00, (byte) 0xA4, 0x04, 0x00, 0x09,
                (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x02};
        assertEquals(0x9000, sw(send('A', selectWallet)));

        // Xem dump bộ nhớ ('D')
        assertTrue(send('D', new byte[0]).length > 0);

        // Rút thẻ ('E') -> gửi APDU trả mảng rỗng
        send('E', new byte[0]);
        assertEquals(0, send('A', selectProfile).length);
    }

    @Test
    void haiTheAoDocLapHoanToanVaCamChiSoSaiTraKhong() throws Exception {
        byte c1 = send('N', new byte[0])[0];
        byte c2 = send('N', new byte[0])[0];
        assertTrue(c1 != c2);

        assertEquals(0, send('I', new byte[]{99})[0]);
        assertEquals(1, send('I', new byte[]{c1})[0]);
        byte[] selectProfile = {0x00, (byte) 0xA4, 0x04, 0x00, 0x09,
                (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x01};
        assertEquals(0x9000, sw(send('A', selectProfile)));

        assertEquals(1, send('I', new byte[]{c2})[0]);
        assertEquals(0x9000, sw(send('A', selectProfile)));
    }
}
