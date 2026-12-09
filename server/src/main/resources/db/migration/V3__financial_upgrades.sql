-- GymPro v1.2.0 Financial Upgrades (SQLite)
-- 1. Separate Member Debt from Wallet Balance
-- 2. Append-only debt_ledger + DEBT_SETTLEMENT_CASH_IN in cash_ledger
-- 3. POS Card-Terminal Reconciliation columns on shifts

ALTER TABLE members ADD COLUMN debt_balance_toman BIGINT NOT NULL DEFAULT 0 CHECK (debt_balance_toman >= 0);

-- Defensive migration: move any legacy negative wallet balances into debt_balance_toman
UPDATE members
SET debt_balance_toman = -wallet_balance_toman,
    wallet_balance_toman = 0
WHERE wallet_balance_toman < 0;

CREATE TABLE debt_ledger (
    id                   TEXT PRIMARY KEY,
    member_id            TEXT NOT NULL REFERENCES members(id),
    entry_type           TEXT NOT NULL CHECK (entry_type IN ('CHARGE_CREDIT', 'SETTLE_PAYMENT', 'VOID_REVERSAL')),
    signed_amount_toman  BIGINT NOT NULL,
    resulting_debt_toman BIGINT NOT NULL CHECK (resulting_debt_toman >= 0),
    payment_channel      TEXT CHECK (payment_channel IS NULL OR payment_channel IN ('CASH', 'POS_CARD', 'BANK_TRANSFER', 'WALLET_DEDUCT')),
    reference_invoice_id TEXT REFERENCES invoices(id),
    shift_id             TEXT REFERENCES shifts(id),
    note                 TEXT NOT NULL DEFAULT '',
    staff_id             TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms        BIGINT NOT NULL
);
CREATE INDEX idx_debt_ledger_member ON debt_ledger(member_id, created_at_ms);
CREATE INDEX idx_debt_ledger_shift ON debt_ledger(shift_id, created_at_ms);

-- Rebuild cash_ledger to extend CHECK constraint with DEBT_SETTLEMENT_CASH_IN
CREATE TABLE cash_ledger_v3 (
    id                  TEXT PRIMARY KEY,
    shift_id            TEXT NOT NULL REFERENCES shifts(id),
    entry_type          TEXT NOT NULL CHECK (entry_type IN (
                            'OPENING_FLOAT',
                            'SUBSCRIPTION_CASH_IN',
                            'POS_CASH_IN',
                            'WALLET_TOPUP_CASH_IN',
                            'DEBT_SETTLEMENT_CASH_IN',
                            'CASH_EXPENSE_OUT',
                            'VOID_CASH_REFUND_OUT'
                        )),
    signed_amount_toman BIGINT NOT NULL,
    reference_type      TEXT NOT NULL,
    reference_id        TEXT NOT NULL,
    note                TEXT NOT NULL DEFAULT '',
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL
);

INSERT INTO cash_ledger_v3 (
    id, shift_id, entry_type, signed_amount_toman, reference_type, reference_id, note, staff_id, created_at_ms
)
SELECT id, shift_id, entry_type, signed_amount_toman, reference_type, reference_id, note, staff_id, created_at_ms
FROM cash_ledger;

DROP TABLE cash_ledger;
ALTER TABLE cash_ledger_v3 RENAME TO cash_ledger;
CREATE INDEX idx_cash_ledger_shift ON cash_ledger(shift_id, created_at_ms);

-- Card-terminal reconciliation columns on shifts
ALTER TABLE shifts ADD COLUMN expected_card_toman BIGINT NOT NULL DEFAULT 0;
ALTER TABLE shifts ADD COLUMN actual_card_toman BIGINT;
ALTER TABLE shifts ADD COLUMN card_discrepancy_toman BIGINT NOT NULL DEFAULT 0;
