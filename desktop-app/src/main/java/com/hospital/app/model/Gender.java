package com.hospital.app.model;

public enum Gender {
    MALE(0, "Nam"),
    FEMALE(1, "Nữ"),
    OTHER(2, "Khác");

    private final int code;
    private final String label;

    Gender(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static Gender fromCode(int code) {
        for (Gender g : values()) {
            if (g.code == code) {
                return g;
            }
        }
        return OTHER;
    }

    @Override
    public String toString() {
        return label;
    }
}
