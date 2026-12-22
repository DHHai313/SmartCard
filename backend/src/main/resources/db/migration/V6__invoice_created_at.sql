-- Lưu mốc thời điểm lập hóa đơn để lọc theo ngày ở màn hình Thu ngân
ALTER TABLE invoice
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();

UPDATE invoice i
SET created_at = v.created_at
FROM visit v
WHERE v.id = i.visit_id;
