package com.hospital.host;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Đầu đọc và hộp thẻ ảo, chạy thành tiến trình riêng. Tắt phần mềm đọc thẻ thì thẻ vẫn còn.
 * Khung tin vào: 1 byte lệnh, 2 byte độ dài, dữ liệu. Khung tin ra: 2 byte độ dài, dữ liệu.
 */
public final class CardHost {
    private final List<VirtualCard> cards = new ArrayList<>();
    private VirtualCard inserted;

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 9025;
        // Chỉ nghe trên máy này, máy khác trong mạng không gửi APDU tới được
        try (ServerSocket server = new ServerSocket(port, 5, InetAddress.getLoopbackAddress())) {
            System.out.println("Đầu đọc thẻ ảo đang chạy ở cổng " + port);
            new CardHost().serve(server);
        }
    }

    public void serve(ServerSocket server) throws IOException {
        while (!server.isClosed()) {
            Socket s = server.accept();
            Thread t = new Thread(() -> talk(s));
            t.setDaemon(true);
            t.start();
        }
    }

    private void talk(Socket socket) {
        try (socket; DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(
                        new BufferedOutputStream(socket.getOutputStream()))) {
            socket.setTcpNoDelay(true);
            while (true) {
                int op = in.readByte();
                byte[] body = new byte[in.readUnsignedShort()];
                in.readFully(body);
                byte[] reply = handle((char) op, body);
                out.writeShort(reply.length);
                out.write(reply);
                out.flush();
            }
        } catch (EOFException e) {
            // phần mềm đọc thẻ đã đóng kết nối
        } catch (IOException e) {
            System.err.println("Mất kết nối: " + e.getMessage());
        }
    }

    private synchronized byte[] handle(char op, byte[] body) {
        switch (op) {
            case 'N': // thẻ trắng mới, trả về số thứ tự trong hộp
                cards.add(new VirtualCard());
                return new byte[]{(byte) (cards.size() - 1)};
            case 'C': // hộp đang có bao nhiêu thẻ
                return new byte[]{(byte) cards.size()};
            case 'I': // cắm thẻ số body[0], cắm là cấp điện lại nên RAM trống
                inserted = body.length == 1 && body[0] >= 0 && body[0] < cards.size() ? cards.get(body[0]) : null;
                if (inserted != null) {
                    inserted.reset();
                }
                return new byte[]{(byte) (inserted == null ? 0 : 1)};
            case 'E': // rút thẻ
                if (inserted != null) {
                    inserted.reset();
                }
                inserted = null;
                return new byte[0];
            case 'A': // APDU, trả rỗng nghĩa là không có thẻ
                return inserted == null ? new byte[0] : inserted.transmit(body);
            case 'D': // xem bản mã, chỉ để demo
                return inserted == null ? new byte[0] : inserted.dump();
            default:
                return new byte[0];
        }
    }
}
