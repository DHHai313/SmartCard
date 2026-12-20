package com.hospital.contract;

import java.time.LocalDate;

/** Hồ sơ rút gọn nằm trong thẻ. photo là JPEG tối đa 6.144 byte, có thể null. */
public record CardProfile(String patientCode, String fullName, LocalDate birthDate, String hometown,
                          String insuranceNo, String gender, String bloodType, String phone,
                          String address, String allergies, String chronic, int version, byte[] photo) {
}
