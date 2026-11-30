# 02 — Target Domain Model, SQL Schema & Business Invariants

This specification defines the clean-room relational schema, Kotlin domain models, mathematical invariants, and legacy bug resolutions for the **Fitness & Bodybuilding Gym Admin Panel**.

---

## 1. Entity Relationship Overview

```text
  staff_users (OWNER / MANAGER / RECEPTIONIST)
       |
       +---> shifts (1:N) ---> cash_ledger (1:N, append-only)
       |                   ---> expenses (1:N)
       |                   ---> invoices (1:N)
       +---> audit_logs (SHA-256 hash chain)

  members ---> subscriptions (1:N) ---> membership_plans (N:1)
          |         |
          |         +---> subscription_freezes (1:N)
          |         +---> check_ins (1:N) ---> lockers (0..1, active assignment)
          |
          +---> wallet_ledger (1:N, append-only)
          +---> invoices (1:N)

  products ---> inventory_movements (1:N, WAC history)
           ---> invoice_items (1:N)

  invoices ---> invoice_items (1:N)
           ---> payments (1:N, mixed payment channels)
```

---

## 2. Authoritative SQL DDL (PostgreSQL & SQLite Compatible Conventions)

> **Conventions:**
> - Primary keys are `TEXT` (UUIDv4 strings) for cross-platform KMP consistency.
> - All money fields end in `_toman` and are `BIGINT` (Kotlin `Long`), never floating point.
> - All timestamps end in `_ms` and are `BIGINT` (UTC epoch milliseconds).
> - Database engines must enforce foreign keys (`PRAGMA foreign_keys = ON` in SQLite).

