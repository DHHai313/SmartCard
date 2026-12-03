package com.hospital.card;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import org.junit.jupiter.api.Test;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SmokeTest {

    @Test
    void selectApplet() {
        CardSimulator sim = new CardSimulator();
        AID aid = AIDUtil.create("F050415449454E5401");
        sim.installApplet(aid, PatientCardApplet.class);
        sim.selectApplet(aid);
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x10, 0, 0, 256));
        assertEquals(0x9000, r.getSW());
        assertEquals(5, r.getData().length);
    }
}
