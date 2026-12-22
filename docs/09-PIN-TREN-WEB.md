# 09. Bệnh nhân nhập PIN trên điện thoại

Quầy không cần màn hình cho bệnh nhân. Thẻ vẫn nằm trên đầu đọc của bệnh viện (số dư ở trong chip),
nhưng bệnh nhân xác nhận và gõ PIN trên trang web của mình.

## 1. Vì sao không gửi PIN thẳng lên máy chủ

Nếu web gửi PIN dạng chữ thường, máy chủ và máy trạm đều đọc được PIN. Như vậy PIN không còn là "thứ chỉ bệnh nhân biết".
Cách làm ở đây:

1. Lúc phát hành, thẻ sinh **thêm một cặp khóa RSA-2048 riêng để nhận PIN** (khác cặp khóa ký giao dịch).
   Khóa công khai lưu ở cột `card.pin_key`. Khóa bí mật không bao giờ ra khỏi chip.
2. Khi quầy cần PIN, trạm xin thẻ một **số ngẫu nhiên 16 byte** (`PIN_CHALLENGE`) rồi gửi lên máy chủ.
3. Web bệnh nhân lấy khóa công khai của thẻ và số ngẫu nhiên, đóng khối 41 byte rồi mã hóa RSA-OAEP SHA-256 ngay trong trình duyệt:

   | Byte | Nội dung |
   |---|---|
   | 0–1 | `PN` |
   | 2–17 | số ngẫu nhiên thẻ vừa sinh |
   | 18 | việc: 1 mở khóa, 2 đổi PIN |
   | 19–24 | PIN (chữ số ASCII) |
   | 25–30 | PIN mới, đổi PIN mới có |
   | 31–32 | số tiền (nghìn đồng) bệnh nhân đã thấy |
   | 33–40 | mã lệnh (NT…, HD…) bệnh nhân đã thấy |

4. Máy chủ chỉ cất bản mã, trạm lấy một lần rồi chuyển nguyên vào thẻ (`PIN_SEALED`). Chỉ chip giải được.

Ba điều chip kiểm tra:

- **Số ngẫu nhiên** phải đúng số vừa sinh và chỉ dùng một lần, nên chép lại bản mã cũ không mở được thẻ.
- **PIN** kiểm như nhập tại quầy: sai thì trừ lượt, 3 lần thì khóa.
- **Số tiền và mã lệnh** được ghi nhớ. Lúc trừ hoặc nạp, nếu trạm đưa số khác số bệnh nhân đã thấy thì thẻ trả `6F13`.
  Vậy dù máy trạm bị sửa cũng không trừ quá số tiền bệnh nhân đồng ý.

Giới hạn cần nói thật khi vấn đáp: nếu kẻ xấu chiếm được chính máy chủ web và sửa mã JavaScript gửi cho trình duyệt thì
vẫn lấy được PIN lúc gõ. Muốn chặn cả trường hợp đó phải có ứng dụng điện thoại riêng hoặc đầu đọc có bàn phím.
Ngoài ra trình duyệt chỉ cho mã hóa khi trang mở bằng `localhost` hoặc HTTPS.

## 2. Lệnh APDU mới của applet Hồ sơ

| INS | Tên | Dữ liệu | Trả về |
|---|---|---|---|
| `30` P1=1 | GET_PUBKEY | | modulus 256 byte của khóa nhận PIN |
| `22` | PIN_CHALLENGE | | 16 byte ngẫu nhiên |
| `26` P1=0 | PIN_SEALED nửa đầu | 128 byte bản mã | |
| `26` P1=1 | PIN_SEALED nửa sau | 128 byte bản mã | `9000`, `63Cx` sai PIN, `6985` chưa xin số ngẫu nhiên, `6A80` bản mã hỏng, `6F11` PIN mới yếu |

jCardSim không có `ALG_RSA_PKCS1_OAEP`, nên `PinUnwrap` giải RSA thô (`ALG_RSA_NOPAD`) rồi tự gỡ lớp OAEP
(MGF1 + SHA-256, so băm nhãn rỗng, tìm byte `01`). Đọc chú thích trong file để hiểu từng bước.

`PinUnwrap.java`:

