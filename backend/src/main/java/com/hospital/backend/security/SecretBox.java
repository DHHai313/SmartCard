package com.hospital.backend.security;

import com.hospital.contract.CardCrypto;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Mọi khóa bí mật của máy chủ nằm ở đây, lấy từ biến môi trường, không nằm trong Git. */
@Component
public class SecretBox {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec dataKey;
    private final SecretKeySpec pukMaster;
    private final PrivateKey signKey;
    private final byte[] publicModulus;

    public SecretBox(@Value("${app.data-key}") String dataKey,
                     @Value("${app.puk-master}") String pukMaster,
                     @Value("${app.server-key-file}") String keyFile) throws Exception {
        this.dataKey = new SecretKeySpec(key32(dataKey), "AES");
        this.pukMaster = new SecretKeySpec(key32(pukMaster), "HmacSHA256");

        Path keyPath = Path.of(keyFile);
        if (!Files.exists(keyPath) && Files.exists(Path.of("backend", keyFile))) {
            keyPath = Path.of("backend", keyFile);
        }
        String pem = Files.readString(keyPath).replaceAll("-----[^-]+-----|\\s", "");
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        RSAPrivateCrtKey k = (RSAPrivateCrtKey) rsa.generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        this.signKey = k;
        this.publicModulus = CardCrypto.modulus((RSAPublicKey)
                rsa.generatePublic(new RSAPublicKeySpec(k.getModulus(), k.getPublicExponent())));
    }

    private static byte[] key32(String base64) {
        byte[] b = Base64.getDecoder().decode(base64);
        if (b.length != 32) {
            throw new IllegalStateException("Khóa trong .env phải dài đúng 32 byte");
        }
        return b;
    }

    public byte[] serverPublicKey() {
        return publicModulus.clone();
    }

    public byte[] signOrder(byte[] order) {
        return CardCrypto.sign(signKey, order);
    }

    /** PUK riêng của từng thẻ, không lưu, cần thì tính lại. */
    public byte[] puk(String cardCode) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(pukMaster);
            return Arrays.copyOf(mac.doFinal(("PUK|" + cardCode).getBytes(StandardCharsets.US_ASCII)), 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] random(int len) {
        byte[] b = new byte[len];
        RANDOM.nextBytes(b);
        return b;
    }

    /** AES-256-GCM. context gắn bản mã với đúng dòng dữ liệu, ví dụ "patient|BN00000001|allergies". */
    public byte[] encrypt(String text, String context) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            byte[] iv = random(12);
            byte[] body = gcm(Cipher.ENCRYPT_MODE, iv, context).doFinal(text.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(12 + body.length).put(iv).put(body).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String decrypt(byte[] data, String context) {
        if (data == null) {
            return "";
        }
        try {
            byte[] plain = gcm(Cipher.DECRYPT_MODE, Arrays.copyOf(data, 12), context)
                    .doFinal(data, 12, data.length - 12);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Dữ liệu mã hóa bị sửa hoặc sai khóa", e);
        }
    }

    private Cipher gcm(int mode, byte[] iv, String context) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, dataKey, new GCMParameterSpec(128, iv));
        c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return c;
    }
}
