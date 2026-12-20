# 02. Hợp đồng chung: APDU, khuôn byte, REST API

Ai sửa gì trong file này phải báo cả nhóm. Mục 1 đến 5 là quy ước, mục 6 là code module `card-contract`.

## 1. Quy ước

- Tiền tính theo **nghìn đồng**, kiểu số nguyên. `500` nghĩa là 500.000 đồng. Chỉ đổi sang đồng lúc hiện lên màn hình.
- Số 2 byte viết theo thứ tự byte cao trước (big-endian).
- Mã định danh có độ dài cố định:

| Loại | Dạng | Độ dài |
|---|---|---|
| Bệnh nhân | `BN00000001` | 10 |
| Thẻ | `HC26000001` (26 là năm cấp, 6 số sau tăng mãi, không quay về 1) | 10 |
| Nạp, hóa đơn, hoàn, chuyển số dư | `NT000001`, `HD000001`, `HT000001`, `CS000001` | 8 |

Sequence của PostgreSQL có thể **nhảy số** khi một transaction bị hủy. Đó là bình thường: mã tăng dần và không trùng, nhưng không hứa là liền nhau.

## 2. Thẻ

AID gói `F0 50 41 54 49 45 4E 54` (chữ `PATIENT` sau byte `F0`). Applet Hồ sơ thêm `01`, applet Ví thêm `02`. CLA của mọi lệnh là `80`.

### 2.1. Trạng thái

| Số | Tên | Nghĩa |
|---|---|---|
| 0 | BLANK | Thẻ trắng |
| 1 | PERSO | Đang ghi. Rút giữa chừng thì làm lại từ đầu được |
| 2 | MUST_CHANGE | Đã cấp, chờ đổi PIN mặc định |
| 3 | ACTIVE | Hoạt động |
| 4 | TERMINATED | Hủy |

"Bị khóa" không phải trạng thái riêng mà là số lần thử PIN còn 0.

### 2.2. Lệnh của applet Hồ sơ

| INS | Tên | Dữ liệu gửi | Điều kiện | Trả về |
|---|---|---|---|---|
| `10` | GET_STATUS | | Không | trạng thái, số lần PIN còn lại, phiên mở (0/1), phiên bản giao thức, cờ (bit 0 có RSA, bit 1 có ảnh), mã thẻ 10 byte |
| `12` | PERSO_BEGIN | mã thẻ 10, PUK 16 | BLANK hoặc PERSO | |
| `16` | GEN_KEYS | | PERSO | |
| `18` | PERSO_FINISH | | PERSO, đã có khóa | |
| `1E` | TERMINATE | PUK 16 | Đã cấp | |
| `20` | VERIFY_PIN | PIN 6 | Đã cấp | |
| `24` | CHANGE_PIN | PIN cũ 6, PIN mới 6 | Đã cấp | |
| `2C` | RESET_PIN | PUK 16 | Đã cấp | |
| `2E` | LOGOUT | | Không | |
| `22` | PIN_CHALLENGE | | Đã cấp | số ngẫu nhiên 16 byte, dùng một lần cho PIN từ web |
| `26` | PIN_SEALED | P1 = nửa 0 hoặc 1, 128 byte bản mã | Đã xin `22` | như VERIFY_PIN hoặc CHANGE_PIN, xem mục 2.6 |
| `30` | GET_PUBKEY | P1 = 0 khóa ký, 1 khóa nhận PIN | Có khóa | modulus 256 byte |
| `32` | SIGN_AUTH | số ngẫu nhiên 32 | Có khóa, **không cần PIN** | chữ ký 256 byte |
| `40` | WRITE_FIELD | P1 = mã trường | Phiên mở | |
| `42` | READ_FIELD | P1 = mã trường | Phiên mở | giá trị |
| `44` | PHOTO_WRITE | P1 = mảnh 0 đến 27, tối đa 224 byte | Phiên mở | |
| `45` | PHOTO_COMMIT | tổng độ dài 2 byte | Phiên mở | |
| `46` | PHOTO_READ | P1 = mảnh | Phiên mở | tối đa 224 byte |
| `47` | PHOTO_INFO | | Phiên mở | độ dài 2 byte |

