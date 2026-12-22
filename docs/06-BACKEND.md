# 06. Backend

**Kết quả:** máy chủ Spring Boot chạy ở cổng 8080, phục vụ web và trạm thẻ.
**Cần trước:** file `02` (đã `mvn install`), `05`.

Phần nghiệp vụ và controller đã chạy thử với PostgreSQL. Phần vỏ ở bước 1, 3 và 9 đã biên dịch khớp với mã nguồn Spring Boot 3.4.1 nhưng **chưa khởi động thật**, nên hãy chạy thử phần đó trước tiên.

| Gói | Lớp | Việc |
|---|---|---|
| `common` | `ApiException`, `Audit` | Lỗi nghiệp vụ, nhật ký |
| `security` | `SecretBox`, `Actor`, `SecurityConfig` | Khóa bí mật, đăng nhập, phân quyền |
| `account` | `AccountService` | Mật khẩu, tài khoản |
| `patient` | `PatientService` | Hồ sơ, kiểm tra dữ liệu |
| `visit` | `VisitService` | Tiếp nhận, khám, hóa đơn |
| `card` | `LedgerService`, `StationService`, `CommandService` | Sổ, trạm thẻ, lệnh từ web |
| `view` | `ViewService` | Truy vấn chỉ đọc |
| `web` | Các controller, `StationAuth`, `ErrorAdvice` | Nhận và trả HTTP |

Dùng `JdbcTemplate` với SQL viết tay thay vì JPA. Lý do: phần tiền cần `FOR UPDATE`, `RETURNING`, chỉ mục một phần. SQL viết ra thì chỉ cho cô từng dòng được, còn JPA sinh ngầm thì khó giải thích.

## Bước 1. Khung dự án

`backend/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.4.1</version>
        <relativePath/>
    </parent>
    <groupId>com.hospital</groupId>
    <artifactId>backend</artifactId>
    <version>3.0.0</version>

    <properties><java.version>17</java.version></properties>

    <dependencies>
        <dependency><groupId>com.hospital</groupId><artifactId>card-contract</artifactId><version>3.0.0</version></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-jdbc</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-oauth2-resource-server</artifactId></dependency>
        <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-core</artifactId></dependency>
        <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId></dependency>
        <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>

        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
        <dependency><groupId>com.hospital</groupId><artifactId>card-host</artifactId><version>3.0.0</version><scope>test</scope></dependency>
        <dependency><groupId>com.hospital</groupId><artifactId>card-station</artifactId><version>3.0.0</version><scope>test</scope></dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin><groupId>org.springframework.boot</groupId><artifactId>spring-boot-maven-plugin</artifactId></plugin>
        </plugins>
    </build>
</project>
```

`backend/src/main/resources/application.yml`:

```yaml
spring:
  config:
    import: "optional:file:.env[.properties]"
  datasource:
    url: jdbc:postgresql://localhost:5432/hospital
    username: hospital
    password: hospital
server:
  port: 8080
  address: 127.0.0.1
app:
  data-key: ${APP_DATA_KEY}
  puk-master: ${APP_PUK_MASTER}
  jwt-key: ${APP_JWT_KEY}
  station-key: ${STATION_KEY}
  server-key-file: server-key.pem
```

`BackendApplication.java`, trong gói `com.hospital.backend`:

```java
package com.hospital.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(BackendApplication.class, args);
    }
}
```

## Bước 2. Sinh khóa bí mật

`tools/GenKeys.java`, chạy ở thư mục gốc bằng `java tools/GenKeys.java`:

```java
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Base64;

/** Chạy một lần khi dựng máy: java tools/GenKeys.java. Sinh .env và server-key.pem cho backend. */
public class GenKeys {
    public static void main(String[] args) throws Exception {
        Path env = Path.of("backend/.env");
        Path pem = Path.of("backend/server-key.pem");
        if (Files.exists(env) || Files.exists(pem)) {
            // Ghi đè là mất PUK của mọi thẻ và không giải mã được dữ liệu cũ
            System.err.println("Đã có khóa rồi, không ghi đè.");
            return;
        }
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        Files.writeString(pem, "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(rsa.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n");
        String station = random().replaceAll("[+/=]", "");
        Files.writeString(env, "APP_DATA_KEY=" + random() + "\nAPP_PUK_MASTER=" + random()
                + "\nAPP_JWT_KEY=" + random() + "\nSTATION_KEY=" + station + "\n");
        System.out.println("Đã tạo backend/.env và backend/server-key.pem. Không đưa hai file này lên Git.");
    }

    private static String random() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }
}
```

| Khóa | Dùng để | Mất thì sao |
|---|---|---|
| `APP_DATA_KEY` | Mã hóa dị ứng, bệnh nền, chẩn đoán trong CSDL | Không đọc được dữ liệu cũ |
| `APP_PUK_MASTER` | Tính PUK của mọi thẻ | Không mở khóa được thẻ nào |
| `APP_JWT_KEY` | Ký phiên đăng nhập web | Mọi người phải đăng nhập lại |
| `server-key.pem` | Ký lệnh nạp tiền | Phải cấp lại mọi thẻ, vì thẻ giữ khóa công khai cũ |
| `STATION_KEY` | Nhận ra máy trạm | Đăng ký lại trạm |

Hai file này không lên Git. Ba người dùng ba bộ khóa riêng trên máy mình là được.

## Bước 3. Lỗi, nhật ký và lần chạy đầu

`ApiException.java`:

```java
package com.hospital.backend.common;

/** Lỗi nghiệp vụ có thể hiện thẳng cho người dùng. */
public class ApiException extends RuntimeException {
    public final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static ApiException badRequest(String m) {
        return new ApiException(400, m);
    }

    public static ApiException forbidden(String m) {
        return new ApiException(403, m);
    }

    public static ApiException notFound(String m) {
        return new ApiException(404, m);
    }

    public static ApiException conflict(String m) {
        return new ApiException(409, m);
    }
}
```

`Audit.java`:

```java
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
```

`ErrorAdvice.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.common.ApiException;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Mọi lỗi nghiệp vụ ra web đều có dạng {"message": "..."}. */
@RestControllerAdvice
public class ErrorAdvice {
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, String>> business(ApiException e) {
        return ResponseEntity.status(e.status).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, String>> duplicate(DuplicateKeyException e) {
        return ResponseEntity.status(409).body(Map.of("message", "Dữ liệu bị trùng, ví dụ mã thẻ BHYT đã có hồ sơ khác"));
    }
}
```

`Bootstrap.java`:

```java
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
    private final DemoData demo;
    private final boolean useDemo;

    public Bootstrap(JdbcTemplate db, AccountService accounts, @Value("${app.station-key}") String stationKey,
                     DemoData demo, @Value("${app.demo-data:true}") boolean useDemo) {
        this.db = db;
        this.accounts = accounts;
        this.stationKey = stationKey;
        this.demo = demo;
        this.useDemo = useDemo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (db.queryForObject("SELECT count(*) FROM account", Integer.class) == 0) {
            String temp = accounts.createStaff("admin", "Quản trị viên", "ADMIN", "HE THONG");
            System.out.println("Tài khoản admin, mật khẩu tạm: " + temp);
        }
        if (db.queryForObject("SELECT count(*) FROM station", Integer.class) == 0) {
            db.update("INSERT INTO station (name, key_hash) VALUES ('Quầy 1', ?)", (Object) StationAuth.hash(stationKey));
        }
        if (useDemo && demo.load()) {
            System.out.println("Đã nạp 50 bệnh nhân mẫu. Mật khẩu của mọi tài khoản mẫu: " + DemoData.PASSWORD);
        }
    }
}
```

## Bước 4. `SecretBox`: mật mã phía máy chủ

`SecretBox.java`:

```java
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
        String pem = Files.readString(Path.of(keyFile)).replaceAll("-----[^-]+-----|\\s", "");
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        RSAPrivateCrtKey k = (RSAPrivateCrtKey) rsa.generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        this.signKey = k;
        this.publicModulus = CardCrypto.modulus((java.security.interfaces.RSAPublicKey)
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
```

- **Vì sao máy chủ dùng GCM mà thẻ dùng CBC?** GCM vừa giấu vừa phát hiện sửa đổi. Ở máy chủ có sẵn nên dùng. Trên thẻ, nhiều dòng thẻ Java Card không hỗ trợ GCM nên dùng CBC.
- **`context` để làm gì?** Nó buộc bản mã vào đúng bệnh nhân và đúng cột. Ai đó chép dị ứng của người này sang dòng của người kia thì giải mã báo lỗi.
- **PUK không lưu ở đâu cả**, tính lại từ khóa gốc và mã thẻ. Lộ CSDL không lộ PUK.

## Bước 5. Tài khoản

`Actor.java`:

```java
package com.hospital.backend.security;

/** Người đang đăng nhập. patientId chỉ có khi role là PATIENT. */
public record Actor(long id, String username, String role, boolean mustChangePassword, Long patientId) {
}
```

`AccountService.java`:

```java
package com.hospital.backend.account;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.security.Actor;
import java.security.SecureRandom;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final Audit audit;
    private final String dummyHash;

    public AccountService(JdbcTemplate db, PasswordEncoder encoder, Audit audit) {
        this.db = db;
        this.encoder = encoder;
        this.audit = audit;
        this.dummyHash = encoder.encode(randomPassword());
    }

    /** Sai 5 lần thì khóa 15 phút. Mã bệnh nhân dễ đoán nên chặn dò mật khẩu là bắt buộc. */
    public Actor login(String username, String password) {
        String name = resolve(username == null ? "" : username.strip().replaceAll("\\s+", " "));
        List<String> hash = db.queryForList("SELECT password_hash FROM account WHERE username = ? AND active "
                + "AND (locked_until IS NULL OR locked_until <= now())", String.class, name);
        // Không có tài khoản vẫn băm một lần, để thời gian trả lời không tố cáo tên nào tồn tại
        boolean ok = encoder.matches(password == null ? "" : password, hash.isEmpty() ? dummyHash : hash.get(0))
                && !hash.isEmpty();
        if (!ok) {
            db.update("UPDATE account SET failed_count = CASE WHEN failed_count >= 4 THEN 0 ELSE failed_count + 1 END, "
                    + "locked_until = CASE WHEN failed_count >= 4 THEN now() + INTERVAL '15 minutes' ELSE locked_until END "
                    + "WHERE username = ? AND (locked_until IS NULL OR locked_until <= now())", name);
            throw new ApiException(401, "Sai tên đăng nhập hoặc mật khẩu, hoặc tài khoản đang tạm khóa. "
                    + "Nếu đăng nhập bằng họ tên, hãy thử lại bằng mã bệnh nhân");
        }
        db.update("UPDATE account SET failed_count = 0, locked_until = NULL WHERE username = ?", name);
        audit.log(name, "DANG_NHAP", null, null);
        return find(name);
    }

    /**
     * Bệnh nhân gõ mã (hoa hay thường) hoặc họ tên đều được. Trùng tên với người khác thì phải dùng mã.
     * Không báo "trùng tên" ra ngoài, vì như vậy là tiết lộ ai đang khám ở đây.
     */
    private String resolve(String typed) {
        List<String> names = db.queryForList("SELECT username FROM account WHERE username = ? "
                + "OR role = 'PATIENT' AND username = upper(?)", String.class, typed, typed);
        if (names.isEmpty()) {
            names = db.queryForList("SELECT a.username FROM account a JOIN patient p ON p.id = a.patient_id "
                    + "WHERE lower(p.full_name) = lower(?) LIMIT 2", String.class,
                    java.text.Normalizer.normalize(typed, java.text.Normalizer.Form.NFC));
        }
        return names.size() == 1 ? names.get(0) : typed;
    }

    /** Đọc lại từ CSDL ở mỗi yêu cầu, nên khóa tài khoản có hiệu lực ngay. */
    public Actor find(String username) {
        List<Actor> r = db.query("SELECT id, username, role, must_change_password, patient_id FROM account "
                        + "WHERE username = ? AND active", (rs, i) -> new Actor(rs.getLong(1), rs.getString(2),
                        rs.getString(3), rs.getBoolean(4), (Long) rs.getObject(5)), username);
        return r.isEmpty() ? null : r.get(0);
    }

    @Transactional
    public void changePassword(Actor who, String oldPassword, String newPassword) {
        String hash = db.queryForObject("SELECT password_hash FROM account WHERE id = ?", String.class, who.id());
        if (!encoder.matches(oldPassword, hash)) {
            throw ApiException.badRequest("Mật khẩu cũ không đúng");
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 64
                || newPassword.equals(oldPassword) || newPassword.equalsIgnoreCase(who.username())) {
            throw ApiException.badRequest("Mật khẩu mới dài 8 đến 64 ký tự, khác mật khẩu cũ và tên đăng nhập");
        }
        db.update("UPDATE account SET password_hash = ?, must_change_password = FALSE WHERE id = ?",
                encoder.encode(newPassword), who.id());
        audit.log(who.username(), "DOI_MAT_KHAU", null, null);
    }

    /** Trả về mật khẩu tạm. Chỉ hiện một lần, không lưu ở đâu khác. */
    @Transactional
    public String createForPatient(String patientCode, String actor) {
        String temp = randomPassword();
        db.update("INSERT INTO account (username, password_hash, role, full_name, patient_id) "
                + "SELECT code, ?, 'PATIENT', full_name, id FROM patient WHERE code = ?", encoder.encode(temp), patientCode);
        audit.log(actor, "TAO_TAI_KHOAN", patientCode, "PATIENT");
        return temp;
    }

    public String createStaff(String username, String fullName, String role, String actor) {
        return createStaff(username, fullName, role, "", "", actor);
    }

    /** Khóa tài khoản nghỉ việc. Không cho tự khóa mình, kẻo không còn admin nào vào được. */
    @Transactional
    public void setActive(String username, boolean active, Actor who) {
        if (username.equals(who.username())) {
            throw ApiException.badRequest("Không thể tự khóa tài khoản của mình");
        }
        if (db.update("UPDATE account SET active = ? WHERE username = ? AND role <> 'PATIENT'", active, username) == 0) {
            throw ApiException.notFound("Không tìm thấy tài khoản");
        }
        audit.log(who.username(), active ? "MO_TAI_KHOAN" : "KHOA_TAI_KHOAN", username, null);
    }

    @Transactional
    public String createStaff(String username, String fullName, String role, String department, String phone,
                              String actor) {
        String unit = department == null ? "" : department.strip();
        String tel = phone == null ? "" : phone.strip();
        if (unit.length() > 48 || !tel.isEmpty() && !tel.matches("0\\d{9}")) {
            throw ApiException.badRequest("Khoa quá dài hoặc số điện thoại không đúng 10 số");
        }
        if (!List.of("ADMIN", "STAFF", "DOCTOR").contains(role) || username == null
                || !username.matches("[a-z][a-z0-9.]{3,30}") || fullName == null || fullName.isBlank()) {
            throw ApiException.badRequest("Thông tin tài khoản không hợp lệ");
        }
        String temp = randomPassword();
        try {
            db.update("INSERT INTO account (username, password_hash, role, full_name, department, phone) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", username, encoder.encode(temp), role, fullName.strip(), unit, tel);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Tên đăng nhập đã có");
        }
        audit.log(actor, "TAO_TAI_KHOAN", username, role);
        return temp;
    }

    @Transactional
    public String resetPassword(String username, boolean patientOnly, String actor) {
        String temp = randomPassword();
        int n = db.update("UPDATE account SET password_hash = ?, must_change_password = TRUE, failed_count = 0, "
                + "locked_until = NULL WHERE username = ? AND (NOT ? OR role = 'PATIENT')",
                encoder.encode(temp), username, patientOnly);
        if (n == 0) {
            throw ApiException.notFound("Không tìm thấy tài khoản");
        }
        audit.log(actor, "CAP_LAI_MAT_KHAU", username, null);
        return temp;
    }

    private static String randomPassword() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            s.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        }
        return s.toString();
    }
}
```

Hàm `login` không có `@Transactional`. Nếu có, việc cộng số lần sai sẽ bị hủy theo khi ném lỗi 401, và không bao giờ khóa được ai.

## Bước 6. Hồ sơ bệnh nhân

`PatientService.java`:

