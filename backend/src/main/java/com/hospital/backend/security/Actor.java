package com.hospital.backend.security;

/** Người đang đăng nhập. patientId chỉ có khi role là PATIENT. */
public record Actor(long id, String username, String role, boolean mustChangePassword, Long patientId) {
}
