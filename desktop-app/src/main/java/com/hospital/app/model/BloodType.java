package com.hospital.app.model;

public enum BloodType {
    UNKNOWN(0, "Chưa rõ"),
    A_POS(1, "A+"),
    A_NEG(2, "A−"),
    B_POS(3, "B+"),
    B_NEG(4, "B−"),
    AB_POS(5, "AB+"),
    AB_NEG(6, "AB−"),
    O_POS(7, "O+"),
    O_NEG(8, "O−");

    private final int code;
    private final String label;

    BloodType(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static BloodType fromCode(int code) {
        for (BloodType b : values()) {
            if (b.code == code) {
                return b;
            }
        }
        return UNKNOWN;
    }

    @Override
    public String toString() {
        return label;
    }
}