### 2.3. Lệnh của applet Ví

| INS | Tên | Dữ liệu gửi | Điều kiện | Trả về |
|---|---|---|---|---|
| `14` | SET_SERVER_KEY | P1 = nửa 0 hoặc 1, 128 byte | Thẻ ở PERSO | |
| `50` | GET_BALANCE | | Phiên mở | số dư 2, số thứ tự 2 |
| `52` | GET_LAST | | Phiên mở, đã có giao dịch | giao dịch 27 byte |
| `53` | SIGN_LAST | | Như trên | chữ ký 256 byte |
| `60` | LOAD_ORDER_SIG | P1 = nửa 0 hoặc 1, 128 byte | Phiên mở | |
| `62` | TOPUP | lệnh nạp 25 byte | Còn vé | giao dịch 27 byte |
| `64` | DEBIT | P1 = 2 thanh toán, 3 hoàn; số tiền 2, mã 8 | Còn vé | giao dịch 27 byte |

**Vé giao dịch:** mỗi lần nhập PIN đúng, thẻ phát đúng một vé. Nạp, trả, hoàn đều tiêu vé, kể cả khi lệnh thất bại. Phiên vẫn mở sau khi vé hết, nên còn đọc và ghi được hồ sơ.

### 2.4. Các trường hồ sơ

| Mã | Trường | Tối đa (byte) | Cách ghi |
|---|---|---|---|
| 1 | Mã bệnh nhân | 10 | ASCII |
| 2 | Họ tên | 64 | UTF-8 |
| 3 | Ngày sinh | 4 | năm 2 byte, tháng, ngày |
| 4 | Quê quán | 96 | UTF-8 |
| 5 | Mã thẻ BHYT | 15 | ASCII |
| 6 | Giới tính | 1 | 0 nam, 1 nữ, 2 khác |
| 7 | Nhóm máu | 1 | 0 chưa rõ, 1 A+, 2 A−, 3 B+, 4 B−, 5 AB+, 6 AB−, 7 O+, 8 O− |
| 8 | Điện thoại | 12 | ASCII |
| 9 | Địa chỉ | 128 | UTF-8 |
| 10 | Dị ứng | 160 | UTF-8, cách nhau bằng dấu phẩy |
| 11 | Bệnh nền | 160 | UTF-8 |
| 12 | Phiên bản hồ sơ | 4 | số nguyên, luôn ghi **sau cùng** |

Trường rỗng được ghi thành một dấu cách, vì APDU không có dữ liệu (Lc = 0) bị hiểu thành loại lệnh khác.

### 2.5. Mã trả về

| SW | Nghĩa |
|---|---|
| `90 00` | Thành công |
| `63 Cx` | Sai PIN hoặc PUK, còn x lần |
| `69 83` | Đã khóa |
| `69 82` | Chưa nhập PIN, hoặc đã hết vé giao dịch |
| `69 85` | Sai trạng thái, hoặc lệnh nạp bị gửi lại |
| `67 00` | Sai độ dài |
| `6A 80` | Dữ liệu không hợp lệ, hoặc lệnh nạp của thẻ khác |
| `6A 83` | Chưa có giao dịch nào |
| `6A 86` | P1 sai |
| `6F 01`, `6F 02` | Không đủ tiền, vượt hạn mức |
| `6F 10`, `6F 11` | Phải đổi PIN mặc định, PIN mới quá yếu |
| `6F 12` | Chữ ký máy chủ trên lệnh nạp sai |
| `6F 13` | Số tiền hoặc mã lệnh khác với số bệnh nhân đã xác nhận trên web |

### 2.6. Khối PIN gửi từ web

Thẻ có **hai** cặp khóa RSA-2048: một để ký (mục 3), một chỉ để nhận PIN. Web bệnh nhân đóng khối 41 byte rồi mã hóa
`RSA-OAEP`, băm SHA-256 cho cả OAEP và MGF1, nhãn rỗng, bằng khóa nhận PIN của thẻ (cột `card.pin_key`):

