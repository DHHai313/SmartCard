package com.hospital.app.service;

import java.security.PublicKey;
import java.util.Optional;

public interface CardRegistry {

    record Entry(String patientCode, PublicKey publicKey, boolean active) {
    }

    void register(String patientCode, PublicKey key);

    /** Trả về rỗng nếu chưa đăng ký hoặc đã thu hồi. */
    Optional<PublicKey> find(String patientCode);

    void revoke(String patientCode);

    /** Tra cứu bản ghi (kể cả đã thu hồi) theo khóa công khai đọc trực tiếp từ thẻ. */
    Optional<Entry> findByPublicKey(PublicKey key);
}
