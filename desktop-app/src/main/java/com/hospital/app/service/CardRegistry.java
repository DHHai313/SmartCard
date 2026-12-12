package com.hospital.app.service;

import java.security.PublicKey;
import java.util.List;
import java.util.Optional;

public interface CardRegistry {

    record Entry(String patientCode, PublicKey publicKey, boolean active) {
    }

    record Summary(String patientCode, boolean active, String rsaFingerprint, String updatedAt) {
    }

    void register(String patientCode, PublicKey key);

    /** Trả về rỗng nếu chưa đăng ký hoặc đã thu hồi. */
    Optional<PublicKey> find(String patientCode);

    void revoke(String patientCode);

    /** Xóa hẳn bản ghi khóa công khai khỏi sổ đăng ký. */
    void delete(String patientCode);

    /** Tra cứu bản ghi (kể cả đã thu hồi) theo khóa công khai đọc trực tiếp từ thẻ. */
    Optional<Entry> findByPublicKey(PublicKey key);

    /** Liệt kê toàn bộ thẻ đã đăng ký (cả ACTIVE và REVOKED) để hiển thị quản trị. */
    List<Summary> listAll();
}
