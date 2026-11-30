# 04 — Adaptive UI, Navigation & Vertical-Slice Roadmap

This document defines the Compose Multiplatform (`1.12.x`) UI architecture for **Android, iOS, and Windows JVM**, tailored to two primary user personas:
1. **Receptionist** on Windows Desktop / Tablet (`Expanded` width >= `840.dp`).
2. **Gym Owner / Manager** on Android / iOS Phone (`Compact` width < `600.dp`, plus `Medium` `600..839.dp` collapsible rail).

All screens run inside `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl)` using bundled `Vazirmatn` typography and pure-Kotlin Shamsi (Jalali) date/time formatting at the UI boundary.

---

## 1. Adaptive Navigation & Layout Shell

### 1.1 `Compact` Layout (Phone — Owner Monitoring + Quick Reception)
- **Navigation:** Material 3 `NavigationBar` (bottom bar, 5 tabs):
  1. **داشبورد** (Owner Live Dashboard — default start tab for `OWNER`/`MANAGER`; shows live check-ins, lockers, shift cash, today sales, alerts)
  2. **پذیرش** (Quick Check-In & Active Members inside gym — default start tab for `RECEPTIONIST`)
  3. **اعضا** (Members, Subscriptions, Freeze/Renew & Wallet)
  4. **فروشگاه** (Supplement & Buffet POS)
  5. **بیشتر** (Modal sheet / menu -> Lockers, Plans, Inventory, Shifts & Expenses, Audit Log, Settings/Switch Staff)
- **Top App Bar:** Venue name, live WebSocket connection dot (`آنلاین` / `آفلاین — همگام‌سازی خودکار`), active staff badge, and quick search icon.

### 1.2 `Expanded` Layout (Windows Desktop & Tablet — Reception Desk Master-Detail)
- **Navigation:** Persistent RTL `NavigationRail` on the start (right) edge:
  - `پذیرش و کمدها` (Check-In Desk — `F1`)
  - `اعضا و اشتراک‌ها` (Members & Plans — `F2`)
  - `فروشگاه مکمل (POS)` (Supplement POS — `F3`)
  - `شیفت و صندوق` (Shift, Expenses & CashLedger — `F4`)
  - `گزارش مدیریت` (Owner Dashboard & Audit Logs — visible to `OWNER`/`MANAGER` only — `F5`)
  - `تنظیمات و تعرفه` (Plans, Lockers, Staff — `OWNER`/`MANAGER` only — `F6`)
- **Master-Detail Split Panes:** Reception Check-In, Members, and POS use 2-pane split layouts (`60%` list/catalog + `40%` sticky detail/cart/locker drawer) so receptionists complete check-ins and POS sales without modal hopping.
- **Persistent Footer/Header Strip (Desktop):** Active shift status, live drawer cash (`CashLedger` sum), active check-in count, and **"تغییر اپراتور (PIN)"** button.

---

## 2. Screen-by-Screen Inventory, UI States & API Bindings

Every screen handles 4 canonical Compose UI states: `Loading` (shimmer/skeleton), `Empty` (actionable Persian empty state), `OfflineBanner` (non-blocking top banner with pending outbox count), and `Error` (localized `messageFa` snackbar/inline banner with retry).

### 2.1 Auth & PIN Quick-Switch
- **Login Screen:** Identifier (username or `09...` mobile) + password, server URL config (advanced collapsible for on-prem vs cloud), biometric unlock prompt (Android/iOS after first login).
  - **API:** `POST /api/v1/auth/login`
- **PIN Quick-Switch Dialog (Desktop/Tablet):** Staff avatar chips (`GET /api/v1/staff?activeOnly=true`) + 4–6 digit PIN pad.
  - **API:** `POST /api/v1/auth/pin-switch`

### 2.2 Owner Live Dashboard (`OWNER` / `MANAGER` only)
- **Goal:** Real-time remote monitoring of gym occupancy, cash drawer, daily revenue, and alerts.
- **Components:**
  - Live KPI cards: `حاضرین باشگاه` (`activeCheckInsCount`), `کمدهای پر` (`occupiedLockersCount / totalLockersCount`), `موجودی نقد صندوق` (`liveShiftCashToman`), `فروش امروز + سود مکمل` (`liveShiftRevenueToman` & COGS margin).
  - Alert cards: low-stock products, expiring subscriptions (next 7 days), shift cash discrepancy alerts.
  - Live activity feed (latest check-ins & invoices).
