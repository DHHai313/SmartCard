package com.hospital.backend.web;

import com.hospital.backend.common.ApiException;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Mọi lỗi nghiệp vụ ra web đều có dạng {"message": "..."}. */
@RestControllerAdvice
public class ErrorAdvice {
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, String>> business(ApiException e) {
        return ResponseEntity.status(e.status).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, String>> duplicate(DuplicateKeyException e) {
        return ResponseEntity.status(409)
                .body(Map.of("message", "Dữ liệu bị trùng, ví dụ mã thẻ BHYT đã có hồ sơ khác"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badArgument(IllegalArgumentException e) {
        return ResponseEntity.status(400)
                .body(Map.of("message", e.getMessage() == null ? "Dữ liệu không hợp lệ" : e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(400)
                .body(Map.of("message", "Dữ liệu gửi lên không đúng định dạng JSON"));
    }
}
