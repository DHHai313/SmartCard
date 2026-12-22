package com.hospital.station;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hospital.contract.CardCrypto;
import com.hospital.contract.CardProfile;
import com.hospital.contract.CardTx;
import com.hospital.contract.Order;
import com.hospital.contract.PinBlock;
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
import com.hospital.host.CardHost;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Kiểm thử độc lập cho card-station (HostTransport, PatientCard, StationFlow) chạy cùng CardHost thật. */
class StationFlowTest {
    private static ServerSocket server;
    private static int port;

    @BeforeAll
    static void startHost() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        port = server.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                new CardHost().serve(server);
            } catch (Exception ignored) {
                // đóng server khi kết thúc test
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @AfterAll
    static void stopHost() throws Exception {
        if (server != null) {
            server.close();
        }
    }

    private static KeyPair genRsa() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    @Test
    void capTheDoiPinNapTienThanhToanVaPinMaHoaRsaOaep() throws Exception {
        KeyPair serverKeys = genRsa();
        byte[] serverPub = CardCrypto.modulus((RSAPublicKey) serverKeys.getPublic());
        byte[] puk = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
        CardProfile profile = new CardProfile("BN00000001", "Nguyễn Minh Anh", LocalDate.of(1998, 6, 15),
                "Hà Nội", "DN4012345678901", "NU", "O+", "0912345678", "Thanh Xuân", "Penicillin", "", 1, null);

        final byte[][] capturedSignKey = new byte[1][];
        final byte[][] capturedPinKey = new byte[1][];
        final byte[][] pendingCipher = new byte[1][];
        final String cardCode = "HC26000001";

        ServerApi stubServer = new ServerApi() {
            private byte[] lastNonce;

            @Override public Command next() { return null; }

            @Override
            public Challenge challenge() {
                lastNonce = new byte[32];
                lastNonce[0] = 0x5A;
                return new Challenge(UUID.randomUUID().toString(), lastNonce);
            }

            @Override
            public Claim claim(long id, Proof proof) {
                if (id == 1) {
                    return new Claim(new Command(1, Kind.ISSUE, profile.fullName(), cardCode, 0, null),
                            serverPub, puk, profile, null, null);
                }
                assertTrue(CardCrypto.verify(capturedSignKey[0], CardCrypto.authMessage(cardCode, lastNonce), proof.signature()));
                if (id == 2) {
                    byte[] order = new Order(TxType.TOPUP, cardCode, 1, 500, "NT000001").encode();
                    byte[] sig = CardCrypto.sign(serverKeys.getPrivate(), order);
                    return new Claim(new Command(2, Kind.TOPUP, profile.fullName(), cardCode, 500, "NT000001"),
                            null, null, null, order, sig);
                }
                if (id == 3) {
                    return new Claim(new Command(3, Kind.PAY, profile.fullName(), cardCode, 180, "HD000001"),
                            null, null, null, null, null);
                }
                if (id == 4) {
                    return new Claim(new Command(4, Kind.RESET_PIN, profile.fullName(), cardCode, 0, null),
                            null, puk, null, null, null);
                }
                throw new AssertionError("Lệnh không mong đợi: " + id);
            }

            @Override
            public CompleteResult complete(long id, CompleteRequest request) {
                if (id == 1) {
                    capturedSignKey[0] = request.publicKey();
                    capturedPinKey[0] = request.pinKey();
                    assertEquals(256, capturedSignKey[0].length);
                    assertEquals(256, capturedPinKey[0].length);
                } else if (id == 2 || id == 3) {
                    assertTrue(CardCrypto.verify(capturedSignKey[0], request.tx(), request.signature()));
                }
                return new CompleteResult(null);
            }

            @Override public void fail(long id, String reason) { }
            @Override public void sync(SyncRequest request) { }

            @Override
            public void pinRequest(long id, PinRequest request) {
                // Mô phỏng trình duyệt đóng khối 41 byte và mã hóa RSA-OAEP 256 byte
                byte[] block = PinBlock.encode(request.nonce(), PinBlock.UNLOCK, "839201", null, 180, "HD000001");
                pendingCipher[0] = PinBlock.seal(capturedPinKey[0], block);
            }

            @Override
            public PinReply pinPoll(long id) {
                byte[] c = pendingCipher[0];
                pendingCipher[0] = null;
                return new PinReply("READY", c);
            }

            @Override public void pinLocal(long id) { }
        };

        HostTransport transport = new HostTransport(port);
        int slot = transport.newBlankCard();
        transport.insert(slot);
        PatientCard card = new PatientCard(transport);
        StationFlow flow = new StationFlow(card, stubServer);

        // 1. Cấp thẻ
        assertEquals(cardCode, flow.issue(new Command(1, Kind.ISSUE, profile.fullName(), null, 0, null)));
        assertNotNull(capturedSignKey[0]);
        assertNotNull(capturedPinKey[0]);

        // 2. Chưa đổi PIN mặc định thì bị từ chối khi xem thẻ
        assertThrows(CardException.class, () -> flow.view("123456", false));
        flow.changePin("123456", "839201");

        // 3. Nạp 500k bằng PIN tại quầy
        CardTx topup = flow.money(new Command(2, Kind.TOPUP, profile.fullName(), cardCode, 500, "NT000001"), "839201");
        assertEquals(500, topup.balance());

        // 4. Thanh toán 180k bằng PIN mã hóa RSA-OAEP từ web (StationFlow.remote)
        StationFlow.Remote paid = flow.remote(
                new Command(3, Kind.PAY, profile.fullName(), cardCode, 180, "HD000001"), () -> false);
        assertNotNull(paid);
        assertEquals(320, paid.tx().balance());

        // 5. Đặt lại PIN bằng PUK, hồ sơ & số dư 320k vẫn nguyên vẹn
        flow.resetPin(new Command(4, Kind.RESET_PIN, profile.fullName(), cardCode, 0, null));
        flow.changePin("123456", "290175");
        StationFlow.View view = flow.view("290175", false);
        assertEquals("Nguyễn Minh Anh", view.profile().fullName());
        assertEquals(320, view.balance());
    }
}
