# 05. Cơ sở dữ liệu

**Kết quả:** PostgreSQL có đủ bảng, và tự chặn được các tình huống sai ngay cả khi code backend có lỗi.
**Cần trước:** Docker chạy được (file `00`, mục 3.3).

## Bước 1. Nhìn toàn cảnh

```mermaid
erDiagram
    patient ||--o| account : "đăng nhập web"
    patient ||--o{ card : "lần lượt có"
    card ||--o{ card_tx : "sổ giao dịch"
    card |o--o| card : "thay cho"
    patient ||--o{ visit : "khám"
    visit ||--o{ prescription_item : "đơn thuốc"
    medicine ||--o{ prescription_item : ""
    visit ||--o| invoice : "hóa đơn"
    invoice ||--|{ invoice_item : ""
    station ||--o{ card_command : "hàng đợi lệnh"
    station ||--o{ challenge : "số ngẫu nhiên"
    card |o--o{ card_command : ""
    account ||--o{ card_command : "người tạo"
```

| Bảng | Giữ gì |
|---|---|
| `patient` | Bản chính thức của hồ sơ. Dị ứng và bệnh nền đã mã hóa |
| `account` | Tài khoản web của cả 4 vai trò |
| `card` | **Mã thẻ và khóa công khai tương ứng** (yêu cầu của cô), trạng thái, thay thẻ nào |
| `station` | Máy trạm ở quầy, chỉ lưu bản băm của khóa |
| `visit`, `prescription_item`, `medicine` | Lượt khám, đơn, danh mục thuốc |
| `invoice`, `invoice_item` | Hóa đơn, giá được chép lại tại lúc khám |
| `card_command` | Lệnh chờ trạm thẻ làm |
| `card_tx` | Sổ giao dịch có chữ ký của thẻ, chỉ thêm |
| `challenge` | Số ngẫu nhiên chống gửi lại, dùng một lần |
| `audit_log` | Nhật ký, chỉ thêm |

Không có cột nào chứa PIN, PUK hay khóa riêng của thẻ.

## Bước 2. Viết file tạo bảng

Đặt ở `backend/src/main/resources/db/migration/V1__init.sql` (tên có **hai** dấu gạch dưới). Flyway của Spring Boot tự chạy file này. Viết theo 4 phần:

### 2.1. Mã số, bệnh nhân, tài khoản

```sql
-- Tiền trong mọi bảng đều theo đơn vị 1.000 đồng, kiểu INT.

CREATE SEQUENCE seq_patient;
CREATE SEQUENCE seq_card;
CREATE SEQUENCE seq_invoice;
CREATE SEQUENCE seq_topup;
CREATE SEQUENCE seq_refund;
CREATE SEQUENCE seq_transfer;

CREATE TABLE patient (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            CHAR(10)     NOT NULL UNIQUE,
    full_name       VARCHAR(64)  NOT NULL,
    birth_date      DATE         NOT NULL,
    gender          VARCHAR(4)   NOT NULL CHECK (gender IN ('NAM', 'NU', 'KHAC')),
    hometown        VARCHAR(96)  NOT NULL,
    insurance_no    VARCHAR(15)  UNIQUE,
    phone           VARCHAR(12)  NOT NULL,
    address         VARCHAR(128) NOT NULL DEFAULT '',
    blood_type      VARCHAR(3)   NOT NULL DEFAULT '?',
    allergies_enc   BYTEA,
    chronic_enc     BYTEA,
    photo           BYTEA        CHECK (octet_length(photo) <= 6144),
    profile_version INT          NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE account (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username             VARCHAR(32)  NOT NULL UNIQUE,
    password_hash        VARCHAR(100) NOT NULL,
    role                 VARCHAR(8)   NOT NULL CHECK (role IN ('ADMIN', 'STAFF', 'DOCTOR', 'PATIENT')),
    full_name            VARCHAR(64)  NOT NULL,
    patient_id           BIGINT       UNIQUE REFERENCES patient (id),
    must_change_password BOOLEAN      NOT NULL DEFAULT TRUE,
    active               BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_count         INT          NOT NULL DEFAULT 0,
    locked_until         TIMESTAMPTZ,
    CHECK ((role = 'PATIENT') = (patient_id IS NOT NULL))
);
```

