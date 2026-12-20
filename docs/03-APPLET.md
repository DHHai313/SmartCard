# 03. Applet: phần chạy trong thẻ

**Kết quả:** hai applet chạy trên jCardSim, 14 test đạt.
**Cần trước:** module `card-contract` (file `02`).

| Lớp | Việc |
|---|---|
| `CardService` | Danh sách việc applet Ví được nhờ applet Hồ sơ |
| `Kdf` | Biến PIN thành khóa AES (PBKDF2) |
| `KeyVault` | Giữ khóa dữ liệu DEK: sinh, bọc, mở, mã hóa, giải mã |
| `ProfileStore` | Ô nhớ hồ sơ và ảnh, chỉ chứa bản mã |
| `ProfileApplet` | Nhận lệnh, vòng đời thẻ, PIN, PUK, RSA |
| `WalletApplet` | Số dư, nạp, trả, hoàn |

## Bước 1. Năm luật của Java Card

Nhớ năm điều này trước khi viết, vì cô hay hỏi và sai là chạy không được trên thẻ thật:

1. **Không có** `String`, `int`, `long`, `List`. Chỉ dùng `byte`, `short`, `boolean` và mảng một chiều.
2. Phép cộng hai `short` ra `int`, nên luôn phải ép lại: `(short) (a + b)`.
3. **Chỉ `new` trong constructor.** Thẻ không tự dọn rác, `new` trong `process` là rò bộ nhớ tới khi hỏng thẻ.
4. Biến thành viên thường nằm ở bộ nhớ lâu dài, rút thẻ vẫn còn. Mảng tạo bằng `makeTransient...` nằm trong RAM, rút thẻ là mất.
5. Byte trong Java có dấu. Đọc độ dài phải viết `buf[4] & 0xFF`.

## Bước 2. Tạo module

`card-applet/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.hospital</groupId><artifactId>patient-card</artifactId><version>3.0.0</version>
    </parent>
    <artifactId>card-applet</artifactId>

    <dependencies>
        <dependency>
            <groupId>com.klinec</groupId><artifactId>jcardsim</artifactId>
            <version>${jcardsim.version}</version><scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>com.hospital</groupId><artifactId>card-contract</artifactId>
            <version>${project.version}</version><scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId>
            <version>${junit.version}</version><scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <artifactId>maven-compiler-plugin</artifactId>
                <configuration><release>8</release><testRelease>17</testRelease></configuration>
            </plugin>
            <plugin><artifactId>maven-surefire-plugin</artifactId></plugin>
        </plugins>
    </build>
</project>
```

Applet biên dịch ở mức Java 8 để không vô tình dùng cú pháp mới. Mọi lớp nằm trong gói `com.hospital.card`.

## Bước 3. `Kdf`: từ PIN ra khóa AES

**Vì sao cần?** PIN chỉ có 6 số, không đủ dài và không đủ ngẫu nhiên để làm khóa AES 16 byte. PBKDF2 trộn PIN với một `salt` ngẫu nhiên rồi băm lặp 1.000 vòng:

- `salt` làm hai thẻ cùng PIN vẫn ra hai khóa khác nhau.
- 1.000 vòng làm mỗi lần dò PIN tốn gấp 1.000 lần.

Java Card không có sẵn PBKDF2, nên tự viết từ SHA-256 theo đúng chuẩn.

`Kdf.java`:

```java
package com.hospital.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.MessageDigest;

/** PBKDF2-HMAC-SHA256, lấy 16 byte đầu làm khóa AES-128. */
final class Kdf {
    static final short ITERATIONS = 1000;

    private static final short BLOCK = 64;
    private static final short HASH = 32;
    // Vị trí trong mảng RAM w: khóa đã đệm | U | T
    private static final short U = 64;
    private static final short T = 96;

    private final MessageDigest sha;
    private final byte[] w;
    private final byte[] pad;

    Kdf() {
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        w = JCSystem.makeTransientByteArray((short) 128, JCSystem.CLEAR_ON_RESET);
        pad = JCSystem.makeTransientByteArray(BLOCK, JCSystem.CLEAR_ON_RESET);
    }

    void derive(byte[] secret, short off, short len, byte[] salt, byte[] out, short outOff) {
        Util.arrayFillNonAtomic(w, (short) 0, (short) 128, (byte) 0);
        Util.arrayCopyNonAtomic(secret, off, w, (short) 0, len);

        // U1 = HMAC(secret, salt || 00 00 00 01)
        Util.arrayCopyNonAtomic(salt, (short) 0, w, U, (short) 16);
        w[(short) (U + 19)] = 1;
        hmac((short) 20);
        Util.arrayCopyNonAtomic(w, U, w, T, HASH);

        // Ui = HMAC(secret, Ui-1), T = U1 xor U2 xor ...
        for (short i = 1; i < ITERATIONS; i++) {
            hmac(HASH);
            for (short j = 0; j < HASH; j++) {
                w[(short) (T + j)] ^= w[(short) (U + j)];
            }
        }
        Util.arrayCopyNonAtomic(w, T, out, outOff, (short) 16);
        Util.arrayFillNonAtomic(w, (short) 0, (short) 128, (byte) 0);
        Util.arrayFillNonAtomic(pad, (short) 0, BLOCK, (byte) 0);
    }

    /** w[U..U+32] = HMAC-SHA256(khóa, w[U..U+len]) */
    private void hmac(short len) {
        xorKey((byte) 0x36);
        sha.reset();
        sha.update(pad, (short) 0, BLOCK);
        sha.doFinal(w, U, len, w, U);
        xorKey((byte) 0x5C);
        sha.reset();
        sha.update(pad, (short) 0, BLOCK);
        sha.doFinal(w, U, HASH, w, U);
    }

    private void xorKey(byte value) {
        for (short i = 0; i < BLOCK; i++) {
            pad[i] = (byte) (w[i] ^ value);
        }
    }
}
```

**Tự kiểm tra.** So với thư viện của Java. Đây là bằng chứng mạnh nhất rằng mình viết đúng chuẩn. Tạo `card-applet/src/test/java/com/hospital/card/AppletTest.java`:

```java
package com.hospital.card;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardTx;
import com.hospital.contract.Order;
import com.hospital.contract.PinBlock;
import com.hospital.contract.TxType;
import com.licel.jcardsim.base.Simulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HexFormat;
import javacard.framework.AID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AppletTest {
    static {
        System.setProperty("com.licel.jcardsim.randomdata.secure", "1");
    }

    static final AID PROFILE = AIDUtil.create("F050415449454E5401");
    static final AID WALLET = AIDUtil.create("F050415449454E5402");
    static final String CARD = "HC26000001";
    static final byte[] PUK = "0123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);
    static final KeyPair SERVER = rsa();

    Simulator sim;

    @BeforeEach
    void newCard() {
        sim = new Simulator();
        sim.installApplet(PROFILE, ProfileApplet.class);
        sim.installApplet(WALLET, WalletApplet.class);
        sim.reset();
    }

    // ---------- công cụ ----------
```

```java
    static KeyPair rsa() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] bytes(Object... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Object p : parts) {
            out.writeBytes(p instanceof String s ? s.getBytes(StandardCharsets.UTF_8) : (byte[]) p);
        }
        return out.toByteArray();
    }
```

Các hàm tiện ích, dùng cho mọi test sau này (chưa có applet thì tạm bỏ phần gọi applet):

```java
    byte[] data;

    /** Gửi lệnh, cất dữ liệu trả về vào data, trả SW dạng hex. */
    String send(int ins, int p1, byte[] body) {
        byte[] head = {(byte) 0x80, (byte) ins, (byte) p1, 0};
        byte[] apdu = body == null ? bytes(head, new byte[]{0})
                : bytes(head, new byte[]{(byte) body.length}, body, new byte[]{0});
        byte[] r = sim.transmitCommand(apdu);
        data = Arrays.copyOf(r, r.length - 2);
        return HexFormat.of().withUpperCase().formatHex(r, r.length - 2, r.length);
    }

    String send(int ins, byte[] body) {
        return send(ins, 0, body);
    }

    void select(AID aid) {
        assertTrue(sim.selectApplet(aid));
    }

    void issue() {
        select(PROFILE);
        assertEquals("9000", send(0x12, bytes(CARD, PUK)));
        assertEquals("9000", send(0x40, 2, "Nguyễn Thị Minh Anh".getBytes(StandardCharsets.UTF_8)));
        assertEquals("9000", send(0x16, null));
        select(WALLET);
        byte[] n = CardCrypto.modulus((RSAPublicKey) SERVER.getPublic());
        assertEquals("9000", send(0x14, 0, Arrays.copyOfRange(n, 0, 128)));
        assertEquals("9000", send(0x14, 1, Arrays.copyOfRange(n, 128, 256)));
        select(PROFILE);
        assertEquals("9000", send(0x18, null));
    }

    void activate() {
        issue();
        assertEquals("9000", send(0x24, bytes("123456", "839201")));
    }

    void pin(String p) {
        select(PROFILE);
        assertEquals("9000", send(0x20, p.getBytes()));
    }

    byte[] cardKey() {
        assertEquals("9000", send(0x30, null));
        return data;
    }

    String topup(Order o, KeyPair signer) {
        byte[] sig = CardCrypto.sign(signer.getPrivate(), o.encode());
        select(WALLET);
        assertEquals("9000", send(0x60, 0, Arrays.copyOfRange(sig, 0, 128)));
        assertEquals("9000", send(0x60, 1, Arrays.copyOfRange(sig, 128, 256)));
        return send(0x62, o.encode());
    }

    String debit(int type, int amount, String code) {
        select(WALLET);
        return send(0x64, type, bytes(ByteBuffer.allocate(2).putShort((short) amount).array(), code));
    }
```

