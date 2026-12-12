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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    public record CardSlotInfo(int index, String label, boolean active) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class VirtualCardSlot {
        final int number;
        final CardSimulator simulator;
        final AID aid;
        String detail;

        VirtualCardSlot(int number) {
            this.number = number;
            this.simulator = new CardSimulator();
            this.aid = AIDUtil.create(APPLET_AID_HEX);
            this.simulator.installApplet(this.aid, PatientCardApplet.class);
            this.detail = "Thẻ trắng (BLANK)";
        }

        String displayLabel() {
            return "Thẻ #" + number + " · " + detail;
        }
    }

    private final List<VirtualCardSlot> slots = new ArrayList<>();
    private int activeIndex = -1;
    private int nextCardNumber = 1;
    private boolean connected;

    private VirtualCardSlot activeSlot() {
        if (activeIndex < 0 || activeIndex >= slots.size()) {
            return null;
        }
        return slots.get(activeIndex);
    }

    @Override
    public synchronized void connect() throws CardCommException {
        try {
            if (slots.isEmpty()) {
                VirtualCardSlot first = new VirtualCardSlot(nextCardNumber++);
                slots.add(first);
                activeIndex = 0;
            }
            VirtualCardSlot cur = activeSlot();
            if (!cur.simulator.selectApplet(cur.aid)) {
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
        VirtualCardSlot cur = activeSlot();
        if (cur == null) {
            connect();
            return;
        }
        cur.simulator.reset();
        if (!cur.simulator.selectApplet(cur.aid)) {
            connected = false;
            throw new CardCommException("Không thể chọn lại applet sau khi cắm lại thẻ.");
        }
        connected = true;
    }

    /**
     * Lắp một thẻ trắng (BLANK) mới vào khay Simulator.
     * Các thẻ đã phát hành trước đó vẫn được giữ lại trong khay để có thể rút/cắm chuyển đổi qua lại.
     */
    public synchronized void insertFreshBlankCard() throws CardCommException {
        VirtualCardSlot cur = activeSlot();
        if (cur != null) {
            cur.simulator.reset();
            // Nếu thẻ đang cắm vốn đang trắng (chưa phát hành), chỉ reset lại thay vì tạo thêm thẻ trắng trùng
            if ("Thẻ trắng (BLANK)".equals(cur.detail)) {
                VirtualCardSlot fresh = new VirtualCardSlot(cur.number);
                slots.set(activeIndex, fresh);
                connect();
                return;
            }
        }
        VirtualCardSlot next = new VirtualCardSlot(nextCardNumber++);
        slots.add(next);
        activeIndex = slots.size() - 1;
        connected = false;
        connect();
    }

    /**
     * Rút thẻ hiện tại và cắm một thẻ ảo khác trong khay vào đầu đọc.
     */
    public synchronized void selectCardSlot(int index) throws CardCommException {
        if (index < 0 || index >= slots.size()) {
            throw new CardCommException("Chỉ số thẻ ảo không hợp lệ: " + index);
        }
        VirtualCardSlot prev = activeSlot();
        if (prev != null) {
            prev.simulator.reset();
        }
        activeIndex = index;
        VirtualCardSlot target = slots.get(index);
        target.simulator.reset();
        if (!target.simulator.selectApplet(target.aid)) {
            connected = false;
            throw new CardCommException("Không thể chọn applet của " + target.displayLabel());
        }
        connected = true;
    }

    public synchronized void renameActiveCard(String detail) {
        VirtualCardSlot cur = activeSlot();
        if (cur != null && detail != null && !detail.isBlank()) {
            cur.detail = detail.trim();
        }
    }

    /**
     * Xóa một thẻ ảo khỏi khay Simulator. Nếu là thẻ cuối cùng trong khay thì tạo lại một thẻ trắng (BLANK).
     */
    public synchronized void removeCardSlot(int index) throws CardCommException {
        if (index < 0 || index >= slots.size()) {
            throw new CardCommException("Chỉ số thẻ ảo không hợp lệ: " + index);
        }
        VirtualCardSlot removed = slots.remove(index);
        removed.simulator.reset();

        if (slots.isEmpty()) {
            VirtualCardSlot fresh = new VirtualCardSlot(nextCardNumber++);
            slots.add(fresh);
            activeIndex = 0;
            connected = false;
            connect();
            return;
        }

        if (activeIndex == index) {
            activeIndex = Math.min(index, slots.size() - 1);
            selectCardSlot(activeIndex);
        } else if (activeIndex > index) {
            activeIndex--;
        }
    }

    public synchronized List<CardSlotInfo> listCardSlots() {
        List<CardSlotInfo> out = new ArrayList<>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            out.add(new CardSlotInfo(i, slots.get(i).displayLabel(), i == activeIndex));
        }
        return out;
    }

    public synchronized int getActiveSlotIndex() {
        return activeIndex;
    }

    /**
     * Đọc bản mã thô trong bộ nhớ EEPROM của applet trên Simulator (chỉ dùng cho nút demo và kiểm thử).
     */
    public synchronized RawCardMemory inspectRawMemory() {
        VirtualCardSlot cur = activeSlot();
        if (cur == null) {
            throw new CardCommException("Simulator chưa được khởi tạo.");
        }
        try {
            Field rtField = Simulator.class.getDeclaredField("runtime");
            rtField.setAccessible(true);
            Object runtime = rtField.get(cur.simulator);
            Method getApplet = runtime.getClass().getDeclaredMethod("getApplet", AID.class);
            getApplet.setAccessible(true);
            Object applet = getApplet.invoke(runtime, cur.aid);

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
        VirtualCardSlot cur = activeSlot();
        if (!connected || cur == null) {
            throw new CardCommException("Thẻ chưa được kết nối.");
        }
        try {
            ResponseAPDU response = cur.simulator.transmitCommand(new CommandAPDU(apdu));
            return response.getBytes();
        } catch (Exception e) {
            throw new CardCommException("Lỗi truyền APDU trên Simulator: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized boolean isConnected() {
        return connected && activeSlot() != null;
    }

    @Override
    public synchronized void close() {
        VirtualCardSlot cur = activeSlot();
        if (cur != null) {
            cur.simulator.reset();
        }
        connected = false;
    }
}
