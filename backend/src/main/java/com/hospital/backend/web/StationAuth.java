package com.hospital.backend.web;

import com.hospital.backend.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Trạm thẻ không có người đăng nhập, nhưng chính cái máy phải có khóa riêng. */
@Component
public class StationAuth {
    private final JdbcTemplate db;

    public StationAuth(JdbcTemplate db) {
        this.db = db;
    }

    public long require(String key) {
        List<Long> r = key == null ? List.of()
                : db.queryForList("SELECT id FROM station WHERE key_hash = ? AND active", Long.class, hash(key));
        if (r.isEmpty()) {
            throw new ApiException(401, "Trạm thẻ chưa được đăng ký");
        }
        return r.get(0);
    }

    public static byte[] hash(String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