```java
package com.hospital.backend.patient;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardProfile;
import com.hospital.contract.ProfileCodec;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientService {
    /** Phần hành chính do nhân viên y tế nhập. Dị ứng, bệnh nền thuộc về bác sĩ. */
    public record Input(String fullName, LocalDate birthDate, String gender, String hometown,
                        String insuranceNo, String phone, String address, String bloodType, byte[] photo,
                        String occupation, String emergencyName, String emergencyPhone,
                        LocalDate insuranceFrom, LocalDate insuranceTo) {
        /** Dạng ngắn, đủ những mục cô yêu cầu. */
        public Input(String fullName, LocalDate birthDate, String gender, String hometown, String insuranceNo,
                     String phone, String address, String bloodType, byte[] photo) {
            this(fullName, birthDate, gender, hometown, insuranceNo, phone, address, bloodType, photo,
                    "", "", "", null, null);
        }
    }

    private final JdbcTemplate db;
    private final SecretBox box;
    private final Audit audit;

    public PatientService(JdbcTemplate db, SecretBox box, Audit audit) {
        this.db = db;
        this.box = box;
        this.audit = audit;
    }

    @Transactional
    public String create(Input raw, String actor) {
        Input in = clean(raw);
        Long n = db.queryForObject("SELECT nextval('seq_patient')", Long.class);
        String code = String.format("BN%08d", n);
        db.update("INSERT INTO patient (code, full_name, birth_date, gender, hometown, insurance_no, phone, "
                        + "address, blood_type, photo, occupation, emergency_name, emergency_phone, insurance_from, "
                        + "insurance_to) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                code, in.fullName(), java.sql.Date.valueOf(in.birthDate()), in.gender(), in.hometown(),
                in.insuranceNo(), in.phone(), in.address(), in.bloodType(), in.photo(), in.occupation(),
                in.emergencyName(), in.emergencyPhone(), sqlDate(in.insuranceFrom()), sqlDate(in.insuranceTo()));
        audit.log(actor, "TAO_HO_SO", code, null);
        return code;
    }

    /** photo null nghĩa là giữ ảnh cũ. profile_version tăng để thẻ biết mà cập nhật. */
    @Transactional
    public void update(String code, Input raw, String actor) {
        Input in = clean(raw);
        int n = db.update("UPDATE patient SET full_name = ?, birth_date = ?, gender = ?, hometown = ?, "
                        + "insurance_no = ?, phone = ?, address = ?, blood_type = ?, photo = coalesce(?, photo), "
                        + "occupation = ?, emergency_name = ?, emergency_phone = ?, insurance_from = ?, insurance_to = ?, "
                        + "profile_version = profile_version + 1 WHERE code = ?",
                in.fullName(), java.sql.Date.valueOf(in.birthDate()), in.gender(), in.hometown(),
                in.insuranceNo(), in.phone(), in.address(), in.bloodType(), in.photo(),
                in.occupation(), in.emergencyName(), in.emergencyPhone(),
                sqlDate(in.insuranceFrom()), sqlDate(in.insuranceTo()), code);
        if (n == 0) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + code);
        }
        audit.log(actor, "SUA_HO_SO", code, null);
    }

    /** Chỉ VisitService gọi, sau khi đã kiểm tra bác sĩ được mở hồ sơ này. bloodType null là giữ nguyên. */
    @Transactional
    public void updateMedical(String code, String allergies, String chronic, String bloodType, String actor) {
        if (bloodType != null && !ProfileCodec.BLOOD.contains(bloodType)) {
            throw ApiException.badRequest("Nhóm máu không hợp lệ");
        }
        String a = text("Dị ứng", allergies, 0, 160);
        String c = text("Bệnh nền", chronic, 0, 160);
        db.update("UPDATE patient SET allergies_enc = ?, chronic_enc = ?, "
                        + "blood_type = coalesce(?, blood_type), profile_version = profile_version + 1 WHERE code = ?",
                box.encrypt(a, "patient|" + code + "|allergies"),
                box.encrypt(c, "patient|" + code + "|chronic"), bloodType, code);
        audit.log(actor, "SUA_THONG_TIN_Y_TE", code, null);
    }

    /** Phần hành chính đầy đủ cho nhân viên. Không có dị ứng, bệnh nền. */
    public Input details(String code) {
        List<Input> r = db.query("SELECT * FROM patient WHERE code = ?", (rs, i) -> new Input(
                rs.getString("full_name"), rs.getDate("birth_date").toLocalDate(), rs.getString("gender"),
                rs.getString("hometown"), rs.getString("insurance_no"), rs.getString("phone"),
                rs.getString("address"), rs.getString("blood_type"), rs.getBytes("photo"),
                rs.getString("occupation"), rs.getString("emergency_name"), rs.getString("emergency_phone"),
                localDate(rs.getDate("insurance_from")), localDate(rs.getDate("insurance_to"))), code);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + code);
        }
        return r.get(0);
    }

    private static java.sql.Date sqlDate(LocalDate d) {
        return d == null ? null : java.sql.Date.valueOf(d);
    }

    private static LocalDate localDate(java.sql.Date d) {
        return d == null ? null : d.toLocalDate();
    }

    public CardProfile profile(long patientId) {
        return one("SELECT * FROM patient WHERE id = ?", patientId);
    }

    public CardProfile profile(String code) {
        return one("SELECT * FROM patient WHERE code = ?", code);
    }

    private CardProfile one(String sql, Object key) {
        List<CardProfile> r = db.query(sql, mapper(), key);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân");
        }
        return r.get(0);
    }

    private RowMapper<CardProfile> mapper() {
        return (rs, i) -> {
            String code = rs.getString("code");
            return new CardProfile(code, rs.getString("full_name"), rs.getDate("birth_date").toLocalDate(),
                    rs.getString("hometown"), rs.getString("insurance_no"), rs.getString("gender"),
                    rs.getString("blood_type"), rs.getString("phone"), rs.getString("address"),
                    box.decrypt(rs.getBytes("allergies_enc"), "patient|" + code + "|allergies"),
                    box.decrypt(rs.getBytes("chronic_enc"), "patient|" + code + "|chronic"),
                    rs.getInt("profile_version"), rs.getBytes("photo"));
        };
    }

    // ---------- Kiểm tra dữ liệu ----------

    static Input clean(Input in) {
        if (in.birthDate() == null || in.birthDate().isAfter(LocalDate.now())
                || in.birthDate().isBefore(LocalDate.of(1900, 1, 1))) {
            throw ApiException.badRequest("Ngày sinh không hợp lệ");
        }
        String insurance = text("Mã thẻ BHYT", in.insuranceNo(), 0, 15).toUpperCase();
        if (!insurance.isEmpty() && !insurance.matches("[A-Z]{2}\\d{13}|\\d{10}")) {
            throw ApiException.badRequest("Mã thẻ BHYT gồm 2 chữ và 13 số, hoặc 10 số");
        }
        String phone = text("Số điện thoại", in.phone(), 1, 20).replace(" ", "");
        if (!phone.matches("0\\d{9}")) {
            throw ApiException.badRequest("Số điện thoại gồm 10 số, bắt đầu bằng 0");
        }
        String name = text("Họ tên", in.fullName(), 2, 64);
        if (!name.matches("[\\p{L}\\p{M} '.-]+")) {
            throw ApiException.badRequest("Họ tên chỉ gồm chữ cái và khoảng trắng");
        }
        if (!ProfileCodec.GENDERS.contains(in.gender())) {
            throw ApiException.badRequest("Giới tính không hợp lệ");
        }
        String blood = in.bloodType() == null ? "?" : in.bloodType();
        if (!ProfileCodec.BLOOD.contains(blood)) {
            throw ApiException.badRequest("Nhóm máu không hợp lệ");
        }
        byte[] photo = in.photo();
        if (photo != null && (photo.length > 6144 || photo.length < 4
                || (photo[0] & 0xFF) != 0xFF || (photo[1] & 0xFF) != 0xD8)) {
            throw ApiException.badRequest("Ảnh phải là JPEG, tối đa 6 KB");
        }
        String emergencyPhone = text("Điện thoại người liên hệ", in.emergencyPhone(), 0, 20).replace(" ", "");
        if (!emergencyPhone.isEmpty() && !emergencyPhone.matches("0\\d{9}")) {
            throw ApiException.badRequest("Điện thoại người liên hệ gồm 10 số, bắt đầu bằng 0");
        }
        LocalDate from = insurance.isEmpty() ? null : in.insuranceFrom();
        LocalDate to = insurance.isEmpty() ? null : in.insuranceTo();
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.badRequest("Ngày hết hạn BHYT phải sau ngày bắt đầu");
        }
        return new Input(name, in.birthDate(), in.gender(), text("Quê quán", in.hometown(), 1, 96),
                insurance.isEmpty() ? null : insurance, phone, text("Địa chỉ", in.address(), 0, 128), blood, photo,
                text("Nghề nghiệp", in.occupation(), 0, 64), text("Người liên hệ", in.emergencyName(), 0, 64),
                emergencyPhone, from, to);
    }

    /** Bỏ khoảng trắng thừa rồi kiểm tra độ dài theo BYTE, vì ô nhớ trên thẻ tính bằng byte. */
    static String text(String label, String s, int min, int maxBytes) {
        String v = s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
                .strip().replaceAll("\\s+", " ");
        if (v.length() < min) {
            throw ApiException.badRequest(label + " không được để trống");
        }
        if (v.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxBytes) {
            throw ApiException.badRequest(label + " quá dài");
        }
        return v;
    }
}
```

Kiểm tra dữ liệu ở đây là bản chính. Frontend kiểm lại chỉ để báo sớm. Họ tên được chuẩn hóa NFC, vì chữ "ễ" trong Unicode có hai cách viết, dài ngắn khác nhau.

## Bước 7. Khám bệnh và hóa đơn

`VisitService.java`:

```java
package com.hospital.backend.visit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardProfile;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VisitService {
    public static final int EXAM_FEE = 150; // tiền khám, 150.000 đồng

    public record Drug(long medicineId, int quantity, String dosage, String overrideReason) {
    }

    /** Khám lâm sàng. Mục nào không đo thì null. Cả gói được mã hóa trước khi lưu. */
    public record Detail(String symptoms, Integer pulse, Double temperature, String bloodPressure,
                         Double weight, Double height, String results, String advice) {
    }

    /** bloodType null là giữ nguyên. serviceIds là xét nghiệm, chụp chiếu đã chỉ định. */
    public record Exam(String diagnosis, List<Drug> drugs, String allergies, String chronic, String bloodType,
                       List<Long> serviceIds, Detail detail, LocalDate followUp) {
        public Exam(String diagnosis, List<Drug> drugs, String allergies, String chronic) {
            this(diagnosis, drugs, allergies, chronic, null, List.of(), null, null);
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate db;
    private final SecretBox box;
    private final PatientService patients;
    private final Audit audit;

    public VisitService(JdbcTemplate db, SecretBox box, PatientService patients, Audit audit) {
        this.db = db;
        this.box = box;
        this.patients = patients;
        this.audit = audit;
    }

    /** Nhân viên tiếp nhận. Có thẻ hay quên thẻ đều đi qua đây. */
    @Transactional
    public long open(String patientCode, String reason, String actor) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.badRequest("Phải ghi lý do khám");
        }
        try {
            Long id = db.queryForObject("INSERT INTO visit (patient_id, reason) "
                    + "SELECT id, ? FROM patient WHERE code = ? RETURNING id", Long.class, reason.strip(), patientCode);
            audit.log(actor, "TIEP_NHAN", patientCode, "lượt khám " + id);
            return id;
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Bệnh nhân đang có lượt khám chưa hoàn tất");
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + patientCode);
        }
    }

    /** Bác sĩ chỉ mở được hồ sơ của người đang chờ khám. Mỗi lần mở đều ghi nhật ký. */
    @Transactional
    public CardProfile openForDoctor(long visitId, String actor) {
        String code = waitingPatient(visitId, false);
        audit.log(actor, "XEM_HO_SO", code, "lượt khám " + visitId);
        return patients.profile(code);
    }

    /** Bệnh án cũ: người đang chờ khám thì xem hết để còn khám cho đúng. Trả về id bệnh nhân. */
    @Transactional
    public long openHistory(long visitId, String actor) {
        String code = waitingPatient(visitId, false);
        audit.log(actor, "XEM_BENH_AN_CU", code, "lượt khám " + visitId);
        return db.queryForObject("SELECT patient_id FROM visit WHERE id = ?", Long.class, visitId);
    }

    /** Lưu khám, kê đơn và tự lập hóa đơn trong cùng một transaction. */
    @Transactional
    public String finish(long visitId, Exam exam, long doctorId, String actor) {
        String code = waitingPatient(visitId, true);
        if (exam.diagnosis() == null || exam.diagnosis().isBlank()) {
            throw ApiException.badRequest("Phải ghi chẩn đoán");
        }
        if (exam.followUp() != null && exam.followUp().isBefore(LocalDate.now())) {
            throw ApiException.badRequest("Ngày tái khám phải từ hôm nay trở đi");
        }
        CardProfile before = patients.profile(code);
        boolean newBlood = exam.bloodType() != null && !exam.bloodType().equals(before.bloodType());
        if (!before.allergies().equals(exam.allergies()) || !before.chronic().equals(exam.chronic()) || newBlood) {
            patients.updateMedical(code, exam.allergies(), exam.chronic(), exam.bloodType(), actor);
        }
        // So với dị ứng MỚI, vì bác sĩ có thể vừa thêm
        List<String> allergies = split(patients.profile(code).allergies());

        int total = EXAM_FEE;
        List<Object[]> lines = new ArrayList<>();
        lines.add(new Object[]{"Tiền khám", 1, EXAM_FEE});
        for (long serviceId : new LinkedHashSet<>(exam.serviceIds() == null ? List.<Long>of() : exam.serviceIds())) {
            List<Map<String, Object>> r = db.queryForList(
                    "SELECT name, price FROM medical_service WHERE id = ? AND active", serviceId);
            if (r.isEmpty()) {
                throw ApiException.badRequest("Dịch vụ không hợp lệ");
            }
            db.update("INSERT INTO visit_service (visit_id, service_id) VALUES (?, ?)", visitId, serviceId);
            int price = (Integer) r.get(0).get("price");
            lines.add(new Object[]{r.get(0).get("name"), 1, price});
            total = Math.addExact(total, price);
        }
        for (Drug d : exam.drugs()) {
            List<Map<String, Object>> r = db.queryForList(
                    "SELECT name, price, allergy_group FROM medicine WHERE id = ? AND active", d.medicineId());
            if (r.isEmpty() || d.quantity() < 1 || d.quantity() > 500 || d.dosage() == null || d.dosage().isBlank()) {
                throw ApiException.badRequest("Đơn thuốc không hợp lệ");
            }
            String name = (String) r.get(0).get("name");
            String group = (String) r.get(0).get("allergy_group");
            boolean risky = group != null && allergies.contains(group.toLowerCase());
            if (risky && (d.overrideReason() == null || d.overrideReason().isBlank())) {
                throw ApiException.conflict("Bệnh nhân dị ứng nhóm " + group + ". Muốn kê " + name + " phải ghi lý do");
            }
            db.update("INSERT INTO prescription_item (visit_id, medicine_id, quantity, dosage, override_reason) "
                    + "VALUES (?, ?, ?, ?, ?)", visitId, d.medicineId(), d.quantity(), d.dosage().strip(),
                    risky ? d.overrideReason().strip() : null);
            int price = (Integer) r.get(0).get("price"); // giá lấy từ CSDL, không nhận từ web
            lines.add(new Object[]{name, d.quantity(), price});
            total = Math.addExact(total, Math.multiplyExact(price, d.quantity()));
        }
        db.update("UPDATE visit SET status = 'WAIT_PAY', doctor_id = ?, diagnosis_enc = ?, "
                        + "detail_enc = ?, follow_up = ? WHERE id = ?",
                doctorId, box.encrypt(exam.diagnosis().strip(), "visit|" + visitId + "|diagnosis"),
                box.encrypt(json(exam.detail()), "visit|" + visitId + "|detail"),
                exam.followUp() == null ? null : java.sql.Date.valueOf(exam.followUp()), visitId);
        String invoice = "HD" + String.format("%06d",
                db.queryForObject("SELECT nextval('seq_invoice')", Long.class));
        Long invoiceId = db.queryForObject("INSERT INTO invoice (code, visit_id, total) VALUES (?, ?, ?) RETURNING id",
                Long.class, invoice, visitId, total);
        for (Object[] l : lines) {
            db.update("INSERT INTO invoice_item (invoice_id, name, quantity, price) VALUES (?, ?, ?, ?)",
                    invoiceId, l[0], l[1], l[2]);
        }
        audit.log(actor, "KHAM_XONG", code, "hóa đơn " + invoice);
        return invoice;
    }

    /** Kiểm tra khoảng hợp lý để bắt lỗi gõ nhầm, ví dụ nhiệt độ 375 thay vì 37,5. */
    private static String json(Detail d) {
        if (d == null) {
            return null;
        }
        range("Mạch", d.pulse(), 20, 250);
        range("Nhiệt độ", d.temperature(), 30, 45);
        range("Cân nặng", d.weight(), 0.3, 400);
        range("Chiều cao", d.height(), 20, 250);
        if (d.bloodPressure() != null && !d.bloodPressure().isBlank()
                && !d.bloodPressure().matches("\\d{2,3}/\\d{2,3}")) {
            throw ApiException.badRequest("Huyết áp ghi dạng 120/80");
        }
        for (String s : new String[]{d.symptoms(), d.results(), d.advice()}) {
            if (s != null && s.length() > 2000) {
                throw ApiException.badRequest("Nội dung khám quá dài");
            }
        }
        try {
            return JSON.writeValueAsString(d);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void range(String label, Number n, double min, double max) {
        if (n != null && (n.doubleValue() < min || n.doubleValue() > max)) {
            throw ApiException.badRequest(label + " không hợp lý, hãy xem lại");
        }
    }

    private String waitingPatient(long visitId, boolean lock) {
        List<String> r = db.queryForList("SELECT p.code FROM visit v JOIN patient p ON p.id = v.patient_id "
                + "WHERE v.id = ? AND v.status = 'WAITING'" + (lock ? " FOR UPDATE OF v" : ""), String.class, visitId);
        if (r.isEmpty()) {
            throw ApiException.forbidden("Bệnh nhân này không có trong danh sách chờ khám");
        }
        return r.get(0);
    }

    static List<String> split(String text) {
        return Arrays.stream(text.split(",")).map(s -> s.strip().toLowerCase()).filter(s -> !s.isEmpty()).toList();
    }
}
```