### 2.2. Thẻ và trạm

```sql
CREATE TABLE card (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        CHAR(10)    NOT NULL UNIQUE,
    patient_id  BIGINT      NOT NULL REFERENCES patient (id),
    public_key  BYTEA       UNIQUE CHECK (octet_length(public_key) = 256),
    status      VARCHAR(8)  NOT NULL CHECK (status IN ('ISSUING', 'ACTIVE', 'LOCKED', 'REPLACED', 'VOID')),
    replaces_id BIGINT      REFERENCES card (id),
    moved_by    CHAR(8),    -- mã lệnh đã chuyển số dư của thẻ này đi
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (status IN ('ISSUING', 'VOID') OR public_key IS NOT NULL)
);
-- Mỗi bệnh nhân chỉ có một thẻ đang dùng hoặc đang cấp
CREATE UNIQUE INDEX one_live_card ON card (patient_id) WHERE status IN ('ISSUING', 'ACTIVE');

CREATE TABLE station (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name     VARCHAR(32) NOT NULL UNIQUE,
    key_hash BYTEA       NOT NULL UNIQUE,
    active   BOOLEAN     NOT NULL DEFAULT TRUE
);
```

### 2.3. Khám và hóa đơn

```sql
CREATE TABLE medicine (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name          VARCHAR(96) NOT NULL UNIQUE,
    allergy_group VARCHAR(48),
    unit          VARCHAR(16) NOT NULL,
    price         INT         NOT NULL CHECK (price > 0),
    active        BOOLEAN     NOT NULL DEFAULT TRUE
);

CREATE TABLE visit (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    patient_id    BIGINT       NOT NULL REFERENCES patient (id),
    reason        VARCHAR(200) NOT NULL,
    status        VARCHAR(8)   NOT NULL DEFAULT 'WAITING'
                  CHECK (status IN ('WAITING', 'WAIT_PAY', 'DONE', 'CANCELED')),
    doctor_id     BIGINT       REFERENCES account (id),
    diagnosis_enc BYTEA,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (status NOT IN ('WAIT_PAY', 'DONE') OR (doctor_id IS NOT NULL AND diagnosis_enc IS NOT NULL))
);
CREATE UNIQUE INDEX one_open_visit ON visit (patient_id) WHERE status IN ('WAITING', 'WAIT_PAY');

CREATE TABLE prescription_item (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    visit_id        BIGINT       NOT NULL REFERENCES visit (id),
    medicine_id     BIGINT       NOT NULL REFERENCES medicine (id),
    quantity        INT          NOT NULL CHECK (quantity BETWEEN 1 AND 500),
    dosage          VARCHAR(200) NOT NULL,
    override_reason VARCHAR(200),
    UNIQUE (visit_id, medicine_id)
);

CREATE TABLE invoice (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        CHAR(8)     NOT NULL UNIQUE,
    visit_id    BIGINT      NOT NULL UNIQUE REFERENCES visit (id),
    total       INT         NOT NULL CHECK (total > 0),
    status      VARCHAR(10) NOT NULL DEFAULT 'UNPAID' CHECK (status IN ('UNPAID', 'PROCESSING', 'PAID')),
    paid_method VARCHAR(4)  CHECK (paid_method IN ('CARD', 'CASH')),
    paid_at     TIMESTAMPTZ,
    CHECK ((status = 'PAID') = (paid_method IS NOT NULL AND paid_at IS NOT NULL))
);

CREATE TABLE invoice_item (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id BIGINT      NOT NULL REFERENCES invoice (id),
    name       VARCHAR(96) NOT NULL, -- chép tên và giá tại thời điểm khám
    quantity   INT         NOT NULL CHECK (quantity > 0),
    price      INT         NOT NULL CHECK (price > 0)
);
```

### 2.4. Lệnh, sổ giao dịch, nhật ký