```java
    @Test
    void kdfGiongThuVienJava() throws Exception {
        byte[] salt = "salt-16-byte-123".getBytes();
        byte[] mine = new byte[16];
        new Kdf().derive("839201".getBytes(), (short) 0, (short) 6, salt, mine, (short) 0);
        byte[] java = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec("839201".toCharArray(), salt, Kdf.ITERATIONS, 128)).getEncoded();
        assertArrayEquals(java, mine);
    }
```

**Cô có thể hỏi:** *Sao không dùng Argon2?* Argon2 cố ý ngốn nhiều RAM (hàng MB), trong khi thẻ chỉ có vài KB. PBKDF2 chỉ cần SHA-256 và khoảng 200 byte RAM.

## Bước 4. `KeyVault`: két giữ khóa dữ liệu

Hình dung hai chiếc chìa cùng mở được một két, trong két là DEK:

```text
PIN + salt 1 --PBKDF2--> KEK --AES--> bản bọc số 1 --+
                                                     +--> DEK --> mã hóa hồ sơ
PUK + salt 2 --PBKDF2--> KEK --AES--> bản bọc số 2 --+
```

`KeyVault.java`:

```java
package com.hospital.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/** Giữ khóa dữ liệu DEK: sinh, bọc bằng PIN và PUK, mở, bọc lại, mã hóa, giải mã. */
final class KeyVault {
    static final short BLK = 16;
    static final byte SLOT_PIN = 0;
    static final byte SLOT_PUK = 1;

    // Một ngăn 32 byte = salt 16 byte + DEK đã bọc 16 byte
    private static final short SLOT = 32;
    // Vị trí trong mảng RAM tmp
    private static final short T_KEK = 0;
    private static final short T_DEK = 16;
    private static final short T_SLOT = 32;
    private static final short T_HASH = 64;
    private static final short T_SIZE = 96;

    private final AESKey dek;
    private final AESKey kek;
    private final Cipher cbc;
    private final Cipher ecb;
    private final MessageDigest sha;
    private final RandomData rnd;
    private final Kdf kdf;
    private final byte[] tmp;
    private final byte[] saltTmp;

    private final byte[] slots = new byte[(short) (2 * SLOT)];
    private final byte[] check = new byte[4];

    KeyVault() {
        dek = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        kek = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        cbc = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        ecb = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        kdf = new Kdf();
        tmp = JCSystem.makeTransientByteArray(T_SIZE, JCSystem.CLEAR_ON_RESET);
        saltTmp = JCSystem.makeTransientByteArray(BLK, JCSystem.CLEAR_ON_RESET);
    }

    /** Phát hành: sinh DEK mới và lưu 4 byte kiểm tra. DEK đang mở trong RAM. */
    void create() {
        rnd.generateData(tmp, T_DEK, BLK);
        dek.setKey(tmp, T_DEK);
        sha.reset();
        sha.doFinal(tmp, T_DEK, BLK, tmp, T_HASH);
        Util.arrayCopy(tmp, T_HASH, check, (short) 0, (short) 4);
        wipeTmp();
    }

    /** Chuẩn bị bản bọc mới trong RAM. Gọi commitWrap trong transaction để lưu. */
    void prepareWrap(byte[] secret, short off, short len) {
        rnd.generateData(saltTmp, (short) 0, BLK);
        kdf.derive(secret, off, len, saltTmp, tmp, T_KEK);
        kek.setKey(tmp, T_KEK);
        dek.getKey(tmp, T_DEK);
        Util.arrayCopyNonAtomic(saltTmp, (short) 0, tmp, T_SLOT, BLK);
        ecb.init(kek, Cipher.MODE_ENCRYPT);
        ecb.doFinal(tmp, T_DEK, BLK, tmp, (short) (T_SLOT + BLK));
        kek.clearKey();
    }

    void commitWrap(byte slot) {
        Util.arrayCopy(tmp, T_SLOT, slots, (short) (slot * SLOT), SLOT);
    }

    /** Mở DEK vào RAM. Trả về false nếu 4 byte kiểm tra không khớp. */
    boolean open(byte slot, byte[] secret, short off, short len) {
        short base = (short) (slot * SLOT);
        Util.arrayCopyNonAtomic(slots, base, saltTmp, (short) 0, BLK);
        kdf.derive(secret, off, len, saltTmp, tmp, T_KEK);
        kek.setKey(tmp, T_KEK);
        ecb.init(kek, Cipher.MODE_DECRYPT);
        ecb.doFinal(slots, (short) (base + BLK), BLK, tmp, T_DEK);
        kek.clearKey();
        sha.reset();
        sha.doFinal(tmp, T_DEK, BLK, tmp, T_HASH);
        boolean ok = Util.arrayCompare(tmp, T_HASH, check, (short) 0, (short) 4) == 0;
        if (ok) {
            dek.setKey(tmp, T_DEK);
        }
        wipeTmp();
        return ok;
    }

    void close() {
        dek.clearKey();
        wipeTmp();
    }

    void wipeTmp() {
        Util.arrayFillNonAtomic(tmp, (short) 0, T_SIZE, (byte) 0);
    }

    void destroy() {
        Util.arrayFillNonAtomic(slots, (short) 0, (short) slots.length, (byte) 0);
        Util.arrayFillNonAtomic(check, (short) 0, (short) 4, (byte) 0);
        close();
    }

    static short padLen(short len) {
        return (short) ((short) (len + 15) & (short) 0xFFF0);
    }

    /** Mã hóa in[inOff..] (tự đệm số 0). Ghi IV ngẫu nhiên rồi tới bản mã vào out. */
    short encrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        short padded = padLen(len);
        Util.arrayFillNonAtomic(in, (short) (inOff + len), (short) (padded - len), (byte) 0);
        rnd.generateData(saltTmp, (short) 0, BLK);
        Util.arrayCopyNonAtomic(saltTmp, (short) 0, out, outOff, BLK);
        cbc.init(dek, Cipher.MODE_ENCRYPT, saltTmp, (short) 0, BLK);
        return (short) (BLK + cbc.doFinal(in, inOff, padded, out, (short) (outOff + BLK)));
    }

    /** Ngược lại với encrypt. len là độ dài thật của dữ liệu. */
    void decrypt(byte[] in, short inOff, short len, byte[] out, short outOff) {
        cbc.init(dek, Cipher.MODE_DECRYPT, in, inOff, BLK);
        cbc.doFinal(in, (short) (inOff + BLK), padLen(len), out, outOff);
    }
}
```

Bốn chỗ đáng để ý:

- **`prepareWrap` tách khỏi `commitWrap`.** Tính toán nặng làm trong RAM trước. Trong transaction chỉ còn một lệnh chép 32 byte. Transaction càng ngắn càng an toàn.
- **`check` là 4 byte đầu của SHA-256(DEK).** Dùng để chắc khóa mở ra đúng. 4 byte không đủ để suy ngược ra DEK.
- **Bọc DEK bằng ECB có sao không?** ECB lộ mẫu khi có nhiều khối giống nhau. Ở đây chỉ có đúng một khối 16 byte ngẫu nhiên nên không có mẫu nào để lộ.
- **RAM loại `CLEAR_ON_RESET`, không phải `CLEAR_ON_DESELECT`.** Xem khung dưới.

> **Bẫy lớn nhất của thiết kế hai applet.** Nhập PIN ở applet Hồ sơ, rồi chuyển sang applet Ví để trừ tiền. Nếu DEK và cờ phiên nằm ở RAM `CLEAR_ON_DESELECT` (như code cũ) thì đúng lúc chuyển applet chúng bị xóa, và mục "thẻ đang mở sẵn nhờ PIN ở bước 2" trong đặc tả không chạy được. Dùng `CLEAR_ON_RESET` thì chuyển applet vẫn còn, rút thẻ mới mất. Đổi lại, làm xong phải chủ động gọi LOGOUT.

