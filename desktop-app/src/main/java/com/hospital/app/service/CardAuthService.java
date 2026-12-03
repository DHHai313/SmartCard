package com.hospital.app.service;

import com.hospital.app.model.CardState;
import com.hospital.app.model.CardStatus;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Optional;

public class CardAuthService {

    public enum AuthState {
        VALID,
        BLANK,
        LOCKED,
        NO_KEYS,
        UNREGISTERED,
        REVOKED,
        INVALID_SIGNATURE,
        ERROR
    }

    public record AuthResult(
            AuthState state,
            String patientCode,
            String message,
            PublicKey publicKey
    ) {
        public boolean isValid() {
            return state == AuthState.VALID;
        }
    }

    private final PatientCardService cardService;
    private final CardRegistry registry;
    private final SecureRandom rng = new SecureRandom();

    public CardAuthService(PatientCardService cardService, CardRegistry registry) {
        this.cardService = cardService;
        this.registry = registry;
    }

    public CardRegistry getRegistry() {
        return registry;
    }

    public boolean verifyCard(PublicKey registered, boolean requirePin) throws Exception {
        byte[] challenge = new byte[32];
        rng.nextBytes(challenge);
        byte[] sigBytes = cardService.signAuth(challenge);
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(registered);
        v.update(new byte[]{0x41, 0x55, 0x54, 0x48, (byte) (requirePin ? 1 : 0)});
        v.update(challenge);
        return v.verify(sigBytes);
    }

    public AuthResult authenticateConnectedCard() {
        try {
            if (!cardService.isConnected()) {
                return new AuthResult(AuthState.ERROR, null, "Chưa kết nối thẻ", null);
            }
            CardStatus status = cardService.getStatus();
            if (status.state() == CardState.BLANK) {
                return new AuthResult(AuthState.BLANK, null, "Thẻ trắng (chưa phát hành)", null);
            }
            if (status.state() == CardState.LOCKED) {
                return new AuthResult(AuthState.LOCKED, null, "Thẻ đang bị khóa", null);
            }
            if (!status.hasRsaKey()) {
                return new AuthResult(AuthState.NO_KEYS, null, "Thẻ chưa có khóa RSA", null);
            }

            PublicKey cardKey = cardService.getPublicKey();
            Optional<CardRegistry.Entry> entryOpt = registry.findByPublicKey(cardKey);
            if (entryOpt.isEmpty()) {
                return new AuthResult(AuthState.UNREGISTERED, null,
                        "Thẻ không xác thực được (chưa đăng ký trên hệ thống)", cardKey);
            }
            CardRegistry.Entry entry = entryOpt.get();
            if (!entry.active()) {
                return new AuthResult(AuthState.REVOKED, entry.patientCode(),
                        "Thẻ không xác thực được (đã bị thu hồi: " + entry.patientCode() + ")", cardKey);
            }

            boolean ok = verifyCard(entry.publicKey(), status.pinValidated());
            if (!ok) {
                return new AuthResult(AuthState.INVALID_SIGNATURE, entry.patientCode(),
                        "Thẻ không xác thực được (chữ ký RSA không hợp lệ)", cardKey);
            }
            return new AuthResult(AuthState.VALID, entry.patientCode(),
                    "Thẻ hợp lệ (" + entry.patientCode() + ")", cardKey);
        } catch (Exception ex) {
            return new AuthResult(AuthState.ERROR, null, "Lỗi xác thực RSA: " + ex.getMessage(), null);
        }
    }

    public static PublicKey toPublicKey(byte[] modulus, byte[] exponent) throws Exception {
        return KeyFactory.getInstance("RSA").generatePublic(
                new RSAPublicKeySpec(new BigInteger(1, modulus), new BigInteger(1, exponent)));
    }
}