```sql
-- 1. STAFF USERS
CREATE TABLE staff_users (
    id              TEXT PRIMARY KEY,
    full_name       TEXT NOT NULL,
    username        TEXT NOT NULL UNIQUE,
    mobile          TEXT NOT NULL UNIQUE, -- normalized 09xxxxxxxxx
    role            TEXT NOT NULL CHECK (role IN ('OWNER', 'MANAGER', 'RECEPTIONIST')),
    password_hash   TEXT NOT NULL,        -- Argon2id
    pin_hash        TEXT,                 -- Argon2id (nullable; null for OWNER by default)
    allow_pin_switch INTEGER NOT NULL DEFAULT 1, -- 0/1 boolean
    is_active       INTEGER NOT NULL DEFAULT 1,
    created_at_ms   BIGINT NOT NULL,
    updated_at_ms   BIGINT NOT NULL
);

CREATE TABLE staff_refresh_tokens (
    id              TEXT PRIMARY KEY,
    staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    token_hash      TEXT NOT NULL UNIQUE,
    device_id       TEXT NOT NULL,
    device_name     TEXT NOT NULL,
    expires_at_ms   BIGINT NOT NULL,
    revoked_at_ms   BIGINT,
    created_at_ms   BIGINT NOT NULL
);

-- 2. MEMBERS
CREATE TABLE members (
    id                      TEXT PRIMARY KEY,
    member_code             TEXT NOT NULL UNIQUE, -- e.g. GYM-1001
    full_name               TEXT NOT NULL,
    mobile                  TEXT NOT NULL UNIQUE, -- normalized 09xxxxxxxxx
    national_code           TEXT,                 -- optional 10-digit Iranian national ID
    emergency_contact_name  TEXT,
    emergency_contact_phone TEXT,
    photo_path              TEXT,                 -- relative server/object storage key
    notes                   TEXT NOT NULL DEFAULT '',
    wallet_balance_toman    BIGINT NOT NULL DEFAULT 0, -- >0 credit, <0 debt
    credit_debt_limit_toman BIGINT NOT NULL DEFAULT 0 CHECK (credit_debt_limit_toman >= 0),
    is_active               INTEGER NOT NULL DEFAULT 1,
    created_at_ms           BIGINT NOT NULL,
    updated_at_ms           BIGINT NOT NULL
);
CREATE INDEX idx_members_name ON members(full_name);

-- 3. MEMBERSHIP PLANS
CREATE TABLE membership_plans (
    id                  TEXT PRIMARY KEY,
    title               TEXT NOT NULL,
    plan_type           TEXT NOT NULL CHECK (plan_type IN ('UNLIMITED_TIME', 'SESSION_PACK', 'VIP_COACHING_ADDON')),
    duration_days       INTEGER NOT NULL CHECK (duration_days > 0),
    included_sessions   INTEGER CHECK (included_sessions IS NULL OR included_sessions > 0), -- null for unlimited
    max_freeze_days     INTEGER NOT NULL DEFAULT 0 CHECK (max_freeze_days >= 0),
    price_toman         BIGINT NOT NULL CHECK (price_toman >= 0),
    is_active           INTEGER NOT NULL DEFAULT 1,
    sort_order          INTEGER NOT NULL DEFAULT 0,
    created_at_ms       BIGINT NOT NULL,
    updated_at_ms       BIGINT NOT NULL
);

-- 4. SUBSCRIPTIONS
CREATE TABLE subscriptions (
    id                  TEXT PRIMARY KEY,
    member_id           TEXT NOT NULL REFERENCES members(id),
    plan_id             TEXT NOT NULL REFERENCES membership_plans(id),
    plan_title_snapshot TEXT NOT NULL,
    plan_type           TEXT NOT NULL CHECK (plan_type IN ('UNLIMITED_TIME', 'SESSION_PACK', 'VIP_COACHING_ADDON')),
    invoice_id          TEXT REFERENCES invoices(id), -- null only if voided/migrated; normally linked at purchase
    status              TEXT NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN', 'EXPIRED', 'DEPLETED', 'CANCELED')),
    starts_at_ms        BIGINT NOT NULL,
    original_ends_at_ms BIGINT NOT NULL,
    effective_ends_at_ms BIGINT NOT NULL, -- extended dynamically by completed freeze days
    total_sessions      INTEGER,          -- null for UNLIMITED_TIME
    remaining_sessions  INTEGER,          -- null for UNLIMITED_TIME
    max_freeze_days     INTEGER NOT NULL DEFAULT 0,
    used_freeze_days    INTEGER NOT NULL DEFAULT 0,
    created_by_staff_id TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL,
    updated_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_subscriptions_member_status ON subscriptions(member_id, status);
CREATE INDEX idx_subscriptions_effective_end ON subscriptions(effective_ends_at_ms);

-- 5. SUBSCRIPTION FREEZES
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

-- 6. LOCKERS
CREATE TABLE lockers (
    id                  TEXT PRIMARY KEY,
    locker_number       TEXT NOT NULL UNIQUE, -- e.g. 'M-01', 'M-02'
    zone                TEXT NOT NULL DEFAULT 'GENERAL', -- e.g. 'GENERAL', 'VIP'
    status              TEXT NOT NULL CHECK (status IN ('AVAILABLE', 'OCCUPIED', 'OUT_OF_SERVICE')),
    current_check_in_id TEXT, -- cleared on check-out
    updated_at_ms       BIGINT NOT NULL
);

-- 7. CHECK-INS
CREATE TABLE check_ins (
    id                  TEXT PRIMARY KEY,
    member_id           TEXT NOT NULL REFERENCES members(id),
    subscription_id     TEXT NOT NULL REFERENCES subscriptions(id),
    locker_id           TEXT REFERENCES lockers(id),
    shift_id            TEXT NOT NULL REFERENCES shifts(id),
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    idempotency_key     TEXT NOT NULL UNIQUE,
    session_deducted    INTEGER NOT NULL DEFAULT 0, -- 1 if 1 session was decremented
    status              TEXT NOT NULL CHECK (status IN ('CHECKED_IN', 'CHECKED_OUT', 'VOIDED')),
    checked_in_at_ms    BIGINT NOT NULL,
    checked_out_at_ms   BIGINT,
    notes               TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_checkins_active ON check_ins(status, checked_in_at_ms);
CREATE INDEX idx_checkins_member ON check_ins(member_id, checked_in_at_ms);

-- 8. PRODUCTS (SUPPLEMENTS & BUFFET)
CREATE TABLE products (
    id                    TEXT PRIMARY KEY,
    sku                   TEXT NOT NULL UNIQUE,
    name                  TEXT NOT NULL,
    category              TEXT NOT NULL, -- e.g. 'PROTEIN_SHAKE', 'SUPPLEMENT', 'DRINK', 'GEAR'
    sale_price_toman      BIGINT NOT NULL CHECK (sale_price_toman >= 0),
    last_cost_toman       BIGINT NOT NULL DEFAULT 0 CHECK (last_cost_toman >= 0),
    wac_cost_toman        BIGINT NOT NULL DEFAULT 0 CHECK (wac_cost_toman >= 0),
    stock_qty             INTEGER NOT NULL DEFAULT 0 CHECK (stock_qty >= 0),
    min_stock_alert       INTEGER NOT NULL DEFAULT 5,
    is_active             INTEGER NOT NULL DEFAULT 1,
    updated_at_ms         BIGINT NOT NULL
);

-- 9. INVENTORY MOVEMENTS (WAC LEDGER)
CREATE TABLE inventory_movements (
    id                TEXT PRIMARY KEY,
    product_id        TEXT NOT NULL REFERENCES products(id),
    movement_type     TEXT NOT NULL CHECK (movement_type IN ('PURCHASE_IN', 'SALE_OUT', 'VOID_RETURN', 'ADJUSTMENT', 'WASTE')),
    qty_delta         INTEGER NOT NULL, -- positive for IN/VOID_RETURN, negative for SALE_OUT/WASTE
    unit_cost_toman   BIGINT NOT NULL CHECK (unit_cost_toman >= 0),
    resulting_stock   INTEGER NOT NULL CHECK (resulting_stock >= 0),
    resulting_wac     BIGINT NOT NULL CHECK (resulting_wac >= 0),
    reference_type    TEXT NOT NULL, -- 'INVOICE', 'PURCHASE_ORDER', 'MANUAL'
    reference_id      TEXT NOT NULL,
    note              TEXT NOT NULL DEFAULT '',
    staff_id          TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms     BIGINT NOT NULL
);
CREATE INDEX idx_inv_mov_product ON inventory_movements(product_id, created_at_ms);

-- 10. SHIFTS
CREATE TABLE shifts (
    id                        TEXT PRIMARY KEY,
    title                     TEXT NOT NULL,
    opened_by_staff_id        TEXT NOT NULL REFERENCES staff_users(id),
    closed_by_staff_id        TEXT REFERENCES staff_users(id),
    status                    TEXT NOT NULL CHECK (status IN ('OPEN', 'CLOSED')),
    opened_at_ms              BIGINT NOT NULL,
    closed_at_ms              BIGINT,
    opening_cash_toman        BIGINT NOT NULL CHECK (opening_cash_toman >= 0),
    expected_cash_toman       BIGINT NOT NULL DEFAULT 0, -- snapshot at close, live computed from cash_ledger
    actual_counted_cash_toman BIGINT,
    discrepancy_toman         BIGINT NOT NULL DEFAULT 0,
    notes                     TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_shifts_status ON shifts(status, opened_at_ms);

-- 11. INVOICES
CREATE TABLE invoices (
    id                  TEXT PRIMARY KEY,
    invoice_number      TEXT NOT NULL UNIQUE, -- e.g. GYM-1405-000101
    invoice_type        TEXT NOT NULL CHECK (invoice_type IN ('SUBSCRIPTION', 'POS', 'MIXED', 'WALLET_TOPUP')),
    member_id           TEXT REFERENCES members(id), -- nullable for walk-in POS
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

-- 12. INVOICE ITEMS
CREATE TABLE invoice_items (
    id                  TEXT PRIMARY KEY,
    invoice_id          TEXT NOT NULL REFERENCES invoices(id),
    item_type           TEXT NOT NULL CHECK (item_type IN ('PLAN', 'PRODUCT', 'WALLET_TOPUP')),
    reference_id        TEXT NOT NULL, -- plan_id, product_id, or member_id
    description         TEXT NOT NULL,
    qty                 INTEGER NOT NULL CHECK (qty > 0),
    unit_price_toman    BIGINT NOT NULL CHECK (unit_price_toman >= 0),
    unit_cost_wac_toman BIGINT NOT NULL DEFAULT 0 CHECK (unit_cost_wac_toman >= 0),
    line_total_toman    BIGINT NOT NULL CHECK (line_total_toman >= 0)
);
CREATE INDEX idx_invoice_items_inv ON invoice_items(invoice_id);

-- 13. PAYMENTS (SPLIT CHANNELS PER INVOICE)
CREATE TABLE payments (
    id                  TEXT PRIMARY KEY,
    invoice_id          TEXT NOT NULL REFERENCES invoices(id),
    channel             TEXT NOT NULL CHECK (channel IN ('CASH', 'POS_CARD', 'BANK_TRANSFER', 'WALLET_DEDUCT', 'CREDIT_DEBT')),
    amount_toman        BIGINT NOT NULL CHECK (amount_toman > 0),
    is_reversal         INTEGER NOT NULL DEFAULT 0, -- 1 when created by invoice void
    created_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_payments_inv ON payments(invoice_id);

-- 14. WALLET LEDGER (APPEND-ONLY MEMBER BALANCE & DEBT)
CREATE TABLE wallet_ledger (
    id                      TEXT PRIMARY KEY,
    member_id               TEXT NOT NULL REFERENCES members(id),
    entry_type              TEXT NOT NULL CHECK (entry_type IN ('TOPUP', 'BONUS', 'PAYMENT', 'CREDIT_DEBT', 'REFUND')),
    signed_amount_toman     BIGINT NOT NULL, -- positive increases balance, negative decreases/adds debt
    resulting_balance_toman BIGINT NOT NULL,
    reference_invoice_id    TEXT REFERENCES invoices(id),
    note                    TEXT NOT NULL DEFAULT '',
    staff_id                TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms           BIGINT NOT NULL
);
CREATE INDEX idx_wallet_member ON wallet_ledger(member_id, created_at_ms);

-- 15. EXPENSES
CREATE TABLE expenses (
    id                  TEXT PRIMARY KEY,
    shift_id            TEXT NOT NULL REFERENCES shifts(id),
    title               TEXT NOT NULL,
    category            TEXT NOT NULL CHECK (category IN ('RENT_UTILITIES', 'SUPPLIES_RESTOCK', 'EQUIPMENT_MAINTENANCE', 'COACH_PAYOUT', 'STAFF_SALARY', 'OTHER')),
    amount_toman        BIGINT NOT NULL CHECK (amount_toman > 0),
    paid_from           TEXT NOT NULL CHECK (paid_from IN ('CASH_DRAWER', 'BANK_ACCOUNT')),
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL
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
    signed_amount_toman BIGINT NOT NULL, -- + for cash in, - for cash out
    reference_type      TEXT NOT NULL,   -- 'SHIFT', 'INVOICE', 'EXPENSE'
    reference_id        TEXT NOT NULL,
    note                TEXT NOT NULL DEFAULT '',
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    created_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_cash_ledger_shift ON cash_ledger(shift_id, created_at_ms);

-- 17. AUDIT LOGS (TAMPER-EVIDENT SHA-256 HASH CHAIN)
CREATE TABLE audit_logs (
    id                  TEXT PRIMARY KEY,
    sequence_number     BIGINT NOT NULL UNIQUE,
    timestamp_ms        BIGINT NOT NULL,
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    staff_name          TEXT NOT NULL,
    action_type         TEXT NOT NULL,
    severity            TEXT NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    entity_type         TEXT NOT NULL,
    entity_id           TEXT NOT NULL,
    description         TEXT NOT NULL,
    metadata_json       TEXT NOT NULL,
    previous_hash       TEXT NOT NULL, -- 64 zeros for seq 1
    current_hash        TEXT NOT NULL
);

-- 18. IDEMPOTENCY KEYS
CREATE TABLE idempotency_keys (
    idempotency_key     TEXT PRIMARY KEY,
    staff_id            TEXT NOT NULL REFERENCES staff_users(id),
    endpoint            TEXT NOT NULL,
    request_hash        TEXT NOT NULL,
    response_status     INTEGER NOT NULL,
    response_body       TEXT NOT NULL,
    created_at_ms       BIGINT NOT NULL
);
CREATE INDEX idx_idempotency_created ON idempotency_keys(created_at_ms);
```

