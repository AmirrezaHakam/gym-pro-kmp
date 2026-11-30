-- GymPro V1 Initial SQLite Schema (WAL + foreign_keys=ON)
-- Valid SQLite DDL matching docs/target-spec/02-domain-and-schema.md

-- 1. STAFF USERS
CREATE TABLE staff_users (
    id               TEXT PRIMARY KEY,
    full_name        TEXT NOT NULL,
    username         TEXT NOT NULL UNIQUE,
    mobile           TEXT NOT NULL UNIQUE,
    role             TEXT NOT NULL CHECK (role IN ('OWNER', 'MANAGER', 'RECEPTIONIST')),
    password_hash    TEXT NOT NULL,
    pin_hash         TEXT,
    allow_pin_switch INTEGER NOT NULL DEFAULT 1,
    is_active        INTEGER NOT NULL DEFAULT 1,
    created_at_ms    BIGINT NOT NULL,
    updated_at_ms    BIGINT NOT NULL
);

CREATE TABLE staff_refresh_tokens (
    id             TEXT PRIMARY KEY,
    staff_id       TEXT NOT NULL REFERENCES staff_users(id),
    token_hash     TEXT NOT NULL UNIQUE,
    device_id      TEXT NOT NULL,
    device_name    TEXT NOT NULL,
    expires_at_ms  BIGINT NOT NULL,
    revoked_at_ms  BIGINT,
    created_at_ms  BIGINT NOT NULL
);

-- 2. MEMBERS
CREATE TABLE members (
    id                      TEXT PRIMARY KEY,
    member_code             TEXT NOT NULL UNIQUE,
    full_name               TEXT NOT NULL,
    mobile                  TEXT NOT NULL UNIQUE,
    national_code           TEXT,
    emergency_contact_name  TEXT,
    emergency_contact_phone TEXT,
    photo_path              TEXT,
    notes                   TEXT NOT NULL DEFAULT '',
    wallet_balance_toman    BIGINT NOT NULL DEFAULT 0,
    credit_debt_limit_toman BIGINT NOT NULL DEFAULT 0 CHECK (credit_debt_limit_toman >= 0),
    is_active               INTEGER NOT NULL DEFAULT 1,
    created_at_ms           BIGINT NOT NULL,
    updated_at_ms           BIGINT NOT NULL
);
CREATE INDEX idx_members_name ON members(full_name);

-- 3. MEMBERSHIP PLANS
CREATE TABLE membership_plans (
    id                TEXT PRIMARY KEY,
    title             TEXT NOT NULL,
    plan_type         TEXT NOT NULL CHECK (plan_type IN ('UNLIMITED_TIME', 'SESSION_PACK', 'VIP_COACHING_ADDON')),
    duration_days     INTEGER NOT NULL CHECK (duration_days > 0),
    included_sessions INTEGER CHECK (included_sessions IS NULL OR included_sessions > 0),
    max_freeze_days   INTEGER NOT NULL DEFAULT 0 CHECK (max_freeze_days >= 0),
    price_toman       BIGINT NOT NULL CHECK (price_toman >= 0),
    is_active         INTEGER NOT NULL DEFAULT 1,
    sort_order        INTEGER NOT NULL DEFAULT 0,
    created_at_ms     BIGINT NOT NULL,
    updated_at_ms     BIGINT NOT NULL
);

