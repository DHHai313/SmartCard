# 04. Trạm thẻ: đầu đọc ảo và phần mềm đọc thẻ

**Kết quả:** một cửa sổ Java Swing ở quầy, hiện lệnh từ máy chủ, nhận PIN và làm việc với thẻ.
**Cần trước:** file `02`, `03`. Làm tới bước 6 chưa cần backend.

## Bước 1. Hiểu vì sao tách làm hai chương trình

Thẻ ảo chỉ sống trong RAM của chương trình chứa nó. Nếu nhét jCardSim vào phần mềm đọc thẻ như bản cũ, đóng cửa sổ là mất thẻ và mất tiền trong thẻ. Vì vậy:

| Chương trình | Giống cái gì ngoài đời |
|---|---|
| `card-host` | Cái đầu đọc và một hộp thẻ |
| `card-station` | Phần mềm trên máy tính ở quầy |

Tắt và mở lại `card-station` thoải mái, thẻ vẫn còn. Chỉ khi tắt `card-host` thẻ mới mất.

## Bước 2. Module `card-host`

`card-host/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.hospital</groupId><artifactId>patient-card</artifactId><version>3.0.0</version>
    </parent>
    <artifactId>card-host</artifactId>

    <dependencies>
        <dependency>
            <groupId>com.hospital</groupId><artifactId>card-applet</artifactId><version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>com.klinec</groupId><artifactId>jcardsim</artifactId><version>${jcardsim.version}</version>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.codehaus.mojo</groupId><artifactId>exec-maven-plugin</artifactId>
                <configuration><mainClass>com.hospital.host.CardHost</mainClass></configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

Một thẻ ảo:

`VirtualCard.java`:

```java
package com.hospital.host;

import com.hospital.card.ProfileApplet;
import com.hospital.card.WalletApplet;
import com.licel.jcardsim.base.Simulator;
import com.licel.jcardsim.base.SimulatorRuntime;
import com.licel.jcardsim.utils.AIDUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import javacard.framework.AID;

/** Một thẻ ảo: một Simulator riêng, cài sẵn hai applet. */
public final class VirtualCard {
    static {
        // Không có dòng này thì MỌI thẻ ảo sinh cùng DEK và salt (xem bước 8 của 03-APPLET.md)
        System.setProperty("com.licel.jcardsim.randomdata.secure", "1");
    }

    public static final AID PROFILE = AIDUtil.create("F050415449454E5401");
    public static final AID WALLET = AIDUtil.create("F050415449454E5402");

    // Phải tự tạo SimulatorRuntime. new Simulator() không tham số dùng CHUNG một bộ nhớ,
    // tạo thẻ thứ hai là xóa mất thẻ thứ nhất.
    private final Simulator sim = new Simulator(new SimulatorRuntime());

    public VirtualCard() {
        sim.installApplet(PROFILE, ProfileApplet.class);
        sim.installApplet(WALLET, WalletApplet.class);
        sim.reset();
    }

    public synchronized byte[] transmit(byte[] apdu) {
        return sim.transmitCommand(apdu);
    }

    /** Rút thẻ rồi cắm lại: RAM của thẻ mất, dữ liệu lâu dài còn. */
    public synchronized void reset() {
        sim.reset();
    }

