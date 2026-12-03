package com.hospital.app.model;

public enum Role {
    STAFF("Nhân viên tiếp nhận"),
    PATIENT("Bệnh nhân"),
    DOCTOR("Bác sĩ"),
    ADMIN("Quản trị viên (Admin)");

    private final String displayName;

    Role(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