| Byte | Nội dung |
|---|---|
| 0–1 | `PN` |
| 2–17 | số ngẫu nhiên thẻ vừa trả cho lệnh `22` |
| 18 | 1 mở khóa, 2 đổi PIN |
| 19–24 | PIN, chữ số ASCII |
| 25–30 | PIN mới (đổi PIN), không thì 6 byte 0 |
| 31–32 | số tiền nghìn đồng, lệnh không có tiền thì 0 |
| 33–40 | mã lệnh ASCII (`NT…`, `HD…`), lệnh không có tiền thì 8 byte 0 |

Bản mã 256 byte chia hai nửa gửi bằng `26`. Mở khóa thành công thì thẻ phát vé **chỉ cho đúng số tiền và mã đó**.
Code Java của khuôn này là `PinBlock`, code trình duyệt là `frontend/src/lib/cardPin.ts`, hai bên phải ra cùng byte.

## 3. Ba thứ được ký

Thuật toán luôn là `SHA256withRSA`, RSA-2048. Mỗi loại mở đầu bằng chữ khác nhau, nên chữ ký loại này không thể đem dùng thay loại kia.

| Ai ký | Nội dung | Độ dài |
|---|---|---|
| Thẻ, chứng minh thẻ thật | `AUTH`, mã thẻ 10, số ngẫu nhiên 32 | 46 |
| Thẻ, giao dịch | `TX`, loại 1, mã thẻ 10, số thứ tự 2, số tiền 2, số dư sau 2, mã 8 | 27 |
| Máy chủ, lệnh nạp | `OD`, loại 1, mã thẻ 10, số thứ tự 2, số tiền 2, mã 8 | 25 |

Loại: 1 nạp, 2 thanh toán, 3 hoàn, 4 chuyển số dư.

## 4. API cho trạm thẻ

Mọi lời gọi kèm header `X-Station-Key`.

| API | Việc |
|---|---|
| `GET /api/station/commands/next` | Lệnh đang chờ của quầy này. Không có thì trả 204 |
| `POST /api/station/challenge` | Xin số ngẫu nhiên, dùng một lần, sống 60 giây |
| `POST /api/station/commands/{id}/claim` | Nhận lệnh, gửi kèm chữ ký của thẻ. Riêng lệnh cấp thẻ thì chưa có chữ ký |
| `POST /api/station/commands/{id}/complete` | Báo xong, gửi giao dịch và chữ ký |
| `POST /api/station/commands/{id}/fail` | Báo hỏng. **Chỉ gọi khi chắc chắn thẻ chưa đổi số dư** |
| `POST /api/station/sync` | Gửi giao dịch cuối để đối chiếu |
| `POST /api/station/commands/{id}/pin-request` | Thẻ đúng người đang ở đầu đọc: gửi bằng chứng + số ngẫu nhiên 16 byte của thẻ + ghi chú, mở yêu cầu cho web bệnh nhân |
| `GET /api/station/commands/{id}/pin` | Hỏi kết quả: `WAITING`, `READY` kèm bản mã (chỉ trả một lần), `REJECTED`, `GONE` |
| `POST /api/station/commands/{id}/pin-local` | Bỏ chờ web, bệnh nhân nhập PIN tại quầy |

## 5. API cho web

Đăng nhập xong, mọi lời gọi kèm header `Authorization: Bearer ...`.