    /** Chép 256 byte đầu vùng hồ sơ để cho xem bản mã. Thẻ thật không có cách nào làm việc này. */
    public synchronized byte[] dump() {
        try {
            Method getApplet = SimulatorRuntime.class.getDeclaredMethod("getApplet", AID.class);
            getApplet.setAccessible(true);
            Object store = field(getApplet.invoke(field(sim, Simulator.class, "runtime"), PROFILE),
                    ProfileApplet.class, "store");
            return Arrays.copyOf((byte[]) field(store, store.getClass(), "fields"), 256);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object field(Object target, Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
}
```

Đầu đọc, nghe ở cổng 9025:

`CardHost.java`:

```java
package com.hospital.host;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Đầu đọc và hộp thẻ ảo, chạy thành tiến trình riêng. Tắt phần mềm đọc thẻ thì thẻ vẫn còn.
 * Khung tin vào: 1 byte lệnh, 2 byte độ dài, dữ liệu. Khung tin ra: 2 byte độ dài, dữ liệu.
 */
public final class CardHost {
    private final List<VirtualCard> cards = new ArrayList<>();
    private VirtualCard inserted;

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 9025;
        // Chỉ nghe trên máy này, máy khác trong mạng không gửi APDU tới được
        try (ServerSocket server = new ServerSocket(port, 5, InetAddress.getLoopbackAddress())) {
            System.out.println("Đầu đọc thẻ ảo đang chạy ở cổng " + port);
            new CardHost().serve(server);
        }
    }

    public void serve(ServerSocket server) throws IOException {
        while (!server.isClosed()) {
            Socket s = server.accept();
            Thread t = new Thread(() -> talk(s));
            t.setDaemon(true);
            t.start();
        }
    }

    private void talk(Socket socket) {
        try (socket; DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(
                        new BufferedOutputStream(socket.getOutputStream()))) {
            socket.setTcpNoDelay(true);
            while (true) {
                int op = in.readByte();
                byte[] body = new byte[in.readUnsignedShort()];
                in.readFully(body);
                byte[] reply = handle((char) op, body);
                out.writeShort(reply.length);
                out.write(reply);
                out.flush();
            }
        } catch (EOFException e) {
            // phần mềm đọc thẻ đã đóng kết nối
        } catch (IOException e) {
            System.err.println("Mất kết nối: " + e.getMessage());
        }
    }

    private synchronized byte[] handle(char op, byte[] body) {
        switch (op) {
            case 'N': // thẻ trắng mới, trả về số thứ tự trong hộp
                cards.add(new VirtualCard());
                return new byte[]{(byte) (cards.size() - 1)};
            case 'C': // hộp đang có bao nhiêu thẻ
                return new byte[]{(byte) cards.size()};
            case 'I': // cắm thẻ số body[0], cắm là cấp điện lại nên RAM trống
                inserted = body.length == 1 && body[0] >= 0 && body[0] < cards.size() ? cards.get(body[0]) : null;
                if (inserted != null) {
                    inserted.reset();
                }
                return new byte[]{(byte) (inserted == null ? 0 : 1)};
            case 'E': // rút thẻ
                if (inserted != null) {
                    inserted.reset();
                }
                inserted = null;
                return new byte[0];
            case 'A': // APDU, trả rỗng nghĩa là không có thẻ
                return inserted == null ? new byte[0] : inserted.transmit(body);
            case 'D': // xem bản mã, chỉ để demo
                return inserted == null ? new byte[0] : inserted.dump();
            default:
                return new byte[0];
        }
    }
}
```

`setTcpNoDelay` và `BufferedOutputStream` không phải cho đẹp. Thiếu chúng, mỗi APDU bị hệ điều hành giữ lại vài chục mili giây để gom gói, chạy thử cả một vòng mất gần 20 giây. Thêm vào thì còn khoảng một giây.

**Kiểm tra:** `mvn install -DskipTests` rồi `mvn -pl card-host exec:java`, thấy dòng "Đầu đọc thẻ ảo đang chạy".

## Bước 3. Module `card-station`: đường truyền

`card-station/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.hospital</groupId><artifactId>patient-card</artifactId><version>3.0.0</version>
    </parent>
    <artifactId>card-station</artifactId>

    <dependencies>
        <dependency>
            <groupId>com.hospital</groupId><artifactId>card-contract</artifactId><version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>com.fasterxml.jackson.core</groupId><artifactId>jackson-databind</artifactId><version>${jackson.version}</version>
        </dependency>
        <dependency>
            <groupId>com.fasterxml.jackson.datatype</groupId><artifactId>jackson-datatype-jsr310</artifactId><version>${jackson.version}</version>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.codehaus.mojo</groupId><artifactId>exec-maven-plugin</artifactId>
                <configuration><mainClass>com.hospital.station.StationFrame</mainClass></configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

Module này **không** phụ thuộc jCardSim. Nó chỉ biết gửi byte qua `CardTransport`, nên sau này dùng thẻ thật chỉ phải viết thêm một lớp.

`CardTransport.java`:

```java
package com.hospital.station;

/** Đường gửi APDU. Đổi sang đầu đọc thật chỉ cần viết thêm một lớp PcscTransport. */
public interface CardTransport {
    byte[] transmit(byte[] apdu);
}
```

`HostTransport.java`:

```java
package com.hospital.station;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.Socket;

/** Nói chuyện với CardHost qua socket trên cùng máy. */
public final class HostTransport implements CardTransport, AutoCloseable {
    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    public HostTransport(int port) throws IOException {
        socket = new Socket(InetAddress.getLoopbackAddress(), port);
        socket.setTcpNoDelay(true); // gửi ngay, không chờ gom gói
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    private synchronized byte[] call(char op, byte... body) {
        try {
            out.writeByte(op);
            out.writeShort(body.length);
            out.write(body);
            out.flush();
            byte[] reply = new byte[in.readUnsignedShort()];
            in.readFully(reply);
            return reply;
        } catch (IOException e) {
            throw new UncheckedIOException("Mất kết nối với đầu đọc thẻ", e);
        }
    }

    @Override
    public byte[] transmit(byte[] apdu) {
        byte[] r = call('A', apdu);
        if (r.length < 2) {
            throw new IllegalStateException("Chưa cắm thẻ");
        }
        return r;
    }

    public int newBlankCard() {
        return call('N')[0];
    }

    public int cardCount() {
        return call('C')[0];
    }

    public boolean insert(int index) {
        return call('I', (byte) index)[0] == 1;
    }

    public void eject() {
        call('E');
    }

    public byte[] dump() {
        return call('D');
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
```

Lớp in APDU để giải thích khi demo. PIN và PUK luôn bị che:

`LoggingTransport.java`:

```java
package com.hospital.station;

import java.util.HexFormat;
import java.util.Set;

/** In APDU ra console để giải thích khi demo. Lệnh có PIN hoặc PUK thì che phần dữ liệu. */
public final class LoggingTransport implements CardTransport {
    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();
    // PERSO_BEGIN, TERMINATE, VERIFY_PIN, CHANGE_PIN, RESET_PIN
    private static final Set<Integer> SECRET = Set.of(0x12, 0x1E, 0x20, 0x24, 0x2C);

    private final CardTransport next;

    public LoggingTransport(CardTransport next) {
        this.next = next;
    }

    @Override
    public byte[] transmit(byte[] apdu) {
        boolean secret = apdu[0] == (byte) 0x80 && SECRET.contains(apdu[1] & 0xFF);
        System.out.println(">> " + (secret ? HEX.formatHex(apdu, 0, 5) + " ** đã che **" : cut(apdu)));
        byte[] r = next.transmit(apdu);
        System.out.println("<< " + cut(r));
        return r;
    }

    private static String cut(byte[] b) {
        return b.length <= 48 ? HEX.formatHex(b)
                : HEX.formatHex(b, 0, 24) + " ... " + HEX.formatHex(b, b.length - 2, b.length) + " (" + b.length + " byte)";
    }
}
```

## Bước 4. `PatientCard`: mỗi hàm một việc của thẻ

`CardException.java`:

```java
package com.hospital.station;

/** Thẻ trả về mã khác 9000. Đổi mã thành câu tiếng Việt ở đúng một chỗ này. */
public class CardException extends RuntimeException {
    public final int sw;

    public CardException(int sw) {
        super(message(sw));
        this.sw = sw;
    }

    public boolean wrongPin() {
        return (sw & 0xFFF0) == 0x63C0;
    }

    private static String message(int sw) {
        if ((sw & 0xFFF0) == 0x63C0) {
            int left = sw & 0x0F;
            return left == 0 ? "Sai mã. Thẻ đã khóa, hãy gặp bộ phận quản lý thẻ" : "Sai mã, còn " + left + " lần";
        }
        return switch (sw) {
            case 0x6983 -> "Thẻ đã khóa, hãy gặp bộ phận quản lý thẻ";
            case 0x6982 -> "Cần nhập PIN";
            case 0x6985 -> "Thẻ không ở trạng thái phù hợp, hoặc lệnh đã dùng rồi";
            case 0x6F01 -> "Số dư không đủ";
            case 0x6F02 -> "Vượt hạn mức ví 30 triệu đồng";
            case 0x6F10 -> "Hãy đổi PIN mặc định trước";
            case 0x6F11 -> "PIN mới quá dễ đoán hoặc trùng PIN cũ";
            case 0x6F12 -> "Lệnh nạp không phải do bệnh viện ký";
            default -> String.format("Thẻ báo lỗi %04X", sw);
        };
    }
}
```

`PatientCard.java`:

```java
package com.hospital.station;

import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.ProfileCodec;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Proof;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mỗi hàm là một việc của thẻ. Bên ngoài lớp này không ai phải biết APDU. */
public final class PatientCard {
    private static final byte[] PROFILE = HexFormat.of().parseHex("F050415449454E5401");
    private static final byte[] WALLET = HexFormat.of().parseHex("F050415449454E5402");
    private static final int CHUNK = 224;

    public record Status(int state, int pinTries, boolean open, boolean hasPhoto, String cardCode) {
        public static final int BLANK = 0;
        public static final int PERSO = 1;
        public static final int MUST_CHANGE = 2;
        public static final int ACTIVE = 3;
        public static final int TERMINATED = 4;
    }

    private final CardTransport transport;

    public PatientCard(CardTransport transport) {
        this.transport = transport;
    }

    // ---------- Gửi APDU ----------

    private byte[] raw(byte[] apdu) {
        byte[] r = transport.transmit(apdu);
        int sw = ((r[r.length - 2] & 0xFF) << 8) | (r[r.length - 1] & 0xFF);
        if (sw != 0x9000) {
            throw new CardException(sw);
        }
        return Arrays.copyOf(r, r.length - 2);
    }

    private void select(byte[] aid) {
        raw(join(new byte[]{0x00, (byte) 0xA4, 0x04, 0x00, (byte) aid.length}, aid));
    }

    /** body null thì chỉ có Le. Có body thì gửi Lc, dữ liệu rồi Le = 00 (nhận tối đa 256 byte). */
    private byte[] send(int ins, int p1, byte[] body) {
        byte[] head = {(byte) 0x80, (byte) ins, (byte) p1, 0x00};
        return raw(body == null ? join(head, new byte[]{0})
                : join(head, new byte[]{(byte) body.length}, body, new byte[]{0}));
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    // ---------- Applet Hồ sơ ----------

    public Status status() {
        select(PROFILE);
        byte[] b = send(0x10, 0, null);
        return new Status(b[0], b[1], b[2] == 1, (b[4] & 2) != 0,
                new String(b, 5, 10, StandardCharsets.US_ASCII));
    }

    /** Phát hành trọn gói. Trả về khóa công khai của thẻ. */
    public byte[] personalize(String cardCode, byte[] puk, byte[] serverKey, CardProfile profile) {
        select(PROFILE);
        send(0x12, 0, join(ascii(cardCode), puk));
        writeProfile(profile);
        send(0x16, 0, null);
        byte[] publicKey = send(0x30, 0, null);
        select(WALLET);
        send(0x14, 0, Arrays.copyOfRange(serverKey, 0, 128));
        send(0x14, 1, Arrays.copyOfRange(serverKey, 128, 256));
        select(PROFILE);
        send(0x18, 0, null);
        return publicKey;
    }

    public Proof prove(String cardCode, Challenge c) {
        select(PROFILE);
        return new Proof(cardCode, c.id(), send(0x32, 0, c.nonce()));
    }

    public void verifyPin(String pin) {
        select(PROFILE);
        send(0x20, 0, ascii(pin));
    }

    public void changePin(String oldPin, String newPin) {
        select(PROFILE);
        send(0x24, 0, ascii(oldPin + newPin));
    }

    public void resetPin(byte[] puk) {
        select(PROFILE);
        send(0x2C, 0, puk);
    }

    public void logout() {
        select(PROFILE);
        send(0x2E, 0, null);
    }

    public void writeProfile(CardProfile p) {
        select(PROFILE);
        if (p.photo() != null) {
            for (int i = 0; i * CHUNK < p.photo().length; i++) {
                send(0x44, i, Arrays.copyOfRange(p.photo(), i * CHUNK,
                        Math.min(p.photo().length, (i + 1) * CHUNK)));
            }
            send(0x45, 0, ByteBuffer.allocate(2).putShort((short) p.photo().length).array());
        }
        for (Map.Entry<Integer, byte[]> f : ProfileCodec.encode(p).entrySet()) {
            writeField(f.getKey(), f.getValue());
        }
    }

    private void writeField(int tag, byte[] value) {
        // Trường rỗng: gửi Lc = 0 sẽ bị hiểu thành APDU không có dữ liệu, nên gửi một dấu cách
        send(0x40, tag, value.length == 0 ? new byte[]{' '} : value);
    }

    public int profileVersion() {
        select(PROFILE);
        return ByteBuffer.wrap(send(0x42, ProfileCodec.TAG_VERSION, null)).getInt();
    }

    public CardProfile readProfile() {
        select(PROFILE);
        Map<Integer, byte[]> m = new LinkedHashMap<>();
        for (int tag = 1; tag <= ProfileCodec.TAG_VERSION; tag++) {
            byte[] v = send(0x42, tag, null);
            m.put(tag, v.length == 1 && v[0] == ' ' ? new byte[0] : v);
        }
        int len = ByteBuffer.wrap(send(0x47, 0, null)).getShort();
        ByteArrayOutputStream photo = new ByteArrayOutputStream();
        for (int i = 0; i * CHUNK < len; i++) {
            photo.writeBytes(send(0x46, i, null));
        }
        return ProfileCodec.decode(m, len == 0 ? null : photo.toByteArray());
    }

    // ---------- Applet Ví ----------

    public record Wallet(int balance, int seq) {
    }

    public Wallet wallet() {
        select(WALLET);
        ByteBuffer b = ByteBuffer.wrap(send(0x50, 0, null));
        return new Wallet(b.getShort(), b.getShort());
    }

    public byte[] lastTx() {
        select(WALLET);
        return send(0x52, 0, null);
    }

    public byte[] signLastTx() {
        select(WALLET);
        return send(0x53, 0, null);
    }

    public CardTx topup(byte[] order, byte[] signature) {
        select(WALLET);
        send(0x60, 0, Arrays.copyOfRange(signature, 0, 128));
        send(0x60, 1, Arrays.copyOfRange(signature, 128, 256));
        return CardTx.decode(send(0x62, 0, order));
    }

    public CardTx debit(int type, int amount, String code) {
        select(WALLET);
        return CardTx.decode(send(0x64, type,
                join(ByteBuffer.allocate(2).putShort((short) amount).array(), ascii(code))));
    }
}
```

`writeProfile` ghi ảnh trước, rồi các trường, và **số phiên bản sau cùng**. Rút thẻ giữa chừng thì phiên bản trong thẻ vẫn là số cũ, lần sau hệ thống biết mà ghi lại.

## Bước 5. Nói chuyện với máy chủ

Tách thành giao diện `ServerApi` để lúc chưa có backend thì viết một bản giả:

`ServerApi.java`:

```java
package com.hospital.station;

import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;

public interface ServerApi {
    /** null nếu quầy không có lệnh nào. */
    Command next();

    Challenge challenge();

    Claim claim(long id, Proof proof);

    CompleteResult complete(long id, CompleteRequest request);

    void fail(long id, String reason);

    void sync(SyncRequest request);
}
```

`HttpServerApi.java`:

```java
package com.hospital.station;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.ClaimRequest;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.FailRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Gọi REST API của máy chủ. Lỗi mạng và lỗi nghiệp vụ là hai loại khác nhau. */
public final class HttpServerApi implements ServerApi {
    /** Máy chủ trả lời nhưng từ chối, message là câu tiếng Việt của máy chủ. */
    public static final class Rejected extends RuntimeException {
        Rejected(String message) {
            super(message);
        }
    }

    public static final class Offline extends RuntimeException {
        Offline(Throwable cause) {
            super("Không kết nối được máy chủ", cause);
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private final String base;
    private final String stationKey;

    public HttpServerApi(String base, String stationKey) {
        this.base = base + "/api/station";
        this.stationKey = stationKey;
    }

    @Override
    public Command next() {
        return call("GET", "/commands/next", null, Command.class);
    }

    @Override
    public Challenge challenge() {
        return call("POST", "/challenge", Map.of(), Challenge.class);
    }

    @Override
    public Claim claim(long id, Proof proof) {
        return call("POST", "/commands/" + id + "/claim", new ClaimRequest(proof), Claim.class);
    }

    @Override
    public CompleteResult complete(long id, CompleteRequest request) {
        return call("POST", "/commands/" + id + "/complete", request, CompleteResult.class);
    }

    @Override
    public void fail(long id, String reason) {
        call("POST", "/commands/" + id + "/fail", new FailRequest(reason), Void.class);
    }

    @Override
    public void sync(SyncRequest request) {
        call("POST", "/sync", request, Void.class);
    }

    private <T> T call(String method, String path, Object body, Class<T> type) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Station-Key", stationKey)
                    .header("Content-Type", "application/json");
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() >= 500) {
                throw new IOException("Máy chủ lỗi " + r.statusCode());
            }
            if (r.statusCode() >= 400) {
                JsonNode n = r.body().length == 0 ? null : json.readTree(r.body());
                throw new Rejected(n != null && n.hasNonNull("message") ? n.get("message").asText()
                        : "Máy chủ từ chối (" + r.statusCode() + ")");
            }
            return type == Void.class || r.body().length == 0 ? null : json.readValue(r.body(), type);
        } catch (IOException e) {
            throw new Offline(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Offline(e);
        }
    }
}
```

Phân biệt `Rejected` và `Offline` là bắt buộc. `Rejected` là máy chủ đã nghe và từ chối. `Offline` là **không biết** máy chủ đã nghe hay chưa.

## Bước 6. `StationFlow`: các luồng ở quầy

`StationFlow.java`:

```java
package com.hospital.station;

import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.Kind;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;
import com.hospital.contract.TxType;
import com.hospital.station.PatientCard.Status;

/** Các luồng ở quầy. Không có giao diện ở đây nên test được mà không cần mở cửa sổ. */
public final class StationFlow {
    /** Thẻ đã đổi số dư nhưng máy chủ chưa ghi. Không được báo lệnh thất bại. */
    public static final class NotSynced extends RuntimeException {
        NotSynced(Throwable cause) {
            super("Thẻ đã ghi giao dịch nhưng chưa gửi được lên máy chủ. "
                    + "Khi có mạng, cắm lại thẻ và bấm PIN để gửi tiếp.", cause);
        }
    }

    public record View(CardProfile profile, int balance) {
    }

    private final PatientCard card;
    private final ServerApi api;

    public StationFlow(PatientCard card, ServerApi api) {
        this.card = card;
        this.api = api;
    }

    /** Cấp thẻ mới hoặc cấp lại, lên thẻ trắng đang cắm. Trả về mã thẻ. */
    public String issue(Command cmd) {
        int state = card.status().state();
        if (state != Status.BLANK && state != Status.PERSO) {
            throw new IllegalStateException("Hãy cắm thẻ trắng");
        }
        Claim claim = api.claim(cmd.id(), null);
        String code = claim.command().cardCode();
        try {
            byte[] key = card.personalize(code, claim.puk(), claim.serverKey(), claim.profile());
            Proof proof = card.prove(code, api.challenge());
            api.complete(cmd.id(), new CompleteRequest(key, proof, null, null, null));
            return code;
        } catch (CardException e) {
            api.fail(cmd.id(), e.getMessage());
            throw e;
        }
    }

    /** Tiếp nhận khám, không cần PIN. */
    public void checkIn(Command cmd) {
        api.claim(cmd.id(), prove());
        api.complete(cmd.id(), new CompleteRequest(null, null, null, null, null));
    }

    /** PUK đi thẳng từ máy chủ xuống thẻ, không hiện lên màn hình, không ghi log. */
    public void resetPin(Command cmd) {
        Claim claim = api.claim(cmd.id(), prove());
        try {
            card.resetPin(claim.puk());
        } catch (CardException e) {
            api.fail(cmd.id(), e.getMessage());
            throw e;
        }
        api.complete(cmd.id(), new CompleteRequest(null, null, null, null, null));
    }

    public void changePin(String oldPin, String newPin) {
        card.changePin(oldPin, newPin);
    }

    /** Nạp, thanh toán, hoàn, chuyển số dư. shown là lệnh đang hiện trên màn hình. */
    public CardTx money(Command shown, String pin) {
        card.verifyPin(pin);
        try {
            syncLast();
            Claim claim = api.claim(shown.id(), prove());
            Command now = claim.command();
            if (now.amount() != shown.amount() || now.kind() != shown.kind() || !now.code().equals(shown.code())) {
                api.fail(shown.id(), "Số tiền đã đổi so với màn hình");
                throw new IllegalStateException("Số tiền đã đổi so với màn hình, đã dừng");
            }
            CardTx tx;
            try {
                boolean add = now.kind() == Kind.TOPUP || now.kind() == Kind.TRANSFER;
                tx = add ? card.topup(claim.order(), claim.orderSignature())
                        : card.debit(TxType.valueOf(now.kind().name()).code, now.amount(), now.code());
            } catch (CardException e) {
                api.fail(shown.id(), e.getMessage()); // thẻ từ chối, số dư chưa đổi
                throw e;
            }
            CompleteResult r;
            try {
                r = api.complete(shown.id(), new CompleteRequest(null, null, tx.encode(),
                        card.signLastTx(), card.profileVersion()));
            } catch (RuntimeException e) {
                throw new NotSynced(e);
            }
            if (r.profile() != null) {
                card.writeProfile(r.profile()); // thẻ đang mở nhờ PIN vừa nhập
            }
            return tx;
        } finally {
            card.logout();
        }
    }

    /** Xem thẻ bằng PIN. Có mạng thì tiện thể gửi giao dịch còn treo, mất mạng vẫn xem được. */
    public View view(String pin, boolean online) {
        card.verifyPin(pin);
        try {
            if (online) {
                syncLast();
            }
            return new View(card.readProfile(), card.wallet().balance());
        } finally {
            card.logout();
        }
    }

    private Proof prove() {
        Status s = card.status();
        if (s.state() != Status.MUST_CHANGE && s.state() != Status.ACTIVE) {
            throw new IllegalStateException("Thẻ chưa phát hành hoặc đã hủy");
        }
        return card.prove(s.cardCode(), api.challenge());
    }

    private void syncLast() {
        boolean empty = card.wallet().seq() == 0;
        byte[] tx = empty ? null : card.lastTx();
        byte[] sig = empty ? null : card.signLastTx();
        api.sync(new SyncRequest(prove(), tx, sig));
    }
}
```

Đọc kỹ hàm `money`, đây là chỗ dễ mất tiền nhất:

| Lỗi xảy ra lúc | Thẻ đã đổi số dư? | Xử lý |
|---|---|---|
| Sai PIN | Chưa | Báo còn mấy lần, lệnh vẫn chờ |
| Máy chủ từ chối lúc nhận lệnh | Chưa | Hiện lý do |
| Thẻ từ chối (không đủ tiền...) | Chưa | Gọi `fail`, hóa đơn mở lại |
| **Mất mạng lúc báo xong** | **Rồi** | Ném `NotSynced`, **tuyệt đối không gọi `fail`** |

`finally` luôn gọi `logout`, nên quên rút thẻ cũng không ai dùng tiếp được phiên vừa rồi.

## Bước 7. Giao diện

`StationFrame.java`:

```java
package com.hospital.station;

import com.hospital.contract.StationApi.Command;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/** Màn hình quầy: hỏi máy chủ mỗi giây, có lệnh thì hiện lên cho bệnh nhân xác nhận. */
public final class StationFrame extends JFrame {
    private final HostTransport reader;
    private final PatientCard card;
    private final ServerApi api;
    private final StationFlow flow;

    private final JLabel title = new JLabel("Mời cắm thẻ", SwingConstants.CENTER);
    private final JLabel detail = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel cardInfo = new JLabel("Chưa cắm thẻ", SwingConstants.CENTER);
    private final JButton confirm = new JButton("Xác nhận");
    private final JButton cancel = new JButton("Không đồng ý");
    private final JComboBox<Integer> box = new JComboBox<>();
    private Command current;
    private boolean busy;

    public StationFrame(HostTransport reader, ServerApi api) {
        super("Phần mềm đọc thẻ");
        this.reader = reader;
        this.card = new PatientCard(new LoggingTransport(reader));
        this.api = api;
        this.flow = new StationFlow(card, api);

        title.setFont(title.getFont().deriveFont(Font.BOLD, 26f));
        detail.setFont(detail.getFont().deriveFont(20f));
        JPanel middle = new JPanel(new GridLayout(3, 1, 0, 8));
        middle.add(title);
        middle.add(detail);
        middle.add(cardInfo);

        JButton view = new JButton("Xem thẻ của tôi");
        JButton pin = new JButton("Đổi PIN");
        confirm.addActionListener(e -> doCommand());
        cancel.addActionListener(e -> refuse());
        view.addActionListener(e -> viewCard());
        pin.addActionListener(e -> changePin());
        JPanel actions = new JPanel();
        for (JButton b : new JButton[]{confirm, cancel, view, pin}) {
            actions.add(b);
        }

        // Hàng dưới giả lập đầu đọc: thẻ thật thì bỏ cả hàng này
        JButton insert = new JButton("Cắm thẻ");
        JButton eject = new JButton("Rút thẻ");
        JButton blank = new JButton("Thẻ trắng mới");
        insert.addActionListener(e -> {
            if (box.getSelectedItem() != null) {
                work(() -> reader.insert((Integer) box.getSelectedItem()), ok -> showCard());
            }
        });
        eject.addActionListener(e -> work(() -> {
            reader.eject();
            return null;
        }, x -> cardInfo.setText("Chưa cắm thẻ")));
        blank.addActionListener(e -> work(reader::newBlankCard, this::fillBox));
        JButton dump = new JButton("Xem bộ nhớ");
        dump.addActionListener(e -> work(reader::dump, b -> say(b.length == 0 ? "Chưa cắm thẻ"
                : HexFormat.ofDelimiter(" ").formatHex(b).replaceAll("(.{96})", "$1\n"))));
        JPanel fake = new JPanel();
        fake.setBorder(BorderFactory.createTitledBorder("Đầu đọc ảo"));
        fake.add(new JLabel("Thẻ số"));
        fake.add(box);
        for (JButton b : new JButton[]{insert, eject, blank, dump}) {
            fake.add(b);
        }

        JPanel bottom = new JPanel(new GridLayout(2, 1));
        bottom.add(actions);
        bottom.add(fake);
        add(middle, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setSize(760, 440);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        show(null);
        fillBox(reader.cardCount() - 1);
        new Timer(1000, e -> poll()).start();
    }

    // ---------- Lệnh từ máy chủ ----------

    private void poll() {
        if (busy) {
            return; // đang làm lệnh thì không thay màn hình
        }
        new SwingWorker<Command, Void>() {
            @Override
            protected Command doInBackground() {
                return api.next();
            }

            @Override
            protected void done() {
                if (busy) {
                    return;
                }
                try {
                    show(get());
                } catch (InterruptedException | ExecutionException e) {
                    show(null);
                    detail.setText("Mất kết nối máy chủ, vẫn xem được hồ sơ trong thẻ");
                }
            }
        }.execute();
    }

    private void show(Command c) {
        current = c;
        confirm.setEnabled(c != null);
        cancel.setEnabled(c != null);
        if (c == null) {
            title.setText("Mời cắm thẻ");
            detail.setText(" ");
            return;
        }
        title.setText(switch (c.kind()) {
            case ISSUE -> "Cấp thẻ mới";
            case CHECK_IN -> "Tiếp nhận khám";
            case TOPUP -> "Nạp tiền " + money(c.amount());
            case PAY -> "Thanh toán " + money(c.amount());
            case REFUND -> "Hoàn tiền " + money(c.amount());
            case TRANSFER -> "Nhận số dư thẻ cũ " + money(c.amount());
            case RESET_PIN -> "Đặt lại PIN";
        });
        detail.setText((c.patientName() == null ? "" : c.patientName())
                + (c.code() == null ? "" : "  ·  " + c.code()));
    }

    private void doCommand() {
        Command c = current;
        switch (c.kind()) {
            case ISSUE -> work(() -> flow.issue(c), code -> {
                say("Đã cấp thẻ " + code + ". Mời bệnh nhân đổi PIN mặc định 123456.");
                changePin();
            });
            case CHECK_IN -> work(() -> run(() -> flow.checkIn(c)), x -> say("Thẻ hợp lệ, mời chờ nhân viên."));
            case RESET_PIN -> work(() -> run(() -> flow.resetPin(c)), x -> {
                say("PIN đã về 123456. Mời bệnh nhân đặt PIN mới.");
                changePin();
            });
            default -> {
                String pin = askPin("Nhập PIN để xác nhận " + title.getText().toLowerCase());
                if (pin != null) {
                    work(() -> flow.money(c, pin), tx -> say("Xong. Số dư còn " + money(tx.balance())));
                }
            }
        }
    }

    private void refuse() {
        Command c = current;
        work(() -> run(() -> api.fail(c.id(), "Bệnh nhân không đồng ý")), x -> show(null));
    }

    // ---------- Việc không cần lệnh ----------

    private void viewCard() {
        String pin = askPin("Nhập PIN để xem thẻ");
        if (pin == null) {
            return;
        }
        work(() -> {
            try {
                return flow.view(pin, true);
            } catch (HttpServerApi.Offline e) {
                return flow.view(pin, false);
            }
        }, v -> say(v.profile().patientCode() + "  " + v.profile().fullName()
                + "\nNhóm máu: " + v.profile().bloodType()
                + "\nDị ứng: " + v.profile().allergies()
                + "\nBệnh nền: " + v.profile().chronic()
                + "\nSố dư: " + money(v.balance())));
    }

    private void changePin() {
        String old = askPin("PIN hiện tại");
        String first = old == null ? null : askPin("PIN mới, 6 số");
        String second = first == null ? null : askPin("Nhập lại PIN mới");
        if (second == null) {
            return;
        }
        if (!first.equals(second)) {
            say("Hai lần nhập PIN mới không giống nhau");
            return;
        }
        work(() -> run(() -> flow.changePin(old, first)), x -> say("Đã đổi PIN"));
    }

    // ---------- Tiện ích ----------

    /** Mọi việc với thẻ và mạng chạy ở luồng nền, nếu không cửa sổ sẽ đứng hình. */
    private <T> void work(Callable<T> job, Consumer<T> done) {
        busy = true;
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return job.call();
            }

            @Override
            protected void done() {
                busy = false;
                try {
                    done.accept(get());
                } catch (ExecutionException e) {
                    say(e.getCause().getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private static Void run(Runnable r) {
        r.run();
        return null;
    }

    private void showCard() {
        work(card::status, s -> cardInfo.setText(switch (s.state()) {
            case PatientCard.Status.BLANK, PatientCard.Status.PERSO -> "Thẻ trắng";
            case PatientCard.Status.MUST_CHANGE -> s.cardCode() + ", chưa đổi PIN mặc định";
            case PatientCard.Status.TERMINATED -> "Thẻ đã hủy";
            default -> s.cardCode() + (s.pinTries() == 0 ? ", đang khóa" : ", hoạt động");
        }));
    }

    private void fillBox(int last) {
        box.removeAllItems();
        for (int i = 0; i <= last; i++) {
            box.addItem(i);
        }
        if (last >= 0) {
            box.setSelectedItem(last);
        }
    }

    private String askPin(String label) {
        JPasswordField field = new JPasswordField(6);
        int ok = JOptionPane.showConfirmDialog(this, field, label, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        char[] typed = field.getPassword();
        String pin = new String(typed);
        Arrays.fill(typed, '0');
        if (ok != JOptionPane.OK_OPTION) {
            return null;
        }
        if (!pin.matches("\\d{6}")) {
            say("PIN gồm đúng 6 số");
            return null;
        }
        return pin;
    }

    private void say(String text) {
        JOptionPane.showMessageDialog(this, text);
    }

    static String money(int thousand) {
        return NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(thousand * 1000L) + " đ";
    }

    public static void main(String[] args) throws Exception {
        String server = System.getenv().getOrDefault("SERVER_URL", "http://localhost:8080");
        String key = System.getenv("STATION_KEY");
        if (key == null) {
            System.err.println("Chưa đặt biến môi trường STATION_KEY");
            return;
        }
        HostTransport reader = new HostTransport(9025);
        SwingUtilities.invokeLater(() -> new StationFrame(reader, new HttpServerApi(server, key)).setVisible(true));
    }
}
```

Muốn đẹp hơn: thêm thư viện `com.formdev:flatlaf:3.5.4` vào pom, gọi `FlatLightLaf.setup()` ở dòng đầu `main`, và thay `askPin` bằng `PinDialog` của repo cũ.

**Hai nguyên tắc của màn hình này:**

- Mọi việc với thẻ và mạng chạy trong `SwingWorker`. Làm thẳng trong `actionPerformed` thì cửa sổ đứng hình.
- Biến `busy` chặn việc hỏi lệnh mới khi đang làm dở. Không có nó, số tiền trên màn hình có thể đổi ngay lúc bệnh nhân đang bấm PIN.

**Kiểm tra khi chưa có backend:** chạy `card-host`, rồi đặt `STATION_KEY` bằng một chuỗi bất kỳ và chạy `card-station`. Cửa sổ báo mất kết nối máy chủ là đúng. Bấm "Thẻ trắng mới", "Cắm thẻ" phải thấy chữ "Thẻ trắng".

## Danh sách xong việc

- [ ] Tắt và mở lại `card-station`, cắm lại thẻ cũ vẫn thấy mã thẻ
- [ ] Console in APDU, dòng `80 20` và `80 24` có chữ "đã che"
- [ ] Tắt máy chủ, "Xem thẻ của tôi" vẫn đọc được hồ sơ
- [ ] Không có chỗ nào ghi PIN hay PUK ra file hoặc console

## Cô có thể hỏi

- *Sao phần mềm này không cần đăng nhập?* Nó không có quyền gì. Không có lệnh từ máy chủ thì nó không cộng được tiền, không có PIN thì không trừ được tiền. Bản thân máy trạm có khóa riêng để máy chủ nhận ra.
- *Có thẻ thật thì sửa gì?* Viết `PcscTransport` dùng `javax.smartcardio`, bỏ hàng nút "Đầu đọc ảo". Applet và `StationFlow` giữ nguyên.
- *Trạm bị cài mã độc thì sao?* Nó có thể ghi lại PIN và trừ tiền khi thẻ đang cắm, đó là rủi ro của mọi máy quẹt thẻ. Nhưng nó không tự nạp tiền được, vì không có khóa riêng của máy chủ.