```sql
CREATE TABLE card_command (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind       VARCHAR(9)  NOT NULL CHECK (kind IN
               ('ISSUE', 'CHECK_IN', 'TOPUP', 'PAY', 'REFUND', 'TRANSFER', 'RESET_PIN')),
    station_id BIGINT      NOT NULL REFERENCES station (id),
    patient_id BIGINT      REFERENCES patient (id),
    card_id    BIGINT      REFERENCES card (id),
    amount     INT         NOT NULL DEFAULT 0 CHECK (amount >= 0),
    code       CHAR(8),    -- mã NT, HD, HT, CS
    order_seq  INT,        -- số thứ tự đã ký trong lệnh nạp
    status     VARCHAR(8)  NOT NULL DEFAULT 'PENDING'
               CHECK (status IN ('PENDING', 'CLAIMED', 'DONE', 'FAILED', 'EXPIRED')),
    note       VARCHAR(200),
    created_by BIGINT      NOT NULL REFERENCES account (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '2 minutes'
);
-- Một thẻ không thể có hai lệnh tiền chạy cùng lúc
CREATE UNIQUE INDEX one_open_money ON card_command (card_id)
    WHERE status IN ('PENDING', 'CLAIMED') AND kind IN ('TOPUP', 'PAY', 'REFUND', 'TRANSFER');
CREATE INDEX command_queue ON card_command (station_id, id) WHERE status = 'PENDING';

CREATE TABLE card_tx (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id    BIGINT      NOT NULL REFERENCES card (id),
    seq        INT         NOT NULL CHECK (seq > 0),
    type       VARCHAR(8)  NOT NULL CHECK (type IN ('TOPUP', 'PAY', 'REFUND', 'TRANSFER')),
    amount     INT         NOT NULL CHECK (amount > 0),
    balance    INT         NOT NULL CHECK (balance BETWEEN 0 AND 30000),
    code       CHAR(8)     NOT NULL UNIQUE,
    payload    BYTEA       NOT NULL,
    signature  BYTEA       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (card_id, seq)
);

CREATE TABLE challenge (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    station_id BIGINT      NOT NULL REFERENCES station (id),
    nonce      BYTEA       NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '60 seconds'
);

CREATE TABLE audit_log (
    id     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor  VARCHAR(40)  NOT NULL,
    action VARCHAR(40)  NOT NULL,
    target VARCHAR(40),
    detail VARCHAR(300)
);

-- Sổ giao dịch và nhật ký: chỉ thêm, không sửa, không xóa
CREATE FUNCTION forbid_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Bảng % chỉ được thêm, không được sửa hoặc xóa', TG_TABLE_NAME;
END $$;

CREATE TRIGGER card_tx_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON card_tx
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();
CREATE TRIGGER audit_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();
```

### 2.5. Dữ liệu mẫu

`V2__demo_data.sql`:

```sql
-- Giá chỉ để minh họa, đơn vị nghìn đồng
INSERT INTO medicine (name, allergy_group, unit, price) VALUES
    ('Paracetamol 500mg',    NULL,          'viên', 1),
    ('Amoxicillin 500mg',    'Penicillin',  'viên', 2),
    ('Cefuroxim 500mg',      'Cephalosporin', 'viên', 8),
    ('Ibuprofen 400mg',      'NSAID',       'viên', 2),
    ('Loratadin 10mg',       NULL,          'viên', 2),
    ('Oresol',               NULL,          'gói',  3);
```

### 2.6. Thông tin chi tiết, thêm sau

CSDL đang chạy thì không sửa `V1`, chỉ thêm file mới. `detail_enc` gom triệu chứng, sinh hiệu, kết quả, lời dặn thành một gói JSON đã mã hóa.

`V3__chi_tiet.sql`:

