package com.hospital.app.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class LocalCardRegistry implements CardRegistry {

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public static class StoredRecord {
        public String patientCode;
        public String modulusBase64;
        public String exponentBase64;
        public String status; // ACTIVE or REVOKED
        public String updatedAt;
    }

    private final Path storagePath;
    private final Map<String, StoredRecord> records = new LinkedHashMap<>();

    public LocalCardRegistry() {
        this(Path.of(System.getProperty("user.home"), ".patient-card", "card-registry.json"));
    }

    public LocalCardRegistry(Path storagePath) {
        this.storagePath = storagePath;
        loadSafely();
    }

    public Path getStoragePath() {
        return storagePath;
    }

    @Override
    public synchronized void register(String patientCode, PublicKey key) {
        if (patientCode == null || patientCode.isBlank()) {
            throw new IllegalArgumentException("Mã bệnh nhân không được rỗng");
        }
        if (!(key instanceof RSAPublicKey rsaKey)) {
            throw new IllegalArgumentException("Chỉ hỗ trợ khóa công khai RSA");
        }
        StoredRecord rec = new StoredRecord();
        rec.patientCode = patientCode.trim();
        rec.modulusBase64 = Base64.getEncoder().encodeToString(toUnsignedBytes(rsaKey.getModulus()));
        rec.exponentBase64 = Base64.getEncoder().encodeToString(toUnsignedBytes(rsaKey.getPublicExponent()));
        rec.status = "ACTIVE";
        rec.updatedAt = Instant.now().toString();
        records.put(rec.patientCode, rec);
        save();
    }

    @Override
    public synchronized Optional<PublicKey> find(String patientCode) {
        if (patientCode == null) {
            return Optional.empty();
        }
        StoredRecord rec = records.get(patientCode.trim());
        if (rec == null || !"ACTIVE".equals(rec.status)) {
            return Optional.empty();
        }
        return parsePublicKey(rec);
    }

    @Override
    public synchronized void revoke(String patientCode) {
        if (patientCode == null) {
            return;
        }
        StoredRecord rec = records.get(patientCode.trim());
        if (rec != null) {
            rec.status = "REVOKED";
            rec.updatedAt = Instant.now().toString();
            save();
        }
    }

    @Override
    public synchronized void delete(String patientCode) {
        if (patientCode == null) {
            return;
        }
        if (records.remove(patientCode.trim()) != null) {
            save();
        }
    }

    @Override
    public synchronized Optional<Entry> findByPublicKey(PublicKey key) {
        if (!(key instanceof RSAPublicKey target)) {
            return Optional.empty();
        }
        String targetMod = Base64.getEncoder().encodeToString(toUnsignedBytes(target.getModulus()));
        String targetExp = Base64.getEncoder().encodeToString(toUnsignedBytes(target.getPublicExponent()));

        Entry fallbackRevoked = null;
        for (StoredRecord rec : records.values()) {
            if (targetMod.equals(rec.modulusBase64) && targetExp.equals(rec.exponentBase64)) {
                Optional<PublicKey> parsed = parsePublicKey(rec);
                if (parsed.isPresent()) {
                    boolean active = "ACTIVE".equals(rec.status);
                    Entry entry = new Entry(rec.patientCode, parsed.get(), active);
                    if (active) {
                        return Optional.of(entry);
                    }
                    fallbackRevoked = entry;
                }
            }
        }
        return Optional.ofNullable(fallbackRevoked);
    }

    @Override
    public synchronized List<Summary> listAll() {
        List<Summary> list = new ArrayList<>(records.size());
        for (StoredRecord rec : records.values()) {
            list.add(new Summary(
                    rec.patientCode,
                    "ACTIVE".equals(rec.status),
                    computeFingerprint(rec),
                    rec.updatedAt == null ? "" : rec.updatedAt));
        }
        return list;
    }

    private static String computeFingerprint(StoredRecord rec) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(Base64.getDecoder().decode(rec.modulusBase64));
            md.update(Base64.getDecoder().decode(rec.exponentBase64));
            byte[] hash = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format("%02X", hash[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception ex) {
            return "—";
        }
    }

    private void loadSafely() {
        records.clear();
        if (!Files.exists(storagePath)) {
            return;
        }
        try {
            Map<String, StoredRecord> loaded = MAPPER.readValue(
                    storagePath.toFile(),
                    new TypeReference<Map<String, StoredRecord>>() {});
            if (loaded != null) {
                for (Map.Entry<String, StoredRecord> e : loaded.entrySet()) {
                    StoredRecord r = e.getValue();
                    if (r != null && r.patientCode != null && r.modulusBase64 != null && r.exponentBase64 != null) {
                        records.put(e.getKey(), r);
                    }
                }
            }
        } catch (Exception ex) {
            try {
                Path backup = storagePath.resolveSibling(storagePath.getFileName() + ".corrupt");
                Files.move(storagePath, backup, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // bỏ qua nếu không thể đổi tên
            }
            records.clear();
        }
    }

    private void save() {
        try {
            Path parent = storagePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            MAPPER.writeValue(storagePath.toFile(), records);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể lưu file CardRegistry: " + e.getMessage(), e);
        }
    }

    private static Optional<PublicKey> parsePublicKey(StoredRecord rec) {
        try {
            byte[] mod = Base64.getDecoder().decode(rec.modulusBase64);
            byte[] exp = Base64.getDecoder().decode(rec.exponentBase64);
            PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(
                    new RSAPublicKeySpec(new BigInteger(1, mod), new BigInteger(1, exp)));
            return Optional.of(pub);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    private static byte[] toUnsignedBytes(BigInteger value) {
        byte[] raw = value.toByteArray();
        if (raw.length > 1 && raw[0] == 0x00) {
            byte[] trimmed = new byte[raw.length - 1];
            System.arraycopy(raw, 1, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return raw;
    }
}
