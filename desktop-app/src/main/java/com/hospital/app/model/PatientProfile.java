package com.hospital.app.model;

import java.time.LocalDate;
import java.util.Objects;

public class PatientProfile {
    private String patientCode = "";
    private String fullName = "";
    private LocalDate birthDate;
    private Gender gender = Gender.MALE;
    private BloodType bloodType = BloodType.UNKNOWN;
    private String insuranceNumber = "";
    private String allergies = "";
    private String chronicConditions = "";
    private String phone = "";
    private String address = "";
    private boolean allowDoctorView = true;
    private boolean allowCrossHospital = true;

    public String getPatientCode() {
        return patientCode;
    }

    public void setPatientCode(String patientCode) {
        this.patientCode = patientCode == null ? "" : patientCode.trim();
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName == null ? "" : fullName.trim();
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public Gender getGender() {
        return gender;
    }

    public void setGender(Gender gender) {
        this.gender = gender == null ? Gender.OTHER : gender;
    }

    public BloodType getBloodType() {
        return bloodType;
    }

    public void setBloodType(BloodType bloodType) {
        this.bloodType = bloodType == null ? BloodType.UNKNOWN : bloodType;
    }

    public String getInsuranceNumber() {
        return insuranceNumber;
    }

    public void setInsuranceNumber(String insuranceNumber) {
        this.insuranceNumber = insuranceNumber == null ? "" : insuranceNumber.trim();
    }

    public String getAllergies() {
        return allergies;
    }

    public void setAllergies(String allergies) {
        this.allergies = allergies == null ? "" : allergies.trim();
    }

    public String getChronicConditions() {
        return chronicConditions;
    }

    public void setChronicConditions(String chronicConditions) {
        this.chronicConditions = chronicConditions == null ? "" : chronicConditions.trim();
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone == null ? "" : phone.trim();
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address == null ? "" : address.trim();
    }

    public boolean isAllowDoctorView() {
        return allowDoctorView;
    }

    public void setAllowDoctorView(boolean allowDoctorView) {
        this.allowDoctorView = allowDoctorView;
    }

    public boolean isAllowCrossHospital() {
        return allowCrossHospital;
    }

    public void setAllowCrossHospital(boolean allowCrossHospital) {
        this.allowCrossHospital = allowCrossHospital;
    }

    public byte getConsentByte() {
        int val = 0;
        if (allowDoctorView) {
            val |= 0x01;
        }
        if (allowCrossHospital) {
            val |= 0x02;
        }
        return (byte) val;
    }

    public void applyConsentByte(byte consent) {
        this.allowDoctorView = (consent & 0x01) != 0;
        this.allowCrossHospital = (consent & 0x02) != 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PatientProfile that)) return false;
        return allowDoctorView == that.allowDoctorView
                && allowCrossHospital == that.allowCrossHospital
                && Objects.equals(patientCode, that.patientCode)
                && Objects.equals(fullName, that.fullName)
                && Objects.equals(birthDate, that.birthDate)
                && gender == that.gender
                && bloodType == that.bloodType
                && Objects.equals(insuranceNumber, that.insuranceNumber)
                && Objects.equals(allergies, that.allergies)
                && Objects.equals(chronicConditions, that.chronicConditions)
                && Objects.equals(phone, that.phone)
                && Objects.equals(address, that.address);
    }

    @Override
    public int hashCode() {
        return Objects.hash(patientCode, fullName, birthDate, gender, bloodType,
                insuranceNumber, allergies, chronicConditions, phone, address,
                allowDoctorView, allowCrossHospital);
    }
}