```sql
-- Thêm thông tin chi tiết. Không sửa V1, V2 vì Flyway đã ghi nhớ hai file đó.

ALTER TABLE patient
    ADD COLUMN occupation      VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN emergency_name  VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN emergency_phone VARCHAR(12) NOT NULL DEFAULT '',
    ADD COLUMN insurance_from  DATE,
    ADD COLUMN insurance_to    DATE,
    ADD CONSTRAINT insurance_range CHECK (insurance_to >= insurance_from);

ALTER TABLE account
    ADD COLUMN department VARCHAR(48) NOT NULL DEFAULT '',
    ADD COLUMN phone      VARCHAR(12) NOT NULL DEFAULT '';

-- detail_enc: triệu chứng, mạch, nhiệt độ, huyết áp, cân nặng, kết quả, lời dặn (JSON đã mã hóa)
ALTER TABLE visit
    ADD COLUMN detail_enc BYTEA,
    ADD COLUMN follow_up  DATE;

CREATE TABLE medical_service (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name     VARCHAR(96) NOT NULL UNIQUE,
    category VARCHAR(48) NOT NULL,
    price    INT         NOT NULL CHECK (price > 0),
    active   BOOLEAN     NOT NULL DEFAULT TRUE
);

CREATE TABLE visit_service (
    visit_id   BIGINT NOT NULL REFERENCES visit (id),
    service_id BIGINT NOT NULL REFERENCES medical_service (id),
    PRIMARY KEY (visit_id, service_id)
);

CREATE INDEX visit_by_patient ON visit (patient_id, id DESC);
CREATE INDEX visit_by_doctor ON visit (doctor_id, id DESC);
CREATE INDEX visit_by_day ON visit (created_at);

-- Giá chỉ để minh họa, đơn vị nghìn đồng
INSERT INTO medical_service (name, category, price) VALUES
    ('Công thức máu',                'Xét nghiệm',        80),
    ('Đường huyết lúc đói',          'Xét nghiệm',        40),
    ('Mỡ máu',                       'Xét nghiệm',       120),
    ('Tổng phân tích nước tiểu',     'Xét nghiệm',        50),
    ('X-quang ngực thẳng',           'Chẩn đoán hình ảnh', 110),
    ('Siêu âm ổ bụng',               'Chẩn đoán hình ảnh', 180),
    ('Điện tâm đồ',                  'Thăm dò chức năng',  70),
    ('Nội soi tai mũi họng',         'Thăm dò chức năng', 200)
ON CONFLICT (name) DO NOTHING;

INSERT INTO medicine (name, allergy_group, unit, price) VALUES
    ('Azithromycin 250mg',      'Macrolide',     'viên', 9),
    ('Ciprofloxacin 500mg',     'Quinolon',      'viên', 4),
    ('Aspirin 81mg',            'NSAID',         'viên', 1),
    ('Meloxicam 7.5mg',         'NSAID',         'viên', 3),
    ('Omeprazol 20mg',          NULL,            'viên', 2),
    ('Amlodipin 5mg',           NULL,            'viên', 2),
    ('Metformin 500mg',         NULL,            'viên', 2),
    ('Atorvastatin 10mg',       NULL,            'viên', 4),
    ('Cetirizin 10mg',          NULL,            'viên', 1),
    ('Vitamin C 500mg',         NULL,            'viên', 1),
    ('Siro ho thảo dược 100ml', NULL,            'chai', 45),
    ('Natri clorid 0,9% 500ml', NULL,            'chai', 12)
ON CONFLICT (name) DO NOTHING;
```

### 2.7. Nhập PIN trên web

Thẻ có thêm khóa nhận PIN (`card.pin_key`), lệnh có thêm chỗ chờ PIN. Trạm thẻ bản cuối **cần file này**, thiếu thì trạm báo lỗi khi cấp thẻ.

`V4__pin_tren_web.sql`:

