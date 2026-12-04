package com.hospital.card;

import com.licel.jcardsim.smartcardio.CardSimulator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecureStoreTest {

    private SecureStore store;

    @BeforeEach
    void setUp() {
        // Khởi tạo SimulatorRuntime để JCSystem / KeyBuilder / Cipher hoạt động trong unit test
        new CardSimulator();
        store = new SecureStore();
    }

    @Test
    void padLenRoundsUpToMultipleOf16() {
        assertEquals(16, SecureStore.padLen((short) 1));
        assertEquals(16, SecureStore.padLen((short) 16));
        assertEquals(32, SecureStore.padLen((short) 17));
        assertEquals(96, SecureStore.padLen((short) 96));
    }

    @Test
    void encryptProducesRandomIvAndDifferentCiphertexts() {
        byte[] pins = "999999123456".getBytes(StandardCharsets.US_ASCII);
        store.create(pins, (short) 0, (short) 6, (short) 6, (short) 6);
        assertTrue(store.isLoaded());

        byte[] plain = "Nguyễn Văn An".getBytes(StandardCharsets.UTF_8);
        byte[] in1 = new byte[64];
        byte[] in2 = new byte[64];
        System.arraycopy(plain, 0, in1, 0, plain.length);
        System.arraycopy(plain, 0, in2, 0, plain.length);

        byte[] out1 = new byte[64];
        byte[] out2 = new byte[64];
        short n1 = store.encrypt(in1, (short) 0, (short) plain.length, out1, (short) 0);
        short n2 = store.encrypt(in2, (short) 0, (short) plain.length, out2, (short) 0);

        assertEquals(32, n1);
        assertEquals(32, n2);
        assertFalse(Arrays.equals(Arrays.copyOf(out1, n1), Arrays.copyOf(out2, n2)),
                "Hai lần mã hóa cùng bản rõ phải cho hai bản mã khác nhau nhờ IV ngẫu nhiên");

        byte[] dec1 = new byte[64];
        byte[] dec2 = new byte[64];
        store.decrypt(out1, (short) 0, (short) plain.length, dec1, (short) 0);
        store.decrypt(out2, (short) 0, (short) plain.length, dec2, (short) 0);

        assertArrayEquals(plain, Arrays.copyOf(dec1, plain.length));
        assertArrayEquals(plain, Arrays.copyOf(dec2, plain.length));
    }

    @Test
    void unlockWithUserAndAdminPinsAndRewrapUser() {
        byte[] pins = "999999123456".getBytes(StandardCharsets.US_ASCII);
        store.create(pins, (short) 0, (short) 6, (short) 6, (short) 6);

        byte[] plain = "BN-2026-000123".getBytes(StandardCharsets.US_ASCII);
        byte[] in = new byte[32];
        System.arraycopy(plain, 0, in, 0, plain.length);
        byte[] ct = new byte[48];
        store.encrypt(in, (short) 0, (short) plain.length, ct, (short) 0);

        // Lock rồi mở lại bằng PIN User
        store.lock();
        assertFalse(store.isLoaded());
        store.unlock(pins, (short) 6, (short) 6, true);
        assertTrue(store.isLoaded());

        byte[] dec = new byte[32];
        store.decrypt(ct, (short) 0, (short) plain.length, dec, (short) 0);
        assertArrayEquals(plain, Arrays.copyOf(dec, plain.length));

        // Bọc lại DEK bằng PIN mới, lock, mở bằng PIN mới
        byte[] newPin = "654321".getBytes(StandardCharsets.US_ASCII);
        store.rewrapUser(newPin, (short) 0, (short) 6);
        store.lock();
        store.unlock(newPin, (short) 0, (short) 6, true);
        store.decrypt(ct, (short) 0, (short) plain.length, dec, (short) 0);
        assertArrayEquals(plain, Arrays.copyOf(dec, plain.length));

        // Mở bằng PIN Admin vẫn giải mã được dữ liệu cũ
        store.lock();
        store.unlock(pins, (short) 0, (short) 6, false);
        store.decrypt(ct, (short) 0, (short) plain.length, dec, (short) 0);
        assertArrayEquals(plain, Arrays.copyOf(dec, plain.length));

        store.erase();
        assertFalse(store.isLoaded());
    }

    @Test
    void encryptAndDecryptPhotoChunk() {
        byte[] pins = "999999123456".getBytes(StandardCharsets.US_ASCII);
        store.create(pins, (short) 0, (short) 6, (short) 6, (short) 6);

        byte[] nonce = new byte[12];
        store.randomBytes(nonce, (short) 0, (short) 12);

        byte[] plainChunk = new byte[SecureStore.CHUNK];
        for (int i = 0; i < plainChunk.length; i++) {
            plainChunk[i] = (byte) (i * 7 + 3);
        }
        byte[] enc = new byte[SecureStore.CHUNK];
        byte[] dec = new byte[SecureStore.CHUNK];

        store.encryptChunk(nonce, (short) 5, plainChunk, (short) 0, enc, (short) 0);
        assertFalse(Arrays.equals(plainChunk, enc));

        store.decryptChunk(nonce, (short) 5, enc, (short) 0, dec, (short) 0);
        assertArrayEquals(plainChunk, dec);
    }
}
