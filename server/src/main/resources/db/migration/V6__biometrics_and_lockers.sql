-- GymPro Biometrics & Lockers Phase 1 (V6)
-- SQLite-valid DDL. Evolves the existing V1 lockers table and check_ins table.

ALTER TABLE lockers ADD COLUMN gender TEXT NOT NULL DEFAULT 'ANY' CHECK (gender IN ('MALE', 'FEMALE', 'ANY'));
ALTER TABLE lockers ADD COLUMN current_member_id TEXT REFERENCES members(id);
ALTER TABLE lockers ADD COLUMN assigned_at TEXT;

CREATE INDEX IF NOT EXISTS idx_lockers_status_gender_zone ON lockers(status, gender, zone);

CREATE TABLE IF NOT EXISTS locker_assignments (
    id              TEXT PRIMARY KEY,
    locker_id       TEXT NOT NULL REFERENCES lockers(id),
    member_id       TEXT NOT NULL REFERENCES members(id),
    attendance_id   TEXT,
    assigned_at     TEXT NOT NULL,
    released_at     TEXT,
    release_reason  TEXT CHECK (release_reason IS NULL OR release_reason IN ('CHECKOUT', 'STAFF_OVERRIDE', 'AUTO_EXPIRE'))
);

CREATE INDEX IF NOT EXISTS idx_locker_assignments_locker ON locker_assignments(locker_id, released_at);
CREATE INDEX IF NOT EXISTS idx_locker_assignments_member ON locker_assignments(member_id, released_at);

CREATE TABLE IF NOT EXISTS biometric_credentials (
    id                  TEXT PRIMARY KEY,
    member_id           TEXT NOT NULL REFERENCES members(id),
    type                TEXT NOT NULL CHECK (type IN ('FINGERPRINT', 'FACE')),
    provider            TEXT NOT NULL CHECK (provider IN ('LOCAL_USB', 'ONNX_FACE', 'EXTERNAL_TERMINAL', 'ANDROID_BIOMETRIC')),
    template_encrypted  TEXT NOT NULL CHECK (length(template_encrypted) > 0),
    quality_score       REAL,
    created_at          TEXT NOT NULL,
    revoked_at          TEXT
);

CREATE INDEX IF NOT EXISTS idx_biometric_credentials_member ON biometric_credentials(member_id, type, revoked_at);

CREATE TABLE IF NOT EXISTS biometric_consents (
    id             TEXT PRIMARY KEY,
    member_id      TEXT NOT NULL REFERENCES members(id),
    consent_given  INTEGER NOT NULL CHECK (consent_given IN (0, 1)),
    signed_at      TEXT NOT NULL,
    revoked_at     TEXT
);

CREATE INDEX IF NOT EXISTS idx_biometric_consents_member ON biometric_consents(member_id, revoked_at);

ALTER TABLE check_ins ADD COLUMN entry_method TEXT CHECK (entry_method IS NULL OR entry_method IN ('FACE', 'FINGERPRINT', 'QR', 'MANUAL'));
ALTER TABLE check_ins ADD COLUMN exit_method TEXT CHECK (exit_method IS NULL OR exit_method IN ('FACE', 'FINGERPRINT', 'QR', 'MANUAL'));
ALTER TABLE check_ins ADD COLUMN device_id TEXT;