## Bước 5. `ProfileStore`: ô nhớ hồ sơ

`ProfileStore.java`:

```java
package com.hospital.card;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;

/** Vùng nhớ lâu dài chứa hồ sơ và ảnh. Mọi thứ ở đây đều là bản mã. */
final class ProfileStore {
    // Chỉ số là mã trường (tag). Giá trị là độ dài tối đa, tính bằng byte.
    private static final short[] MAX = {0, 10, 64, 4, 96, 15, 1, 1, 12, 128, 160, 160, 4};
    static final byte TAG_LAST = 12;

    static final short CHUNK = 224;          // 14 khối AES
    private static final short CHUNK_ENC = 240; // IV 16 + 224
    private static final short CHUNKS = 28;  // 28 x 224 = 6272 >= 6144
    static final short PHOTO_MAX = 6144;

    private final KeyVault vault;
    private final short[] offsets = new short[(short) (TAG_LAST + 1)];
    private final short[] lengths = new short[(short) (TAG_LAST + 1)];
    private final byte[] fields;
    private final byte[] photo = new byte[(short) (CHUNKS * CHUNK_ENC)];
    private final byte[] ram;
    private short photoLen;

    ProfileStore(KeyVault vault) {
        this.vault = vault;
        short off = 0;
        for (short t = 1; t <= TAG_LAST; t++) {
            offsets[t] = off;
            off = (short) (off + KeyVault.BLK + KeyVault.padLen(MAX[t]));
        }
        fields = new byte[off];
        ram = JCSystem.makeTransientByteArray(CHUNK_ENC, JCSystem.CLEAR_ON_RESET);
    }

    void writeField(byte tag, byte[] buf, short off, short len) {
        checkTag(tag);
        if (len > MAX[tag]) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short encLen = 0;
        if (len > 0) {
            encLen = vault.encrypt(buf, off, len, ram, (short) 0);
        }
        JCSystem.beginTransaction();
        if (encLen > 0) {
            Util.arrayCopy(ram, (short) 0, fields, offsets[tag], encLen);
        }
        lengths[tag] = len;
        JCSystem.commitTransaction();
    }

    short readField(byte tag, byte[] out) {
        checkTag(tag);
        short len = lengths[tag];
        if (len > 0) {
            vault.decrypt(fields, offsets[tag], len, out, (short) 0);
        }
        return len;
    }

    void writePhotoChunk(short index, byte[] buf, short off, short len) {
        checkChunk(index);
        if (len <= 0 || len > CHUNK) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        photoLen = 0; // ảnh chỉ hợp lệ lại sau khi chốt
        short encLen = vault.encrypt(buf, off, len, ram, (short) 0);
        Util.arrayCopyNonAtomic(ram, (short) 0, photo, (short) (index * CHUNK_ENC), encLen);
    }

    void commitPhoto(short total) {
        if (total < 0 || total > PHOTO_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        photoLen = total;
    }

    short photoLength() {
        return photoLen;
    }

    short readPhotoChunk(short index, byte[] out) {
        checkChunk(index);
        short left = (short) (photoLen - (short) (index * CHUNK));
        if (left <= 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short len = left < CHUNK ? left : CHUNK;
        vault.decrypt(photo, (short) (index * CHUNK_ENC), len, out, (short) 0);
        return len;
    }

    void erase() {
        photoLen = 0;
        for (short t = 1; t <= TAG_LAST; t++) {
            lengths[t] = 0;
        }
        Util.arrayFillNonAtomic(fields, (short) 0, (short) fields.length, (byte) 0);
        Util.arrayFillNonAtomic(photo, (short) 0, (short) photo.length, (byte) 0);
    }

    private static void checkTag(byte tag) {
        if (tag < 1 || tag > TAG_LAST) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }

    private static void checkChunk(short index) {
        if (index < 0 || index >= CHUNKS) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
    }
}
```

**Vì sao mảnh ảnh là 224 byte?** Một APDU chở tối đa 255 byte, và AES cần bội của 16. 224 = 14 × 16, thêm 16 byte IV là 240. Ảnh 6.144 byte cần 28 mảnh.

**Vì sao ghi ảnh không dùng transaction?** Bộ đệm transaction của thẻ thật nhỏ hơn nhiều so với 6 KB ảnh. Thay vào đó, đặt `photoLen = 0` trước, ghi các mảnh, cuối cùng mới chốt độ dài. Rút thẻ giữa chừng thì thẻ coi như chưa có ảnh, không bao giờ có ảnh hỏng.

## Bước 6. `CardService` và khung `ProfileApplet`

`CardService.java`:

```java
package com.hospital.card;

import javacard.framework.Shareable;

/** Những gì applet Ví được phép nhờ applet Hồ sơ làm hộ. */
public interface CardService extends Shareable {
    /** Trạng thái thẻ, xem hằng số ST_... trong ProfileApplet. */
    byte getCardState();

    /** true nếu PIN đã được nhập đúng trong lần cắm thẻ này. */
    boolean isSessionOpen();

    /**
     * Lấy vé giao dịch tiền. Mỗi lần nhập PIN chỉ có đúng một vé.
     * PIN nhập trên web gắn với đúng số tiền và mã giao dịch bệnh nhân đã thấy, nên phải đưa hai thứ đó vào so.
     * Trả về 9000 nếu được, không thì là mã lỗi để ném ra.
     */
    short takeMoneyTicket(byte[] buf, short amountOff, short codeOff);

    /** Chép 10 byte mã thẻ vào buf (phải là bộ đệm APDU). */
    void copyCardCode(byte[] buf, short off);

    /** Ký len byte tại buf[off], ghi chữ ký 256 byte vào buf[0]. */
    short signTx(byte[] buf, short off, short len);
}
```

