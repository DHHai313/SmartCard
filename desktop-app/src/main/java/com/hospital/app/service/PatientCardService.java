package com.hospital.app.service;

import com.hospital.app.card.Apdu;
import com.hospital.app.card.CardCommException;
import com.hospital.app.card.CardTransport;
import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.card.StatusWord;
import com.hospital.app.model.CardStatus;
import com.hospital.app.model.PatientProfile;
import com.hospital.app.util.ByteUtil;
import com.hospital.app.util.PhotoProcessor;
import com.hospital.app.util.ProfileCodec;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public class PatientCardService {

    private static final int CLA = 0x80;
    private static final int INS_GET_STATUS = 0x10;
    private static final int INS_ISSUE = 0x11;
    private static final int INS_VERIFY = 0x20;
    private static final int INS_CHANGE_PIN = 0x24;
    private static final int INS_UNBLOCK = 0x2C;
    private static final int INS_WRITE = 0x40;
    private static final int INS_READ = 0x42;
    private static final int INS_PHOTO_WRITE = 0x44;
    private static final int INS_PHOTO_COMMIT = 0x45;
    private static final int INS_PHOTO_READ = 0x46;
    private static final int INS_PHOTO_INFO = 0x47;

    private CardTransport transport;

    public PatientCardService(CardTransport transport) {
        this.transport = transport;
    }

    public synchronized void switchTransport(CardTransport newTransport) {
        if (this.transport != null) {
            this.transport.close();
        }
        this.transport = newTransport;
    }

    public synchronized CardTransport getTransport() {
        return transport;
    }

    public synchronized boolean isSimulatorMode() {
        return transport instanceof SimulatorTransport;
    }

    public synchronized void connect() {
        transport.connect();
    }

    public synchronized boolean isConnected() {
        return transport != null && transport.isConnected();
    }

    public synchronized void reinsertSimulatedCard() {
        if (transport instanceof SimulatorTransport sim) {
            sim.reinsertCard();
        } else {
            throw new CardCommException("Chỉ hỗ trợ cắm lại thẻ ở chế độ Simulator.");
        }
    }

    public synchronized void resetSimulatedBlankCard() {
        if (transport instanceof SimulatorTransport sim) {
            sim.insertFreshBlankCard();
        } else {
            throw new CardCommException("Chỉ hỗ trợ tạo thẻ trắng mới ở chế độ Simulator.");
        }
    }

    private synchronized byte[] send(int ins, int p1, int p2, byte[] data) {
        byte[] response = transport.transmit(Apdu.build(CLA, ins, p1, p2, data));
        if (response == null || response.length < 2) {
            throw new CardCommException("Phản hồi APDU từ thẻ không hợp lệ.");
        }
        int sw = ((response[response.length - 2] & 0xFF) << 8) | (response[response.length - 1] & 0xFF);
        if (sw != 0x9000) {
            throw StatusWord.toException(sw);
        }
        return Arrays.copyOf(response, response.length - 2);
    }

    public synchronized CardStatus getStatus() {
        byte[] raw = send(INS_GET_STATUS, 0, 0, null);
        return CardStatus.fromBytes(raw);
    }

    public synchronized void issueCard(String adminPin, String userPin, PatientProfile profile) {
        issueCard(adminPin, userPin, profile, null);
    }

    public synchronized void issueCard(String adminPin, String userPin, PatientProfile profile, byte[] photoJpeg) {
        send(INS_ISSUE, 0, 0, ByteUtil.packTwoPins(adminPin, userPin));
        if (profile != null) {
            writeProfile(profile);
        }
        if (photoJpeg != null && photoJpeg.length > 0) {
            writePhoto(photoJpeg);
        }
    }

    public synchronized void verifyPin(String pin) {
        send(INS_VERIFY, 0, 0, ByteUtil.ascii(pin));
    }

    public synchronized void changePin(String oldPin, String newPin) {
        send(INS_CHANGE_PIN, 0, 0, ByteUtil.packTwoPins(oldPin, newPin));
    }

    public synchronized void unblock(String adminPin, String newUserPin) {
        send(INS_UNBLOCK, 0, 0, ByteUtil.packTwoPins(adminPin, newUserPin));
    }

    public synchronized void writeProfile(PatientProfile profile) {
        Map<Integer, byte[]> encoded = ProfileCodec.encode(profile);
        for (Map.Entry<Integer, byte[]> entry : encoded.entrySet()) {
            send(INS_WRITE, entry.getKey(), 0, entry.getValue());
        }
    }

    public synchronized PatientProfile readProfile() {
        Map<Integer, byte[]> raw = new LinkedHashMap<>();
        for (int tag : ProfileCodec.ALL_PROFILE_TAGS) {
            raw.put(tag, send(INS_READ, tag, 0, null));
        }
        return ProfileCodec.decode(raw);
    }

    public synchronized void writePhoto(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0 || jpeg.length > PhotoProcessor.MAX_BYTES) {
            throw new IllegalArgumentException("Ảnh đại diện không hợp lệ hoặc vượt quá 6144 byte.");
        }
        int chunks = (jpeg.length + 239) / 240;
        for (int i = 0; i < chunks; i++) {
            int from = i * 240;
            int to = Math.min(from + 240, jpeg.length);
            send(INS_PHOTO_WRITE, i >> 8, i & 0xFF, Arrays.copyOfRange(jpeg, from, to));
        }
        send(INS_PHOTO_COMMIT, 0, 0, new byte[]{(byte) (jpeg.length >> 8), (byte) jpeg.length});
    }

    public synchronized byte[] readPhoto() {
        byte[] info = send(INS_PHOTO_INFO, 0, 0, null);
        int len = ((info[0] & 0xFF) << 8) | (info[1] & 0xFF);
        if (len == 0) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(len);
        for (int i = 0; out.size() < len; i++) {
            byte[] part = send(INS_PHOTO_READ, i >> 8, i & 0xFF, null);
            out.write(part, 0, Math.min(part.length, len - out.size()));
        }
        return out.toByteArray();
    }
}
