-- GymPro Admin v1.0.1 Security & Financial Integrity Hardening (SQLite)

ALTER TABLE staff_users ADD COLUMN must_change_password INTEGER NOT NULL DEFAULT 0;