```java
package com.hospital.card;

import javacard.framework.AID;
import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Shareable;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

/** Applet Hồ sơ: vòng đời thẻ, PIN, PUK, hồ sơ mã hóa, khóa RSA của thẻ. */
public class ProfileApplet extends Applet implements CardService {
    static final byte CLA_CARD = (byte) 0x80;

    static final byte ST_BLANK = 0;
    static final byte ST_PERSO = 1;
    static final byte ST_MUST_CHANGE = 2;
    static final byte ST_ACTIVE = 3;
    static final byte ST_TERMINATED = 4;

    private static final byte INS_STATUS = 0x10;
    private static final byte INS_PERSO_BEGIN = 0x12;
    private static final byte INS_GEN_KEYS = 0x16;
    private static final byte INS_PERSO_FINISH = 0x18;
    private static final byte INS_TERMINATE = 0x1E;
    private static final byte INS_VERIFY = 0x20;
    private static final byte INS_PIN_CHALLENGE = 0x22;
    private static final byte INS_CHANGE_PIN = 0x24;
    private static final byte INS_PIN_SEALED = 0x26;
    private static final byte INS_RESET_PIN = 0x2C;
    private static final byte INS_LOGOUT = 0x2E;
    private static final byte INS_PUBKEY = 0x30;
    private static final byte INS_SIGN_AUTH = 0x32;
    private static final byte INS_WRITE = 0x40;
    private static final byte INS_READ = 0x42;
    private static final byte INS_PHOTO_WRITE = 0x44;
    private static final byte INS_PHOTO_COMMIT = 0x45;
    private static final byte INS_PHOTO_READ = 0x46;
    private static final byte INS_PHOTO_INFO = 0x47;

    private static final short SW_BLOCKED = (short) 0x6983;
    private static final short SW_MUST_CHANGE = (short) 0x6F10;
    private static final short SW_WEAK_PIN = (short) 0x6F11;
    private static final short SW_NOT_CONFIRMED = (short) 0x6F13;

    private static final byte PIN_LEN = 6;
    private static final byte PUK_LEN = 16;
    static final byte CODE_LEN = 10;
    private static final byte[] DEFAULT_PIN = {'1', '2', '3', '4', '5', '6'};
    private static final byte[] AUTH = {'A', 'U', 'T', 'H'};
    // AID của applet Ví, applet duy nhất được dùng CardService
    private static final byte[] WALLET_AID = {
        (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x02};

    // Vị trí trong mảng RAM session
    private static final short S_OPEN = 0;
    private static final short S_TICKET = 1;
    private static final short S_BOUND = 2;  // vé chỉ dùng cho đúng số tiền và mã trong mảng bound
    private static final short S_NONCE = 3;  // đang có số ngẫu nhiên chờ PIN từ web

    // Khối PIN gửi từ web, sau khi giải mã: "PN" số ngẫu nhiên(16) việc(1) PIN(6) PIN mới(6) số tiền(2) mã(8)
    private static final short PB_LEN = 41;
    private static final short PB_NONCE = 2;
    private static final short PB_OP = 18;
    private static final short PB_PIN = 19;
    private static final short PB_NEW = 25;
    private static final short PB_AMOUNT = 31;
    private static final byte OP_UNLOCK = 1;
    private static final byte OP_CHANGE = 2;

    private final OwnerPIN pin = new OwnerPIN((byte) 3, PIN_LEN);
    private final OwnerPIN puk = new OwnerPIN((byte) 5, PUK_LEN);
    private final byte[] cardCode = new byte[CODE_LEN];
    private final boolean[] session;
    private final byte[] nonce;
    private final byte[] bound;
    private final PinUnwrap unwrap;
    private final KeyVault vault;
    private final ProfileStore store;
    private final KeyPair rsa;
    private final Signature signer;
    private byte state = ST_BLANK;
    private boolean hasKeys;

    private ProfileApplet() {
        session = JCSystem.makeTransientBooleanArray((short) 4, JCSystem.CLEAR_ON_RESET);
        nonce = JCSystem.makeTransientByteArray((short) 16, JCSystem.CLEAR_ON_RESET);
        bound = JCSystem.makeTransientByteArray((short) 10, JCSystem.CLEAR_ON_RESET);
        unwrap = new PinUnwrap();
        vault = new KeyVault();
        store = new ProfileStore(vault);
        rsa = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_2048);
        signer = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
    }

    public static void install(byte[] b, short off, byte len) {
        ProfileApplet a = new ProfileApplet();
        if (len == 0 || b[off] == 0) {
            a.register();
        } else {
            a.register(b, (short) (off + 1), b[off]);
        }
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA_CARD) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_STATUS: status(apdu); break;
            case INS_PERSO_BEGIN: persoBegin(apdu); break;
            case INS_GEN_KEYS: genKeys(); break;
            case INS_PERSO_FINISH: persoFinish(); break;
            case INS_TERMINATE: terminate(apdu); break;
            case INS_VERIFY: verify(apdu); break;
            case INS_PIN_CHALLENGE: pinChallenge(apdu); break;
            case INS_CHANGE_PIN: changePin(apdu); break;
            case INS_PIN_SEALED: pinSealed(apdu); break;
            case INS_RESET_PIN: resetPin(apdu); break;
            case INS_LOGOUT: closeSession(); break;
            case INS_PUBKEY: publicKey(apdu); break;
            case INS_SIGN_AUTH: signAuth(apdu); break;
            case INS_WRITE: writeField(apdu); break;
            case INS_READ: readField(apdu); break;
            case INS_PHOTO_WRITE: photoWrite(apdu); break;
            case INS_PHOTO_COMMIT: photoCommit(apdu); break;
            case INS_PHOTO_READ: photoRead(apdu); break;
            case INS_PHOTO_INFO: photoInfo(apdu); break;
            default: ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }
```

Mẹo: lúc đầu tạm ghi chú (`//`) những dòng `case` chưa viết hàm, làm tới đâu mở tới đó.

`getModulus` và `SIGN_AUTH` trả 256 byte. Với `Le = 00`, một APDU trả về được đúng 256 byte, nên không cần chia.

### 6.1. Trạng thái và điều kiện chung

```java
    // ---------- Trạng thái ----------

    private void status(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        buf[0] = state;
        buf[1] = pin.getTriesRemaining();
        buf[2] = session[S_OPEN] ? (byte) 1 : (byte) 0;
        buf[3] = 3; // phiên bản giao thức
        buf[4] = (byte) ((hasKeys ? 1 : 0) | (store.photoLength() > 0 ? 2 : 0));
        Util.arrayCopyNonAtomic(cardCode, (short) 0, buf, (short) 5, CODE_LEN);
        apdu.setOutgoingAndSend((short) 0, (short) 15);
    }
```

```java
    // ---------- Điều kiện chung ----------

    private void requirePerso() {
        if (state != ST_PERSO || !session[S_OPEN]) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireIssued() {
        if (state != ST_MUST_CHANGE && state != ST_ACTIVE) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireKeys() {
        if (!hasKeys) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void requireSession() {
        if (state == ST_MUST_CHANGE) {
            ISOException.throwIt(SW_MUST_CHANGE);
        }
        if (!session[S_OPEN]) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
    }

    private static short receiveAny(APDU apdu) {
        short len = apdu.setIncomingAndReceive();
        if (len != (short) (apdu.getBuffer()[ISO7816.OFFSET_LC] & 0xFF)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return len;
    }

    private static void receive(APDU apdu, short expected) {
        if (receiveAny(apdu) != expected) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
    }
```

### 6.2. Phát hành

```java
    // ---------- Phát hành ----------

    private void persoBegin(APDU apdu) {
        // Cho phép làm lại từ đầu nếu lần ghi trước bị rút thẻ giữa chừng
        if (state != ST_BLANK && state != ST_PERSO) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        receive(apdu, (short) (CODE_LEN + PUK_LEN));
        byte[] buf = apdu.getBuffer();
        short pukOff = (short) (ISO7816.OFFSET_CDATA + CODE_LEN);
        state = ST_PERSO;
        hasKeys = false;
        store.erase();
        Util.arrayCopy(buf, ISO7816.OFFSET_CDATA, cardCode, (short) 0, CODE_LEN);
        puk.update(buf, pukOff, PUK_LEN);
        pin.update(DEFAULT_PIN, (short) 0, PIN_LEN);
        vault.create();
        vault.prepareWrap(DEFAULT_PIN, (short) 0, PIN_LEN);
        vault.commitWrap(KeyVault.SLOT_PIN);
        vault.prepareWrap(buf, pukOff, PUK_LEN);
        vault.commitWrap(KeyVault.SLOT_PUK);
        vault.wipeTmp();
        session[S_OPEN] = true; // mở để ghi hồ sơ, không có vé tiền
        session[S_TICKET] = false;
    }

    private void genKeys() {
        requirePerso();
        rsa.genKeyPair();
        unwrap.keys.genKeyPair();
        hasKeys = true;
    }

    private void persoFinish() {
        requirePerso();
        if (!hasKeys) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        state = ST_MUST_CHANGE;
        closeSession();
    }
```

`persoBegin` mở phiên để trạm ghi hồ sơ, nhưng **không phát vé tiền**. Lúc này khóa dữ liệu đang nằm trong RAM, `persoFinish` xóa nó đi.

### 6.3. PIN và PUK