Cảnh báo dị ứng so theo **nhóm thuốc**, nên bác sĩ phải ghi đúng tên nhóm như trong danh mục (ví dụ `Penicillin`). Ghi "dị ứng kháng sinh" thì hệ thống không nhận ra. Vì vậy màn hình bác sĩ có sẵn nút bấm cho từng nhóm trong danh mục.

## Bước 8. Trái tim của hệ thống: ba dịch vụ thẻ

### 8.1. `LedgerService`: sổ giao dịch

`LedgerService.java`:

```java
package com.hospital.backend.card;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardTx;
import com.hospital.contract.TxType;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Sổ giao dịch: chỉ nhận giao dịch có chữ ký đúng và nối tiếp giao dịch trước. */
@Service
public class LedgerService {
    public record Last(int seq, int balance) {
    }

    private final JdbcTemplate db;
    private final Audit audit;

    public LedgerService(JdbcTemplate db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    public Last last(long cardId) {
        List<Last> r = db.query("SELECT seq, balance FROM card_tx WHERE card_id = ? ORDER BY seq DESC LIMIT 1",
                (rs, i) -> new Last(rs.getInt(1), rs.getInt(2)), cardId);
        return r.isEmpty() ? new Last(0, 0) : r.get(0);
    }

    /** Gọi trong transaction. Trả true nếu ghi mới, false nếu giao dịch này đã có trong sổ. */
    public boolean record(long cardId, String cardCode, byte[] publicKey, byte[] payload, byte[] signature) {
        // Khóa dòng thẻ để hai yêu cầu cùng lúc phải xếp hàng
        db.queryForObject("SELECT id FROM card WHERE id = ? FOR UPDATE", Long.class, cardId);
        if (payload == null || signature == null || !CardCrypto.verify(publicKey, payload, signature)) {
            throw ApiException.badRequest("Chữ ký giao dịch của thẻ không đúng");
        }
        CardTx tx = CardTx.decode(payload);
        if (!tx.cardCode().equals(cardCode)) {
            throw ApiException.badRequest("Giao dịch không thuộc thẻ này");
        }
        Last last = last(cardId);
        if (tx.seq() <= last.seq()) {
            byte[] old = db.queryForObject("SELECT payload FROM card_tx WHERE card_id = ? AND seq = ?",
                    byte[].class, cardId, tx.seq());
            if (!Arrays.equals(old, payload)) {
                throw ApiException.conflict("Thẻ có giao dịch khác với sổ, cần kiểm tra thủ công");
            }
            return false;
        }
        if (tx.seq() != last.seq() + 1
                || tx.balance() != last.balance() + tx.type().sign * tx.amount()) {
            throw ApiException.conflict("Giao dịch không khớp sổ, cần kiểm tra thủ công");
        }
        Long commandId = findCommand(cardId, tx);
        db.update("INSERT INTO card_tx (card_id, seq, type, amount, balance, code, payload, signature) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                cardId, tx.seq(), tx.type().name(), tx.amount(), tx.balance(), tx.code(), payload, signature);
        db.update("UPDATE card_command SET status = 'DONE' WHERE id = ?", commandId);
        applyEffect(cardId, tx);
        audit.log("THE " + cardCode, tx.type().name(), tx.code(),
                "số tiền " + tx.amount() + ", số dư " + tx.balance());
        return true;
    }

    private Long findCommand(long cardId, CardTx tx) {
        List<Long> ids = db.queryForList("SELECT id FROM card_command WHERE card_id = ? AND kind = ? "
                        + "AND code = ? AND amount = ? AND status IN ('CLAIMED', 'FAILED') ORDER BY id DESC LIMIT 1",
                Long.class, cardId, tx.type().name(), tx.code(), tx.amount());
        if (ids.isEmpty()) {
            throw ApiException.conflict("Không có lệnh nào ứng với giao dịch " + tx.code());
        }
        return ids.get(0);
    }

    private void applyEffect(long cardId, CardTx tx) {
        if (tx.type() == TxType.PAY) {
            int n = db.update("UPDATE invoice SET status = 'PAID', paid_method = 'CARD', paid_at = now() "
                    + "WHERE code = ? AND total = ? AND status <> 'PAID'", tx.code(), tx.amount());
            if (n == 0) { // ví dụ nhân viên đã thu tiền mặt trong lúc chờ
                audit.log("HE THONG", "TRA_HAI_LAN", tx.code(), "Hóa đơn đã trả trước đó, cần hoàn tiền");
            }
            db.update("UPDATE visit SET status = 'DONE' WHERE status = 'WAIT_PAY' "
                    + "AND id = (SELECT visit_id FROM invoice WHERE code = ?)", tx.code());
        } else if (tx.type() == TxType.TRANSFER) {
            db.update("UPDATE card SET moved_by = ? WHERE status = 'REPLACED' AND moved_by IS NULL "
                    + "AND patient_id = (SELECT patient_id FROM card WHERE id = ?)", tx.code(), cardId);
        }
    }

    /** Thẻ vừa chứng minh không còn giao dịch treo, nên các lệnh dang dở chắc chắn chưa trừ tiền. */
    public void releaseUnfinished(long cardId, String note) {
        db.update("UPDATE invoice SET status = 'UNPAID' WHERE status = 'PROCESSING' AND code IN "
                + "(SELECT code FROM card_command WHERE card_id = ? AND kind = 'PAY' AND status = 'CLAIMED')", cardId);
        db.update("UPDATE card_command SET status = 'FAILED', note = ? WHERE card_id = ? AND status = 'CLAIMED' "
                + "AND kind IN ('TOPUP', 'PAY', 'REFUND', 'TRANSFER')", note, cardId);
    }
}
```

Một giao dịch muốn vào sổ phải qua năm cửa: chữ ký đúng, đúng thẻ, số thứ tự nối tiếp, số dư khớp phép tính, có lệnh tương ứng.

`record` gặp giao dịch đã có thì trả `false` chứ không báo lỗi. Nhờ vậy trạm gửi lại bao nhiêu lần cũng an toàn.

### 8.2. `StationService`: phía trạm thẻ

`StationService.java`:

```java
package com.hospital.backend.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.SecretBox;
import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardProfile;
import com.hospital.contract.Order;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Kind;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.contract.TxType;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Phía trạm thẻ: lấy lệnh, chứng minh thẻ thật, nhận dữ liệu, báo kết quả. */
@Service
public class StationService {
    private static final ObjectMapper JSON = new ObjectMapper();

    record CardRow(long id, long patientId, String code, byte[] publicKey, String status) {
    }

    record Row(long id, Kind kind, Long patientId, Long cardId, int amount, String code, String status,
               boolean expired) {
    }

    private final JdbcTemplate db;
    private final SecretBox box;
    private final LedgerService ledger;
    private final PatientService patients;
    private final Audit audit;

    public StationService(JdbcTemplate db, SecretBox box, LedgerService ledger,
                          PatientService patients, Audit audit) {
        this.db = db;
        this.box = box;
        this.ledger = ledger;
        this.patients = patients;
        this.audit = audit;
    }

    /** Lệnh đang chờ lâu nhất của quầy này, hoặc null. */
    public Command next(long stationId) {
        List<Command> r = db.query("SELECT c.id, c.kind, p.full_name, d.code, c.amount, c.code FROM card_command c "
                        + "LEFT JOIN patient p ON p.id = c.patient_id LEFT JOIN card d ON d.id = c.card_id "
                        + "WHERE c.station_id = ? AND c.status = 'PENDING' AND c.expires_at > now() ORDER BY c.id LIMIT 1",
                (rs, i) -> new Command(rs.getLong(1), Kind.valueOf(rs.getString(2)), rs.getString(3),
                        rs.getString(4), rs.getInt(5), rs.getString(6)), stationId);
        return r.isEmpty() ? null : r.get(0);
    }

    @Transactional
    public Challenge challenge(long stationId) {
        byte[] nonce = SecretBox.random(32);
        db.update("DELETE FROM challenge WHERE expires_at <= now()");
        String id = db.queryForObject("INSERT INTO challenge (station_id, nonce) VALUES (?, ?) RETURNING id::text",
                String.class, stationId, nonce);
        return new Challenge(id, nonce);
    }

    @Transactional
    public Claim claim(long stationId, long id, Proof proof) {
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) || c.expired()) {
            throw ApiException.conflict("Lệnh đã dùng hoặc đã hết hạn");
        }
        if (c.kind() == Kind.ISSUE) {
            return claimIssue(c);
        }
        CardRow card = prove(stationId, proof);
        if (c.cardId() != null && c.cardId() != card.id()) {
            throw ApiException.conflict("Thẻ đang cắm không phải thẻ của lệnh này");
        }
        byte[] puk = null;
        byte[] order = null;
        byte[] signature = null;
        switch (c.kind()) {
            case RESET_PIN -> puk = box.puk(card.code());
            case TOPUP, TRANSFER -> {
                int seq = ledger.last(card.id()).seq() + 1;
                order = new Order(TxType.valueOf(c.kind().name()), card.code(), seq, c.amount(), c.code()).encode();
                signature = box.signOrder(order);
                db.update("UPDATE card_command SET order_seq = ? WHERE id = ?", seq, id);
            }
            case PAY -> {
                int n = db.update("UPDATE invoice SET status = 'PROCESSING' WHERE code = ? AND status = 'UNPAID' "
                        + "AND total = ?", c.code(), c.amount());
                if (n == 0) {
                    throw ApiException.conflict("Hóa đơn đã trả hoặc đã đổi số tiền");
                }
            }
            default -> { }
        }
        db.update("UPDATE card_command SET status = 'CLAIMED', card_id = ?, patient_id = ? WHERE id = ?",
                card.id(), card.patientId(), id);
        return new Claim(view(c, card), null, puk, null, order, signature);
    }

    private Claim claimIssue(Row c) {
        // Lần cấp trước bị bỏ dở thì hủy mã cũ, không dùng lại
        db.update("UPDATE card SET status = 'VOID' WHERE patient_id = ? AND status = 'ISSUING'", c.patientId());
        String code = db.queryForObject("SELECT 'HC' || to_char(now(), 'YY') || lpad(nextval('seq_card')::text, 6, '0')",
                String.class);
        Long cardId = db.queryForObject("INSERT INTO card (code, patient_id, status, replaces_id) VALUES (?, ?, 'ISSUING', "
                        + "(SELECT id FROM card WHERE patient_id = ? AND status = 'LOCKED' ORDER BY id DESC LIMIT 1)) "
                        + "RETURNING id", Long.class, code, c.patientId(), c.patientId());
        db.update("UPDATE card_command SET status = 'CLAIMED', card_id = ? WHERE id = ?", cardId, c.id());
        CardProfile p = patients.profile(c.patientId());
        return new Claim(new Command(c.id(), c.kind(), p.fullName(), code, 0, null),
                box.serverPublicKey(), box.puk(code), p, null, null);
    }

    @Transactional
    public CompleteResult complete(long stationId, long id, CompleteRequest r) {
        Row c = lock(stationId, id);
        if (!"CLAIMED".equals(c.status()) && !"DONE".equals(c.status())) {
            throw ApiException.conflict("Lệnh không ở trạng thái đang làm");
        }
        if (c.kind() == Kind.ISSUE) {
            finishIssue(stationId, c, r);
            return new CompleteResult(null);
        }
        if (c.kind() == Kind.CHECK_IN || c.kind() == Kind.RESET_PIN || c.kind() == Kind.CHANGE_PIN) {
            db.update("UPDATE card_command SET status = 'DONE' WHERE id = ?", id);
            return new CompleteResult(null);
        }
        if (c.kind() == Kind.VIEW) {
            db.update("UPDATE card_command SET status = 'DONE', result = ? WHERE id = ?", viewJson(r), id);
            return new CompleteResult(null);
        }
        CardRow card = cardById(c.cardId());
        ledger.record(card.id(), card.code(), card.publicKey(), r.tx(), r.signature());
        CardProfile p = patients.profile(card.patientId());
        boolean stale = r.profileVersion() == null || r.profileVersion() != p.version();
        return new CompleteResult(stale ? p : null);
    }

    private void finishIssue(long stationId, Row c, CompleteRequest r) {
        if ("DONE".equals(c.status())) {
            return; // trạm gửi lại vì lần trước mất mạng
        }
        CardRow card = cardById(c.cardId());
        if (!"ISSUING".equals(card.status()) || r.proof() == null || !card.code().equals(r.proof().cardCode())) {
            throw ApiException.conflict("Thẻ không khớp lệnh cấp");
        }
        // Thẻ phải ký được bằng đúng khóa riêng ứng với khóa công khai nó vừa đưa
        checkSignature(stationId, r.proof(), r.publicKey());
        db.update("UPDATE card SET status = 'REPLACED' WHERE patient_id = ? AND status = 'LOCKED'", c.patientId());
        db.queryForList("SELECT id FROM card WHERE patient_id = ? AND status = 'REPLACED'", Long.class, c.patientId())
                .forEach(old -> ledger.releaseUnfinished(old, "Thẻ đã bị thay"));
        db.update("UPDATE card SET status = 'ACTIVE', public_key = ?, pin_key = ? WHERE id = ?",
                r.publicKey(), r.pinKey(), card.id());
        db.update("UPDATE card_command SET status = 'DONE' WHERE id = ?", c.id());
        audit.log("QUAY " + stationId, "THE_KICH_HOAT", card.code(), null);
    }

    // ---------- PIN nhập trên web ----------

    /** Thẻ đúng người đã ở đầu đọc và vừa sinh số ngẫu nhiên: mở yêu cầu cho web bệnh nhân. */
    @Transactional
    public void pinRequest(long stationId, long id, PinRequest r) {
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) || c.expired() || !c.kind().webPin()) {
            throw ApiException.conflict("Lệnh đã dùng hoặc đã hết hạn");
        }
        CardRow card = prove(stationId, r.proof());
        if (c.cardId() != null && c.cardId() != card.id()) {
            throw ApiException.conflict("Thẻ đang cắm không phải thẻ của lệnh này");
        }
        if (r.nonce() == null || r.nonce().length != 16) {
            throw ApiException.badRequest("Số ngẫu nhiên của thẻ không hợp lệ");
        }
        int n = db.update("UPDATE card_command SET pin_state = 'WAITING', pin_nonce = ?, pin_cipher = NULL, "
                + "note = left(?, 200), card_id = ?, patient_id = ?, "
                + "expires_at = greatest(expires_at, now() + INTERVAL '2 minutes') "
                + "WHERE id = ? AND EXISTS (SELECT 1 FROM card WHERE id = ? AND pin_key IS NOT NULL)",
                r.nonce(), r.note(), card.id(), card.patientId(), id, card.id());
        if (n == 0) {
            throw ApiException.conflict("Thẻ cấp trước khi có chức năng nhập PIN trên web, hãy nhập tại quầy");
        }
    }

    /** Trạm hỏi bệnh nhân đã nhập PIN chưa. Bản mã chỉ đưa một lần rồi xóa. */
    @Transactional
    public PinReply pinPoll(long stationId, long id) {
        List<Map<String, Object>> r = db.queryForList("SELECT status, expires_at <= now() AS expired, pin_state, pin_cipher "
                + "FROM card_command WHERE id = ? AND station_id = ? FOR UPDATE", id, stationId);
        if (r.isEmpty() || !"PENDING".equals(r.get(0).get("status")) || (Boolean) r.get(0).get("expired")) {
            return new PinReply("GONE", null);
        }
        String state = (String) r.get(0).get("pin_state");
        if ("READY".equals(state)) {
            db.update("UPDATE card_command SET pin_state = 'USED', pin_cipher = NULL WHERE id = ?", id);
            return new PinReply("READY", (byte[]) r.get(0).get("pin_cipher"));
        }
        return new PinReply("REJECTED".equals(state) ? "REJECTED" : "WAITING", null);
    }

    @Transactional
    public void pinLocal(long stationId, long id) {
        db.update("UPDATE card_command SET pin_state = 'LOCAL', pin_nonce = NULL, pin_cipher = NULL "
                + "WHERE id = ? AND station_id = ? AND status = 'PENDING'", id, stationId);
    }

    /** Hồ sơ đọc từ chip, gửi cho web bệnh nhân một lần. */
    private static String viewJson(CompleteRequest r) {
        CardProfile p = r.cardProfile();
        if (p == null) {
            throw ApiException.badRequest("Thiếu hồ sơ đọc từ thẻ");
        }
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("patientCode", p.patientCode());
        m.put("fullName", p.fullName());
        m.put("birthDate", p.birthDate().toString());
        m.put("hometown", p.hometown());
        m.put("insuranceNo", p.insuranceNo());
        m.put("gender", p.gender());
        m.put("bloodType", p.bloodType());
        m.put("phone", p.phone());
        m.put("address", p.address());
        m.put("allergies", p.allergies());
        m.put("chronic", p.chronic());
        m.put("photo", p.photo());
        m.put("balance", r.balance());
        try {
            return JSON.writeValueAsString(m);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Trạm chỉ gọi khi chắc chắn thẻ CHƯA đổi số dư (thẻ từ chối, bệnh nhân bấm hủy). */
    @Transactional
    public void fail(long stationId, long id, String reason) {
        Row c = lock(stationId, id);
        if (!"PENDING".equals(c.status()) && !"CLAIMED".equals(c.status())) {
            return;
        }
        if (c.kind() == Kind.PAY) {
            db.update("UPDATE invoice SET status = 'UNPAID' WHERE code = ? AND status = 'PROCESSING'", c.code());
        }
        if (c.kind() == Kind.ISSUE && c.cardId() != null) {
            db.update("UPDATE card SET status = 'VOID' WHERE id = ? AND status = 'ISSUING'", c.cardId());
        }
        db.update("UPDATE card_command SET status = 'FAILED', note = left(?, 200) WHERE id = ?", reason, id);
    }

    /** Gửi giao dịch cuối của thẻ lên đối chiếu, làm trước mọi lệnh tiền. */
    @Transactional
    public void sync(long stationId, SyncRequest r) {
        CardRow card = prove(stationId, r.proof());
        LedgerService.Last last = ledger.last(card.id());
        if (r.tx() == null) {
            if (last.seq() != 0) {
                throw ApiException.conflict("Thẻ báo chưa có giao dịch nhưng sổ đã có, cần kiểm tra thủ công");
            }
        } else if (!ledger.record(card.id(), card.code(), card.publicKey(), r.tx(), r.signature())
                && com.hospital.contract.CardTx.decode(r.tx()).seq() != last.seq()) {
            throw ApiException.conflict("Thẻ có số thứ tự cũ hơn sổ, cần kiểm tra thủ công");
        }
        ledger.releaseUnfinished(card.id(), "Thẻ chưa thực hiện lệnh này");
    }

    // ---------- Phần chung ----------

    private CardRow prove(long stationId, Proof proof) {
        if (proof == null) {
            throw ApiException.badRequest("Thiếu bằng chứng thẻ thật");
        }
        List<CardRow> r = cards("code = ?", proof.cardCode());
        if (r.isEmpty()) {
            throw ApiException.forbidden("Thẻ không do bệnh viện phát hành");
        }
        CardRow card = r.get(0);
        checkSignature(stationId, proof, card.publicKey());
        if (!"ACTIVE".equals(card.status())) {
            throw ApiException.forbidden("Thẻ đã bị khóa hoặc đã bị thay bằng thẻ khác");
        }
        return card;
    }

    /** DELETE ... RETURNING vừa lấy vừa xóa, nên một số ngẫu nhiên không dùng được hai lần. */
    private void checkSignature(long stationId, Proof p, byte[] publicKey) {
        List<byte[]> nonce = db.query("DELETE FROM challenge WHERE id = ?::uuid AND station_id = ? "
                + "AND expires_at > now() RETURNING nonce", (rs, i) -> rs.getBytes(1), p.challengeId(), stationId);
        if (nonce.isEmpty()) {
            throw ApiException.conflict("Số ngẫu nhiên đã dùng hoặc hết hạn, hãy thử lại");
        }
        if (publicKey == null || !CardCrypto.verify(publicKey,
                CardCrypto.authMessage(p.cardCode(), nonce.get(0)), p.signature())) {
            throw ApiException.forbidden("Thẻ giả hoặc chữ ký sai");
        }
    }

    private Row lock(long stationId, long id) {
        List<Row> r = db.query("SELECT *, expires_at <= now() AS expired FROM card_command "
                        + "WHERE id = ? AND station_id = ? FOR UPDATE",
                (rs, i) -> new Row(rs.getLong("id"), Kind.valueOf(rs.getString("kind")),
                        (Long) rs.getObject("patient_id"), (Long) rs.getObject("card_id"), rs.getInt("amount"),
                        rs.getString("code"), rs.getString("status"), rs.getBoolean("expired")), id, stationId);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy lệnh ở quầy này");
        }
        return r.get(0);
    }

    private CardRow cardById(long id) {
        return cards("id = ?", id).get(0);
    }

    private List<CardRow> cards(String where, Object value) {
        return db.query("SELECT id, patient_id, code, public_key, status FROM card WHERE " + where,
                (rs, i) -> new CardRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBytes(4),
                        rs.getString(5)), value);
    }

    private Command view(Row c, CardRow card) {
        String name = db.queryForObject("SELECT full_name FROM patient WHERE id = ?", String.class, card.patientId());
        return new Command(c.id(), c.kind(), name, card.code(), c.amount(), c.code());
    }
}
```