---

## 3. Core Business Invariants & Exact Math

### 3.1 Subscription Validity & Freeze Math
1. **Purchase / Renewal (`POST /api/v1/subscriptions`):**
   - `startsAtMs`: defaults to `nowMs` (or `max(nowMs, existingActiveSub.effectiveEndsAtMs)` when renewing early).
   - `originalEndsAtMs = startsAtMs + plan.durationDays * 86_400_000L`.
   - `effectiveEndsAtMs = originalEndsAtMs`.
   - `totalSessions = plan.includedSessions` (`null` if `UNLIMITED_TIME`), `remainingSessions = plan.includedSessions`.
2. **Freeze (`POST /api/v1/subscriptions/{id}/freeze`):**
   - Allowed only when `subscription.status == ACTIVE` and `requestedDays <= (maxFreezeDays - usedFreezeDays)`.
   - Creates `subscription_freezes` row (`status = ACTIVE`, `freezeStartMs = nowMs`, `scheduledEndMs = nowMs + requestedDays * 86_400_000L`) and updates `subscription.status = FROZEN`.
3. **Resume (`POST /api/v1/subscriptions/{id}/unfreeze` or auto-resume on scheduled end):**
   - `actualElapsedDays = max(1, ceil((nowMs - freeze.freezeStartMs) / 86_400_000.0).toInt())` clamped to `remainingFreezeQuota = maxFreezeDays - usedFreezeDays`.
   - `freeze.actualResumedMs = nowMs`, `freeze.daysCredited = actualElapsedDays`, `freeze.status = COMPLETED`.
   - `subscription.usedFreezeDays += actualElapsedDays`.
   - `subscription.effectiveEndsAtMs += actualElapsedDays * 86_400_000L`.
   - `subscription.status = if (remainingSessions == 0) DEPLETED else if (nowMs > effectiveEndsAtMs) EXPIRED else ACTIVE`.