```java
    // ---------- PIN và PUK ----------

    private void verify(APDU apdu) {
        requireIssued();
        receive(apdu, PIN_LEN);
        checkPin(apdu.getBuffer(), ISO7816.OFFSET_CDATA);
        session[S_OPEN] = true;
        session[S_TICKET] = state == ST_ACTIVE;
        session[S_BOUND] = false; // nhập tại quầy: bệnh nhân thấy số tiền trên màn hình trạm
    }

    private void changePin(APDU apdu) {
        requireIssued();
        receive(apdu, (short) (2 * PIN_LEN));
        short oldOff = ISO7816.OFFSET_CDATA;
        doChangePin(apdu.getBuffer(), oldOff, (short) (oldOff + PIN_LEN));
    }

    private void doChangePin(byte[] buf, short oldOff, short newOff) {
        checkPin(buf, oldOff); // PIN cũ sai thì dừng ở đây, đúng thì DEK đã mở
        if (isWeak(buf, newOff)
                || Util.arrayCompare(buf, oldOff, buf, newOff, PIN_LEN) == 0
                || Util.arrayCompare(buf, newOff, DEFAULT_PIN, (short) 0, PIN_LEN) == 0) {
            closeSession();
            ISOException.throwIt(SW_WEAK_PIN);
        }
        vault.prepareWrap(buf, newOff, PIN_LEN);
        JCSystem.beginTransaction();
        vault.commitWrap(KeyVault.SLOT_PIN);
        pin.update(buf, newOff, PIN_LEN);
        state = ST_ACTIVE;
        JCSystem.commitTransaction();
        closeSession(); // muốn làm tiếp phải nhập PIN mới
    }

    private void resetPin(APDU apdu) {
        requireIssued();
        receive(apdu, PUK_LEN);
        byte[] buf = apdu.getBuffer();
        checkPuk(buf);
        if (!vault.open(KeyVault.SLOT_PUK, buf, ISO7816.OFFSET_CDATA, PUK_LEN)) {
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        }
        vault.prepareWrap(DEFAULT_PIN, (short) 0, PIN_LEN);
        JCSystem.beginTransaction();
        vault.commitWrap(KeyVault.SLOT_PIN);
        pin.update(DEFAULT_PIN, (short) 0, PIN_LEN); // đồng thời đặt lại 3 lần thử
        state = ST_MUST_CHANGE;
        JCSystem.commitTransaction();
        puk.reset();
        closeSession();
    }

    private void terminate(APDU apdu) {
        requireIssued();
        receive(apdu, PUK_LEN);
        checkPuk(apdu.getBuffer());
        state = ST_TERMINATED; // đổi trạng thái trước, xóa dữ liệu sau
        store.erase();
        vault.destroy();
        rsa.getPrivate().clearKey();
        unwrap.destroy();
        hasKeys = false;
        closeSession();
    }

    // ---------- PIN nhập trên web ----------

    /** Số ngẫu nhiên dùng một lần. Web phải gói nó cùng PIN, nên bản mã cũ gửi lại không dùng được. */
    private void pinChallenge(APDU apdu) {
        requireIssued();
        requireKeys();
        byte[] buf = apdu.getBuffer();
        unwrap.random(nonce);
        session[S_NONCE] = true;
        Util.arrayCopyNonAtomic(nonce, (short) 0, buf, (short) 0, (short) 16);
        apdu.setOutgoingAndSend((short) 0, (short) 16);
    }

    /** Nhận khối PIN đã mã hóa, P1 = 0 rồi 1. Đủ hai nửa thì giải mã và làm. */
    private void pinSealed(APDU apdu) {
        requireIssued();
        receive(apdu, (short) 128);
        byte[] buf = apdu.getBuffer();
        byte half = buf[ISO7816.OFFSET_P1];
        if (half != 0 && half != 1) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        unwrap.receive(half, buf, ISO7816.OFFSET_CDATA);
        if (half == 0) {
            return;
        }
        if (!session[S_NONCE]) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        session[S_NONCE] = false; // dùng một lần, kể cả khi sai
        short len = unwrap.decode(buf);
        if (len != PB_LEN || buf[0] != 'P' || buf[1] != 'N'
                || Util.arrayCompare(buf, PB_NONCE, nonce, (short) 0, (short) 16) != 0) {
            Util.arrayFillNonAtomic(buf, (short) 0, PB_LEN, (byte) 0);
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        try {
            if (buf[PB_OP] == OP_CHANGE) {
                doChangePin(buf, PB_PIN, PB_NEW);
            } else if (buf[PB_OP] == OP_UNLOCK) {
                checkPin(buf, PB_PIN);
                session[S_OPEN] = true;
                // Số tiền 0 là chỉ xem hồ sơ, không có vé tiền
                session[S_TICKET] = state == ST_ACTIVE && Util.getShort(buf, PB_AMOUNT) != 0;
                session[S_BOUND] = true;
                Util.arrayCopyNonAtomic(buf, PB_AMOUNT, bound, (short) 0, (short) 10);
            } else {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        } finally {
            Util.arrayFillNonAtomic(buf, (short) 0, PB_LEN, (byte) 0); // xóa PIN khỏi bộ đệm
        }
    }

    /** PIN nằm ở buf[off]. Đúng thì mở DEK, sai thì đóng phiên và trả 63Cx. */
    private void checkPin(byte[] buf, short off) {
        if (pin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_BLOCKED);
        }
        if (!pin.check(buf, off, PIN_LEN)) {
            closeSession();
            ISOException.throwIt((short) (0x63C0 | pin.getTriesRemaining()));
        }
        if (!vault.open(KeyVault.SLOT_PIN, buf, off, PIN_LEN)) {
            closeSession();
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        }
    }

    private void checkPuk(byte[] buf) {
        if (puk.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_BLOCKED);
        }
        if (!puk.check(buf, ISO7816.OFFSET_CDATA, PUK_LEN)) {
            ISOException.throwIt((short) (0x63C0 | puk.getTriesRemaining()));
        }
    }

    private void closeSession() {
        session[S_OPEN] = false;
        session[S_TICKET] = false;
        session[S_BOUND] = false;
        pin.reset();
        vault.close();
    }

    /** Yếu: có ký tự không phải số, toàn một số, hoặc dãy tăng/giảm đều 1. */
    private static boolean isWeak(byte[] b, short off) {
        short step = (short) (b[(short) (off + 1)] - b[off]);
        boolean run = step == 0 || step == 1 || step == -1;
        for (short i = 0; i < PIN_LEN; i++) {
            byte c = b[(short) (off + i)];
            if (c < '0' || c > '9') {
                return true;
            }
            if (i > 0 && (short) (c - b[(short) (off + i - 1)]) != step) {
                run = false;
            }
        }
        return run;
    }
```

- **Vì sao dùng `OwnerPIN` mà không tự so mảng?** `OwnerPIN` trừ lượt thử *trước* khi so. Kẻ gian có rút điện ngay khi thấy sai thì lượt thử vẫn đã bị trừ.
- **Đổi PIN là ba thay đổi trong một transaction:** bản bọc mới, PIN mới, trạng thái mới. Thiếu một trong ba là khóa vĩnh viễn hồ sơ.
- **`isWeak` nằm trong thẻ**, không chỉ ở giao diện. Phần mềm khác nối vào cũng không đặt được PIN yếu.

### 6.4. RSA, hồ sơ và ảnh

```java
    // ---------- RSA ----------

    private void publicKey(APDU apdu) {
        requireKeys();
        byte[] buf = apdu.getBuffer();
        // P1 = 0: khóa ký, P1 = 1: khóa nhận PIN từ web
        KeyPair which = buf[ISO7816.OFFSET_P1] == 1 ? unwrap.keys : rsa;
        short len = ((RSAPublicKey) which.getPublic()).getModulus(buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    /** Ký "AUTH" + mã thẻ + 32 byte ngẫu nhiên của máy chủ. Không cần PIN. */
    private void signAuth(APDU apdu) {
        requireKeys();
        receive(apdu, (short) 32);
        byte[] buf = apdu.getBuffer();
        signer.init(rsa.getPrivate(), Signature.MODE_SIGN);
        signer.update(AUTH, (short) 0, (short) 4);
        signer.update(cardCode, (short) 0, CODE_LEN);
        short len = signer.sign(buf, ISO7816.OFFSET_CDATA, (short) 32, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    // ---------- Hồ sơ và ảnh ----------

    private void writeField(APDU apdu) {
        requireSession();
        short len = receiveAny(apdu);
        byte[] buf = apdu.getBuffer();
        store.writeField(buf[ISO7816.OFFSET_P1], buf, ISO7816.OFFSET_CDATA, len);
    }

    private void readField(APDU apdu) {
        requireSession();
        byte[] buf = apdu.getBuffer();
        apdu.setOutgoingAndSend((short) 0, store.readField(buf[ISO7816.OFFSET_P1], buf));
    }

    private void photoWrite(APDU apdu) {
        requireSession();
        short len = receiveAny(apdu);
        byte[] buf = apdu.getBuffer();
        store.writePhotoChunk(buf[ISO7816.OFFSET_P1], buf, ISO7816.OFFSET_CDATA, len);
    }

    private void photoCommit(APDU apdu) {
        requireSession();
        receive(apdu, (short) 2);
        store.commitPhoto(Util.getShort(apdu.getBuffer(), ISO7816.OFFSET_CDATA));
    }

    private void photoRead(APDU apdu) {
        requireSession();
        byte[] buf = apdu.getBuffer();
        apdu.setOutgoingAndSend((short) 0, store.readPhotoChunk(buf[ISO7816.OFFSET_P1], buf));
    }

    private void photoInfo(APDU apdu) {
        requireSession();
        Util.setShort(apdu.getBuffer(), (short) 0, store.photoLength());
        apdu.setOutgoingAndSend((short) 0, (short) 2);
    }
```

Không có lệnh nào đưa khóa riêng ra ngoài. Đây là câu trả lời cho "làm sao chống sao chép thẻ": chép được mã thẻ và khóa công khai cũng không ký được.

### 6.5. Phần chia sẻ cho applet Ví