`checkSignature` lấy số ngẫu nhiên bằng `DELETE ... RETURNING`, một câu SQL vừa lấy vừa xóa. Hai yêu cầu cùng lúc thì chỉ một yêu cầu lấy được.

### 8.3. `CommandService`: phía web

`CommandService.java`:

```java
package com.hospital.backend.card;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import com.hospital.contract.StationApi.Kind;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Phía web: nhân viên và admin tạo lệnh. Trạm thẻ sẽ lấy lệnh về làm. */
@Service
public class CommandService {
    public record Status(long id, String kind, String status, String note, String patientCode, String code) {
    }

    private record CardRow(long id, long patientId, String code, String status) {
    }

    private final JdbcTemplate db;
    private final LedgerService ledger;
    private final Audit audit;

    public CommandService(JdbcTemplate db, LedgerService ledger, Audit audit) {
        this.db = db;
        this.ledger = ledger;
        this.audit = audit;
    }

    // ---------- Admin ----------

    /** Cấp lần đầu và cấp lại dùng chung. Thẻ cũ bị khóa ngay, và thành REPLACED khi thẻ mới xong. */
    @Transactional
    public long issue(String patientCode, long stationId, String reason, long accountId, String actor) {
        long patientId = patientId(patientCode);
        Integer used = db.queryForObject("SELECT count(*) FROM card WHERE patient_id = ? "
                + "AND status IN ('ACTIVE', 'LOCKED', 'REPLACED')", Integer.class, patientId);
        if (used > 0) {
            requireReason(reason);
        }
        db.update("UPDATE card SET status = 'LOCKED' WHERE patient_id = ? AND status = 'ACTIVE'", patientId);
        audit.log(actor, used > 0 ? "CAP_LAI_THE" : "CAP_THE", patientCode, reason);
        return insert(Kind.ISSUE, stationId, patientId, null, 0, null, accountId);
    }

    @Transactional
    public long resetPin(String patientCode, long stationId, String reason, long accountId, String actor) {
        requireReason(reason);
        CardRow card = activeCard(patientCode);
        audit.log(actor, "DAT_LAI_PIN", card.code(), reason);
        return insert(Kind.RESET_PIN, stationId, card.patientId(), card.id(), 0, null, accountId);
    }

    @Transactional
    public void setLocked(String patientCode, boolean locked, String actor) {
        int n = db.update("UPDATE card SET status = ? WHERE status = ? AND patient_id = ?",
                locked ? "LOCKED" : "ACTIVE", locked ? "ACTIVE" : "LOCKED", patientId(patientCode));
        if (n == 0) {
            throw ApiException.conflict(locked ? "Bệnh nhân không có thẻ nào đang hoạt động"
                    : "Thẻ không bị khóa trên hệ thống. Nếu thẻ báo khóa vì sai PIN 3 lần "
                    + "thì khóa nằm trong chip, hãy bấm Đặt lại PIN");
        }
        audit.log(actor, locked ? "KHOA_THE" : "MO_KHOA_THE", patientCode, null);
    }

    // ---------- Nhân viên y tế ----------

    @Transactional
    public long checkIn(long stationId, long accountId) {
        return insert(Kind.CHECK_IN, stationId, null, null, 0, null, accountId);
    }

    @Transactional
    public long topup(String patientCode, int amount, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        if (amount <= 0 || ledger.last(card.id()).balance() + amount > 30000) {
            throw ApiException.badRequest("Số tiền không hợp lệ hoặc vượt hạn mức ví 30 triệu đồng");
        }
        String code = nextCode("NT", "seq_topup");
        audit.log(actor, "LAP_LENH_NAP", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.TOPUP, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    @Transactional
    public long refund(String patientCode, int amount, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        if (amount <= 0 || amount > ledger.last(card.id()).balance()) {
            throw ApiException.badRequest("Số tiền hoàn không hợp lệ hoặc vượt số dư");
        }
        String code = nextCode("HT", "seq_refund");
        audit.log(actor, "LAP_PHIEU_HOAN", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.REFUND, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    @Transactional
    public long pay(String invoiceCode, long stationId, long accountId) {
        List<Map<String, Object>> r = db.queryForList("SELECT i.total, i.status, p.code AS patient FROM invoice i "
                + "JOIN visit v ON v.id = i.visit_id JOIN patient p ON p.id = v.patient_id WHERE i.code = ?", invoiceCode);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hóa đơn " + invoiceCode);
        }
        if (!"UNPAID".equals(r.get(0).get("status"))) {
            throw ApiException.conflict("Hóa đơn đã trả hoặc đang xử lý");
        }
        CardRow card = activeCard((String) r.get(0).get("patient"));
        int total = (Integer) r.get(0).get("total");
        if (total > ledger.last(card.id()).balance()) {
            throw ApiException.conflict("Số dư không đủ, hãy nạp thêm hoặc thu tiền mặt");
        }
        return insert(Kind.PAY, stationId, card.patientId(), card.id(), total, invoiceCode, accountId);
    }

    /** Thu tiền mặt. Hóa đơn PROCESSING thì không cho, vì thẻ có thể đã bị trừ. */
    @Transactional
    public void payCash(String invoiceCode, String actor) {
        Integer waiting = db.queryForObject("SELECT count(*) FROM card_command WHERE code = ? AND kind = 'PAY' "
                + "AND status = 'PENDING' AND expires_at > now()", Integer.class, invoiceCode);
        if (waiting > 0) {
            throw ApiException.conflict("Đang chờ bệnh nhân bấm PIN tại quầy");
        }
        int n = db.update("UPDATE invoice SET status = 'PAID', paid_method = 'CASH', paid_at = now() "
                + "WHERE code = ? AND status = 'UNPAID'", invoiceCode);
        if (n == 0) {
            throw ApiException.conflict("Hóa đơn đã trả hoặc đang chờ thẻ xác nhận");
        }
        db.update("UPDATE visit SET status = 'DONE' WHERE id = (SELECT visit_id FROM invoice WHERE code = ?)", invoiceCode);
        audit.log(actor, "THU_TIEN_MAT", invoiceCode, null);
    }

    /** Chuyển số dư các thẻ đã bị thay sang thẻ mới. Số tiền do máy chủ tính từ sổ. */
    @Transactional
    public long transfer(String patientCode, long stationId, long accountId, String actor) {
        CardRow card = activeCard(patientCode);
        int amount = db.queryForObject("SELECT coalesce(sum(t.balance), 0) FROM card c JOIN LATERAL "
                + "(SELECT balance FROM card_tx WHERE card_id = c.id ORDER BY seq DESC LIMIT 1) t ON TRUE "
                + "WHERE c.patient_id = ? AND c.status = 'REPLACED' AND c.moved_by IS NULL", Integer.class, card.patientId());
        if (amount == 0) {
            throw ApiException.conflict("Không có số dư nào cần chuyển");
        }
        String code = nextCode("CS", "seq_transfer");
        audit.log(actor, "CHUYEN_SO_DU", code, card.code() + ", " + amount + " nghìn đồng");
        return insert(Kind.TRANSFER, stationId, card.patientId(), card.id(), amount, code, accountId);
    }

    /** Gửi lại lệnh đã thất bại hoặc hết hạn, giữ nguyên mã. Tiền mặt đã nhận không phải thu lần nữa. */
    @Transactional
    public long resend(long id, long accountId) {
        List<Map<String, Object>> r = db.queryForList("SELECT * FROM card_command c WHERE id = ? "
                + "AND kind IN ('TOPUP', 'REFUND', 'TRANSFER') AND (status IN ('FAILED', 'EXPIRED') "
                + "OR status = 'PENDING' AND expires_at <= now()) "
                + "AND NOT EXISTS (SELECT 1 FROM card_tx t WHERE t.code = c.code) "
                + "AND NOT EXISTS (SELECT 1 FROM card_command n WHERE n.code = c.code AND n.id > c.id)", id);
        if (r.isEmpty()) {
            throw ApiException.conflict("Lệnh này không gửi lại được");
        }
        Map<String, Object> c = r.get(0);
        return insert(Kind.valueOf((String) c.get("kind")), ((Number) c.get("station_id")).longValue(),
                ((Number) c.get("patient_id")).longValue(), ((Number) c.get("card_id")).longValue(),
                (Integer) c.get("amount"), (String) c.get("code"), accountId);
    }

    public Status status(long id) {
        List<Status> r = db.query("SELECT c.id, c.kind, CASE WHEN c.status = 'PENDING' AND c.expires_at <= now() "
                        + "THEN 'EXPIRED' ELSE c.status END, c.note, p.code, c.code FROM card_command c "
                        + "LEFT JOIN patient p ON p.id = c.patient_id WHERE c.id = ?",
                (rs, i) -> new Status(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6)), id);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy lệnh");
        }
        return r.get(0);
    }

    // ---------- Phần chung ----------

    private long insert(Kind kind, long stationId, Long patientId, Long cardId, int amount, String code, long by) {
        db.update("UPDATE card_command SET status = 'EXPIRED' WHERE status = 'PENDING' AND expires_at <= now()");
        try {
            return db.queryForObject("INSERT INTO card_command (kind, station_id, patient_id, card_id, amount, code, "
                            + "created_by) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class,
                    kind.name(), stationId, patientId, cardId, amount, code, by);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Thẻ này đang có một lệnh tiền chưa xong");
        }
    }

    private String nextCode(String prefix, String sequence) {
        return prefix + String.format("%06d", db.queryForObject("SELECT nextval(?::regclass)", Long.class, sequence));
    }

    private long patientId(String code) {
        // Nhận cả mã bệnh nhân (BN...) lẫn mã thẻ (HC...), kể cả thẻ cũ đã bị thay
        String c = code == null ? "" : code.strip().toUpperCase();
        List<Long> r = db.queryForList("SELECT id FROM patient WHERE code = ? "
                + "UNION SELECT patient_id FROM card WHERE code = ?", Long.class, c, c);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân hay thẻ nào có mã " + c);
        }
        return r.get(0);
    }

    private CardRow activeCard(String patientCode) {
        List<CardRow> r = db.query("SELECT id, patient_id, code, status FROM card WHERE patient_id = ? "
                        + "AND status = 'ACTIVE'", (rs, i) -> new CardRow(rs.getLong(1), rs.getLong(2),
                        rs.getString(3), rs.getString(4)), patientId(patientCode));
        if (r.isEmpty()) {
            throw ApiException.conflict("Bệnh nhân chưa có thẻ hoạt động, hoặc thẻ đang bị khóa");
        }
        return r.get(0);
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.strip().length() < 5) {
            throw ApiException.badRequest("Phải ghi lý do");
        }
    }
}
```

