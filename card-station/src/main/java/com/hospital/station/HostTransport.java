package com.hospital.station;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.Socket;

/** Nói chuyện với CardHost qua socket trên cùng máy. */
public final class HostTransport implements CardTransport, AutoCloseable {
    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    public HostTransport(int port) throws IOException {
        socket = new Socket(InetAddress.getLoopbackAddress(), port);
        socket.setTcpNoDelay(true); // gửi ngay, không chờ gom gói
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    private synchronized byte[] call(char op, byte... body) {
        try {
            out.writeByte(op);
            out.writeShort(body.length);
            out.write(body);
            out.flush();
            byte[] reply = new byte[in.readUnsignedShort()];
            in.readFully(reply);
            return reply;
        } catch (IOException e) {
            throw new UncheckedIOException("Mất kết nối với đầu đọc thẻ", e);
        }
    }

    @Override
    public byte[] transmit(byte[] apdu) {
        byte[] r = call('A', apdu);
        if (r.length < 2) {
            throw new IllegalStateException("Chưa cắm thẻ");
        }
        return r;
    }

    public int newBlankCard() {
        return call('N')[0];
    }

    public int cardCount() {
        return call('C')[0];
    }

    public boolean insert(int index) {
        return call('I', (byte) index)[0] == 1;
    }

    public void eject() {
        call('E');
    }

    public byte[] dump() {
        return call('D');
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
