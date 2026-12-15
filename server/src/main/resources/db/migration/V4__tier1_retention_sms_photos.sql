-- GymPro v1.4.0 Tier 1 Features: Churn Radar, Iranian SMS Panel, and Member Photos

ALTER TABLE members ADD COLUMN photo_filename TEXT;

CREATE TABLE IF NOT EXISTS sms_logs (
    id                  TEXT PRIMARY KEY,
    member_id           TEXT REFERENCES members(id),
    recipient_mobile    TEXT NOT NULL,
    template_type       TEXT NOT NULL CHECK (template_type IN ('WELCOME', 'PAYMENT_RECEIPT', 'EXPIRY_REMINDER', 'DEBT_SETTLEMENT', 'CUSTOM')),
    message_body        TEXT NOT NULL,
    provider            TEXT NOT NULL CHECK (provider IN ('MOCK', 'KAVENEGAR', 'MELIPAYAMAK', 'FARAZSMS')),
    status              TEXT NOT NULL CHECK (status IN ('SENT', 'MOCK_SENT', 'FAILED')),
    provider_message_id TEXT,
    cost_toman          BIGINT NOT NULL DEFAULT 0,
    error_message       TEXT,
    sent_by_staff_id    TEXT REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_sms_logs_member ON sms_logs(member_id, created_at_ms);
CREATE INDEX IF NOT EXISTS idx_sms_logs_created ON sms_logs(created_at_ms);