```java
    // ---------- Phần chia sẻ cho applet Ví ----------

    public Shareable getShareableInterfaceObject(AID client, byte parameter) {
        if (client != null && client.equals(WALLET_AID, (short) 0, (byte) WALLET_AID.length)) {
            return this;
        }
        return null;
    }

    public byte getCardState() {
        return state;
    }

    public boolean isSessionOpen() {
        return state == ST_ACTIVE && session[S_OPEN];
    }

    public short takeMoneyTicket(byte[] buf, short amountOff, short codeOff) {
        boolean ok = isSessionOpen() && session[S_TICKET];
        session[S_TICKET] = false;
        if (!ok) {
            return ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED;
        }
        if (session[S_BOUND] && (Util.arrayCompare(buf, amountOff, bound, (short) 0, (short) 2) != 0
                || Util.arrayCompare(buf, codeOff, bound, (short) 2, (short) 8) != 0)) {
            return SW_NOT_CONFIRMED; // trạm gửi số tiền khác số bệnh nhân đã xác nhận
        }
        return ISO7816.SW_NO_ERROR;
    }

    public void copyCardCode(byte[] buf, short off) {
        Util.arrayCopyNonAtomic(cardCode, (short) 0, buf, off, CODE_LEN);
    }

    public short signTx(byte[] buf, short off, short len) {
        if (!isSessionOpen() || buf[off] != 'T' || buf[(short) (off + 1)] != 'X') {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        signer.init(rsa.getPrivate(), Signature.MODE_SIGN);
        return signer.sign(buf, off, len, buf, (short) 0);
    }
}
```

- `getShareableInterfaceObject` kiểm AID người gọi. Applet lạ cài vào thẻ sẽ nhận `null`.
- `signTx` chỉ ký nội dung mở đầu bằng `TX`. Applet Ví có lỗi cũng không lừa được nó ký `AUTH`.
- Chỉ truyền **bộ đệm APDU** qua lại. Trên thẻ thật, tường lửa cấm applet này đọc mảng riêng của applet kia, riêng bộ đệm APDU thì cả hai cùng đọc được.

**Tự kiểm tra:** thêm các test sau vào `AppletTest` rồi chạy `mvn -pl card-applet -am test`. Hàm `issue` có chọn applet Ví, nên tạm bỏ 4 dòng đó tới khi xong bước 7.

```java
    @Test
    void phaiDoiPinMacDinhTruoc() {
        issue();
        assertEquals("9000", send(0x20, "123456".getBytes()));
        assertEquals("6F10", send(0x42, 2, null));
        select(WALLET);
        assertEquals("6F10", send(0x50, null));
    }

    @Test
    void tuChoiPinYeu() {
        issue();
        for (String weak : new String[]{"123456", "111111", "234567", "654321", "12a456"}) {
            assertEquals("6F11", send(0x24, bytes("123456", weak)), weak);
        }
        assertEquals("9000", send(0x24, bytes("123456", "839201")));
        assertEquals("6F11", send(0x24, bytes("839201", "839201")));
        assertEquals("6F11", send(0x24, bytes("839201", "123456")));
    }

    @Test
    void doiPinKhongMatHoSo() {
        activate();
        assertEquals("6982", send(0x42, 2, null));
        pin("839201");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
        assertEquals("9000", send(0x24, bytes("839201", "550172")));
        pin("550172");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
    }

    @Test
    void saiBaLanThiKhoaVaPukMoLai() {
        activate();
        assertEquals("63C2", send(0x20, "000001".getBytes()));
        assertEquals("63C1", send(0x20, "000001".getBytes()));
        assertEquals("63C0", send(0x20, "000001".getBytes()));
        assertEquals("6983", send(0x20, "839201".getBytes()));
        sim.reset();
        select(PROFILE);
        assertEquals("6983", send(0x20, "839201".getBytes()), "rút thẻ không cứu được lượt thử");
        assertEquals("63C4", send(0x2C, new byte[16]));
        assertEquals("9000", send(0x2C, PUK));
        assertEquals("9000", send(0x24, bytes("123456", "902817")));
        pin("902817");
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
    }

    @Test
    void rutTheLaMatPhien() {
        activate();
        pin("839201");
        sim.reset();
        select(PROFILE);
        assertEquals("6982", send(0x42, 2, null));
    }

    @Test
    void anhGhiVaDocLai() {
        activate();
        pin("839201");
        byte[] photo = new byte[6144];
        new java.util.Random(1).nextBytes(photo);
        for (int i = 0; i * 224 < photo.length; i++) {
            assertEquals("9000", send(0x44, i,
                    Arrays.copyOfRange(photo, i * 224, Math.min(photo.length, i * 224 + 224))));
        }
        assertEquals("9000", send(0x45, ByteBuffer.allocate(2).putShort((short) 6144).array()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i * 224 < photo.length; i++) {
            assertEquals("9000", send(0x46, i, null));
            out.writeBytes(data);
        }
        assertArrayEquals(photo, out.toByteArray());
    }

    @Test
    void kyChungMinhTheThat() {
        issue();
        byte[] key = cardKey();
        byte[] nonce = new byte[32];
        nonce[5] = 9;
        assertEquals("9000", send(0x32, nonce));
        assertTrue(CardCrypto.verify(key, CardCrypto.authMessage(CARD, nonce), data));
        nonce[5] = 8;
        assertFalse(CardCrypto.verify(key, CardCrypto.authMessage(CARD, nonce), data));
    }
```

## Bước 7. `WalletApplet`

```java
package com.hospital.card;

import javacard.framework.AID;
import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

/** Applet Ví: số dư, nạp, thanh toán, hoàn. PIN và chữ ký nhờ applet Hồ sơ. */
public class WalletApplet extends Applet {
    private static final byte INS_SERVER_KEY = 0x14;
    private static final byte INS_BALANCE = 0x50;
    private static final byte INS_LAST = 0x52;
    private static final byte INS_SIGN_LAST = 0x53;
    private static final byte INS_LOAD_SIG = 0x60;
    private static final byte INS_TOPUP = 0x62;
    private static final byte INS_DEBIT = 0x64;

    private static final byte TYPE_TOPUP = 1;
    private static final byte TYPE_PAY = 2;
    private static final byte TYPE_REFUND = 3;
    private static final byte TYPE_TRANSFER = 4;

    private static final short LIMIT = 30000; // đơn vị 1.000 đồng
    private static final short SW_NOT_ENOUGH = (short) 0x6F01;
    private static final short SW_OVER_LIMIT = (short) 0x6F02;
    private static final short SW_MUST_CHANGE = (short) 0x6F10;
    private static final short SW_BAD_SERVER_SIG = (short) 0x6F12;

    // Giao dịch: "TX" loại(1) mã thẻ(10) số thứ tự(2) số tiền(2) số dư sau(2) mã giao dịch(8)
    private static final short TX_LEN = 27;
    // Lệnh nạp: "OD" loại(1) mã thẻ(10) số thứ tự(2) số tiền(2) mã giao dịch(8)
    private static final short OD_LEN = 25;
    private static final short P_TYPE = 2;
    private static final short P_CARD = 3;
    private static final short P_SEQ = 13;
    private static final short P_AMOUNT = 15;
    private static final short OD_CODE = 17;
    private static final short TX_BALANCE = 17;
    private static final short TX_CODE = 19;

    private static final byte[] PROFILE_AID = {
        (byte) 0xF0, 0x50, 0x41, 0x54, 0x49, 0x45, 0x4E, 0x54, 0x01};
    private static final byte[] EXPONENT = {0x01, 0x00, 0x01}; // 65537

    private final byte[] modulus = new byte[256];
    private final RSAPublicKey serverKey;
    private final Signature verifier;
    private final byte[] orderSig;
    private final byte[] work;
    private final byte[] last = new byte[TX_LEN];
    private short balance;
    private short seq;

    private WalletApplet() {
        serverKey = (RSAPublicKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_RSA_PUBLIC, KeyBuilder.LENGTH_RSA_2048, false);
        verifier = Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false);
        orderSig = JCSystem.makeTransientByteArray((short) 256, JCSystem.CLEAR_ON_RESET);
        work = JCSystem.makeTransientByteArray(TX_LEN, JCSystem.CLEAR_ON_RESET);
    }

    public static void install(byte[] b, short off, byte len) {
        WalletApplet a = new WalletApplet();
        if (len == 0 || b[off] == 0) {
            a.register();
        } else {
            a.register(b, (short) (off + 1), b[off]);
        }
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != ProfileApplet.CLA_CARD) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        CardService card = cardService();
        if (buf[ISO7816.OFFSET_INS] == INS_SERVER_KEY) {
            loadServerKey(apdu, card);
            return;
        }
        if (card.getCardState() == ProfileApplet.ST_MUST_CHANGE) {
            ISOException.throwIt(SW_MUST_CHANGE);
        }
        if (!card.isSessionOpen()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_BALANCE:
                Util.setShort(buf, (short) 0, balance);
                Util.setShort(buf, (short) 2, seq);
                apdu.setOutgoingAndSend((short) 0, (short) 4);
                break;
            case INS_LAST: sendLast(apdu); break;
            case INS_SIGN_LAST: signLast(apdu, card); break;
            case INS_LOAD_SIG: loadOrderSig(apdu); break;
            case INS_TOPUP: topup(apdu, card); break;
            case INS_DEBIT: debit(apdu, card); break;
            default: ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    /** Hỏi JCRE lấy đối tượng chia sẻ của applet Hồ sơ. */
    private static CardService cardService() {
        AID aid = JCSystem.lookupAID(PROFILE_AID, (short) 0, (byte) PROFILE_AID.length);
        if (aid == null) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        CardService s = (CardService) JCSystem.getAppletShareableInterfaceObject(aid, (byte) 0);
        if (s == null) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        return s;
    }

    /** Khóa công khai 256 byte không vừa một APDU nên gửi làm hai nửa, P1 = 0 rồi 1. */
    private void loadServerKey(APDU apdu, CardService card) {
        if (card.getCardState() != ProfileApplet.ST_PERSO) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte half = receiveHalf(apdu);
        Util.arrayCopy(apdu.getBuffer(), ISO7816.OFFSET_CDATA, modulus, (short) (half * 128), (short) 128);
        if (half == 1) {
            serverKey.setModulus(modulus, (short) 0, (short) 256);
            serverKey.setExponent(EXPONENT, (short) 0, (short) 3);
            balance = 0;
            seq = 0;
            Util.arrayFillNonAtomic(last, (short) 0, TX_LEN, (byte) 0);
        }
    }

    private void loadOrderSig(APDU apdu) {
        byte half = receiveHalf(apdu);
        Util.arrayCopyNonAtomic(apdu.getBuffer(), ISO7816.OFFSET_CDATA,
                orderSig, (short) (half * 128), (short) 128);
    }
```

