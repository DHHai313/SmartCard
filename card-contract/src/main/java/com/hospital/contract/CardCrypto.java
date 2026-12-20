package com.hospital.contract;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;

/** Ký và kiểm chữ ký RSA-2048, SHA256withRSA. Dùng chung cho máy chủ, trạm thẻ và test. */
public final class CardCrypto {
    public static final int KEY_BYTES = 256;
    private static final BigInteger E = BigInteger.valueOf(65537);

    private CardCrypto() {
    }

    /** Thẻ chỉ trả modulus 256 byte, số mũ luôn là 65537. */
    public static PublicKey publicKey(byte[] modulus) {
        if (modulus == null || modulus.length != KEY_BYTES) {
            throw new IllegalArgumentException("Khóa công khai phải dài 256 byte");
        }
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(new BigInteger(1, modulus), E));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** BigInteger có thể thừa byte 0 ở đầu hoặc thiếu byte, nên phải chỉnh về đúng 256 byte. */
    public static byte[] modulus(RSAPublicKey key) {
        return modulus256(key.getModulus());
    }

    static byte[] modulus256(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[KEY_BYTES];
        int n = Math.min(raw.length, KEY_BYTES);
        System.arraycopy(raw, raw.length - n, out, KEY_BYTES - n, n);
        return out;
    }

    public static byte[] sign(PrivateKey key, byte[] data) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(key);
            s.update(data);
            return s.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verify(byte[] modulus, byte[] data, byte[] signature) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(publicKey(modulus));
            s.update(data);
            return s.verify(signature);
        } catch (GeneralSecurityException e) {
            return false; // chữ ký sai độ dài cũng coi là sai
        }
    }

    /** Nội dung thẻ ký khi chứng minh thẻ thật. */
    public static byte[] authMessage(String cardCode, byte[] nonce) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("AUTH".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(Order.ascii(cardCode, 10));
        out.writeBytes(nonce);
        return out.toByteArray();
    }
}
