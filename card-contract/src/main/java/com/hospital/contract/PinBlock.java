package com.hospital.contract;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.spec.MGF1ParameterSpec;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * Khối PIN gửi từ web bệnh nhân tới chip, đúng 41 byte:
 * "PN" | số ngẫu nhiên của thẻ (16) | việc (1) | PIN (6) | PIN mới (6) | số tiền (2) | mã giao dịch (8).
 * Web làm việc này bằng JavaScript (frontend/src/lib/cardPin.ts). Bản Java ở đây để test.
 */
public final class PinBlock {
    public static final int UNLOCK = 1;  // mở thẻ: số tiền 0 là chỉ xem, khác 0 là được trừ/nạp đúng số đó
    public static final int CHANGE = 2;  // đổi PIN
    public static final int LENGTH = 41;

    private PinBlock() {
    }

    public static byte[] encode(byte[] nonce, int op, String pin, String newPin, int amount, String code) {
        if (nonce.length != 16) {
            throw new IllegalArgumentException("Số ngẫu nhiên phải dài 16 byte");
        }
        return ByteBuffer.allocate(LENGTH).put((byte) 'P').put((byte) 'N').put(nonce).put((byte) op)
                .put(digits(pin)).put(newPin == null ? new byte[6] : digits(newPin)).putShort((short) amount)
                .put(code == null ? new byte[8] : Order.ascii(code, 8)).array();
    }

    /** RSA-OAEP với SHA-256 cho cả băm và MGF1, giống thuật toán RSA-OAEP của trình duyệt. */
    public static byte[] seal(byte[] cardPinKey, byte[] block) {
        try {
            Cipher c = Cipher.getInstance("RSA/ECB/OAEPPadding");
            c.init(Cipher.ENCRYPT_MODE, CardCrypto.publicKey(cardPinKey), new OAEPParameterSpec("SHA-256", "MGF1",
                    MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
            byte[] out = c.doFinal(block);
            // Bản mã luôn đủ 256 byte, thiếu thì thêm 0 ở đầu
            return out.length == 256 ? out : CardCrypto.modulus256(new BigInteger(1, out));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] digits(String pin) {
        if (pin == null || !pin.matches("\\d{6}")) {
            throw new IllegalArgumentException("PIN gồm đúng 6 số");
        }
        return pin.getBytes(StandardCharsets.US_ASCII);
    }
}