### 7.1. Nạp tiền: năm cửa kiểm tra

```java
    // ---------- Nạp tiền ----------

    private void topup(APDU apdu, CardService card) {
        receive(apdu, OD_LEN);
        byte[] buf = apdu.getBuffer();
        short od = ISO7816.OFFSET_CDATA;
        useTicket(card, buf, (short) (od + P_AMOUNT), (short) (od + OD_CODE));

        verifier.init(serverKey, Signature.MODE_VERIFY);
        if (!verifier.verify(buf, od, OD_LEN, orderSig, (short) 0, (short) 256)) {
            ISOException.throwIt(SW_BAD_SERVER_SIG);
        }
        byte type = buf[(short) (od + P_TYPE)];
        if (buf[od] != 'O' || buf[(short) (od + 1)] != 'D'
                || (type != TYPE_TOPUP && type != TYPE_TRANSFER)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        // Mã thẻ của chính thẻ này, chép tạm ra sau phần dữ liệu để so
        short mine = (short) (od + OD_LEN);
        card.copyCardCode(buf, mine);
        if (Util.arrayCompare(buf, (short) (od + P_CARD), buf, mine, ProfileApplet.CODE_LEN) != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (Util.getShort(buf, (short) (od + P_SEQ)) != (short) (seq + 1)) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED); // lệnh cũ gửi lại
        }
        short amount = checkAmount(Util.getShort(buf, (short) (od + P_AMOUNT)));
        if (amount > (short) (LIMIT - balance)) {
            ISOException.throwIt(SW_OVER_LIMIT);
        }
        apply(apdu, card, type, amount, (short) (balance + amount), (short) (od + OD_CODE));
    }
```

| Cửa | Chặn được gì |
|---|---|
| Vé giao dịch | Nạp hoặc trừ mà bệnh nhân không bấm PIN |
| Chữ ký máy chủ | Trạm bị hack tự cộng tiền |
| Mã thẻ | Lấy lệnh nạp của thẻ A đút vào thẻ B |
| Số thứ tự | Gửi lại lệnh nạp cũ để cộng hai lần |
| Hạn mức | Số dư vượt 30 triệu, hoặc tràn kiểu `short` |

Viết `amount > LIMIT - balance` chứ không viết `balance + amount > LIMIT`. Cách sau có thể tràn `short` thành số âm và lọt qua.

### 7.2. Thanh toán, hoàn tiền, ghi và ký

```java
    // ---------- Thanh toán (P1 = 2) và hoàn tiền (P1 = 3) ----------

    private void debit(APDU apdu, CardService card) {
        receive(apdu, (short) 10); // số tiền 2 byte + mã giao dịch 8 byte
        byte[] buf = apdu.getBuffer();
        byte type = buf[ISO7816.OFFSET_P1];
        if (type != TYPE_PAY && type != TYPE_REFUND) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        useTicket(card, buf, ISO7816.OFFSET_CDATA, (short) (ISO7816.OFFSET_CDATA + 2));
        short amount = checkAmount(Util.getShort(buf, ISO7816.OFFSET_CDATA));
        if (amount > balance) {
            ISOException.throwIt(SW_NOT_ENOUGH);
        }
        apply(apdu, card, type, amount, (short) (balance - amount), (short) (ISO7816.OFFSET_CDATA + 2));
    }

    // ---------- Phần chung ----------

    private static void useTicket(CardService card, byte[] buf, short amountOff, short codeOff) {
        short sw = card.takeMoneyTicket(buf, amountOff, codeOff);
        if (sw != ISO7816.SW_NO_ERROR) {
            ISOException.throwIt(sw);
        }
    }

    private static short checkAmount(short amount) {
        if (amount <= 0 || amount > LIMIT) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        return amount;
    }

    /** Dựng giao dịch trong RAM, rồi đổi số dư, số thứ tự và giao dịch cuối cùng một lúc. */
    private void apply(APDU apdu, CardService card, byte type, short amount, short newBalance, short codeOff) {
        byte[] buf = apdu.getBuffer();
        short newSeq = (short) (seq + 1);
        if (newSeq <= 0) { // quá 32.767 giao dịch, phải đổi thẻ
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        work[0] = 'T';
        work[1] = 'X';
        work[P_TYPE] = type;
        Util.setShort(work, P_SEQ, newSeq);
        Util.setShort(work, P_AMOUNT, amount);
        Util.setShort(work, TX_BALANCE, newBalance);
        Util.arrayCopyNonAtomic(buf, codeOff, work, TX_CODE, (short) 8);
        card.copyCardCode(buf, (short) 0);
        Util.arrayCopyNonAtomic(buf, (short) 0, work, P_CARD, ProfileApplet.CODE_LEN);

        JCSystem.beginTransaction();
        balance = newBalance;
        seq = newSeq;
        Util.arrayCopy(work, (short) 0, last, (short) 0, TX_LEN);
        JCSystem.commitTransaction();
        sendLast(apdu);
    }

    private void sendLast(APDU apdu) {
        requireLast();
        Util.arrayCopyNonAtomic(last, (short) 0, apdu.getBuffer(), (short) 0, TX_LEN);
        apdu.setOutgoingAndSend((short) 0, TX_LEN);
    }

    private void signLast(APDU apdu, CardService card) {
        requireLast();
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(last, (short) 0, buf, (short) 0, TX_LEN);
        apdu.setOutgoingAndSend((short) 0, card.signTx(buf, (short) 0, TX_LEN));
    }

    private void requireLast() {
        if (seq == 0) {
            ISOException.throwIt(ISO7816.SW_RECORD_NOT_FOUND);
        }
    }

    private static byte receiveHalf(APDU apdu) {
        receive(apdu, (short) 128);
        byte p1 = apdu.getBuffer()[ISO7816.OFFSET_P1];
        if (p1 != 0 && p1 != 1) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        return p1;
    }

    private static void receive(APDU apdu, short expected) {
        if (apdu.setIncomingAndReceive() != expected) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
    }
}
```

Số dư, số thứ tự và giao dịch cuối nằm trong **một** transaction. Chữ ký không nằm trong đó mà có lệnh riêng `SIGN_LAST`. Nhờ vậy mất mạng hay rút thẻ sau khi trừ tiền, lần sau vẫn ký lại đúng giao dịch ấy.

**Tự kiểm tra:** thêm nốt các test còn lại.

