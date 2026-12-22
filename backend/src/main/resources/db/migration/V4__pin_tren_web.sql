-- Hỗ trợ nhập PIN mã hóa RSA-OAEP trên web bệnh nhân (VIEW, CHANGE_PIN, pin_key, pin_state)

ALTER TABLE card
    ADD COLUMN pin_key BYTEA CHECK (octet_length(pin_key) = 256);

ALTER TABLE card_command
    DROP CONSTRAINT card_command_kind_check;

ALTER TABLE card_command
    ADD CONSTRAINT card_command_kind_check CHECK (kind IN (
        'ISSUE', 'CHECK_IN', 'TOPUP', 'PAY', 'REFUND', 'TRANSFER', 'RESET_PIN', 'VIEW', 'CHANGE_PIN'
    ));

ALTER TABLE card_command
    ADD COLUMN pin_state  VARCHAR(10) CHECK (pin_state IN ('WAITING', 'READY', 'USED', 'REJECTED', 'LOCAL')),
    ADD COLUMN pin_nonce  BYTEA       CHECK (octet_length(pin_nonce) = 16),
    ADD COLUMN pin_cipher BYTEA       CHECK (octet_length(pin_cipher) = 256),
    ADD COLUMN result_json TEXT;
