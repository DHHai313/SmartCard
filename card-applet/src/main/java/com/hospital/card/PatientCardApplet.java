package com.hospital.card;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;

public class PatientCardApplet extends Applet {

    private PatientCardApplet() {
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        PatientCardApplet applet = new PatientCardApplet();
        if (bArray == null || bLength == 0 || bArray[bOffset] == 0) {
            applet.register();
        } else {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        }
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
    }
}