```sql
-- Bệnh nhân nhập PIN trên web. Thẻ có thêm khóa nhận PIN, lệnh có thêm chỗ chờ PIN.

-- Khóa công khai thứ hai của thẻ, chỉ để trình duyệt mã hóa PIN. Thẻ cấp trước bản này thì để trống
ALTER TABLE card ADD COLUMN pin_key BYTEA CHECK (octet_length(pin_key) = 256);

ALTER TABLE card_command ALTER COLUMN kind TYPE VARCHAR(12);
ALTER TABLE card_command DROP CONSTRAINT card_command_kind_check;
ALTER TABLE card_command ADD CONSTRAINT card_command_kind_check CHECK (kind IN
    ('ISSUE', 'CHECK_IN', 'TOPUP', 'PAY', 'REFUND', 'TRANSFER', 'RESET_PIN', 'VIEW', 'CHANGE_PIN'));

-- pin_state: WAITING chờ bệnh nhân, READY đã có bản mã, USED trạm đã lấy,
-- REJECTED bệnh nhân từ chối, LOCAL bệnh nhân nhập tại quầy
ALTER TABLE card_command
    ADD COLUMN pin_state  VARCHAR(8) CHECK (pin_state IN ('WAITING', 'READY', 'USED', 'REJECTED', 'LOCAL')),
    ADD COLUMN pin_nonce  BYTEA CHECK (octet_length(pin_nonce) = 16),
    ADD COLUMN pin_cipher BYTEA CHECK (octet_length(pin_cipher) = 256),
    ADD COLUMN result     TEXT; -- hồ sơ đọc từ chip cho lệnh VIEW, xóa ngay khi bệnh nhân đã xem

-- Mỗi bệnh nhân chỉ một yêu cầu đọc thẻ hoặc đổi PIN đang mở
CREATE UNIQUE INDEX one_open_self ON card_command (patient_id)
    WHERE status IN ('PENDING', 'CLAIMED') AND kind IN ('VIEW', 'CHANGE_PIN');
```

## Bước 3. Hiểu các ràng buộc quan trọng

| Ràng buộc | Chặn điều gì |
|---|---|
| `one_live_card` | Một bệnh nhân có hai thẻ cùng hoạt động |
| `one_open_visit` | Bấm tiếp nhận hai lần ra hai lượt khám |
| `one_open_money` | Hai lệnh tiền cùng chạy trên một thẻ |
| `card_tx.code UNIQUE` | Một hóa đơn hay một lệnh nạp vào sổ hai lần |
| `UNIQUE (card_id, seq)` | Hai giao dịch cùng số thứ tự |
| `card_tx_append_only` | Sửa hoặc xóa sổ |
| `CHECK ((role = 'PATIENT') = (patient_id IS NOT NULL))` | Tài khoản bệnh nhân không gắn với ai |

`CREATE UNIQUE INDEX ... WHERE ...` là chỉ mục một phần: chỉ tính duy nhất trong những dòng thỏa điều kiện. Một bệnh nhân có thể có nhiều thẻ cũ `REPLACED`, nhưng chỉ một thẻ `ACTIVE`.

**Vì sao phải chặn ở CSDL khi backend đã kiểm tra?** Hai yêu cầu đến cùng một lúc thì cả hai đều kiểm tra thấy "chưa có", rồi cả hai cùng ghi. Chỉ CSDL mới chặn chắc được.

## Bước 4. Tự kiểm tra

Chạy khi chưa có backend:

```powershell
docker compose cp backend/src/main/resources/db/migration/V1__init.sql postgres:/tmp/v1.sql
docker compose exec postgres psql -U hospital -v ON_ERROR_STOP=1 -f /tmp/v1.sql
docker compose exec postgres psql -U hospital -c "\dt"
docker compose exec postgres psql -U hospital -c "DELETE FROM audit_log"
```

Lệnh cuối phải báo lỗi `Bảng audit_log chỉ được thêm, không được sửa hoặc xóa`.

Kiểm xong thì xóa sạch để Flyway tự tạo lại từ đầu, nếu không nó sẽ báo lược đồ không trống:

```powershell
docker compose exec postgres psql -U hospital -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public"
```

**Không sửa `V1` sau khi đã chạy backend.** Flyway nhớ dấu vân tay của file và sẽ báo lỗi. Muốn đổi thì thêm `V3__...sql`, hoặc lúc còn phát triển thì xóa schema như trên.

## Cô có thể hỏi

- *Cho xem mã thẻ và khóa công khai trong CSDL.*
  ```sql
  SELECT code, status, left(encode(public_key, 'hex'), 40) AS khoa_cong_khai FROM card ORDER BY id;
  ```
- *Dị ứng có mã hóa thật không?*
  ```sql
  SELECT code, full_name, encode(allergies_enc, 'hex') FROM patient;
  ```
- *Người quản trị CSDL có sửa được sổ không?* Họ tắt được trigger, nên trigger chỉ chặn lỗi và chặn người dùng thường. Nhưng sửa số tiền thì chữ ký của thẻ không còn khớp, kiểm lại là lộ. Đó là lý do lưu cả `payload` và `signature`.
