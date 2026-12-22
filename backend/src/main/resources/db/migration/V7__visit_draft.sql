-- Lưu nháp lượt khám (mã hóa AES-GCM bằng SecretBox) để bác sĩ có thể tiếp tục sau khi quay lại/tải lại trang
ALTER TABLE visit
    ADD COLUMN draft_enc      BYTEA,
    ADD COLUMN draft_saved_at TIMESTAMPTZ;