- **API & Realtime:** `GET /api/v1/dashboard/summary`, `GET /api/v1/subscriptions/expiring?withinDays=7`, WebSocket `/ws/v1/live` (`LIVE_METRICS_SNAPSHOT`, `CHECKIN_UPDATED`, `INVOICE_CREATED`, `ALERT_RAISED`).

### 2.3 Reception Check-In & Locker Desk
- **Goal:** <3-second member lookup, validation, locker assignment, and check-out.
- **Components:**
  - Instant search bar (auto-focused on desktop; matches name, `09...` mobile, or `GYM-xxxx` code).
  - Validation status card: green (`مجاز — X جلسه باقی‌مانده / تا تاریخ ...`) vs. red/amber warnings (`منقضی شده`, `در حالت فریز`, `اتمام جلسات`, `بدهی معوق`).
  - One-click **Check-In** panel with optional `AVAILABLE` locker grid picker (`M-01..M-xx`).
  - Right/Bottom pane: **Currently Checked-In Members** list with elapsed time, locker badge, `خروج و تحویل کمد` button, and `لغو ورود` (Manager+ void).
- **API:** `GET /api/v1/members?q=`, `GET /api/v1/lockers`, `GET /api/v1/check-ins/active`, `POST /api/v1/check-ins` (with `Idempotency-Key`), `POST /api/v1/check-ins/{id}/checkout`, `POST /api/v1/check-ins/{id}/void`.

### 2.4 Members, Subscriptions & Wallet Screen
- **Goal:** Register members, sell/renew plans, freeze/unfreeze subscriptions, and manage wallet/debt.
- **Components:**
  - Searchable, paginated member list (`ALL`, `ACTIVE`, `EXPIRED`, `DEBTORS` chips).
  - Member Detail Pane: profile header, active subscription card (progress bar for sessions or Shamsi end date, `فریز` / `لغو فریز` / `تمدید` buttons), wallet balance chip (`+ شارژ کیف پول`), `تراکنش‌های کیف پول` tab, `تاریخچه تردد` tab.
  - **Plan Sale / Renewal Sheet:** Plan selector, start date (Shamsi picker), discount input, split-payment component (`نقد`, `کارتخوان`, `کارت‌به‌کارت`, `کیف پول`, `نسیه`).
- **API:** `GET /api/v1/members`, `GET /api/v1/members/{id}`, `POST /api/v1/members`, `PATCH /api/v1/members/{id}`, `POST /api/v1/subscriptions`, `POST /api/v1/subscriptions/{id}/freeze`, `POST /api/v1/subscriptions/{id}/unfreeze`, `POST /api/v1/members/{id}/wallet-topup`, `GET /api/v1/members/{id}/wallet-ledger`.

### 2.5 Supplement & Buffet POS + Inventory Screen
- **Goal:** Fast supplement/drink checkout (walk-in or member wallet) and manager WAC stock intake.
- **Components:**
  - Category filter pills + product grid (stock badge, price; `OWNER`/`MANAGER` also see WAC & margin).
  - Sticky Cart & Checkout Panel: optional member attach (enables `WALLET_DEDUCT` / `CREDIT_DEBT`), discount input, split-payment channels, `ثبت فاکتور`.
  - **Inventory Tab (`OWNER`/`MANAGER`):** Product CRUD, `ورود کالا (WAC)` modal (`qtyAdded`, `unitPurchaseCostToman`), `تعدیل / ضایعات` modal, paginated `inventory_movements` ledger.
  - **Recent Invoices & Void (`OWNER`/`MANAGER`):** Invoice list with `ابطال فاکتور` action requiring reason.
- **API:** `GET /api/v1/products`, `POST /api/v1/pos/checkout`, `POST /api/v1/products`, `PATCH /api/v1/products/{id}`, `POST /api/v1/products/{id}/stock-in`, `POST /api/v1/products/{id}/adjust`, `GET /api/v1/inventory-movements`, `GET /api/v1/invoices`, `POST /api/v1/invoices/{id}/void`.