4. **Check-In Validation & Idempotent Session Deduction (`POST /api/v1/check-ins`):**
   - Reject (`409`) if `member.isActive == false`, `subscription.status == FROZEN` (`SUBSCRIPTION_FROZEN`), `nowMs > subscription.effectiveEndsAtMs` (`SUBSCRIPTION_EXPIRED` — also lazily updates status to `EXPIRED`), or `remainingSessions != null && remainingSessions <= 0` (`NO_SESSIONS_REMAINING`).
   - Reject (`409`) if member already has an open `CHECKED_IN` row (`ALREADY_CHECKED_IN`).
   - If `lockerId != null`: require `locker.status == AVAILABLE` (with row lock); set `locker.status = OCCUPIED`, `locker.currentCheckInId = checkIn.id`.
   - If `subscription.planType == SESSION_PACK` (or `remainingSessions != null`): atomically decrement `remaining_sessions = remaining_sessions - 1`, set `check_ins.session_deducted = 1`, and if new `remaining_sessions == 0`, set `subscription.status = DEPLETED`.
   - Protected by `idempotency_keys` (`Idempotency-Key` header) + `check_ins.idempotency_key` `UNIQUE` constraint: network retries never deduct two sessions.

### 3.2 Weighted Average Cost (WAC) & Stock Invariants
- **Stock Intake (`PURCHASE_IN`):**
  ```kotlin
  val qCurr = product.stockQty.toLong()
  val totalQty = qCurr + qtyAdded
  // Integer rounding half-up via BigDecimal or Long arithmetic:
  val numerator = (qCurr * product.wacCostToman) + (qtyAdded.toLong() * unitPurchaseCostToman)
  val newWac = (numerator + totalQty / 2) / totalQty
  ```
