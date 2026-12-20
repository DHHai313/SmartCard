package com.hospital.contract;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CardContractTest {

    @Test
    void orderAndCardTxRoundTrip() {
        Order order = new Order(TxType.TOPUP, "HC26000001", 1, 500, "NT000001");
        byte[] encodedOrder = order.encode();
        assertEquals(Order.LENGTH, encodedOrder.length);
        assertEquals('O', encodedOrder[0]);
        assertEquals('D', encodedOrder[1]);

        CardTx tx = new CardTx(TxType.PAY, "HC26000001", 2, 160, 340, "HD000001");
        byte[] encodedTx = tx.encode();
        assertEquals(CardTx.LENGTH, encodedTx.length);
        assertEquals(tx, CardTx.decode(encodedTx));
    }

    @Test
    void rsaSignAndVerifyWith256ByteModulus() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();

        byte[] mod = CardCrypto.modulus((RSAPublicKey) kp.getPublic());
        assertEquals(CardCrypto.KEY_BYTES, mod.length);

        byte[] nonce = new byte[32];
        nonce[0] = 42;
        byte[] msg = CardCrypto.authMessage("HC26000001", nonce);
        assertEquals(46, msg.length);

        byte[] sig = CardCrypto.sign(kp.getPrivate(), msg);
        assertEquals(256, sig.length);
        assertTrue(CardCrypto.verify(mod, msg, sig));

        msg[msg.length - 1] ^= 1;
        assertFalse(CardCrypto.verify(mod, msg, sig));
    }

    @Test
    void profileCodecRoundTrip() {
        byte[] photo = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        CardProfile p = new CardProfile("BN00000001", "Nguyễn Thị Minh Anh", LocalDate.of(1994, 5, 2),
                "Nam Định", "DN4012345678901", "NU", "O+", "0912345678",
                "123 Nguyễn Trãi, Hà Nội", "Penicillin", "Viêm mũi dị ứng", 3, photo);
        Map<Integer, byte[]> tags = ProfileCodec.encode(p);
        CardProfile decoded = ProfileCodec.decode(tags, photo);

        assertEquals(p.patientCode(), decoded.patientCode());
        assertEquals(p.fullName(), decoded.fullName());
        assertEquals(p.birthDate(), decoded.birthDate());
        assertEquals(p.hometown(), decoded.hometown());
        assertEquals(p.insuranceNo(), decoded.insuranceNo());
        assertEquals(p.gender(), decoded.gender());
        assertEquals(p.bloodType(), decoded.bloodType());
        assertEquals(p.phone(), decoded.phone());
        assertEquals(p.address(), decoded.address());
        assertEquals(p.allergies(), decoded.allergies());
        assertEquals(p.chronic(), decoded.chronic());
        assertEquals(p.version(), decoded.version());
        assertArrayEquals(photo, decoded.photo());
    }
}