| API | Vai trò | Việc |
|---|---|---|
| `POST /api/auth/login` | Tất cả | Trả `token, username, role, mustChangePassword` |
| `POST /api/auth/password` | Tất cả | Đổi mật khẩu |
| `GET /api/desk/patients?q=` | Admin, nhân viên | Tìm bệnh nhân |
| `GET /api/desk/patients/{mã BN}` | Admin, nhân viên | Phần hành chính và ảnh |
| `POST /api/desk/cards/{mã BN}/lock` | Admin, nhân viên | Khóa thẻ khi báo mất |
| `GET /api/desk/patients/{mã BN}/summary` | Admin, nhân viên | Thẻ, giao dịch, lượt khám, tiền đã trả |
| `GET /api/desk/commands/{id}` | Admin, nhân viên | Xem lệnh tới đâu |
| `GET /api/desk/stations` | Admin, nhân viên | Danh sách quầy |
| `GET /api/admin/pending-cards` | Admin | Hồ sơ chờ cấp thẻ |
| `POST /api/admin/cards/issue` | Admin | Cấp, cấp lại |
| `POST /api/admin/cards/reset-pin` | Admin | Đưa PIN về mặc định |
| `POST /api/admin/cards/{mã BN}/unlock` | Admin | Mở khóa thẻ |
| `GET, POST /api/admin/accounts` | Admin | Tài khoản nhân viên |
| `POST /api/admin/accounts/{tên}/password` | Admin | Cấp lại mật khẩu tạm |
| `GET /api/admin/audit?before=` | Admin | Nhật ký, 100 dòng mỗi lần |
| `POST /api/staff/patients` | Nhân viên | Tạo hồ sơ, trả mã và mật khẩu tạm |
| `PUT /api/staff/patients/{mã BN}` | Nhân viên | Sửa hành chính |
| `POST /api/staff/patients/{mã BN}/password` | Nhân viên | Cấp lại mật khẩu cho bệnh nhân |
| `POST /api/staff/check-in` | Nhân viên | Lệnh đọc thẻ tiếp nhận |
| `POST /api/staff/visits` | Nhân viên | Đưa vào danh sách chờ khám |
| `GET /api/staff/invoices` | Nhân viên | Hóa đơn chưa trả |
| `POST /api/staff/topup`, `/refund`, `/transfer`, `/pay-card` | Nhân viên | Lệnh tiền, trả `commandId` |
| `POST /api/staff/pay-cash/{mã HD}` | Nhân viên | Thu tiền mặt |
| `POST /api/staff/commands/{id}/resend` | Nhân viên | Gửi lại lệnh hết hạn |
| `GET /api/doctor/waiting`, `/medicines` | Bác sĩ | Danh sách chờ, danh mục thuốc |
| `GET /api/doctor/visits/{id}` | Bác sĩ | Mở hồ sơ người đang chờ |
| `POST /api/doctor/visits/{id}/finish` | Bác sĩ | Lưu khám, trả mã hóa đơn |
| `GET /api/doctor/visits/{id}/history` | Bác sĩ | Bệnh án cũ của người đang chờ khám |
| `GET /api/doctor/catalog` | Bác sĩ | Tiền khám, giá thuốc, giá dịch vụ |
| `GET /api/doctor/done?q=`, `/done/{id}` | Bác sĩ | Các lượt chính mình đã khám |
| `GET /api/staff/invoices/search`, `/invoices/{mã}/detail` | Nhân viên | Tìm hóa đơn, xem từng khoản |
| `GET /api/staff/dashboard`, `/api/doctor/dashboard`, `/api/admin/dashboard` | Theo vai trò | Số liệu trang Tổng quan |
| `GET /api/admin/cards?q=` | Admin | Mọi thẻ đã cấp |
| `GET, POST /api/admin/medicines`, `/services`; `PUT .../{id}` | Admin | Danh mục và giá |
| `POST /api/admin/accounts/{tên}/active/{true hoặc false}` | Admin | Mở, khóa tài khoản |
| `GET /api/me/profile`, `/visits`, `/wallet` | Bệnh nhân | Xem của chính mình |
| `POST /api/me/card/lock` | Bệnh nhân | Tự khóa thẻ |
| `GET /api/me/requests` | Bệnh nhân | Yêu cầu đang chờ mình nhập PIN (web hỏi lại mỗi 2 giây) |
| `POST /api/me/requests/{id}/pin`, `/reject` | Bệnh nhân | Gửi `{cipher}` bản mã Base64, hoặc từ chối |
| `GET /api/me/stations` | Bệnh nhân | Danh sách quầy |
| `POST /api/me/card/requests` | Bệnh nhân | `{kind: "VIEW" hoặc "CHANGE_PIN", stationId}`, trả `{id}` |
| `GET /api/me/card/requests/{id}` | Bệnh nhân | Tiến độ; lệnh VIEW xong có `card` là hồ sơ đọc từ chip, chỉ trả một lần |

