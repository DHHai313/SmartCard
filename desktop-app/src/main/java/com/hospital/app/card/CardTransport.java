package com.hospital.app.card;

public interface CardTransport extends AutoCloseable {
    void connect() throws CardCommException;

    byte[] transmit(byte[] apdu) throws CardCommException;

    boolean isConnected();

    @Override
    void close();
}