- **POS Sale (`SALE_OUT`):**
  - **Strict Stock Guard:** Requires `product.stockQty >= requestedQty` inside the DB transaction; fails with `409 INSUFFICIENT_STOCK` (eliminates legacy `Math.max(0, ...)` silent negative clamping).
  - Captures `unit_cost_wac_toman = product.wacCostToman` on `invoice_items` and `inventory_movements`.
- **Void / Refund (`VOID_RETURN`):**
  - Atomically restores `product.stockQty += item.qty` and writes `inventory_movements` (`movement_type = 'VOID_RETURN'`, `qty_delta = +item.qty`, `unit_cost_toman = item.unitCostWacToman`, `resulting_wac = product.wacCostToman`).

### 3.3 Invoice Balancing, Wallet Debt & `CashLedger` Invariants
1. **Invoice Payment Equation (Server-Enforced):**
   ```kotlin
   require(totalPayableToman == subtotalToman - discountToman)
   require(payments.sumOf { it.amountToman } == totalPayableToman)
   ```
2. **Wallet & Debt Limit Check:**
   ```kotlin
   val walletOut = payments.filter { it.channel == WALLET_DEDUCT }.sumOf { it.amountToman }
   val debtAdded = payments.filter { it.channel == CREDIT_DEBT }.sumOf { it.amountToman }
   if (walletOut > 0) require(member != null && member.walletBalanceToman >= walletOut)
   if (debtAdded > 0) {
       require(member != null)
       val projected = member.walletBalanceToman - walletOut - debtAdded
       require(projected >= -member.creditDebtLimitToman)
   }
   ```
