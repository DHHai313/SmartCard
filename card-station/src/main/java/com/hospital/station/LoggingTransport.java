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