### 2.6 Shift, CashLedger & Expenses Screen
- **Goal:** Open/close shifts, record expenses, and reconcile physical drawer cash against `CashLedger`.
- **Components:**
  - If no open shift: **"باز کردن شیفت جدید"** card (`title`, `openingCashToman`).
  - Open shift view: `CashLedger` breakdown (`تنخواه اولیه + فروش اشتراک نقدی + بوفه نقدی + شارژ کیف نقدی − هزینه‌های نقدی − عودت ابطال نقدی = نقد مورد انتظار`), payment-channel totals (`POS_CARD`, `BANK_TRANSFER`, `WALLET_DEDUCT`, `CREDIT_DEBT`).
  - Expense entry form + shift expense list.
  - Close shift form: `actualCountedCashToman` input, live `مغایرت صندوق` preview, notes, confirm close.
  - Past Shifts & CashLedger History tabs (`OWNER`/`MANAGER`).
- **API:** `GET /api/v1/shifts/current`, `POST /api/v1/shifts/open`, `POST /api/v1/shifts/{id}/close`, `GET /api/v1/shifts`, `GET /api/v1/shifts/{id}/cash-ledger`, `POST /api/v1/expenses`.

### 2.7 Plans, Lockers, Staff & Audit Settings (`OWNER` / `MANAGER`)
- **Goal:** Configure gym plans, locker inventory, staff accounts, and verify SHA-256 audit integrity.
- **Components:**
  - Tabs: `تعرفه اشتراک‌ها` (Plans CRUD), `کمدها` (Lockers CRUD & maintenance toggle), `کارکنان` (`OWNER` only: create staff, reset PIN/password, toggle active), `لاگ حسابرسی` (filterable audit log + `بررسی زنجیره SHA-256` for `OWNER` + `دانلود بکاپ رمزنگاری‌شده`).
- **API:** `GET/POST/PATCH /api/v1/plans`, `GET/POST/PATCH /api/v1/lockers`, `GET/POST/PATCH /api/v1/staff`, `GET /api/v1/audit-logs`, `POST /api/v1/audit-logs/verify`.

---

## 3. Phased Vertical-Slice Delivery Roadmap

Each slice ships end-to-end across `:shared:domain`, `:server` (Flyway + Exposed + Ktor route + tests), `:shared:data`, and `:composeApp` UI:

| Slice | Scope & Deliverables | Exit / Acceptance Criteria |
| :--- | :--- | :--- |
| **Slice 1: Auth, Members, Subscriptions & Check-In/Lockers** | - Gradle KMP workspace + `:shared:domain` Jalali calendar & calculators<br>- `:server` Flyway `V1` schema, JWT login + refresh + PIN quick-switch + RBAC middleware, `Idempotency-Key` filter<br>- Member CRUD, Membership Plans CRUD, Subscription purchase (split payments + `CashLedger` + `Invoice`), Freeze/Unfreeze math<br>- Fast Check-In + Locker assign/release + Check-In void<br>- Adaptive `NavigationBar` / `NavigationRail` shell in `:composeApp` | - `RECEPTIONIST` blocked (`403`) from plan edits & voids.<br>- Duplicate `POST /check-ins` with same `Idempotency-Key` deducts exactly 1 session.<br>- Check-in on frozen/expired/0-session sub rejected (`409`). |
| **Slice 2: Supplement & Buffet POS + WAC Inventory** | - Product catalog CRUD + Stock-In WAC recalculation (`inventory_movements`)<br>- POS checkout (standalone walk-in or member wallet/credit debt) with strict `stock_qty >= qty` guard<br>- Atomic `POST /invoices/{id}/void` restoring stock, reversing `wallet_ledger` and `cash_ledger`<br>- Room KMP offline read cache + reception `pending_mutations` queue | - Concurrent POS checkout cannot drive `stock_qty < 0`.<br>- Voiding an invoice restores stock and records negative `cash_ledger` / `wallet_ledger` rows without mutating original invoice numbers or historical rows. |
| **Slice 3: Shifts, CashLedger, Owner Live Dashboard & Audit Log** | - Shift open/close + `Expenses` (`CASH_DRAWER` vs `BANK_ACCOUNT`) + full `CashLedger` reconciliation<br>- Tamper-evident SHA-256 `audit_logs` chain + `OWNER` verification endpoint<br>- Ktor WebSocket `/ws/v1/live` stream + Owner Mobile Live Dashboard + Low-Stock/Expiry/Discrepancy alerts<br>- Automated daily SQLite/Postgres backup + `ReceiptPrinter`/`AccessControlBridge` v2 stub wiring | - Cash wallet top-up + cash POS + cash plan sale − cash expense exactly equals `expectedCashInDrawerToman`.<br>- Owner Android/iOS dashboard reflects reception check-in or POS sale within `< 2s` over `/ws/v1/live`. |