```java
    @Test
    void napVaTra() {
        activate();
        byte[] key = cardKey();
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 1, 500, "NT000001"), SERVER));
        CardTx tx = CardTx.decode(data);
        assertEquals(new CardTx(TxType.TOPUP, CARD, 1, 500, 500, "NT000001"), tx);
        assertEquals("9000", send(0x53, null));
        assertTrue(CardCrypto.verify(key, tx.encode(), data));

        assertEquals("6982", debit(2, 100, "HD000001"), "vé đã dùng cho lần nạp");
        pin("839201");
        assertEquals("9000", debit(2, 180, "HD000001"));
        assertEquals(320, CardTx.decode(data).balance());
        select(PROFILE);
        assertEquals("9000", send(0x40, 10, "Penicillin".getBytes()), "phiên vẫn mở để ghi dị ứng");
        assertEquals("6982", debit(2, 1, "HD000002"), "nhưng không trừ được lần hai");
        pin("839201");
        assertEquals("6F01", debit(2, 321, "HD000002"));
        pin("839201");
        assertEquals("9000", debit(3, 320, "HT000001"));
        assertEquals(0, CardTx.decode(data).balance());
    }

    @Test
    void lenhNapSaiBiTuChoi() {
        activate();
        pin("839201");
        Order ok = new Order(TxType.TOPUP, CARD, 1, 500, "NT000001");
        assertEquals("6F12", topup(ok, rsa()), "khóa máy chủ giả");
        pin("839201");
        assertEquals("6A80", topup(new Order(TxType.TOPUP, "HC26000002", 1, 500, "NT000001"), SERVER));
        pin("839201");
        assertEquals("9000", topup(ok, SERVER));
        pin("839201");
        assertEquals("6985", topup(ok, SERVER), "gửi lại lệnh cũ");
        pin("839201");
        assertEquals("6F02", topup(new Order(TxType.TOPUP, CARD, 2, 29501, "NT000002"), SERVER));
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 2, 29500, "NT000002"), SERVER));
    }

    @Test
    void phatHanhDoDangThiLamLaiDuoc() {
        select(PROFILE);
        assertEquals("9000", send(0x12, bytes(CARD, PUK)));
        sim.reset();
        select(PROFILE);
        assertEquals("6985", send(0x16, null));
        issue();
        assertEquals("6985", send(0x12, bytes(CARD, PUK)), "thẻ đã phát hành thì không ghi đè");
    }

    @Test
    void huyThe() {
        activate();
        assertEquals("9000", send(0x1E, PUK));
        assertEquals("6985", send(0x20, "839201".getBytes()));
        assertEquals("9000", send(0x10, null));
        assertEquals(4, data[0]);
    }

    @Test
    void haiTheKhongTrungKhoa() {
        issue();
        byte[] a = cardKey();
        newCard();
        issue();
        assertNotEquals(HexFormat.of().formatHex(a), HexFormat.of().formatHex(cardKey()));
    }

    @Test
    void boNhoTheKhongLoTen() throws Exception {
        activate();
        // Đọc thẳng vùng nhớ lâu dài bằng reflection, chỉ làm được trên thẻ ảo
        var appletField = Simulator.class.getDeclaredField("runtime");
        appletField.setAccessible(true);
        Object runtime = appletField.get(sim);
        var getApplet = com.licel.jcardsim.base.SimulatorRuntime.class.getDeclaredMethod("getApplet", AID.class);
        getApplet.setAccessible(true);
        Object applet = getApplet.invoke(runtime, PROFILE);
        var storeField = ProfileApplet.class.getDeclaredField("store");
        storeField.setAccessible(true);
        var fieldsField = ProfileStore.class.getDeclaredField("fields");
        fieldsField.setAccessible(true);
        byte[] raw = (byte[]) fieldsField.get(storeField.get(applet));
        assertFalse(new String(raw, StandardCharsets.ISO_8859_1).contains("Minh Anh"));
        assertFalse(Arrays.equals(new byte[raw.length], raw));
    }

    // ---------- PIN nhập trên web ----------

    byte[] pinKey() {
        select(PROFILE);
        assertEquals("9000", send(0x30, 1, null));
        return data;
    }

    byte[] challenge() {
        select(PROFILE);
        assertEquals("9000", send(0x22, null));
        assertEquals(16, data.length);
        return data;
    }

    String sealed(byte[] cipher) {
        select(PROFILE);
        assertEquals("9000", send(0x26, 0, Arrays.copyOfRange(cipher, 0, 128)));
        return send(0x26, 1, Arrays.copyOfRange(cipher, 128, 256));
    }

    byte[] web(byte[] key, byte[] nonce, int op, String pin, String newPin, int amount, String code) {
        return PinBlock.seal(key, PinBlock.encode(nonce, op, pin, newPin, amount, code));
    }

    @Test
    void pinTuWebChiTruDungSoTienDaXacNhan() {
        activate();
        byte[] key = pinKey();
        pin("839201");
        assertEquals("9000", topup(new Order(TxType.TOPUP, CARD, 1, 500, "NT000001"), SERVER));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("6F13", debit(2, 200, "HD000001"), "trạm đổi số tiền");
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("6F13", debit(2, 180, "HD000002"), "trạm đổi mã hóa đơn");
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 180, "HD000001")));
        assertEquals("9000", debit(2, 180, "HD000001"));
        assertEquals(320, CardTx.decode(data).balance());
    }

    @Test
    void banMaCuKhongDungLaiDuoc() {
        activate();
        byte[] key = pinKey();
        byte[] old = web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null);
        assertEquals("9000", sealed(old));
        assertEquals("6985", sealed(old), "số ngẫu nhiên đã dùng");
        challenge();
        assertEquals("6A80", sealed(old), "số ngẫu nhiên mới không khớp");
        byte[] broken = web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null);
        broken[100] ^= 1;
        assertEquals("6A80", sealed(broken));
    }

    @Test
    void saiPinTuWebCungBiTruLuot() {
        activate();
        byte[] key = pinKey();
        assertEquals("63C2", sealed(web(key, challenge(), PinBlock.UNLOCK, "000000", null, 0, null)));
        assertEquals("63C1", sealed(web(key, challenge(), PinBlock.UNLOCK, "000000", null, 0, null)));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.UNLOCK, "839201", null, 0, null)));
    }

    @Test
    void xemTuWebKhongCoVeTien() {
        activate();
        assertEquals("9000", sealed(web(pinKey(), challenge(), PinBlock.UNLOCK, "839201", null, 0, null)));
        assertEquals("9000", send(0x42, 2, null));
        assertEquals("Nguyễn Thị Minh Anh", new String(data, StandardCharsets.UTF_8));
        assertEquals("6982", debit(2, 1, "HD000001"));
    }

    @Test
    void doiPinMacDinhTuWeb() {
        issue();
        byte[] key = pinKey();
        assertEquals("6F11", sealed(web(key, challenge(), PinBlock.CHANGE, "123456", "111111", 0, null)));
        assertEquals("9000", sealed(web(key, challenge(), PinBlock.CHANGE, "123456", "839201", 0, null)));
        pin("839201");
        assertEquals("9000", send(0x42, 2, null));
    }

    @Test
    void haiKhoaCuaTheKhacNhau() {
        issue();
        byte[] pinKey = pinKey();
        assertNotEquals(HexFormat.of().formatHex(pinKey), HexFormat.of().formatHex(cardKey()));
    }
}
```

## Bước 8. Hai bẫy của jCardSim

Cả hai đều đã gặp thật khi chạy thử. Chúng không báo lỗi, chỉ làm kết quả sai.

**Bẫy 1: mọi thẻ sinh cùng một dãy "ngẫu nhiên".** Mặc định `RandomData` của jCardSim luôn bắt đầu từ cùng một điểm, nên hai thẻ có **cùng DEK và cùng salt**. Phải bật nguồn ngẫu nhiên thật, trước khi tạo thẻ:

```java
System.setProperty("com.licel.jcardsim.randomdata.secure", "1");
```

**Bẫy 2: `new Simulator()` dùng chung một bộ nhớ.** Tạo thẻ thứ hai là xóa thẻ thứ nhất. `new CardSimulator()` trong repo cũ cũng kế thừa cách này. Muốn nhiều thẻ thì:

```java
new Simulator(new SimulatorRuntime());
```

Test `haiTheKhongTrungKhoa` canh khóa RSA. Muốn tự thấy bẫy 1, xóa dòng `setProperty` rồi in vùng nhớ của hai thẻ mới.

## Danh sách xong việc

- [ ] `mvn -pl card-applet -am test`: 14 test xanh
- [ ] Giải thích được vì sao có DEK mà không mã hóa thẳng bằng PIN
- [ ] Giải thích được vé giao dịch
- [ ] Chỉ ra được ba chỗ dùng transaction: ghi trường hồ sơ, đổi PIN và đặt lại PIN, đổi số dư
- [ ] Giải thích được `CLEAR_ON_RESET` khác `CLEAR_ON_DESELECT` ở đâu

## Bản đồ bài cô dạy

| Bài | Chỉ vào đâu |
|---|---|
| APDU | `process`, `receiveAny`, `setOutgoingAndSend` |
| Transient object | `session`, `tmp`, `orderSig` và hai khóa AES |
| Transaction | `WalletApplet.apply`, `ProfileApplet.changePin`, `ProfileStore.writeField` |
| Cài đặt applet | `install` và constructor, `new` một lần duy nhất |
| Shareable | `CardService`, `getShareableInterfaceObject`, `cardService()` |
| Mật mã | `Kdf`, `KeyVault`, `signAuth`, `signTx`, `verifier` |
