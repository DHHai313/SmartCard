package com.hospital.backend.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class Audit {
    private final JdbcTemplate db;

    public Audit(JdbcTemplate db) {
        this.db = db;
    }

    /** Không bao giờ đưa PIN, PUK, mật khẩu hay nội dung bệnh án vào detail. */
    public void log(String actor, String action, String target, String detail) {
        db.update("INSERT INTO audit_log (actor, action, target, detail) VALUES (?, ?, ?, left(?, 300))",
                actor, action, target, detail);
    }
}
