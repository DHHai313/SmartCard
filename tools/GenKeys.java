import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Chạy một lần khi dựng máy: java tools/GenKeys.java
 * Sinh backend/.env và backend/server-key.pem cho backend Spring Boot.
 */
public class GenKeys {
    public static void main(String[] args) throws Exception {
        Path backendDir = Path.of("backend");
        Files.createDirectories(backendDir);
        Path env = backendDir.resolve(".env");
        Path pem = backendDir.resolve("server-key.pem");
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
