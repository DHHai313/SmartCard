package com.hospital.app.model;

public enum CardState {
    BLANK(0, "Thẻ trắng (chưa phát hành)"),
    ACTIVE(1, "Đang hoạt động"),
    LOCKED(2, "Đã bị khóa");

    private final int code;
    private final String label;

    CardState(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static CardState fromCode(int code) {
        for (CardState s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        return BLANK;
    }
}
