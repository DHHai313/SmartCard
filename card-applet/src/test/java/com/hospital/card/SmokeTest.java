package com.hospital.card;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SmokeTest {

    @Test
    void selectApplet() {
        CardSimulator sim = new CardSimulator();
        AID aid = AIDUtil.create("F050415449454E5401");
        sim.installApplet(aid, PatientCardApplet.class);
        sim.selectApplet(aid);
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x10, 0, 0, 256));
        System.out.println("SmokeTest SW = " + Integer.toHexString(r.getSW()).toUpperCase());
        assertTrue(r.getSW() == 0x9000 || r.getSW() == 0x6D00,
                "Expected 9000 or 6D00, got " + Integer.toHexString(r.getSW()));
    }
}