```java
package com.hospital.card;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/**
 * Nhận PIN gõ trên web bệnh nhân. Trình duyệt mã hóa bằng RSA-OAEP (SHA-256) với khóa công khai này,
 * nên chỉ chip giải mã được, máy chủ và trạm thẻ chỉ chuyển byte.
 * Dùng cặp khóa RIÊNG, không dùng chung khóa ký: một khóa chỉ làm một việc.
 * Nhiều thẻ không có sẵn OAEP nên tự bóc lớp OAEP theo RFC 8017 mục 7.1.2.
 */
final class PinUnwrap {
    private static final short K = 256;   // độ dài khối RSA-2048
    private static final short H = 32;    // độ dài SHA-256
    private static final short DB = K - H - 1;
    // SHA-256 của nhãn rỗng
    private static final byte[] LHASH = {
        (byte) 0xe3, (byte) 0xb0, (byte) 0xc4, 0x42, (byte) 0x98, (byte) 0xfc, 0x1c, 0x14,
        (byte) 0x9a, (byte) 0xfb, (byte) 0xf4, (byte) 0xc8, (byte) 0x99, 0x6f, (byte) 0xb9, 0x24,
        0x27, (byte) 0xae, 0x41, (byte) 0xe4, 0x64, (byte) 0x9b, (byte) 0x93, 0x4c,
        (byte) 0xa4, (byte) 0x95, (byte) 0x99, 0x1b, 0x78, 0x52, (byte) 0xb8, 0x55};

    final KeyPair keys = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_2048);
    private final Cipher rsa = Cipher.getInstance(Cipher.ALG_RSA_NOPAD, false);
    private final RandomData rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
    private final MessageDigest sha = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
    private final byte[] in = JCSystem.makeTransientByteArray(K, JCSystem.CLEAR_ON_RESET);
    private final byte[] em = JCSystem.makeTransientByteArray(K, JCSystem.CLEAR_ON_RESET);
    private final byte[] mask = JCSystem.makeTransientByteArray((short) (4 + H), JCSystem.CLEAR_ON_RESET);

    /** Bản mã 256 byte không vừa một APDU nên gửi làm hai nửa. */
    void receive(byte half, byte[] buf, short off) {
        Util.arrayCopyNonAtomic(buf, off, in, (short) (half * 128), (short) 128);
    }

    /** Giải mã, bỏ lớp OAEP, chép phần nội dung vào out[0..]. Trả về độ dài nội dung. */
    short decode(byte[] out) {
        rsa.init(keys.getPrivate(), Cipher.MODE_DECRYPT);
        short n = rsa.doFinal(in, (short) 0, K, em, (short) 0);
        Util.arrayFillNonAtomic(in, (short) 0, K, (byte) 0);
        if (n < K) { // một số bộ giải mã bỏ các byte 0 ở đầu, dồn về cho đủ 256 byte
            Util.arrayCopyNonAtomic(em, (short) 0, em, (short) (K - n), n);
            Util.arrayFillNonAtomic(em, (short) 0, (short) (K - n), (byte) 0);
        }
        mgf1((short) (1 + H), DB, (short) 1, H);   // seed = maskedSeed xor MGF1(maskedDB)
        mgf1((short) 1, H, (short) (1 + H), DB);   // DB = maskedDB xor MGF1(seed)
        short i = (short) (1 + 2 * H);
        while (i < K && em[i] == 0) {
            i++;
        }
        boolean bad = em[0] != 0 || i == K || em[i] != 1
                || Util.arrayCompare(em, (short) (1 + H), LHASH, (short) 0, H) != 0;
        if (bad) {
            Util.arrayFillNonAtomic(em, (short) 0, K, (byte) 0);
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        i++;
        short len = (short) (K - i);
        Util.arrayCopyNonAtomic(em, i, out, (short) 0, len);
        Util.arrayFillNonAtomic(em, (short) 0, K, (byte) 0);
        return len;
    }

    /** XOR MGF1-SHA256(em[seedOff..]) vào em[tOff..]. */
    private void mgf1(short seedOff, short seedLen, short tOff, short tLen) {
        short done = 0;
        for (short counter = 0; done < tLen; counter++) {
            Util.arrayFillNonAtomic(mask, (short) 0, (short) 4, (byte) 0);
            Util.setShort(mask, (short) 2, counter);
            sha.reset();
            sha.update(em, seedOff, seedLen);
            sha.doFinal(mask, (short) 0, (short) 4, mask, (short) 4);
            for (short j = 0; j < H && done < tLen; j++, done++) {
                em[(short) (tOff + done)] ^= mask[(short) (4 + j)];
            }
        }
    }

    void random(byte[] out) {
        rnd.generateData(out, (short) 0, (short) out.length);
    }

    void destroy() {
        keys.getPrivate().clearKey();
    }
}
```