Lỗi luôn có dạng `{"message": "câu tiếng Việt"}`: 400 dữ liệu sai, 401 chưa đăng nhập, 403 không có quyền, 404 không thấy, 409 sai trạng thái.

## 6. Code module `card-contract`

Module này để máy chủ, trạm thẻ và test dùng **chung một** cách đọc byte và kiểm chữ ký. Applet không dùng được nó, vì trong thẻ không có `String` hay `BigInteger`.

### Bước 1. `card-contract/pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.hospital</groupId><artifactId>patient-card</artifactId><version>3.0.0</version>
    </parent>
    <artifactId>card-contract</artifactId>
</project>
```

Không có thư viện ngoài nào. Mọi thứ dưới đây nằm trong gói `com.hospital.contract`.

### Bước 2. Loại giao dịch

`TxType.java`:

```java
package com.hospital.contract;

/** Loại giao dịch, trùng với hằng số TYPE_... trong WalletApplet. */
public enum TxType {
    TOPUP(1, "NT", +1),      // nạp tiền
    PAY(2, "HD", -1),        // thanh toán
    REFUND(3, "HT", -1),     // hoàn tiền mặt
    TRANSFER(4, "CS", +1);   // chuyển số dư từ thẻ cũ

    public final int code;
    public final String prefix;
    public final int sign;

    TxType(int code, String prefix, int sign) {
        this.code = code;
        this.prefix = prefix;
        this.sign = sign;
    }

    public static TxType of(int code) {
        for (TxType t : values()) {
            if (t.code == code) {
                return t;
            }
        }
        throw new IllegalArgumentException("Loại giao dịch lạ: " + code);
    }
}
```

`sign` cho biết số dư tăng hay giảm. Sổ giao dịch dùng nó để kiểm `số dư mới = số dư cũ + sign × số tiền`.

### Bước 3. Lệnh nạp và giao dịch

`Order.java`:

```java
package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Lệnh cộng tiền do máy chủ ký, đúng 25 byte. */
public record Order(TxType type, String cardCode, int seq, int amount, String code) {
    public static final int LENGTH = 25;

    public byte[] encode() {
        return ByteBuffer.allocate(LENGTH).put((byte) 'O').put((byte) 'D').put((byte) type.code)
                .put(ascii(cardCode, 10)).putShort((short) seq).putShort((short) amount)
                .put(ascii(code, 8)).array();
    }

    static byte[] ascii(String s, int len) {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        if (b.length != len) {
            throw new IllegalArgumentException("Cần đúng " + len + " ký tự: " + s);
        }
        return b;
    }
}
```

`CardTx.java`:

```java
package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Giao dịch do thẻ ký, đúng 27 byte. Tiền tính theo đơn vị 1.000 đồng. */
public record CardTx(TxType type, String cardCode, int seq, int amount, int balance, String code) {
    public static final int LENGTH = 27;

    public static CardTx decode(byte[] b) {
        if (b == null || b.length != LENGTH || b[0] != 'T' || b[1] != 'X') {
            throw new IllegalArgumentException("Không phải giao dịch của thẻ");
        }
        ByteBuffer in = ByteBuffer.wrap(b, 2, LENGTH - 2);
        TxType type = TxType.of(in.get());
        String card = text(in, 10);
        int seq = in.getShort();
        int amount = in.getShort();
        int balance = in.getShort();
        return new CardTx(type, card, seq, amount, balance, text(in, 8));
    }

    public byte[] encode() {
        return ByteBuffer.allocate(LENGTH).put((byte) 'T').put((byte) 'X').put((byte) type.code)
                .put(Order.ascii(cardCode, 10)).putShort((short) seq).putShort((short) amount)
                .putShort((short) balance).put(Order.ascii(code, 8)).array();
    }

    private static String text(ByteBuffer in, int len) {
        byte[] b = new byte[len];
        in.get(b);
        return new String(b, StandardCharsets.US_ASCII);
    }
}
```

**Vì sao ký byte mà không ký JSON?** JSON cùng một nội dung có thể viết nhiều kiểu (thứ tự trường, khoảng trắng), băm ra khác nhau. Khuôn byte cố định thì hai bên luôn băm đúng một chuỗi.

### Bước 4. Ký và kiểm chữ ký

`CardCrypto.java`:

```java
package com.hospital.contract;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;