**Một trường hợp cần biết trước:** lệnh kẹt ở `CLAIMED` (mạng đứt) thì thẻ đó không tạo được lệnh tiền mới, web báo "đang có một lệnh tiền chưa xong". Cách gỡ: cắm lại thẻ, bấm "Xem thẻ của tôi" và nhập PIN. Trạm sẽ gửi giao dịch cuối lên, lệnh tự thành `DONE` hoặc `FAILED`.

### 8.4. `PatientRequestService`: bệnh nhân nhập PIN trên web

Máy chủ chỉ cất và chuyển bản mã PIN, không giải được. Đọc `09-PIN-TREN-WEB.md` trước.

`PatientRequestService.java`:

```java
package com.hospital.backend.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phía web bệnh nhân: thấy yêu cầu từ quầy, gửi PIN đã mã hóa, tự bấm đọc thẻ hoặc đổi PIN.
 * Máy chủ chỉ cất và chuyển bản mã, không giải mã được.
 */
@Service
public class PatientRequestService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate db;
    private final Audit audit;

    public PatientRequestService(JdbcTemplate db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    /** Yêu cầu đang chờ chính bệnh nhân này nhập PIN. Chỉ có khi thẻ của họ đang ở đầu đọc. */
    public List<Map<String, Object>> pending(long patientId) {
        List<Map<String, Object>> r = db.queryForList("SELECT c.id, c.kind, c.amount, c.code, c.note, "
                + "s.name AS \"station\", d.code AS \"cardCode\", c.pin_nonce AS \"nonce\", d.pin_key AS \"pinKey\", "
                + "greatest(0, extract(epoch FROM c.expires_at - now()))::int AS \"seconds\" FROM card_command c "
                + "JOIN card d ON d.id = c.card_id JOIN station s ON s.id = c.station_id "
                + "WHERE c.patient_id = ? AND c.status = 'PENDING' AND c.pin_state = 'WAITING' "
                + "AND c.expires_at > now() ORDER BY c.id", patientId);
        for (Map<String, Object> m : r) {
            if ("PAY".equals(m.get("kind"))) {
                m.put("lines", db.queryForList("SELECT l.name, l.quantity, l.price FROM invoice_item l "
                        + "JOIN invoice i ON i.id = l.invoice_id WHERE i.code = ? ORDER BY l.id", m.get("code")));
            }
        }
        return r;
    }

    @Transactional
    public void answer(long patientId, long id, byte[] cipher, String actor) {
        if (cipher == null || cipher.length != 256) {
            throw ApiException.badRequest("PIN chưa được mã hóa đúng cách");
        }
        int n = db.update("UPDATE card_command SET pin_state = 'READY', pin_cipher = ?, pin_nonce = NULL "
                + "WHERE id = ? AND patient_id = ? AND status = 'PENDING' AND pin_state = 'WAITING' "
                + "AND expires_at > now()", cipher, id, patientId);
        if (n == 0) {
            throw ApiException.conflict("Yêu cầu đã hết hạn hoặc đã được xử lý");
        }
        audit.log(actor, "NHAP_PIN_TREN_WEB", "lệnh " + id, null);
    }

    @Transactional
    public void reject(long patientId, long id, String actor) {
        int n = db.update("UPDATE card_command SET pin_state = 'REJECTED', pin_nonce = NULL "
                + "WHERE id = ? AND patient_id = ? AND status = 'PENDING' AND pin_state = 'WAITING'", id, patientId);
        if (n == 0) {
            throw ApiException.conflict("Yêu cầu đã hết hạn hoặc đã được xử lý");
        }
        audit.log(actor, "TU_CHOI_TREN_WEB", "lệnh " + id, null);
    }

    /** Bệnh nhân tự bấm đọc thẻ (VIEW) hoặc đổi PIN (CHANGE_PIN) ở một quầy. */
    @Transactional
    public long create(long patientId, long accountId, String kind, long stationId, String actor) {
        if (!"VIEW".equals(kind) && !"CHANGE_PIN".equals(kind)) {
            throw ApiException.badRequest("Việc không hợp lệ");
        }
        List<Map<String, Object>> card = db.queryForList("SELECT id, pin_key IS NOT NULL AS \"web\" FROM card "
                + "WHERE patient_id = ? AND status = 'ACTIVE'", patientId);
        if (card.isEmpty()) {
            throw ApiException.conflict("Bạn chưa có thẻ đang hoạt động");
        }
        if (!(Boolean) card.get(0).get("web")) {
            throw ApiException.conflict("Thẻ cấp trước khi có chức năng này, hãy nhập PIN tại quầy hoặc xin cấp lại thẻ");
        }
        db.update("UPDATE card_command SET status = 'EXPIRED' WHERE patient_id = ? AND status = 'PENDING' "
                + "AND kind IN ('VIEW', 'CHANGE_PIN')", patientId);
        try {
            Long id = db.queryForObject("INSERT INTO card_command (kind, station_id, patient_id, card_id, created_by) "
                    + "SELECT ?, s.id, ?, ?, ? FROM station s WHERE s.id = ? AND s.active RETURNING id", Long.class,
                    kind, patientId, card.get(0).get("id"), accountId, stationId);
            audit.log(actor, "VIEW".equals(kind) ? "YEU_CAU_DOC_THE" : "YEU_CAU_DOI_PIN", "lệnh " + id, null);
            return id;
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Đang có một yêu cầu đọc thẻ chưa xong, hãy chờ một chút");
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw ApiException.notFound("Không có quầy này");
        }
    }

    /** Tiến độ lệnh của chính bệnh nhân. Hồ sơ đọc từ chip chỉ trả một lần rồi xóa. */
    @Transactional
    public Map<String, Object> status(long patientId, long id) {
        List<Map<String, Object>> r = db.queryForList("SELECT id, kind, CASE WHEN status = 'PENDING' AND expires_at <= now() "
                + "THEN 'EXPIRED' ELSE status END AS \"status\", note, pin_state AS \"pinState\", result "
                + "FROM card_command WHERE id = ? AND patient_id = ? FOR UPDATE", id, patientId);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy yêu cầu");
        }
        Map<String, Object> m = r.get(0);
        Object result = m.remove("result");
        if (result != null) {
            db.update("UPDATE card_command SET result = NULL WHERE id = ?", id);
            try {
                m.put("card", JSON.readValue((String) result, Map.class));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return m;
    }

    public List<Map<String, Object>> stations() {
        return db.queryForList("SELECT id, name FROM station WHERE active ORDER BY id");
    }
}
```

## Bước 9. Đăng nhập và phân quyền

`SecurityConfig.java`:

```java
package com.hospital.backend.security;

import com.hospital.backend.account.AccountService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(11);
    }

    @Bean
    SecretKey jwtKey(@Value("${app.jwt-key}") String key) {
        return new SecretKeySpec(Base64.getDecoder().decode(key), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        return NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, AccountService accounts) throws Exception {
        return http
                .csrf(c -> c.disable()) // token nằm ở header, không dùng cookie
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/login", "/error").permitAll()
                        .requestMatchers("/api/station/**").permitAll() // StationAuth kiểm khóa trạm
                        .requestMatchers("/api/auth/**").authenticated()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/staff/**").hasRole("STAFF")
                        .requestMatchers("/api/desk/**").hasAnyRole("ADMIN", "STAFF")
                        .requestMatchers("/api/doctor/**").hasRole("DOCTOR")
                        .requestMatchers("/api/me/**").hasRole("PATIENT")
                        .anyRequest().denyAll()) // quên khai báo thì bị chặn, không bị hở
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(toActor(accounts))))
                .build();
    }

    /** Vai trò luôn đọc từ CSDL. Chưa đổi mật khẩu tạm thì chưa có vai trò nào. */
    private static Converter<Jwt, AbstractAuthenticationToken> toActor(AccountService accounts) {
        return jwt -> {
            Actor who = accounts.find(jwt.getSubject());
            if (who == null) {
                throw new BadCredentialsException("Tài khoản không còn hoạt động");
            }
            String role = who.mustChangePassword() ? "ROLE_MUST_CHANGE" : "ROLE_" + who.role();
            return new UsernamePasswordAuthenticationToken(who, jwt, List.of(new SimpleGrantedAuthority(role)));
        };
    }
}
```

`AuthController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.security.Actor;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Login(String username, String password) {
    }

    public record Session(String token, String username, String role, boolean mustChangePassword) {
    }

    public record NewPassword(String oldPassword, String newPassword) {
    }

    private final AccountService accounts;
    private final JwtEncoder encoder;

    public AuthController(AccountService accounts, JwtEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @PostMapping("/login")
    public Session login(@RequestBody Login r) {
        Actor who = accounts.login(r.username(), r.password());
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(who.username())
                .issuedAt(now).expiresAt(now.plus(2, ChronoUnit.HOURS)).build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Session(token, who.username(), who.role(), who.mustChangePassword());
    }

    @PostMapping("/password")
    public void change(@RequestBody NewPassword r, @AuthenticationPrincipal Actor me) {
        accounts.changePassword(me, r.oldPassword(), r.newPassword());
    }
}
```

- Dòng cuối `anyRequest().denyAll()`: thêm API mới mà quên phân quyền thì bị chặn, không bị hở.
- Token chỉ chứa tên đăng nhập. Vai trò đọc lại từ CSDL ở mỗi yêu cầu, nên khóa tài khoản có tác dụng ngay.

## Bước 10. Truy vấn và controller

`ViewService.java`:

```java
package com.hospital.backend.view;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.backend.common.ApiException;
import com.hospital.backend.security.SecretBox;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Các truy vấn chỉ đọc cho màn hình web. Tên cột đặt sẵn kiểu camelCase cho frontend. */
@Service
public class ViewService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate db;
    private final SecretBox box;

    public ViewService(JdbcTemplate db, SecretBox box) {
        this.db = db;
        this.box = box;
    }

    /** Tìm theo mã, tên hoặc số điện thoại. Không trả dữ liệu y tế. */
    public List<Map<String, Object>> patients(String q) {
        String like = like(q);
        return db.queryForList("SELECT p.code, p.full_name AS \"fullName\", p.birth_date::text AS \"birthDate\", "
                + "p.phone, c.code AS \"cardCode\", c.status AS \"cardStatus\" FROM patient p "
                + "LEFT JOIN LATERAL (SELECT code, status FROM card WHERE patient_id = p.id "
                + "AND status IN ('ACTIVE', 'LOCKED', 'ISSUING') ORDER BY id DESC LIMIT 1) c ON TRUE "
                + "WHERE p.code ILIKE ? OR p.full_name ILIKE ? OR p.phone LIKE ? ORDER BY p.id DESC LIMIT 50",
                like, like, like);
    }

    /** Trang chi tiết một bệnh nhân cho nhân viên và admin. Cố ý không có chẩn đoán và đơn thuốc. */
    public Map<String, Object> summary(String code) {
        List<Long> id = db.queryForList("SELECT id FROM patient WHERE code = ?", Long.class, code);
        if (id.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy bệnh nhân " + code);
        }
        Map<String, Object> r = new java.util.HashMap<>();
        r.put("cards", db.queryForList("SELECT c.code, c.status, to_char(c.created_at, 'DD/MM/YYYY') AS \"date\", "
                + "coalesce((SELECT balance FROM card_tx t WHERE t.card_id = c.id ORDER BY seq DESC LIMIT 1), 0) AS \"balance\" "
                + "FROM card c WHERE c.patient_id = ? AND c.status <> 'VOID' ORDER BY c.id DESC", id.get(0)));
        r.put("transactions", db.queryForList("SELECT t.code, t.type, t.amount, t.balance, c.code AS \"cardCode\", "
                + "to_char(t.created_at, 'DD/MM/YYYY HH24:MI') AS \"time\" FROM card_tx t JOIN card c ON c.id = t.card_id "
                + "WHERE c.patient_id = ? ORDER BY t.id DESC LIMIT 50", id.get(0)));
        r.put("visits", db.queryForList("SELECT v.id, v.status, v.reason, to_char(v.created_at, 'DD/MM/YYYY') AS \"date\", "
                + "a.full_name AS \"doctor\", i.code AS \"invoiceCode\", i.total, i.status AS \"invoiceStatus\" FROM visit v "
                + "LEFT JOIN account a ON a.id = v.doctor_id LEFT JOIN invoice i ON i.visit_id = v.id "
                + "WHERE v.patient_id = ? ORDER BY v.created_at DESC LIMIT 50", id.get(0)));
        r.put("totalPaid", db.queryForObject("SELECT coalesce(sum(i.total), 0) FROM invoice i JOIN visit v "
                + "ON v.id = i.visit_id WHERE v.patient_id = ? AND i.status = 'PAID'", Integer.class, id.get(0)));
        return r;
    }

    /** Danh sách chờ cấp thẻ của admin: hồ sơ chưa có thẻ nào. */
    public List<Map<String, Object>> withoutCard() {
        return db.queryForList("SELECT code, full_name AS \"fullName\", birth_date::text AS \"birthDate\" FROM patient p "
                + "WHERE NOT EXISTS (SELECT 1 FROM card c WHERE c.patient_id = p.id "
                + "AND c.status IN ('ACTIVE', 'LOCKED', 'REPLACED')) ORDER BY id");
    }

    /** Mọi thẻ đã cấp. fingerprint là 8 byte đầu của khóa công khai, để đối chiếu mã thẻ với khóa. */
    public List<Map<String, Object>> cards(String q) {
        String like = like(q);
        return db.queryForList("SELECT c.code, c.status, to_char(c.created_at, 'DD/MM/YYYY') AS \"date\", "
                + "p.code AS \"patientCode\", p.full_name AS \"fullName\", o.code AS \"replaces\", "
                + "encode(substring(c.public_key FROM 1 FOR 8), 'hex') AS \"fingerprint\", "
                + "coalesce((SELECT balance FROM card_tx t WHERE t.card_id = c.id ORDER BY seq DESC LIMIT 1), 0) AS \"balance\" "
                + "FROM card c JOIN patient p ON p.id = c.patient_id LEFT JOIN card o ON o.id = c.replaces_id "
                + "WHERE c.status <> 'VOID' AND (c.code ILIKE ? OR p.code ILIKE ? OR p.full_name ILIKE ?) "
                + "ORDER BY c.id DESC LIMIT 100", like, like, like);
    }

    public List<Map<String, Object>> waiting() {
        return db.queryForList("SELECT v.id, p.code, p.full_name AS \"fullName\", v.reason, "
                + "to_char(v.created_at, 'HH24:MI') AS \"time\" FROM visit v JOIN patient p ON p.id = v.patient_id "
                + "WHERE v.status = 'WAITING' ORDER BY v.id");
    }

    public List<Map<String, Object>> unpaidInvoices() {
        return invoices("UNPAID", "");
    }

    /** status: UNPAID gồm cả hóa đơn đang chờ thẻ, PAID, hoặc rỗng là tất cả. */
    public List<Map<String, Object>> invoices(String status, String q) {
        String like = like(q);
        return db.queryForList("SELECT i.code, i.total, i.status, i.paid_method AS \"method\", p.code AS \"patientCode\", "
                + "p.full_name AS \"fullName\", to_char(v.created_at, 'DD/MM/YYYY') AS \"date\" FROM invoice i "
                + "JOIN visit v ON v.id = i.visit_id JOIN patient p ON p.id = v.patient_id "
                + "WHERE (? = '' OR (i.status = 'PAID') = (? = 'PAID')) "
                + "AND (i.code ILIKE ? OR p.code ILIKE ? OR p.full_name ILIKE ?) "
                + "ORDER BY v.created_at DESC, i.id DESC LIMIT 100", status, status, like, like, like);
    }

    /** Hóa đơn chi tiết từng dòng, để giải thích cho bệnh nhân và in biên lai. */
    public Map<String, Object> invoice(String code) {
        List<Map<String, Object>> r = db.queryForList("SELECT i.code, i.total, i.status, i.paid_method AS \"method\", "
                + "to_char(i.paid_at, 'DD/MM/YYYY HH24:MI') AS \"paidAt\", p.code AS \"patientCode\", "
                + "p.full_name AS \"fullName\", a.full_name AS \"doctor\", to_char(v.created_at, 'DD/MM/YYYY') AS \"date\", "
                + "c.code AS \"cardCode\", t.seq, t.balance FROM invoice i JOIN visit v ON v.id = i.visit_id "
                + "JOIN patient p ON p.id = v.patient_id LEFT JOIN account a ON a.id = v.doctor_id "
                + "LEFT JOIN card_tx t ON t.code = i.code LEFT JOIN card c ON c.id = t.card_id WHERE i.code = ?", code);
        if (r.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hóa đơn " + code);
        }
        r.get(0).put("lines", db.queryForList("SELECT l.name, l.quantity, l.price FROM invoice_item l "
                + "JOIN invoice i ON i.id = l.invoice_id WHERE i.code = ? ORDER BY l.id", code));
        return r.get(0);
    }

    /** Bệnh nhân xem của chính mình. patientId lấy từ tài khoản đăng nhập, không nhận từ URL. */
    public List<Map<String, Object>> visitsOf(long patientId) {
        return records("v.patient_id = ?", patientId);
    }

    /** Một lượt khám do chính bác sĩ này khám. */
    public Map<String, Object> recordOfDoctor(long visitId, long doctorId) {
        List<Map<String, Object>> r = records("v.id = ? AND v.doctor_id = ?", visitId, doctorId);
        if (r.isEmpty()) {
            throw ApiException.forbidden("Bạn không khám lượt này");
        }
        return r.get(0);
    }

    /** Bệnh án đầy đủ: đã giải mã, kèm đơn thuốc, dịch vụ và các dòng tiền. */
    private List<Map<String, Object>> records(String where, Object... args) {
        List<Map<String, Object>> visits = db.queryForList("SELECT v.id, v.status, v.reason, "
                + "to_char(v.created_at, 'DD/MM/YYYY') AS \"date\", a.full_name AS \"doctor\", a.department, "
                + "p.code AS \"patientCode\", p.full_name AS \"fullName\", v.follow_up::text AS \"followUp\", "
                + "v.diagnosis_enc AS \"diagnosis\", v.detail_enc AS \"detail\", "
                + "i.code AS \"invoiceCode\", i.total, i.status AS \"invoiceStatus\" "
                + "FROM visit v JOIN patient p ON p.id = v.patient_id LEFT JOIN account a ON a.id = v.doctor_id "
                + "LEFT JOIN invoice i ON i.visit_id = v.id WHERE " + where + " ORDER BY v.created_at DESC, v.id DESC", args);
        for (Map<String, Object> v : visits) {
            Object id = v.get("id");
            v.put("diagnosis", box.decrypt((byte[]) v.get("diagnosis"), "visit|" + id + "|diagnosis"));
            String detail = box.decrypt((byte[]) v.get("detail"), "visit|" + id + "|detail");
            try {
                v.put("detail", detail.isEmpty() ? null : JSON.readValue(detail, Map.class));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            v.put("drugs", db.queryForList("SELECT m.name, p.quantity, m.unit, p.dosage, "
                    + "p.override_reason AS \"overrideReason\" FROM prescription_item p "
                    + "JOIN medicine m ON m.id = p.medicine_id WHERE p.visit_id = ? ORDER BY p.id", id));
            v.put("services", db.queryForList("SELECT s.name FROM visit_service x JOIN medical_service s "
                    + "ON s.id = x.service_id WHERE x.visit_id = ? ORDER BY s.name", String.class, id));
            v.put("lines", db.queryForList("SELECT l.name, l.quantity, l.price FROM invoice_item l JOIN invoice i "
                    + "ON i.id = l.invoice_id WHERE i.visit_id = ? ORDER BY l.id", id));
        }
        return visits;
    }

    /** Những lượt bác sĩ này đã khám. */
    public List<Map<String, Object>> doneBy(long doctorId, String q) {
        String like = like(q);
        return db.queryForList("SELECT v.id, p.code, p.full_name AS \"fullName\", v.reason, v.status, "
                + "to_char(v.created_at, 'DD/MM/YYYY HH24:MI') AS \"time\", v.follow_up::text AS \"followUp\" "
                + "FROM visit v JOIN patient p ON p.id = v.patient_id WHERE v.doctor_id = ? "
                + "AND (p.code ILIKE ? OR p.full_name ILIKE ?) ORDER BY v.created_at DESC LIMIT 100", doctorId, like, like);
    }

    public List<Map<String, Object>> services() {
        return db.queryForList("SELECT id, name, category, price FROM medical_service WHERE active ORDER BY category, name");
    }

    /** Người dùng gõ % hay _ thì coi là chữ thường, không phải ký tự đại diện. */
    private static String like(String q) {
        return "%" + (q == null ? "" : q.strip()).replaceAll("([%_\\\\])", "\\\\$1") + "%";
    }

    public Map<String, Object> walletOf(long patientId) {
        List<Map<String, Object>> card = db.queryForList("SELECT id, code, status FROM card WHERE patient_id = ? "
                + "AND status IN ('ACTIVE', 'LOCKED') ORDER BY id DESC LIMIT 1", patientId);
        if (card.isEmpty()) {
            throw ApiException.notFound("Chưa có thẻ");
        }
        List<Map<String, Object>> txs = db.queryForList("SELECT code, type, amount, balance, "
                + "to_char(created_at, 'DD/MM/YYYY HH24:MI') AS \"time\" FROM card_tx WHERE card_id = ? "
                + "ORDER BY seq DESC", card.get(0).get("id"));
        return Map.of("cardCode", card.get(0).get("code"), "cardStatus", card.get(0).get("status"),
                "balance", txs.isEmpty() ? 0 : txs.get(0).get("balance"), "transactions", txs);
    }

    public List<Map<String, Object>> audit(long beforeId) {
        return db.queryForList("SELECT id, to_char(at, 'DD/MM/YYYY HH24:MI:SS') AS \"time\", actor, action, target, "
                + "detail FROM audit_log WHERE id < ? ORDER BY id DESC LIMIT 100", beforeId);
    }

    public List<Map<String, Object>> stations() {
        return db.queryForList("SELECT id, name FROM station WHERE active ORDER BY id");
    }

    public List<Map<String, Object>> medicines() {
        return db.queryForList("SELECT id, name, unit, price, allergy_group AS \"allergyGroup\" FROM medicine "
                + "WHERE active ORDER BY name");
    }

    public List<Map<String, Object>> accounts() {
        return db.queryForList("SELECT username, full_name AS \"fullName\", role, department, phone, active, "
                + "must_change_password AS \"firstLogin\" FROM account "
                + "WHERE role <> 'PATIENT' ORDER BY id");
    }
}
```

`DashboardService.java`:

```java
package com.hospital.backend.view;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Số liệu tổng hợp cho trang Tổng quan của từng vai trò. Chỉ đếm và cộng, không có dữ liệu bệnh án. */
@Service
public class DashboardService {
    private final JdbcTemplate db;

    public DashboardService(JdbcTemplate db) {
        this.db = db;
    }

    public Map<String, Object> staff() {
        Map<String, Object> stats = db.queryForMap("SELECT "
                + "(SELECT count(*) FROM visit WHERE created_at >= current_date) AS \"visitsToday\", "
                + "(SELECT count(*) FROM visit WHERE status = 'WAITING') AS \"waiting\", "
                + "(SELECT coalesce(sum(total), 0) FROM invoice WHERE paid_at >= current_date) AS \"paidToday\", "
                + "(SELECT count(*) FROM invoice WHERE status <> 'PAID') AS \"unpaid\", "
                + "(SELECT count(*) FROM patient WHERE created_at > now() - INTERVAL '7 days') AS \"newPatients\"");
        return Map.of("stats", stats, "days", byDay(7),
                "today", db.queryForList("SELECT v.id, p.code, p.full_name AS \"fullName\", v.reason, v.status, "
                        + "to_char(v.created_at, 'HH24:MI') AS \"time\", i.total FROM visit v "
                        + "JOIN patient p ON p.id = v.patient_id LEFT JOIN invoice i ON i.visit_id = v.id "
                        + "WHERE v.created_at >= current_date OR v.status IN ('WAITING', 'WAIT_PAY') "
                        + "ORDER BY v.created_at DESC LIMIT 20"));
    }

    public Map<String, Object> doctor(long doctorId) {
        Map<String, Object> stats = db.queryForMap("SELECT "
                + "(SELECT count(*) FROM visit WHERE status = 'WAITING') AS \"waiting\", "
                + "count(*) FILTER (WHERE created_at >= current_date) AS \"today\", "
                + "count(*) FILTER (WHERE created_at >= date_trunc('month', now())) AS \"month\", "
                + "count(DISTINCT patient_id) AS \"patients\" FROM visit WHERE doctor_id = ?", doctorId);
        return Map.of("stats", stats,
                "followUps", db.queryForList("SELECT v.id, p.code, p.full_name AS \"fullName\", p.phone, v.reason, "
                        + "v.follow_up::text AS \"followUp\" FROM visit v JOIN patient p ON p.id = v.patient_id "
                        + "WHERE v.doctor_id = ? AND v.follow_up >= current_date ORDER BY v.follow_up LIMIT 15", doctorId));
    }

    public Map<String, Object> admin() {
        Map<String, Object> stats = db.queryForMap("SELECT "
                + "(SELECT count(*) FROM patient) AS \"patients\", "
                + "(SELECT count(*) FROM card WHERE status = 'ACTIVE') AS \"activeCards\", "
                + "(SELECT count(*) FROM card WHERE status = 'LOCKED') AS \"lockedCards\", "
                + "(SELECT coalesce(sum(total), 0) FROM invoice WHERE paid_at >= date_trunc('month', now())) AS \"paidMonth\"");
        return Map.of("stats", stats, "days", byDay(14),
                "departments", db.queryForList("SELECT coalesce(nullif(a.department, ''), 'Chưa xếp khoa') AS \"name\", "
                        + "count(*) AS \"visits\", coalesce(sum(i.total), 0) AS \"total\" FROM visit v "
                        + "JOIN account a ON a.id = v.doctor_id LEFT JOIN invoice i ON i.visit_id = v.id "
                        + "GROUP BY 1 ORDER BY 2 DESC"),
                "medicines", db.queryForList("SELECT m.name, sum(p.quantity) AS \"quantity\", m.unit "
                        + "FROM prescription_item p JOIN medicine m ON m.id = p.medicine_id "
                        + "GROUP BY m.name, m.unit ORDER BY 2 DESC LIMIT 8"));
    }

    /** generate_series tạo đủ mọi ngày, nên ngày không có ai khám vẫn hiện số 0. */
    private List<Map<String, Object>> byDay(int days) {
        return db.queryForList("SELECT to_char(d, 'DD/MM') AS \"day\", "
                + "(SELECT count(*) FROM visit WHERE created_at >= d AND created_at < d + INTERVAL '1 day') AS \"visits\", "
                + "(SELECT coalesce(sum(total), 0) FROM invoice WHERE paid_at >= d AND paid_at < d + INTERVAL '1 day') "
                + "AS \"paid\" FROM generate_series(current_date - (? - 1), current_date, INTERVAL '1 day') d ORDER BY d", days);
    }
}
```

`CatalogService.java`:

```java
package com.hospital.backend.view;

import com.hospital.backend.common.ApiException;
import com.hospital.backend.common.Audit;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Danh mục thuốc và dịch vụ. Đổi giá không ảnh hưởng hóa đơn cũ, vì hóa đơn đã chép giá lúc khám. */
@Service
public class CatalogService {
    /** group là nhóm dị ứng với thuốc, là loại với dịch vụ. unit chỉ dùng cho thuốc. */
    public record Item(String name, String group, String unit, int price, boolean active) {
    }

    private final JdbcTemplate db;
    private final Audit audit;

    public CatalogService(JdbcTemplate db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    public List<Map<String, Object>> medicines() {
        return db.queryForList("SELECT id, name, coalesce(allergy_group, '') AS \"group\", unit, price, active "
                + "FROM medicine ORDER BY name");
    }

    public List<Map<String, Object>> services() {
        return db.queryForList("SELECT id, name, category AS \"group\", '' AS unit, price, active "
                + "FROM medical_service ORDER BY category, name");
    }

    /** id null là thêm mới. */
    @Transactional
    public void saveMedicine(Long id, Item in, String actor) {
        String name = check(in);
        if (in.unit() == null || in.unit().isBlank() || in.unit().length() > 16) {
            throw ApiException.badRequest("Phải ghi đơn vị, ví dụ viên, gói, chai");
        }
        String group = in.group() == null || in.group().isBlank() ? null : in.group().strip();
        save(id, "INSERT INTO medicine (name, allergy_group, unit, price, active) VALUES (?, ?, ?, ?, ?)",
                "UPDATE medicine SET name = ?, allergy_group = ?, unit = ?, price = ?, active = ? WHERE id = ?",
                name, group, in.unit().strip(), in.price(), in.active());
        audit.log(actor, "SUA_DANH_MUC", null, name + ", giá " + in.price() + " nghìn đồng");
    }

    @Transactional
    public void saveService(Long id, Item in, String actor) {
        String name = check(in);
        if (in.group() == null || in.group().isBlank()) {
            throw ApiException.badRequest("Phải ghi loại dịch vụ");
        }
        save(id, "INSERT INTO medical_service (name, category, price, active) VALUES (?, ?, ?, ?)",
                "UPDATE medical_service SET name = ?, category = ?, price = ?, active = ? WHERE id = ?",
                name, in.group().strip(), in.price(), in.active());
        audit.log(actor, "SUA_DANH_MUC", null, name + ", giá " + in.price() + " nghìn đồng");
    }

    private void save(Long id, String insert, String update, Object... values) {
        try {
            if (id == null) {
                db.update(insert, values);
                return;
            }
            Object[] args = java.util.Arrays.copyOf(values, values.length + 1);
            args[values.length] = id;
            if (db.update(update, args) == 0) {
                throw ApiException.notFound("Không tìm thấy mục này");
            }
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("Tên này đã có trong danh mục");
        }
    }

    private static String check(Item in) {
        String name = in.name() == null ? "" : in.name().strip();
        if (name.length() < 2 || name.length() > 96 || in.group() != null && in.group().length() > 48) {
            throw ApiException.badRequest("Tên hoặc nhóm không hợp lệ");
        }
        if (in.price() < 1 || in.price() > 30000) {
            throw ApiException.badRequest("Giá phải từ 1.000 đồng đến 30 triệu đồng");
        }
        return name;
    }
}
```

`StationAuth.java`:

```java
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
```

`StationController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.card.StationService;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.ClaimRequest;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.FailRequest;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.SyncRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/station")
public class StationController {
    private static final String KEY = "X-Station-Key";

    private final StationService service;
    private final StationAuth auth;

    public StationController(StationService service, StationAuth auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping("/commands/next")
    public ResponseEntity<Command> next(@RequestHeader(value = KEY, required = false) String key) {
        Command c = service.next(auth.require(key));
        return c == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(c);
    }

    @PostMapping("/challenge")
    public Challenge challenge(@RequestHeader(value = KEY, required = false) String key) {
        return service.challenge(auth.require(key));
    }

    @PostMapping("/commands/{id}/claim")
    public Claim claim(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id,
                       @RequestBody ClaimRequest r) {
        return service.claim(auth.require(key), id, r.proof());
    }

    @PostMapping("/commands/{id}/complete")
    public CompleteResult complete(@RequestHeader(value = KEY, required = false) String key,
                                   @PathVariable("id") long id, @RequestBody CompleteRequest r) {
        return service.complete(auth.require(key), id, r);
    }

    @PostMapping("/commands/{id}/fail")
    public void fail(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id,
                     @RequestBody FailRequest r) {
        service.fail(auth.require(key), id, r.reason());
    }

    @PostMapping("/commands/{id}/pin-request")
    public void pinRequest(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id,
                           @RequestBody PinRequest r) {
        service.pinRequest(auth.require(key), id, r);
    }

    @GetMapping("/commands/{id}/pin")
    public PinReply pin(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id) {
        return service.pinPoll(auth.require(key), id);
    }

    @PostMapping("/commands/{id}/pin-local")
    public void pinLocal(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id) {
        service.pinLocal(auth.require(key), id);
    }

    @PostMapping("/sync")
    public void sync(@RequestHeader(value = KEY, required = false) String key, @RequestBody SyncRequest r) {
        service.sync(auth.require(key), r);
    }
}
```

