package com.hospital.backend.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.contract.CardCrypto;
import com.hospital.contract.Order;
import com.hospital.contract.TxType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SecretBoxTest {

    @TempDir
    Path tempDir;

    SecretBox box;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        Path pem = tempDir.resolve("test-server-key.pem");
        Files.writeString(pem, "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'})
                .encodeToString(rsa.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n");

        box = new SecretBox(randomKey32(), randomKey32(), pem.toString());
    }

    private static String randomKey32() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }

    @Test
    void aesGcmEncryptDecryptAndDetectContextTampering() {
        String ctx = "patient|BN00000001|allergies";
        byte[] ct1 = box.encrypt("Penicillin, Hải sản", ctx);
        byte[] ct2 = box.encrypt("Penicillin, Hải sản", ctx);

        assertFalse(Arrays.equals(ct1, ct2), "IV ngẫu nhiên phải tạo 2 bản mã khác nhau");
        assertEquals("Penicillin, Hải sản", box.decrypt(ct1, ctx));
        assertEquals("Penicillin, Hải sản", box.decrypt(ct2, ctx));

        // Đổi context (chép sang bệnh nhân khác) phải lỗi
        assertThrows(IllegalStateException.class, () -> box.decrypt(ct1, "patient|BN00000002|allergies"));

        // Sửa 1 byte bản mã phải lỗi
        byte[] tampered = ct1.clone();
        tampered[tampered.length - 1] ^= 0x01;
        assertThrows(IllegalStateException.class, () -> box.decrypt(tampered, ctx));

        assertNull(box.encrypt("   ", ctx));
        assertEquals("", box.decrypt(null, ctx));
    }

    @Test
    void pukIsDeterministicPerCardCode() {
        byte[] puk1a = box.puk("HC26000001");
        byte[] puk1b = box.puk("HC26000001");
        byte[] puk2 = box.puk("HC26000002");

        assertEquals(16, puk1a.length);
        assertArrayEquals(puk1a, puk1b);
        assertNotEquals(Arrays.toString(puk1a), Arrays.toString(puk2));
    }

    @Test
    void signOrderVerifiesWithServerPublicKey() {
        byte[] order = new Order(TxType.TOPUP, "HC26000001", 1, 500, "NT000001").encode();
        byte[] sig = box.signOrder(order);

        assertEquals(256, box.serverPublicKey().length);
        assertEquals(256, sig.length);
        assertTrue(CardCrypto.verify(box.serverPublicKey(), order, sig));
    }
}
