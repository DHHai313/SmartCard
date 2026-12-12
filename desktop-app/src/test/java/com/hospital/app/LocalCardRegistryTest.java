package com.hospital.app;

import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.LocalCardRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalCardRegistryTest {

    @TempDir
    Path tempDir;

    @Test
    void registerPersistFindAndRevoke() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();

        Path file = tempDir.resolve("registry.json");
        LocalCardRegistry reg1 = new LocalCardRegistry(file);
        reg1.register("BN-2026-000100", kp.getPublic());
        assertTrue(Files.exists(file));

        // Tạo instance mới đọc lại từ file JSON
        LocalCardRegistry reg2 = new LocalCardRegistry(file);
        assertEquals(Optional.of(kp.getPublic()), reg2.find("BN-2026-000100"));

        Optional<CardRegistry.Entry> byKey = reg2.findByPublicKey(kp.getPublic());
        assertTrue(byKey.isPresent());
        assertEquals("BN-2026-000100", byKey.get().patientCode());
        assertTrue(byKey.get().active());

        // Thu hồi thẻ
        reg2.revoke("BN-2026-000100");
        LocalCardRegistry reg3 = new LocalCardRegistry(file);
        assertTrue(reg3.find("BN-2026-000100").isEmpty());
        Optional<CardRegistry.Entry> revoked = reg3.findByPublicKey(kp.getPublic());
        assertTrue(revoked.isPresent());
        assertFalse(revoked.get().active());

        // Xóa hẳn bản ghi khỏi sổ
        reg3.delete("BN-2026-000100");
        LocalCardRegistry reg4 = new LocalCardRegistry(file);
        assertTrue(reg4.findByPublicKey(kp.getPublic()).isEmpty());
        assertEquals(0, reg4.listAll().size());
    }

    @Test
    void survivesCorruptedJsonFileGracefully() throws Exception {
        Path file = tempDir.resolve("corrupt.json");
        Files.writeString(file, "{not valid json!!!", StandardCharsets.UTF_8);

        LocalCardRegistry reg = new LocalCardRegistry(file);
        assertTrue(reg.find("BN-ANY").isEmpty());
        assertTrue(Files.exists(tempDir.resolve("corrupt.json.corrupt")));

        // Sau khi hồi phục vẫn ghi mới bình thường
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        reg.register("BN-2026-000200", kp.getPublic());
        assertTrue(new LocalCardRegistry(file).find("BN-2026-000200").isPresent());
    }
}