`StaffController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.card.CommandService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.DashboardService;
import com.hospital.backend.view.ViewService;
import com.hospital.backend.visit.VisitService;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Màn hình của nhân viên y tế. Mọi đường dẫn /api/staff/** chỉ vai trò STAFF vào được. */
@RestController
@RequestMapping("/api/staff")
public class StaffController {
    public record Visit(String patientCode, String reason) {
    }

    public record Money(String patientCode, int amount, long stationId) {
    }

    public record AtStation(String code, long stationId) {
    }

    private final PatientService patients;
    private final AccountService accounts;
    private final VisitService visits;
    private final CommandService commands;
    private final ViewService views;
    private final DashboardService dashboards;

    public StaffController(PatientService patients, AccountService accounts, VisitService visits,
                           CommandService commands, ViewService views, DashboardService dashboards) {
        this.patients = patients;
        this.accounts = accounts;
        this.visits = visits;
        this.commands = commands;
        this.views = views;
        this.dashboards = dashboards;
    }

    @Transactional
    @PostMapping("/patients")
    public Map<String, String> create(@RequestBody PatientService.Input in, @AuthenticationPrincipal Actor me) {
        String code = patients.create(in, me.username());
        return Map.of("code", code, "tempPassword", accounts.createForPatient(code, me.username()));
    }

    @PutMapping("/patients/{code}")
    public void update(@PathVariable("code") String code, @RequestBody PatientService.Input in,
                       @AuthenticationPrincipal Actor me) {
        patients.update(code, in, me.username());
    }

    @PostMapping("/check-in")
    public Map<String, Long> checkIn(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.checkIn(r.stationId(), me.id()));
    }

    @PostMapping("/visits")
    public Map<String, Long> visit(@RequestBody Visit r, @AuthenticationPrincipal Actor me) {
        return Map.of("id", visits.open(r.patientCode(), r.reason(), me.username()));
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return dashboards.staff();
    }

    @GetMapping("/invoices")
    public List<Map<String, Object>> invoices() {
        return views.unpaidInvoices();
    }

    @GetMapping("/invoices/search")
    public List<Map<String, Object>> search(@RequestParam(value = "status", defaultValue = "") String status,
                                            @RequestParam(value = "q", defaultValue = "") String q) {
        return views.invoices(status, q);
    }

    @GetMapping("/invoices/{code}/detail")
    public Map<String, Object> invoice(@PathVariable("code") String code) {
        return views.invoice(code);
    }

    @PostMapping("/topup")
    public Map<String, Long> topup(@RequestBody Money r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.topup(r.patientCode(), r.amount(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/refund")
    public Map<String, Long> refund(@RequestBody Money r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.refund(r.patientCode(), r.amount(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/transfer")
    public Map<String, Long> transfer(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.transfer(r.code(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/pay-card")
    public Map<String, Long> payCard(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.pay(r.code(), r.stationId(), me.id()));
    }

    @PostMapping("/pay-cash/{code}")
    public void payCash(@PathVariable("code") String code, @AuthenticationPrincipal Actor me) {
        commands.payCash(code, me.username());
    }

    @PostMapping("/commands/{id}/resend")
    public Map<String, Long> resend(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.resend(id, me.id()));
    }

    @PostMapping("/patients/{code}/password")
    public Map<String, String> resetPassword(@PathVariable("code") String code, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.resetPassword(code, true, me.username()));
    }
}
```

`DeskController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.card.CommandService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Phần dùng chung của ADMIN và STAFF. */
@RestController
@RequestMapping("/api/desk")
public class DeskController {
    private final ViewService views;
    private final PatientService patients;
    private final CommandService commands;

    public DeskController(ViewService views, PatientService patients, CommandService commands) {
        this.views = views;
        this.patients = patients;
        this.commands = commands;
    }

    @GetMapping("/patients")
    public List<Map<String, Object>> search(@RequestParam(value = "q", defaultValue = "") String q) {
        return views.patients(q);
    }

    /** Chỉ phần hành chính. Dị ứng, bệnh nền không trả ra ở đây. */
    @GetMapping("/patients/{code}")
    public PatientService.Input patient(@PathVariable("code") String code) {
        return patients.details(code);
    }

    /** Thẻ, giao dịch, các lượt khám và tiền đã trả. Không có chẩn đoán. */
    @GetMapping("/patients/{code}/summary")
    public Map<String, Object> summary(@PathVariable("code") String code) {
        return views.summary(code);
    }

    @PostMapping("/cards/{patientCode}/lock")
    public void lock(@PathVariable("patientCode") String code, @AuthenticationPrincipal Actor me) {
        commands.setLocked(code, true, me.username());
    }

    @GetMapping("/commands/{id}")
    public CommandService.Status command(@PathVariable("id") long id) {
        return commands.status(id);
    }

    @GetMapping("/stations")
    public List<Map<String, Object>> stations() {
        return views.stations();
    }
}
```

`AdminController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.card.CommandService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.CatalogService;
import com.hospital.backend.view.DashboardService;
import com.hospital.backend.view.ViewService;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    public record CardAction(String patientCode, long stationId, String reason) {
    }

    public record NewAccount(String username, String fullName, String role, String department, String phone) {
    }

    private final CommandService commands;
    private final AccountService accounts;
    private final ViewService views;
    private final DashboardService dashboards;
    private final CatalogService catalog;

    public AdminController(CommandService commands, AccountService accounts, ViewService views,
                           DashboardService dashboards, CatalogService catalog) {
        this.commands = commands;
        this.accounts = accounts;
        this.views = views;
        this.dashboards = dashboards;
        this.catalog = catalog;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return dashboards.admin();
    }

    @GetMapping("/cards")
    public List<Map<String, Object>> cards(@RequestParam(value = "q", defaultValue = "") String q) {
        return views.cards(q);
    }

    @GetMapping("/medicines")
    public List<Map<String, Object>> medicines() {
        return catalog.medicines();
    }

    @PostMapping("/medicines")
    public void addMedicine(@RequestBody CatalogService.Item in, @AuthenticationPrincipal Actor me) {
        catalog.saveMedicine(null, in, me.username());
    }

    @PutMapping("/medicines/{id}")
    public void editMedicine(@PathVariable("id") long id, @RequestBody CatalogService.Item in,
                             @AuthenticationPrincipal Actor me) {
        catalog.saveMedicine(id, in, me.username());
    }

    @GetMapping("/services")
    public List<Map<String, Object>> services() {
        return catalog.services();
    }

    @PostMapping("/services")
    public void addService(@RequestBody CatalogService.Item in, @AuthenticationPrincipal Actor me) {
        catalog.saveService(null, in, me.username());
    }

    @PutMapping("/services/{id}")
    public void editService(@PathVariable("id") long id, @RequestBody CatalogService.Item in,
                            @AuthenticationPrincipal Actor me) {
        catalog.saveService(id, in, me.username());
    }

    @PostMapping("/accounts/{username}/active/{active}")
    public void setActive(@PathVariable("username") String username, @PathVariable("active") boolean active,
                          @AuthenticationPrincipal Actor me) {
        accounts.setActive(username, active, me);
    }

    @GetMapping("/pending-cards")
    public List<Map<String, Object>> pending() {
        return views.withoutCard();
    }

    /** Cấp lần đầu thì reason để trống, cấp lại thì bắt buộc. */
    @PostMapping("/cards/issue")
    public Map<String, Long> issue(@RequestBody CardAction r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.issue(r.patientCode(), r.stationId(), r.reason(), me.id(), me.username()));
    }

    @PostMapping("/cards/reset-pin")
    public Map<String, Long> resetPin(@RequestBody CardAction r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.resetPin(r.patientCode(), r.stationId(), r.reason(), me.id(), me.username()));
    }

    @PostMapping("/cards/{patientCode}/unlock")
    public void unlock(@PathVariable("patientCode") String code, @AuthenticationPrincipal Actor me) {
        commands.setLocked(code, false, me.username());
    }

    @GetMapping("/accounts")
    public List<Map<String, Object>> accounts() {
        return views.accounts();
    }

    @PostMapping("/accounts")
    public Map<String, String> create(@RequestBody NewAccount r, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.createStaff(r.username(), r.fullName(), r.role(), r.department(),
                r.phone(), me.username()));
    }

    @PostMapping("/accounts/{username}/password")
    public Map<String, String> reset(@PathVariable("username") String username, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.resetPassword(username, false, me.username()));
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> audit(@RequestParam(value = "before", defaultValue = "9223372036854775807") long before) {
        return views.audit(before);
    }
}
```

`DoctorController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.security.Actor;
import com.hospital.backend.view.DashboardService;
import com.hospital.backend.view.ViewService;
import com.hospital.backend.visit.VisitService;
import com.hospital.contract.CardProfile;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/doctor")
public class DoctorController {
    private final VisitService visits;
    private final ViewService views;
    private final DashboardService dashboards;

    public DoctorController(VisitService visits, ViewService views, DashboardService dashboards) {
        this.visits = visits;
        this.views = views;
        this.dashboards = dashboards;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@AuthenticationPrincipal Actor me) {
        return dashboards.doctor(me.id());
    }

    @GetMapping("/waiting")
    public List<Map<String, Object>> waiting() {
        return views.waiting();
    }

    @GetMapping("/medicines")
    public List<Map<String, Object>> medicines() {
        return views.medicines();
    }

    /** Giá để bác sĩ thấy tạm tính. Lúc lập hóa đơn, máy chủ lấy giá lại từ CSDL. */
    @GetMapping("/catalog")
    public Map<String, Object> catalog() {
        return Map.of("examFee", VisitService.EXAM_FEE, "medicines", views.medicines(), "services", views.services());
    }

    /** Bệnh án cũ của người đang chờ khám. */
    @GetMapping("/visits/{id}/history")
    public List<Map<String, Object>> history(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return views.visitsOf(visits.openHistory(id, me.username()));
    }

    @GetMapping("/done")
    public List<Map<String, Object>> done(@RequestParam(value = "q", defaultValue = "") String q,
                                          @AuthenticationPrincipal Actor me) {
        return views.doneBy(me.id(), q);
    }

    @GetMapping("/done/{id}")
    public Map<String, Object> record(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return views.recordOfDoctor(id, me.id());
    }

    @GetMapping("/visits/{id}")
    public CardProfile open(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return visits.openForDoctor(id, me.username());
    }

    @PostMapping("/visits/{id}/finish")
    public Map<String, String> finish(@PathVariable("id") long id, @RequestBody VisitService.Exam exam,
                                      @AuthenticationPrincipal Actor me) {
        return Map.of("invoiceCode", visits.finish(id, exam, me.id(), me.username()));
    }
}
```

`MeController.java`:

```java
package com.hospital.backend.web;

import com.hospital.backend.card.CommandService;
import com.hospital.backend.card.PatientRequestService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import com.hospital.contract.CardProfile;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Bệnh nhân. Không hàm nào nhận mã bệnh nhân từ trình duyệt, nên không thể xem của người khác. */
@RestController
@RequestMapping("/api/me")
public class MeController {
    private final PatientService patients;
    private final ViewService views;
    private final CommandService commands;
    private final PatientRequestService requests;

    public record Answer(byte[] cipher) {
    }

    public record NewRequest(String kind, long stationId) {
    }

    public MeController(PatientService patients, ViewService views, CommandService commands,
                        PatientRequestService requests) {
        this.patients = patients;
        this.views = views;
        this.commands = commands;
        this.requests = requests;
    }

    @GetMapping("/profile")
    public CardProfile profile(@AuthenticationPrincipal Actor me) {
        return patients.profile(me.patientId());
    }

    @GetMapping("/visits")
    public List<Map<String, Object>> visits(@AuthenticationPrincipal Actor me) {
        return views.visitsOf(me.patientId());
    }

    @GetMapping("/wallet")
    public Map<String, Object> wallet(@AuthenticationPrincipal Actor me) {
        return views.walletOf(me.patientId());
    }

    /** Yêu cầu từ quầy đang chờ bệnh nhân nhập PIN. Web hỏi lại mỗi 2 giây. */
    @GetMapping("/requests")
    public List<Map<String, Object>> requests(@AuthenticationPrincipal Actor me) {
        return requests.pending(me.patientId());
    }

    /** cipher: khối PIN đã mã hóa trên trình duyệt bằng khóa của thẻ. */
    @PostMapping("/requests/{id}/pin")
    public void answer(@PathVariable("id") long id, @RequestBody Answer r, @AuthenticationPrincipal Actor me) {
        requests.answer(me.patientId(), id, r.cipher(), me.username());
    }

    @PostMapping("/requests/{id}/reject")
    public void reject(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        requests.reject(me.patientId(), id, me.username());
    }

    @GetMapping("/stations")
    public List<Map<String, Object>> stations() {
        return requests.stations();
    }

    /** Bệnh nhân tự bấm đọc thẻ hoặc đổi PIN, rồi đặt thẻ lên đầu đọc ở quầy đã chọn. */
    @PostMapping("/card/requests")
    public Map<String, Long> create(@RequestBody NewRequest r, @AuthenticationPrincipal Actor me) {
        return Map.of("id", requests.create(me.patientId(), me.id(), r.kind(), r.stationId(), me.username()));
    }

    @GetMapping("/card/requests/{id}")
    public Map<String, Object> status(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return requests.status(me.patientId(), id);
    }

    @PostMapping("/card/lock")
    public void lock(@AuthenticationPrincipal Actor me) {
        commands.setLocked(me.username(), true, me.username());
    }
}
```

Controller chỉ làm ba việc: nhận dữ liệu, gọi dịch vụ, trả kết quả. Có `if` nghiệp vụ trong controller là đặt sai chỗ.

### Dữ liệu mẫu

`Bootstrap` gọi lớp này một lần. Không muốn nạp thì thêm `demo-data: false` vào mục `app` của `application.yml`.

`DemoData.java`:

