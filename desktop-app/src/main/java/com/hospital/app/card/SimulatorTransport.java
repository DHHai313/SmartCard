package com.hospital.app.card;

import com.hospital.card.PatientCardApplet;
import com.licel.jcardsim.base.Simulator;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

public class SimulatorTransport implements CardTransport {

    public static final String APPLET_AID_HEX = "F050415449454E5401";

    public record RawCardMemory(
            byte[] store,
            byte[] fieldLen,
            byte[] photo,
            int photoLen,
            byte[] photoNonce
    ) {
    }

    private CardSimulator simulator;
    private AID aid;
    private boolean connected;

    @Override
    public synchronized void connect() throws CardCommException {
        try {
            if (simulator == null) {
                simulator = new CardSimulator();
                aid = AIDUtil.create(APPLET_AID_HEX);
                simulator.installApplet(aid, PatientCardApplet.class);
            }
            if (!simulator.selectApplet(aid)) {
                throw new CardCommException("Không thể chọn PatientCardApplet trên Simulator.");
            }
            connected = true;
        } catch (CardCommException e) {
            throw e;
        } catch (Exception e) {
            throw new CardCommException("Lỗi kết nối JCardSim: " + e.getMessage(), e);
        }
    }

    /**
     * Đặt lại phiên làm việc (giả lập rút thẻ và cắm lại cùng thẻ đó — xóa trạng thái xác thực PIN và DEK RAM).
     */
    public synchronized void reinsertCard() throws CardCommException {
        if (simulator == null) {
            connect();
            return;
        }
        simulator.reset();
        if (!simulator.selectApplet(aid)) {
            connected = false;
            throw new CardCommException("Không thể chọn lại applet sau khi cắm lại thẻ.");
        }
        connected = true;
    }

    /**
     * Khởi tạo một thẻ trắng (BLANK) hoàn toàn mới trên Simulator để phục vụ demo.
     */
    public synchronized void insertFreshBlankCard() throws CardCommException {
        simulator = null;
        connected = false;
        connect();
    }

    /**
     * Đọc bản mã thô trong bộ nhớ EEPROM của applet trên Simulator (chỉ dùng cho nút demo và kiểm thử).
     */
    public synchronized RawCardMemory inspectRawMemory() {
        if (simulator == null || aid == null) {
            throw new CardCommException("Simulator chưa được khởi tạo.");
        }
        try {
            Field rtField = Simulator.class.getDeclaredField("runtime");
            rtField.setAccessible(true);
            Object runtime = rtField.get(simulator);
            Method getApplet = runtime.getClass().getDeclaredMethod("getApplet", AID.class);
            getApplet.setAccessible(true);
            Object applet = getApplet.invoke(runtime, aid);

            byte[] store = copyByteField(applet, "store");
            byte[] fieldLen = copyByteField(applet, "fieldLen");
            byte[] photo = copyByteField(applet, "photo");
            byte[] photoNonce = copyByteField(applet, "photoNonce");
            Field photoLenField = PatientCardApplet.class.getDeclaredField("photoLen");
            photoLenField.setAccessible(true);
            short photoLen = photoLenField.getShort(applet);

            return new RawCardMemory(store, fieldLen, photo, photoLen & 0xFFFF, photoNonce);
        } catch (Exception e) {
            throw new CardCommException("Không thể đọc bộ nhớ thô trên Simulator: " + e.getMessage(), e);
        }
    }

    private static byte[] copyByteField(Object target, String fieldName) throws Exception {
        Field f = PatientCardApplet.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        byte[] arr = (byte[]) f.get(target);
        return Arrays.copyOf(arr, arr.length);
    }

    @Override
    public synchronized byte[] transmit(byte[] apdu) throws CardCommException {
        if (!connected || simulator == null) {
            throw new CardCommException("Thẻ chưa được kết nối.");
        }
        try {
            ResponseAPDU response = simulator.transmitCommand(new CommandAPDU(apdu));
            return response.getBytes();
        } catch (Exception e) {
            throw new CardCommException("Lỗi truyền APDU trên Simulator: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized boolean isConnected() {
        return connected && simulator != null;
    }

    @Override
    public synchronized void close() {
        if (simulator != null) {
            simulator.reset();
        }
        connected = false;
    }
}