/** Ký và kiểm chữ ký RSA-2048, SHA256withRSA. Dùng chung cho máy chủ, trạm thẻ và test. */
public final class CardCrypto {
    public static final int KEY_BYTES = 256;
    private static final BigInteger E = BigInteger.valueOf(65537);

    private CardCrypto() {
    }

    /** Thẻ chỉ trả modulus 256 byte, số mũ luôn là 65537. */
    public static PublicKey publicKey(byte[] modulus) {
        if (modulus == null || modulus.length != KEY_BYTES) {
            throw new IllegalArgumentException("Khóa công khai phải dài 256 byte");
        }
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(new BigInteger(1, modulus), E));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** BigInteger có thể thừa byte 0 ở đầu hoặc thiếu byte, nên phải chỉnh về đúng 256 byte. */
    public static byte[] modulus(RSAPublicKey key) {
        return modulus256(key.getModulus());
    }

    static byte[] modulus256(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[KEY_BYTES];
        int n = Math.min(raw.length, KEY_BYTES);
        System.arraycopy(raw, raw.length - n, out, KEY_BYTES - n, n);
        return out;
    }

    public static byte[] sign(PrivateKey key, byte[] data) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(key);
            s.update(data);
            return s.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verify(byte[] modulus, byte[] data, byte[] signature) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(publicKey(modulus));
            s.update(data);
            return s.verify(signature);
        } catch (GeneralSecurityException e) {
            return false; // chữ ký sai độ dài cũng coi là sai
        }
    }

    /** Nội dung thẻ ký khi chứng minh thẻ thật. */
    public static byte[] authMessage(String cardCode, byte[] nonce) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("AUTH".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(Order.ascii(cardCode, 10));
        out.writeBytes(nonce);
        return out.toByteArray();
    }
}
```

### Bước 5. Hồ sơ rút gọn

`CardProfile.java`:

```java
package com.hospital.contract;

import java.time.LocalDate;

/** Hồ sơ rút gọn nằm trong thẻ. photo là JPEG tối đa 6.144 byte, có thể null. */
public record CardProfile(String patientCode, String fullName, LocalDate birthDate, String hometown,
                          String insuranceNo, String gender, String bloodType, String phone,
                          String address, String allergies, String chronic, int version, byte[] photo) {
}
```

`ProfileCodec.java`:

```java
package com.hospital.contract;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Đổi hồ sơ thành các trường (tag) trên thẻ và ngược lại. */
public final class ProfileCodec {
    public static final List<String> GENDERS = List.of("NAM", "NU", "KHAC");
    public static final List<String> BLOOD = List.of("?", "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");
    public static final int TAG_VERSION = 12;

    private ProfileCodec() {
    }

    public static Map<Integer, byte[]> encode(CardProfile p) {
        Map<Integer, byte[]> m = new LinkedHashMap<>();
        m.put(1, text(p.patientCode(), 10));
        m.put(2, text(p.fullName(), 64));
        LocalDate d = p.birthDate();
        m.put(3, new byte[]{(byte) (d.getYear() >> 8), (byte) d.getYear(),
                (byte) d.getMonthValue(), (byte) d.getDayOfMonth()});
        m.put(4, text(p.hometown(), 96));
        m.put(5, text(p.insuranceNo(), 15));
        m.put(6, index(GENDERS, p.gender()));
        m.put(7, index(BLOOD, p.bloodType()));
        m.put(8, text(p.phone(), 12));
        m.put(9, text(p.address(), 128));
        m.put(10, text(p.allergies(), 160));
        m.put(11, text(p.chronic(), 160));
        // Phiên bản ghi cuối cùng: rút thẻ giữa chừng thì lần sau còn biết mà ghi lại
        m.put(TAG_VERSION, ByteBuffer.allocate(4).putInt(p.version()).array());
        return m;
    }