-- 4. SHIFTS (declared before invoices and check_ins for FK clarity)
CREATE TABLE shifts (
    id                        TEXT PRIMARY KEY,
    title                     TEXT NOT NULL,
    opened_by_staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    closed_by_staff_id        TEXT REFERENCES staff_users(id),
    status                    TEXT NOT NULL CHECK (status IN ('OPEN', 'CLOSED')),
    opened_at_ms              BIGINT NOT NULL,
    closed_at_ms              BIGINT,
    opening_cash_toman        BIGINT NOT NULL CHECK (opening_cash_toman >= 0),
    expected_cash_toman       BIGINT NOT NULL DEFAULT 0,
    actual_counted_cash_toman BIGINT,
    discrepancy_toman         BIGINT NOT NULL DEFAULT 0,
    notes                     TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_shifts_status ON shifts(status, opened_at_ms);

-- 5. INVOICES
CREATE TABLE invoices (
    id                  TEXT PRIMARY KEY,
    invoice_number      TEXT NOT NULL UNIQUE,
    invoice_type        TEXT NOT NULL CHECK (invoice_type IN ('SUBSCRIPTION', 'POS', 'MIXED', 'WALLET_TOPUP')),
    member_id           TEXT REFERENCES members(id),
    shift_id            TEXT NOT NULL REFERENCES shifts(id),
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    subtotal_toman      BIGINT NOT NULL CHECK (subtotal_toman >= 0),
    discount_toman      BIGINT NOT NULL DEFAULT 0 CHECK (discount_toman >= 0),
    total_payable_toman BIGINT NOT NULL CHECK (total_payable_toman >= 0),
    total_cogs_toman    BIGINT NOT NULL DEFAULT 0 CHECK (total_cogs_toman >= 0),
    status              TEXT NOT NULL CHECK (status IN ('PAID', 'VOIDED')),
    void_reason         TEXT,
    voided_by_staff_id  TEXT REFERENCES staff_users(id),
    voided_at_ms        BIGINT,
    created_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_invoices_shift ON invoices(shift_id, created_at_ms);
CREATE INDEX idx_invoices_member ON invoices(member_id, created_at_ms);

-- 6. SUBSCRIPTIONS
CREATE TABLE subscriptions (
    id                   TEXT PRIMARY KEY,
    member_id            TEXT NOT NULL REFERENCES members(id),
    plan_id              TEXT NOT NULL REFERENCES membership_plans(id),
    plan_title_snapshot  TEXT NOT NULL,
    plan_type            TEXT NOT NULL CHECK (plan_type IN ('UNLIMITED_TIME', 'SESSION_PACK', 'VIP_COACHING_ADDON')),
    invoice_id           TEXT REFERENCES invoices(id),
    status               TEXT NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN', 'EXPIRED', 'DEPLETED', 'CANCELED')),
    starts_at_ms         BIGINT NOT NULL,
    original_ends_at_ms  BIGINT NOT NULL,
    effective_ends_at_ms BIGINT NOT NULL,
    total_sessions       INTEGER,
    remaining_sessions   INTEGER,
    max_freeze_days      INTEGER NOT NULL DEFAULT 0,
    used_freeze_days     INTEGER NOT NULL DEFAULT 0,
    created_by_staff_id  TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms        BIGINT NOT NULL,
    updated_at_ms        BIGINT NOT NULL
);
CREATE INDEX idx_subscriptions_member_status ON subscriptions(member_id, status);
CREATE INDEX idx_subscriptions_effective_end ON subscriptions(effective_ends_at_ms);

-- 7. SUBSCRIPTION FREEZES
CREATE TABLE subscription_freezes (
    id                  TEXT PRIMARY KEY,
    subscription_id     TEXT NOT NULL REFERENCES subscriptions(id),
    member_id           TEXT NOT NULL REFERENCES members(id),
    freeze_start_ms     BIGINT NOT NULL,
    scheduled_end_ms    BIGINT NOT NULL,
    actual_resumed_ms   BIGINT,
    days_credited       INTEGER NOT NULL DEFAULT 0,
    reason              TEXT NOT NULL DEFAULT '',
    status              TEXT NOT NULL CHECK (status IN ('ACTIVE', 'COMPLETED', 'CANCELED')),
    created_by_staff_id TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_freezes_sub ON subscription_freezes(subscription_id, status);

-- 8. LOCKERS
CREATE TABLE lockers (
    id                  TEXT PRIMARY KEY,
    locker_number       TEXT NOT NULL UNIQUE,
    zone                TEXT NOT NULL DEFAULT 'GENERAL',
    status              TEXT NOT NULL CHECK (status IN ('AVAILABLE', 'OCCUPIED', 'OUT_OF_SERVICE')),
    current_check_in_id TEXT,
    updated_at_ms       BIGINT NOT NULL
);

-- 9. CHECK-INS
CREATE TABLE check_ins (
    id                TEXT PRIMARY KEY,
    member_id         TEXT NOT NULL REFERENCES members(id),
    subscription_id   TEXT NOT NULL REFERENCES subscriptions(id),
    locker_id         TEXT REFERENCES lockers(id),
    shift_id          TEXT NOT NULL REFERENCES shifts(id),
    staff_id          TEXT NOT NULL REFERENCES staff_users(id),
    idempotency_key   TEXT NOT NULL UNIQUE,
    session_deducted  INTEGER NOT NULL DEFAULT 0,
    status            TEXT NOT NULL CHECK (status IN ('CHECKED_IN', 'CHECKED_OUT', 'VOIDED')),
    checked_in_at_ms  BIGINT NOT NULL,
    checked_out_at_ms BIGINT,
    notes             TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_checkins_active ON check_ins(status, checked_in_at_ms);
CREATE INDEX idx_checkins_member ON check_ins(member_id, checked_in_at_ms);

-- 10. PRODUCTS (SUPPLEMENTS & BUFFET)
CREATE TABLE products (
    id               TEXT PRIMARY KEY,
    sku              TEXT NOT NULL UNIQUE,
    name             TEXT NOT NULL,
    category         TEXT NOT NULL,
    sale_price_toman BIGINT NOT NULL CHECK (sale_price_toman >= 0),
    last_cost_toman  BIGINT NOT NULL DEFAULT 0 CHECK (last_cost_toman >= 0),
    wac_cost_toman   BIGINT NOT NULL DEFAULT 0 CHECK (wac_cost_toman >= 0),
    stock_qty        INTEGER NOT NULL DEFAULT 0 CHECK (stock_qty >= 0),
    min_stock_alert  INTEGER NOT NULL DEFAULT 5,
    is_active        INTEGER NOT NULL DEFAULT 1,
    updated_at_ms    BIGINT NOT NULL
);

-- 11. INVENTORY MOVEMENTS (WAC LEDGER)
CREATE TABLE inventory_movements (
    id              TEXT PRIMARY KEY,
    product_id      TEXT NOT NULL REFERENCES products(id),
    movement_type   TEXT NOT NULL CHECK (movement_type IN ('PURCHASE_IN', 'SALE_OUT', 'VOID_RETURN', 'ADJUSTMENT', 'WASTE')),
    qty_delta       INTEGER NOT NULL,
    unit_cost_toman BIGINT NOT NULL CHECK (unit_cost_toman >= 0),
    resulting_stock INTEGER NOT NULL CHECK (resulting_stock >= 0),
    resulting_wac   BIGINT NOT NULL CHECK (resulting_wac >= 0),
    reference_type  TEXT NOT NULL,
    reference_id    TEXT NOT NULL,
    note            TEXT NOT NULL DEFAULT '',
    staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms   BIGINT NOT NULL
);
CREATE INDEX idx_inv_mov_product ON inventory_movements(product_id, created_at_ms);

-- 12. INVOICE ITEMS
CREATE TABLE invoice_items (
    id                  TEXT PRIMARY KEY,
    invoice_id          TEXT NOT NULL REFERENCES invoices(id),
    item_type           TEXT NOT NULL CHECK (item_type IN ('PLAN', 'PRODUCT', 'WALLET_TOPUP')),
    reference_id        TEXT NOT NULL,
    description         TEXT NOT NULL,
    qty                 INTEGER NOT NULL CHECK (qty > 0),
    unit_price_toman    BIGINT NOT NULL CHECK (unit_price_toman >= 0),
    unit_cost_wac_toman BIGINT NOT NULL DEFAULT 0 CHECK (unit_cost_wac_toman >= 0),
    line_total_toman    BIGINT NOT NULL CHECK (line_total_toman >= 0)
);
CREATE INDEX idx_invoice_items_inv ON invoice_items(invoice_id);

-- 13. PAYMENTS (SPLIT CHANNELS PER INVOICE)
CREATE TABLE payments (
    id           TEXT PRIMARY KEY,
    invoice_id   TEXT NOT NULL REFERENCES invoices(id),
    channel      TEXT NOT NULL CHECK (channel IN ('CASH', 'POS_CARD', 'BANK_TRANSFER', 'WALLET_DEDUCT', 'CREDIT_DEBT')),
    amount_toman BIGINT NOT NULL CHECK (amount_toman > 0),
    is_reversal  INTEGER NOT NULL DEFAULT 0,
    created_at_ms BIGINT NOT NULL
);
CREATE INDEX idx_payments_inv ON payments(invoice_id);

-- 14. WALLET LEDGER (APPEND-ONLY MEMBER BALANCE & DEBT)
CREATE TABLE wallet_ledger (
    id                      TEXT PRIMARY KEY,
    member_id               TEXT NOT NULL REFERENCES members(id),
    entry_type              TEXT NOT NULL CHECK (entry_type IN ('TOPUP', 'BONUS', 'PAYMENT', 'CREDIT_DEBT', 'REFUND')),
    signed_amount_toman     BIGINT NOT NULL,
    resulting_balance_toman BIGINT NOT NULL,
    reference_invoice_id    TEXT REFERENCES invoices(id),
    note                    TEXT NOT NULL DEFAULT '',
    staff_id                TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms           BIGINT NOT NULL
);
CREATE INDEX idx_wallet_member ON wallet_ledger(member_id, created_at_ms);

-- 15. EXPENSES
CREATE TABLE expenses (
    id            TEXT PRIMARY KEY,
    shift_id      TEXT NOT NULL REFERENCES shifts(id),
    title         TEXT NOT NULL,
    category      TEXT NOT NULL CHECK (category IN ('RENT_UTILITIES', 'SUPPLIES_RESTOCK', 'EQUIPMENT_MAINTENANCE', 'COACH_PAYOUT', 'STAFF_SALARY', 'OTHER')),
    amount_toman  BIGINT NOT NULL CHECK (amount_toman > 0),
    paid_from     TEXT NOT NULL CHECK (paid_from IN ('CASH_DRAWER', 'BANK_ACCOUNT')),
    staff_id      TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms BIGINT NOT NULL
);
CREATE INDEX idx_expenses_shift ON expenses(shift_id, created_at_ms);

-- 16. CASH LEDGER (APPEND-ONLY SINGLE SOURCE OF TRUTH FOR DRAWER CASH)
CREATE TABLE cash_ledger (
    id                  TEXT PRIMARY KEY,
    shift_id            TEXT NOT NULL REFERENCES shifts(id),
    entry_type          TEXT NOT NULL CHECK (entry_type IN (
                            'OPENING_FLOAT',
                            'SUBSCRIPTION_CASH_IN',
                            'POS_CASH_IN',
                            'WALLET_TOPUP_CASH_IN',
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
CREATE INDEX idx_cash_ledger_shift ON cash_ledger(shift_id, created_at_ms);

-- 17. AUDIT LOGS (TAMPER-EVIDENT SHA-256 HASH CHAIN)
CREATE TABLE audit_logs (
    id              TEXT PRIMARY KEY,
    sequence_number BIGINT NOT NULL UNIQUE,
    timestamp_ms    BIGINT NOT NULL,
    staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    staff_name      TEXT NOT NULL,
    action_type     TEXT NOT NULL,
    severity        TEXT NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    entity_type     TEXT NOT NULL,
    entity_id       TEXT NOT NULL,
    description     TEXT NOT NULL,
    metadata_json   TEXT NOT NULL,
    previous_hash   TEXT NOT NULL,
    current_hash    TEXT NOT NULL
);

-- 18. IDEMPOTENCY KEYS
CREATE TABLE idempotency_keys (
    idempotency_key TEXT PRIMARY KEY,
    staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    endpoint        TEXT NOT NULL,
    request_hash    TEXT NOT NULL,
    response_status INTEGER NOT NULL,
    response_body   TEXT NOT NULL,
    created_at_ms   BIGINT NOT NULL
);
CREATE INDEX idx_idempotency_created ON idempotency_keys(created_at_ms);
