package com.hospital.backend;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.web.StationAuth;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Lần chạy đầu tiên: tạo admin và quầy 1. */
@Component
public class Bootstrap implements ApplicationRunner {
    private final JdbcTemplate db;
    private final AccountService accounts;
    private final String stationKey;

    public Bootstrap(JdbcTemplate db, AccountService accounts, @Value("${app.station-key}") String stationKey) {
        this.db = db;
        this.accounts = accounts;
        this.stationKey = stationKey;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer accountCount = db.queryForObject("SELECT count(*) FROM account", Integer.class);
        if (accountCount != null && accountCount == 0) {
            String temp = accounts.createStaff("admin", "Quản trị viên", "ADMIN", "HE THONG");
            System.out.println("====================================================");
            System.out.println("Tài khoản admin, mật khẩu tạm: " + temp);
            System.out.println("====================================================");
        }
        Integer stationCount = db.queryForObject("SELECT count(*) FROM station", Integer.class);
        if (stationCount != null && stationCount == 0) {
            db.update("INSERT INTO station (name, key_hash) VALUES ('Quầy 1', ?)",
                    (Object) StationAuth.hash(stationKey));
        }
    }
}
