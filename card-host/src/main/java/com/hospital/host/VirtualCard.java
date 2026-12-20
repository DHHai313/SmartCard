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