## 3. Máy chủ

Migration `V4__pin_tren_web.sql` thêm cột `card.pin_key` và bốn cột chờ PIN cho `card_command`, cùng hai loại lệnh mới
`VIEW` (đọc hồ sơ trong thẻ) và `CHANGE_PIN`.

| Ai gọi | API | Việc |
|---|---|---|
| Trạm | `POST /api/station/commands/{id}/pin-request` | Gửi bằng chứng thẻ thật + số ngẫu nhiên, mở yêu cầu cho web |
| Trạm | `GET /api/station/commands/{id}/pin` | Hỏi đã có PIN chưa: `WAITING`, `READY` (kèm bản mã, chỉ một lần), `REJECTED`, `GONE` |
| Trạm | `POST /api/station/commands/{id}/pin-local` | Bệnh nhân không dùng web, nhập tại quầy |
| Web BN | `GET /api/me/requests` | Yêu cầu đang chờ mình, kèm khóa của thẻ, số ngẫu nhiên, chi tiết hóa đơn |
| Web BN | `POST /api/me/requests/{id}/pin` | `{cipher}` bản mã 256 byte (Base64) |
| Web BN | `POST /api/me/requests/{id}/reject` | Từ chối |
| Web BN | `POST /api/me/card/requests` | `{kind: VIEW hoặc CHANGE_PIN, stationId}` bệnh nhân tự bấm |
| Web BN | `GET /api/me/card/requests/{id}` | Tiến độ; hồ sơ đọc từ chip trả đúng một lần rồi xóa |

Máy chủ chỉ mở yêu cầu khi thẻ đang cắm **đúng là thẻ của lệnh đó** (kiểm chữ ký thẻ), nên người khác cầm thẻ của mình
đặt lên đầu đọc cũng không làm hiện yêu cầu trên điện thoại của bệnh nhân.

## 4. Máy trạm

Trạm chạy ngầm: thẻ vừa đặt lên là tự làm lệnh đang chờ. Với lệnh cần PIN, `StationFlow.remote` lặp:
xin số ngẫu nhiên → gửi yêu cầu → hỏi mỗi giây → có bản mã thì làm lệnh. Sai PIN còn lượt thì xin số ngẫu nhiên mới
và ghi chú "Sai PIN, còn N lần thử" cho web. Nhân viên bấm **Xác nhận** trên trạm thì chuyển sang nhập PIN tại quầy (dự phòng).

Cấp thẻ, tiếp nhận (không cần PIN) và đặt lại PIN (dùng PUK) vẫn làm tại quầy như cũ.

## 5. Web bệnh nhân

- `lib/cardPin.ts`: đóng khối và mã hóa bằng WebCrypto.
- `lib/CardRequests.tsx`: khung vàng hiện yêu cầu (quầy, mã thẻ, số tiền, từng khoản hóa đơn, thời gian còn lại),
  ô PIN có con mắt, nút Xác nhận và Từ chối; khung "Dùng thẻ bằng điện thoại" với hai nút Đọc hồ sơ trong thẻ và Đổi PIN.

## 6. Test

- `AppletTest`: trừ đúng số đã xác nhận, đổi số tiền hoặc mã thì `6F13`, bản mã cũ không dùng lại được, sai PIN trừ lượt,
  xem hồ sơ không kèm quyền trừ tiền, đổi PIN mặc định qua web, hai khóa của thẻ khác nhau.
- `EndToEndTest`: trả hóa đơn bằng PIN trên web (có lần sai), đọc hồ sơ và đổi PIN từ web, từ chối rồi chuyển sang quầy,
  thẻ người khác không mở được yêu cầu.