```java
package com.hospital.backend;

import com.hospital.backend.common.Audit;
import com.hospital.backend.security.SecretBox;
import com.hospital.backend.visit.VisitService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.imageio.ImageIO;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dữ liệu mẫu: 50 bệnh nhân, 5 bác sĩ, 2 nhân viên, hơn 100 lượt khám. Mọi người đều là nhân vật bịa.
 * Phải viết bằng Java vì dị ứng, chẩn đoán cần mã hóa bằng khóa trong .env, file SQL không làm được.
 * Không tạo thẻ mẫu: thẻ phải do trạm thẻ cấp thật thì mới có khóa RSA và chữ ký.
 */
@Component
public class DemoData {
    public static final String PASSWORD = "Demo@2026";
    private static final String DONE = "NAP_DU_LIEU_MAU";
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Case(String department, String reason, String symptoms, String diagnosis, List<String> drugs,
                        List<String> services, String results, String advice) {
    }

    private record Price(long id, int price, String group) {
    }

    private static final String[][] DOCTORS = {
        {"bs.hung", "BS. Trần Văn Hùng", "Nội tổng quát"}, {"bs.ha", "BS. Lê Thu Hà", "Tim mạch"},
        {"bs.long", "BS. Phạm Đức Long", "Tai mũi họng"}, {"bs.mai", "BS. Vũ Ngọc Mai", "Tiêu hóa"},
        {"bs.quan", "BS. Đỗ Minh Quân", "Cơ xương khớp"}};
    private static final String[][] STAFF = {
        {"nv.trang", "Phạm Thu Trang", "Tiếp đón"}, {"nv.tuan", "Ngô Anh Tuấn", "Thu ngân"}};

    private static final List<Case> CASES = List.of(
        new Case("Tai mũi họng", "Đau họng, sốt nhẹ", "Đau họng 3 ngày, nuốt vướng, sốt nhẹ về chiều",
            "Viêm họng cấp", List.of("Paracetamol 500mg", "Amoxicillin 500mg"), List.of(), "", "Súc họng nước muối, uống nhiều nước ấm"),
        new Case("Tai mũi họng", "Nghẹt mũi, hắt hơi", "Hắt hơi từng cơn, chảy mũi trong, ngứa mắt",
            "Viêm mũi dị ứng", List.of("Loratadin 10mg", "Vitamin C 500mg"), List.of("Nội soi tai mũi họng"),
            "Niêm mạc mũi nhợt, cuốn mũi dưới phù nề", "Tránh bụi, đeo khẩu trang khi ra đường"),
        new Case("Tim mạch", "Khám huyết áp định kỳ", "Thỉnh thoảng nhức đầu buổi sáng",
            "Tăng huyết áp vô căn", List.of("Amlodipin 5mg"), List.of("Điện tâm đồ"), "Nhịp xoang đều", "Ăn nhạt, đo huyết áp mỗi sáng"),
        new Case("Tim mạch", "Hồi hộp, khó ngủ", "Hồi hộp khi gắng sức, không đau ngực",
            "Rối loạn mỡ máu", List.of("Atorvastatin 10mg"), List.of("Mỡ máu", "Điện tâm đồ"), "Cholesterol toàn phần tăng nhẹ", "Giảm đồ chiên rán, đi bộ 30 phút mỗi ngày"),
        new Case("Tiêu hóa", "Đau bụng, ợ chua", "Đau thượng vị sau ăn, ợ chua về đêm",
            "Viêm dạ dày", List.of("Omeprazol 20mg"), List.of("Siêu âm ổ bụng"), "Chưa thấy bất thường", "Ăn đúng bữa, tránh cay và rượu bia"),
        new Case("Tiêu hóa", "Tiêu chảy", "Đi ngoài nhiều lần từ hôm qua, mệt",
            "Rối loạn tiêu hóa", List.of("Oresol"), List.of(), "", "Bù nước, ăn cháo loãng, sốt cao thì quay lại ngay"),
        new Case("Cơ xương khớp", "Đau lưng", "Đau thắt lưng khi cúi, không tê chân",
            "Đau thắt lưng cơ năng", List.of("Meloxicam 7.5mg", "Omeprazol 20mg"), List.of(), "", "Không mang vác nặng trong 2 tuần"),
        new Case("Cơ xương khớp", "Đau khớp gối", "Đau gối khi lên cầu thang, cứng khớp buổi sáng",
            "Thoái hóa khớp gối", List.of("Paracetamol 500mg"), List.of(), "", "Tập đạp xe nhẹ, giữ cân nặng hợp lý"),
        new Case("Nội tổng quát", "Khám sức khỏe tổng quát", "Không có triệu chứng",
            "Sức khỏe bình thường", List.of("Vitamin C 500mg"), List.of("Công thức máu", "Tổng phân tích nước tiểu"), "Trong giới hạn bình thường", "Khám lại sau 12 tháng"),
        new Case("Nội tổng quát", "Kiểm tra đường huyết", "Khát nước nhiều, sụt cân nhẹ",
            "Đái tháo đường típ 2", List.of("Metformin 500mg"), List.of("Đường huyết lúc đói"), "Đường huyết lúc đói cao hơn bình thường", "Hạn chế đồ ngọt, tái khám đúng hẹn"),
        new Case("Nội tổng quát", "Ho, sổ mũi", "Ho khan 4 ngày, không khó thở",
            "Cảm lạnh thông thường", List.of("Siro ho thảo dược 100ml", "Cetirizin 10mg"), List.of(), "", "Giữ ấm cổ, nghỉ ngơi"),
        new Case("Nội tổng quát", "Mệt mỏi kéo dài", "Mệt, ăn kém, ngủ không sâu",
            "Suy nhược cơ thể", List.of("Vitamin C 500mg"), List.of("Công thức máu"), "Trong giới hạn bình thường", "Ngủ trước 23 giờ, ăn đủ bữa"));

    private static final String[] FAMILY = {"Nguyễn", "Trần", "Lê", "Phạm", "Hoàng", "Vũ", "Đặng", "Bùi", "Đỗ", "Ngô"};
    private static final String[] MALE = {"Văn Nam", "Đức Anh", "Quốc Bảo", "Minh Khang", "Hữu Phước", "Công Thành",
        "Tuấn Kiệt", "Gia Huy", "Xuân Trường", "Thanh Tùng"};
    private static final String[] FEMALE = {"Thị Hoa", "Ngọc Lan", "Thu Hương", "Khánh Linh", "Bích Ngọc", "Thanh Thảo",
        "Mai Phương", "Hồng Nhung", "Diệu Linh", "Thùy Dương"};
    private static final String[] HOMETOWN = {"Hà Nội", "Nam Định", "Thanh Hóa", "Nghệ An", "Hải Phòng", "Thái Bình",
        "Bắc Ninh", "Ninh Bình", "Phú Thọ", "Hưng Yên"};
    private static final String[] ADDRESS = {"Thanh Xuân, Hà Nội", "Cầu Giấy, Hà Nội", "Hà Đông, Hà Nội",
        "Đống Đa, Hà Nội", "Long Biên, Hà Nội", "Hoàng Mai, Hà Nội"};
    private static final String[] JOB = {"Giáo viên", "Kế toán", "Công nhân", "Nông dân", "Lái xe",
        "Nhân viên văn phòng", "Buôn bán", "Kỹ sư"};
    private static final String[] BLOOD = {"O+", "A+", "B+", "AB+", "O+", "B+", "O-", "?"};
    private static final String[] ALLERGY = {"Penicillin", "NSAID", "Hải sản", "Macrolide", "Phấn hoa"};
    private static final String[] CHRONIC = {"Tăng huyết áp", "Đái tháo đường típ 2", "Hen phế quản", "Viêm dạ dày mạn"};

    private final JdbcTemplate db;
    private final SecretBox box;
    private final PasswordEncoder encoder;
    private final Audit audit;
    private final Random random = new Random(2026); // hạt giống cố định: ba máy ra cùng một bộ dữ liệu

    public DemoData(JdbcTemplate db, SecretBox box, PasswordEncoder encoder, Audit audit) {
        this.db = db;
        this.box = box;
        this.encoder = encoder;
        this.audit = audit;
    }

    /** Chỉ nạp một lần. Dữ liệu bạn đã tự nhập vẫn giữ nguyên. Trả true nếu vừa nạp. */
    @Transactional
    public boolean load() {
        if (db.queryForObject("SELECT count(*) FROM audit_log WHERE action = ?", Integer.class, DONE) > 0) {
            return false;
        }
        String hash = encoder.encode(PASSWORD);
        Map<String, Long> doctors = new java.util.HashMap<>();
        for (String[] d : DOCTORS) {
            doctors.put(d[2], account(d, "DOCTOR", hash));
        }
        for (String[] s : STAFF) {
            account(s, "STAFF", hash);
        }
        for (int i = 0; i < 50; i++) {
            patient(i, hash, doctors);
        }
        audit.log("HE THONG", DONE, null, "50 bệnh nhân mẫu");
        return true;
    }

    private long account(String[] a, String role, String hash) {
        db.update("INSERT INTO account (username, password_hash, role, full_name, department, must_change_password) "
                + "VALUES (?, ?, ?, ?, ?, FALSE) ON CONFLICT (username) DO NOTHING", a[0], hash, role, a[1], a[2]);
        return db.queryForObject("SELECT id FROM account WHERE username = ?", Long.class, a[0]);
    }

    private void patient(int i, String hash, Map<String, Long> doctors) {
        boolean male = i % 2 == 0;
        // Ghép họ và tên sao cho 50 người không ai trùng tên
        String name = FAMILY[(i / 2 + i / 20) % 10] + " " + (male ? MALE : FEMALE)[i / 2 % 10];
        String code = String.format("BN%08d", db.queryForObject("SELECT nextval('seq_patient')", Long.class));
        String allergies = i % 5 == 1 ? ALLERGY[i / 5 % ALLERGY.length] : "";
        String chronic = i % 4 == 3 ? CHRONIC[i / 4 % CHRONIC.length] : "";
        int born = 1950 + random.nextInt(56);
        String job = born < 1965 ? "Nghỉ hưu" : born > 2003 ? "Sinh viên" : pick(JOB);
        int past = 1 + random.nextInt(4);
        int firstDay = 20 + random.nextInt(70);
        int lastDay = 1 + i * 3 % 13; // rải đều để biểu đồ 14 ngày qua ngày nào cũng có số
        LocalDate expire = LocalDate.now().plusDays(random.nextInt(400) - 60); // vài người hết hạn BHYT
        Long id = db.queryForObject("INSERT INTO patient (code, full_name, birth_date, gender, hometown, insurance_no, "
                        + "phone, address, blood_type, photo, occupation, emergency_name, emergency_phone, insurance_from, "
                        + "insurance_to, allergies_enc, chronic_enc, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class,
                code, name, java.sql.Date.valueOf(LocalDate.of(born, 1 + random.nextInt(12),
                        1 + random.nextInt(28))), male ? "NAM" : "NU", pick(HOMETOWN), String.format("GD40199%08d", i + 1),
                String.format("09000000%02d", i + 1), (10 + random.nextInt(190)) + " phố mẫu, " + pick(ADDRESS), pick(BLOOD),
                avatar(name, i), job, pick(FAMILY) + " " + pick(male ? FEMALE : MALE),
                String.format("09000001%02d", i + 1), java.sql.Date.valueOf(expire.minusYears(1)),
                java.sql.Date.valueOf(expire), box.encrypt(allergies, "patient|" + code + "|allergies"),
                box.encrypt(chronic, "patient|" + code + "|chronic"), at(past == 1 ? lastDay : firstDay));
        db.update("INSERT INTO account (username, password_hash, role, full_name, patient_id, must_change_password) "
                + "VALUES (?, ?, 'PATIENT', ?, ?, FALSE)", code, hash, name, id);

        for (int v = 0; v < past; v++) {
            int daysAgo = past == 1 ? lastDay : firstDay - v * (firstDay - lastDay) / (past - 1);
            visit(id, allergies, doctors, at(daysAgo), daysAgo, "DONE");
        }
        if (i % 8 == 0) { // 7 người đang chờ khám
            db.update("INSERT INTO visit (patient_id, reason, created_at) VALUES (?, ?, now() - ? * INTERVAL '7 minutes')",
                    id, CASES.get(random.nextInt(CASES.size())).reason(), 8 - i / 8);
        } else if (i % 12 == 1) { // 5 người khám xong, chưa trả tiền
            visit(id, allergies, doctors, Timestamp.valueOf(LocalDateTime.now()), 0, "WAIT_PAY");
        }
    }

    private void visit(long patientId, String allergies, Map<String, Long> doctors, Timestamp when, int daysAgo,
                       String status) {
        Case c = CASES.get(random.nextInt(CASES.size()));
        Long visitId = db.queryForObject("INSERT INTO visit (patient_id, reason, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, patientId, c.reason(), when);
        VisitService.Detail detail = new VisitService.Detail(c.symptoms(), 66 + random.nextInt(25),
                (365 + random.nextInt(14)) / 10.0, (110 + random.nextInt(35)) + "/" + (68 + random.nextInt(20)),
                45.0 + random.nextInt(35), 150.0 + random.nextInt(28), c.results(), c.advice());
        LocalDate followUp = daysAgo <= 20 && random.nextInt(3) == 0 ? LocalDate.now().plusDays(1 + random.nextInt(25)) : null;
        db.update("UPDATE visit SET status = ?, doctor_id = ?, diagnosis_enc = ?, detail_enc = ?, follow_up = ? WHERE id = ?",
                status, doctors.get(c.department()), box.encrypt(c.diagnosis(), "visit|" + visitId + "|diagnosis"),
                box.encrypt(json(detail), "visit|" + visitId + "|detail"),
                followUp == null ? null : java.sql.Date.valueOf(followUp), visitId);

        int total = VisitService.EXAM_FEE;
        List<Object[]> lines = new ArrayList<>();
        lines.add(new Object[]{"Tiền khám", 1, VisitService.EXAM_FEE});
        for (String name : c.services()) {
            Price p = find("SELECT id, price, NULL FROM medical_service WHERE name = ?", name);
            if (p != null) {
                db.update("INSERT INTO visit_service (visit_id, service_id) VALUES (?, ?)", visitId, p.id());
                lines.add(new Object[]{name, 1, p.price()});
                total += p.price();
            }
        }
        for (String name : c.drugs()) {
            Price p = find("SELECT id, price, allergy_group FROM medicine WHERE name = ?", name);
            if (p == null || allergies.equals(p.group())) {
                continue; // không kê thuốc trùng dị ứng
            }
            int quantity = name.startsWith("Siro") ? 1 : name.equals("Oresol") ? 5 : 10 + 5 * random.nextInt(4);
            db.update("INSERT INTO prescription_item (visit_id, medicine_id, quantity, dosage) VALUES (?, ?, ?, ?)",
                    visitId, p.id(), quantity, name.startsWith("Siro") ? "Ngày 3 lần, mỗi lần 10 ml" : "Ngày 2 lần sau ăn");
            lines.add(new Object[]{name, quantity, p.price()});
            total += p.price() * quantity;
        }
        String code = "HD" + String.format("%06d", db.queryForObject("SELECT nextval('seq_invoice')", Long.class));
        boolean paid = "DONE".equals(status);
        Long invoiceId = db.queryForObject("INSERT INTO invoice (code, visit_id, total, status, paid_method, paid_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?) RETURNING id", Long.class, code, visitId, total, paid ? "PAID" : "UNPAID",
                paid ? "CASH" : null, paid ? Timestamp.valueOf(when.toLocalDateTime().plusMinutes(40)) : null);
        for (Object[] l : lines) {
            db.update("INSERT INTO invoice_item (invoice_id, name, quantity, price) VALUES (?, ?, ?, ?)",
                    invoiceId, l[0], l[1], l[2]);
        }
    }

    private Price find(String sql, String name) {
        List<Price> r = db.query(sql, (rs, i) -> new Price(rs.getLong(1), rs.getInt(2), rs.getString(3)), name);
        return r.isEmpty() ? null : r.get(0);
    }

    private Timestamp at(int daysAgo) {
        return Timestamp.valueOf(LocalDate.now().minusDays(daysAgo).atTime(8 + random.nextInt(8), random.nextInt(60)));
    }

    private String pick(String[] values) {
        return values[random.nextInt(values.length)];
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ảnh đại diện: chữ cái đầu trên nền màu, không dùng ảnh người thật. */
    private static byte[] avatar(String name, int i) {
        String[] words = name.split(" ");
        String text = words[0].substring(0, 1) + words[words.length - 1].substring(0, 1);
        BufferedImage img = new BufferedImage(160, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.getHSBColor(i * 0.137f % 1, 0.45f, 0.55f));
        g.fillRect(0, 0, 160, 160);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 64));
        g.drawString(text, (160 - g.getFontMetrics().stringWidth(text)) / 2, 103);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "jpg", out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.size() <= 6144 ? out.toByteArray() : null;
    }
}
```

## Bước 11. Tự kiểm tra

```powershell
cd backend
mvn spring-boot:run
```

Lần đầu console in mật khẩu tạm của `admin`. Thử bằng PowerShell:

```powershell
$u = "http://localhost:8080/api"
$s = Invoke-RestMethod "$u/auth/login" -Method Post -ContentType "application/json" -Body '{"username":"admin","password":"MẬT_KHẨU_TẠM"}'
$h = @{ Authorization = "Bearer $($s.token)" }
Invoke-RestMethod "$u/admin/accounts" -Headers $h     # phải bị 403 vì chưa đổi mật khẩu tạm
```

Danh sách xong việc:

- [ ] Chưa đăng nhập gọi `/api/admin/accounts` nhận 401
- [ ] Dùng token của bác sĩ gọi `/api/staff/invoices` nhận 403
- [ ] Không có header `X-Station-Key` gọi `/api/station/commands/next` nhận 401
- [ ] Sai mật khẩu 5 lần thì lần thứ 6 dùng mật khẩu đúng vẫn bị từ chối
- [ ] Nhập BHYT sai dạng nhận 400 kèm câu tiếng Việt
- [ ] Test ở file `08` xanh

## Lỗi hay gặp

| Báo lỗi | Nguyên nhân |
|---|---|
| `Could not resolve com.hospital:card-contract` | Chưa chạy `mvn install` ở thư mục gốc |
| `Could not resolve placeholder 'APP_DATA_KEY'` | Chưa chạy `GenKeys`, hoặc không đứng trong thư mục `backend` |
| `Migration checksum mismatch` | Đã sửa `V1` sau khi chạy. Xem cuối file `05` |
| `Dữ liệu mã hóa bị sửa hoặc sai khóa` | Đổi `APP_DATA_KEY` khi CSDL còn dữ liệu cũ |
| Trạm báo `Trạm thẻ chưa được đăng ký` | `STATION_KEY` ở trạm khác lúc tạo bảng `station` |