    public static CardProfile decode(Map<Integer, byte[]> m, byte[] photo) {
        byte[] d = m.get(3);
        return new CardProfile(str(m, 1), str(m, 2),
                LocalDate.of(((d[0] & 0xFF) << 8) | (d[1] & 0xFF), d[2], d[3]),
                str(m, 4), str(m, 5), GENDERS.get(m.get(6)[0]), BLOOD.get(m.get(7)[0]),
                str(m, 8), str(m, 9), str(m, 10), str(m, 11),
                ByteBuffer.wrap(m.get(TAG_VERSION)).getInt(), photo);
    }

    private static byte[] text(String s, int max) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        if (b.length > max) {
            throw new IllegalArgumentException("Dài quá " + max + " byte: " + s);
        }
        return b;
    }

    private static byte[] index(List<String> values, String v) {
        int i = values.indexOf(v);
        if (i < 0) {
            throw new IllegalArgumentException("Giá trị không hợp lệ: " + v);
        }
        return new byte[]{(byte) i};
    }

    private static String str(Map<Integer, byte[]> m, int tag) {
        return new String(m.get(tag), StandardCharsets.UTF_8);
    }
}
```

### Bước 6. Gói tin giữa trạm và máy chủ

`StationApi.java`:

```java
package com.hospital.contract;

/** Các gói tin giữa trạm thẻ và máy chủ. byte[] đi trên JSON dưới dạng Base64. */
public final class StationApi {
    private StationApi() {
    }

    /** VIEW và CHANGE_PIN do bệnh nhân bấm trên web. */
    public enum Kind {
        ISSUE, CHECK_IN, TOPUP, PAY, REFUND, TRANSFER, RESET_PIN, VIEW, CHANGE_PIN;

        /** Những việc bệnh nhân có thể nhập PIN trên web thay vì ở trạm. */
        public boolean webPin() {
            return this != ISSUE && this != CHECK_IN && this != RESET_PIN;
        }
    }

    /** Phần được hiện trên màn hình trạm. amount theo đơn vị 1.000 đồng. */
    public record Command(long id, Kind kind, String patientName, String cardCode, int amount, String code) {
    }

    public record Challenge(String id, byte[] nonce) {
    }

    /** Bằng chứng thẻ thật: chữ ký của thẻ trên số ngẫu nhiên. */
    public record Proof(String cardCode, String challengeId, byte[] signature) {
    }

    public record ClaimRequest(Proof proof) {
    }

    /** Dữ liệu để thực hiện lệnh. Trường nào không liên quan tới loại lệnh thì null. */
    public record Claim(Command command, byte[] serverKey, byte[] puk, CardProfile profile,
                        byte[] order, byte[] orderSignature) {
    }

    /**
     * publicKey, pinKey chỉ dùng khi cấp thẻ. tx, signature chỉ dùng cho lệnh tiền.
     * cardProfile, balance là bản đọc từ chip cho lệnh VIEW.
     */
    public record CompleteRequest(byte[] publicKey, byte[] pinKey, Proof proof, byte[] tx, byte[] signature,
                                  Integer profileVersion, CardProfile cardProfile, Integer balance) {
        public static CompleteRequest empty() {
            return new CompleteRequest(null, null, null, null, null, null, null, null);
        }
    }

    /** Trạm báo: thẻ đúng người đang ở đầu đọc, đây là số ngẫu nhiên thẻ vừa sinh. note: ví dụ "Sai PIN, còn 2 lần". */
    public record PinRequest(Proof proof, byte[] nonce, String note) {
    }

    /** state: WAITING còn chờ, READY có bản mã, REJECTED bệnh nhân từ chối, GONE lệnh hết hạn hoặc đã hủy. */
    public record PinReply(String state, byte[] cipher) {
    }

    /** profile khác null nghĩa là hồ sơ trong thẻ đã cũ, hãy ghi lại. */
    public record CompleteResult(CardProfile profile) {
    }

    public record FailRequest(String reason) {
    }

    /** tx null nghĩa là thẻ chưa có giao dịch nào. */
    public record SyncRequest(Proof proof, byte[] tx, byte[] signature) {
    }
}
```

**Kiểm tra:** `mvn -pl card-contract install` báo `BUILD SUCCESS`. Từ đây ba người tách ra làm được.
