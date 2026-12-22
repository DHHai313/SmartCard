-- Mở rộng cột kind từ VARCHAR(9) lên VARCHAR(16) để chứa được 'CHANGE_PIN' (10 ký tự)
ALTER TABLE card_command
    ALTER COLUMN kind TYPE VARCHAR(16);