3. **Append-Only `CashLedger` Drawer Balance:**
   - Every `OPENING_FLOAT` (`+`), `CASH` payment on subscription/POS/wallet top-up (`+`), `CASH_DRAWER` expense (`-`), and cash `VOID_CASH_REFUND_OUT` (`-`) inserts an immutable row into `cash_ledger`.
   - `expectedCashInDrawerToman = SELECT COALESCE(SUM(signed_amount_toman), 0) FROM cash_ledger WHERE shift_id = :shiftId`.
   - At shift close: `discrepancyToman = actualCountedCashToman - expectedCashInDrawerToman`.
4. **Atomic Invoice Void (`POST /api/v1/invoices/{id}/void`):**
   - Only `OWNER`/`MANAGER` role, and only when `invoice.status == 'PAID'`.
   - Single DB transaction:
     1. Update `invoices` -> `status = 'VOIDED'`, `void_reason`, `voided_by_staff_id`, `voided_at_ms`.
     2. For each `PRODUCT` item: increment `products.stock_qty`, insert `VOID_RETURN` in `inventory_movements`.
     3. For each `PLAN` item: if linked `subscriptions` has zero `check_ins`, mark `subscriptions.status = 'CANCELED'` (if `check_ins` exist, block void with `409 SUBSCRIPTION_ALREADY_USED` unless overridden).
     4. For `CASH` payment: insert negative `VOID_CASH_REFUND_OUT` into `cash_ledger` on the **currently open shift** (never mutating closed shifts).
     5. For `WALLET_DEDUCT` / `CREDIT_DEBT`: insert reversing `REFUND` into `wallet_ledger` and restore `members.wallet_balance_toman`.
     6. Insert reversing `payments` rows (`is_reversal = 1`) and `INVOICE_VOIDED` in `audit_logs`.

### 3.4 Tamper-Evident SHA-256 Audit Chain Canonicalization
- Serialized strictly inside DB transaction using a monotonic sequence (`sequence_number = MAX(sequence_number) + 1` with table/advisory lock):
  ```text
  canonicalPayload = "$previousHash|$sequenceNumber|$timestampMs|$staffId|$actionType|$entityType|$entityId|$metadataJson"
  currentHash = SHA256_HEX_LOWERCASE(canonicalPayload.toByteArray(Charsets.UTF_8))
  ```
- Genesis (`sequenceNumber = 1`): `previousHash = "0".repeat(64)`.

---

## 4. Legacy-to-Target Mapping & Bug Elimination Summary

| Legacy Concept (`docs/spec/`) | Disposition in Target Spec |
| :--- | :--- |
| `Station`, `GameSession`, `Tariff`, `DongBreakdown` | **Dropped** (replaced by `membership_plans`, `subscriptions`, `subscription_freezes`, `check_ins`, `lockers`). |
| `ControllerAsset`, `ConsoleRental`, `Tournament`, `QrOrder` | **Dropped**. |
| `hardwareRelayEngine`, `lan-bridge.js`, `iranSmsGateway`, Google Drive | **Dropped** (replaced by `AccessControlBridge` & `ReceiptPrinter` no-op stubs + server backup). |
| `BuffetProduct`, `InventoryLog` (WAC) | **Kept & Fixed** (`products`, `inventory_movements` with strict `stock_qty >= qty` check & atomic void stock return). |
| `Customer`, `WalletLedgerEntry`, 5-channel `Invoice` | **Kept & Fixed** (`members`, `wallet_ledger`, `invoices`, `invoice_items`, `payments` with server sum/debt validation & immutable void). |
| `Shift`, `Expense` | **Kept & Fixed** (`shifts`, `expenses`, backed by append-only `cash_ledger` capturing all cash inflows/outflows). |
| `AuditLog` (SHA-256 chain) | **Kept & Hardened** (moved from browser IndexedDB to server DB transaction with monotonic sequence lock). |
| Unenforced `StaffMember` (`pinCode`/`role`) | **Replaced** with Argon2id password/PIN hashes, JWT access+refresh tokens, and route-level RBAC. |
