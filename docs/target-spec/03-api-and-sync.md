# 03 — REST API, Real-Time WebSocket & RBAC Contract

All endpoints are served under `/api/v1` over HTTPS. All timestamps are UTC epoch-ms (`Long`), all monetary amounts are integer Toman (`Long`), and all responses share a consistent error envelope.

---

## 1. Common Headers & Error Envelope

### Request Headers
- `Authorization: Bearer <accessToken>` — required on all routes except `/api/v1/auth/login` and `/api/v1/auth/refresh` and `/health`.
- `Idempotency-Key: <UUIDv4>` — **required** on all `POST`, `PUT`, `PATCH`, `DELETE` mutations (except `/auth/*`). Missing header returns `400 IDEMPOTENCY_KEY_REQUIRED`.

### Standard Error Envelope
```json
{
  "error": {
    "code": "SUBSCRIPTION_EXPIRED",
    "messageFa": "اعتبار اشتراک عضو به پایان رسیده است.",
    "details": {
      "subscriptionId": "sub_123",
      "effectiveEndsAtMs": 1764400000000
    }
  }
}
```

### Standard HTTP Status Codes
- `200 OK` / `201 Created` — success
- `400 Bad Request` — validation or missing `Idempotency-Key`
- `401 Unauthorized` — missing/expired/invalid JWT
- `403 Forbidden` — role lacks permission (`RBAC_DENIED`)
- `404 Not Found` — resource missing
- `409 Conflict` — business rule conflict (`INSUFFICIENT_STOCK`, `SUBSCRIPTION_FROZEN`, `SUBSCRIPTION_EXPIRED`, `NO_SESSIONS_REMAINING`, `LOCKER_OCCUPIED`, `ALREADY_CHECKED_IN`, `SHIFT_ALREADY_OPEN`, `DEBT_LIMIT_EXCEEDED`, `SUBSCRIPTION_ALREADY_USED`)
- `422 Unprocessable Entity` — `IDEMPOTENCY_KEY_REUSED` or payment sum mismatch
- `429 Too Many Requests` — login/PIN brute-force lockout

---

## 2. REST Endpoints Inventory

### 2.1 Auth & Staff

| Method & Path | Roles | Request JSON | Response JSON (`200`/`201`) |
| :--- | :--- | :--- | :--- |
| `POST /api/v1/auth/login` | Public | `{ "identifier": string, "password": string, "deviceId": string, "deviceName": string }` | `{ "accessToken": string, "refreshToken": string, "expiresAtMs": long, "staff": StaffSummaryDto }` |
| `POST /api/v1/auth/refresh` | Public | `{ "refreshToken": string, "deviceId": string }` | `{ "accessToken": string, "refreshToken": string, "expiresAtMs": long }` |
| `POST /api/v1/auth/pin-switch` | `MANAGER`, `RECEPTIONIST` | `{ "targetStaffId": string, "pin": string, "deviceId": string }` | `{ "accessToken": string, "refreshToken": string, "expiresAtMs": long, "staff": StaffSummaryDto }` |
| `POST /api/v1/auth/logout` | Authenticated | `{ "refreshToken": string }` | `{ "revoked": true }` |
| `GET /api/v1/staff` | `OWNER`, `MANAGER`, `RECEPTIONIST` (limited fields for switch list) | Query: `?activeOnly=true` | `{ "items": [{ "id", "fullName", "role", "allowPinSwitch", "isActive" }] }` |
| `POST /api/v1/staff` | `OWNER` | `{ "fullName", "username", "mobile", "role", "password", "pin"?, "allowPinSwitch": boolean }` | `StaffSummaryDto` (`201`) |
| `PATCH /api/v1/staff/{id}` | `OWNER` | `{ "role"?, "isActive"?, "pin"?, "password"?, "allowPinSwitch"? }` | `StaffSummaryDto` |

### 2.2 Members & Wallets

| Method & Path | Roles | Request / Query | Response JSON |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/members` | All Auth | `?q=&status=ACTIVE\|ALL&hasDebt=true\|false&page=1&pageSize=25` | `PagedResponse<MemberSummaryDto>` (includes active subscription summary & wallet balance) |
| `GET /api/v1/members/{id}` | All Auth | — | `MemberDetailDto` (profile, active & past subscriptions, recent check-ins, wallet balance) |
| `POST /api/v1/members` | All Auth | `{ "fullName", "mobile", "nationalCode"?, "emergencyContactName"?, "emergencyContactPhone"?, "notes"?, "creditDebtLimitToman": long }` | `MemberDetailDto` (`201`) |
| `PATCH /api/v1/members/{id}` | All Auth (Note: changing `creditDebtLimitToman` or `isActive` requires `OWNER`/`MANAGER`) | Partial member fields | `MemberDetailDto` |
| `GET /api/v1/members/{id}/wallet-ledger` | All Auth | `?page=1&pageSize=30` | `PagedResponse<WalletLedgerDto>` |
| `POST /api/v1/members/{id}/wallet-topup` | All Auth (requires open shift for `CASH`) | `{ "amountToman": long, "bonusToman": long, "paymentChannel": "CASH"\|"POS_CARD"\|"BANK_TRANSFER", "note"?: string }` | `{ "invoice": InvoiceDto, "newBalanceToman": long }` (`201`) |

> **Note on `bonusToman`:** Only `OWNER`/`MANAGER` may set `bonusToman > 0`; `RECEPTIONIST` sending `bonusToman > 0` receives `403 RBAC_DENIED`.

### 2.3 Membership Plans & Subscriptions

| Method & Path | Roles | Request / Query | Response JSON |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/plans` | All Auth | `?activeOnly=true` | `{ "items": [PlanDto] }` |
| `POST /api/v1/plans` | `OWNER`, `MANAGER` | `{ "title", "planType", "durationDays", "includedSessions"?, "maxFreezeDays", "priceToman", "sortOrder" }` | `PlanDto` (`201`) |
| `PATCH /api/v1/plans/{id}` | `OWNER`, `MANAGER` | Partial plan fields | `PlanDto` |
| `POST /api/v1/subscriptions` | All Auth (requires open shift) | `{ "memberId", "planId", "startsAtMs"?, "discountToman": long, "payments": [PaymentSplitDto] }` | `{ "subscription": SubscriptionDto, "invoice": InvoiceDto }` (`201`) |
| `POST /api/v1/subscriptions/{id}/freeze` | All Auth | `{ "days": int, "reason": string }` | `SubscriptionDto` (with active freeze record) |
| `POST /api/v1/subscriptions/{id}/unfreeze` | All Auth | `{}` | `SubscriptionDto` (with updated `effectiveEndsAtMs` & `usedFreezeDays`) |
| `GET /api/v1/subscriptions/expiring` | All Auth | `?withinDays=7` | `{ "items": [SubscriptionExpiryDto] }` |

### 2.4 Check-In & Lockers

| Method & Path | Roles | Request / Query | Response JSON |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/check-ins/active` | All Auth | — | `{ "items": [ActiveCheckInDto] }` (includes member name, locker number, checked-in time, remaining sessions) |
| `POST /api/v1/check-ins` | All Auth (requires open shift) | `{ "memberId": string, "subscriptionId"?: string, "lockerId"?: string, "notes"?: string }` | `CheckInResultDto` (`201`) — deducts 1 session if `SESSION_PACK`, assigns locker if provided |
| `POST /api/v1/check-ins/{id}/checkout` | All Auth | `{}` | `CheckInResultDto` — sets `CHECKED_OUT`, releases locker back to `AVAILABLE` |
| `POST /api/v1/check-ins/{id}/void` | `OWNER`, `MANAGER` | `{ "reason": string }` | `CheckInResultDto` — restores 1 deducted session & releases locker |
| `GET /api/v1/lockers` | All Auth | `?zone=` | `{ "items": [LockerDto] }` |
| `POST /api/v1/lockers` | `OWNER`, `MANAGER` | `{ "lockerNumber": string, "zone": string }` | `LockerDto` (`201`) |
| `PATCH /api/v1/lockers/{id}` | `OWNER`, `MANAGER` (`RECEPTIONIST` may only release an orphaned locker? No — only `OWNER`/`MANAGER` can toggle `OUT_OF_SERVICE`) | `{ "status": "AVAILABLE"\|"OUT_OF_SERVICE" }` | `LockerDto` |

### 2.5 Supplement & Buffet POS + Inventory (WAC)

| Method & Path | Roles | Request / Query | Response JSON |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/products` | All Auth | `?category=&lowStockOnly=false&activeOnly=true` | `{ "items": [ProductDto] }` *(Note: `wacCostToman` & `lastCostToman` omitted or masked for `RECEPTIONIST` if cost-privacy enabled, visible to `OWNER`/`MANAGER`)* |
| `POST /api/v1/products` | `OWNER`, `MANAGER` | `{ "sku", "name", "category", "salePriceToman", "initialStockQty", "initialUnitCostToman", "minStockAlert" }` | `ProductDto` (`201`) |
| `PATCH /api/v1/products/{id}` | `OWNER`, `MANAGER` | `{ "name"?, "category"?, "salePriceToman"?, "minStockAlert"?, "isActive"? }` | `ProductDto` |
| `POST /api/v1/products/{id}/stock-in` | `OWNER`, `MANAGER` | `{ "qtyAdded": int, "unitPurchaseCostToman": long, "note"?: string }` | `ProductDto` |
| `POST /api/v1/products/{id}/adjust` | `OWNER`, `MANAGER` | `{ "qtyDelta": int, "movementType": "ADJUSTMENT"\|"WASTE", "note": string }` | `ProductDto` |
| `GET /api/v1/inventory-movements` | `OWNER`, `MANAGER` | `?productId=&page=1&pageSize=30` | `PagedResponse<InventoryMovementDto>` |
| `POST /api/v1/pos/checkout` | All Auth (requires open shift) | `{ "memberId"?: string, "items": [{ "productId": string, "qty": int }], "discountToman": long, "payments": [PaymentSplitDto] }` | `InvoiceDto` (`201`) |

### 2.6 Invoices, Shifts, Expenses, CashLedger & Audit

| Method & Path | Roles | Request / Query | Response JSON |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/invoices` | All Auth | `?shiftId=&memberId=&status=&page=1&pageSize=25` | `PagedResponse<InvoiceDto>` |
| `POST /api/v1/invoices/{id}/void` | `OWNER`, `MANAGER` | `{ "reason": string }` | `InvoiceDto` (status `VOIDED`; atomically restores stock, reverses `cash_ledger`/`wallet_ledger`) |
| `GET /api/v1/shifts/current` | All Auth | — | `ShiftDetailDto` (or `null` if no open shift; includes live `cash_ledger` totals & payment breakdown) |
| `GET /api/v1/shifts` | `OWNER`, `MANAGER` | `?page=1&pageSize=20` | `PagedResponse<ShiftSummaryDto>` |
| `POST /api/v1/shifts/open` | All Auth | `{ "title": string, "openingCashToman": long }` | `ShiftDetailDto` (`201`) — fails `409 SHIFT_ALREADY_OPEN` if one is open |
| `POST /api/v1/shifts/{id}/close` | All Auth | `{ "actualCountedCashToman": long, "notes": string }` | `ShiftDetailDto` — computes `expectedCashToman` from `cash_ledger`, logs `SHIFT_CLOSED`/`SHIFT_DISCREPANCY` |
| `GET /api/v1/shifts/{id}/cash-ledger` | `OWNER`, `MANAGER` (and current shift for `RECEPTIONIST`) | `?page=1&pageSize=50` | `PagedResponse<CashLedgerEntryDto>` |
| `POST /api/v1/expenses` | All Auth (requires open shift; `COACH_PAYOUT` & `STAFF_SALARY` restricted to `OWNER`/`MANAGER`) | `{ "title": string, "category": ExpenseCategory, "amountToman": long, "paidFrom": "CASH_DRAWER"\|"BANK_ACCOUNT" }` | `ExpenseDto` (`201`) — writes `CASH_EXPENSE_OUT` to `cash_ledger` if `CASH_DRAWER` |
| `GET /api/v1/dashboard/summary` | `OWNER`, `MANAGER` | `?fromMs=&toMs=` | `OwnerDashboardDto` (live active check-ins, occupied lockers, today revenue, POS gross profit, shift cash, expiring subs, low stock count) |
| `GET /api/v1/audit-logs` | `OWNER`, `MANAGER` | `?severity=&actionType=&page=1&pageSize=30` | `PagedResponse<AuditLogDto>` |
| `POST /api/v1/audit-logs/verify` | `OWNER` | `{}` | `{ "valid": boolean, "totalRecords": long, "brokenAtSequence": long? }` |
| `GET /api/v1/sync/delta` | All Auth | `?sinceMs=0` | Delta snapshot for Reception Room KMP cache (`members`, `plans`, `subscriptions`, `lockers`, `products`, `activeCheckIns`, `currentShift`) |

---

## 3. Real-Time WebSocket Stream (`/ws/v1/live`)

- **Auth:** `Authorization: Bearer <accessToken>` on WebSocket upgrade handshake.
- **Keepalive:** Ktor WebSocket `pingPeriod = 15s`, `timeout = 30s`. Client reconnects with exponential backoff (`1s..30s`) and calls `GET /api/v1/sync/delta?sinceMs=...` after reconnect to close any missed gap.
- **Server-to-Client Events (JSON Envelope):**
  ```json
  {
    "eventId": "evt_uuid",
    "type": "LIVE_METRICS_SNAPSHOT",
    "timestampMs": 1764490000000,
    "payload": { ... }
  }
  ```

| Event `type` | Trigger | Target Consumers | Payload Schema |
| :--- | :--- | :--- | :--- |
| `LIVE_METRICS_SNAPSHOT` | On connect + after any shift/check-in/sale mutation | Owner Mobile & Reception | `{ "activeCheckInsCount": int, "occupiedLockersCount": int, "totalLockersCount": int, "openShiftId": string?, "liveShiftCashToman": long, "liveShiftRevenueToman": long, "lowStockCount": int }` |
| `CHECKIN_UPDATED` | Check-in, checkout, or check-in void | Reception & Owner | `{ "action": "IN"\|"OUT"\|"VOID", "checkIn": ActiveCheckInDto, "lockerId": string? }` |
| `INVOICE_CREATED` | Plan purchase, POS sale, or wallet top-up | Owner & Reception | `{ "invoiceId": string, "invoiceNumber": string, "invoiceType": string, "totalPayableToman": long, "memberName": string? }` |
| `INVOICE_VOIDED` | Invoice voided | Owner & Reception | `{ "invoiceId": string, "invoiceNumber": string, "voidedBy": string }` |
| `SHIFT_EVENT` | Shift opened, closed, or expense added | Owner & Reception | `{ "action": "OPENED"\|"CLOSED"\|"EXPENSE", "shiftId": string, "discrepancyToman": long? }` |
| `ALERT_RAISED` | Low stock threshold crossed or shift cash discrepancy > `50,000` Toman | Owner Mobile | `{ "severity": "WARNING"\|"CRITICAL", "code": string, "messageFa": string }` |

---

## 4. RBAC Permission Matrix (`OWNER` vs `MANAGER` vs `RECEPTIONIST`)

| Capability / Endpoint Group | `OWNER` | `MANAGER` | `RECEPTIONIST` |
| :--- | :---: | :---: | :---: |
| Create/Edit Staff, Reset Passwords, Trigger/Download DB Backup | ✅ | ❌ | ❌ |
| Verify SHA-256 Audit Chain (`POST /audit-logs/verify`) | ✅ | ❌ | ❌ |
| View Audit Logs (`GET /audit-logs`) | ✅ | ✅ | ❌ |
| View Owner Live Dashboard & Multi-Day Financial Analytics | ✅ | ✅ | ❌ |
| View Past Closed Shifts & Cash Ledger History | ✅ | ✅ | ❌ *(Current open shift only)* |
| Create/Edit Membership Plans & Product Catalog / Prices | ✅ | ✅ | ❌ |
| Stock Intake (WAC) & Manual Inventory Adjustments / Waste | ✅ | ✅ | ❌ |
| Void Invoices & Void Check-Ins | ✅ | ✅ | ❌ |
| Approve Credit/Debt Limit, Bonus Top-Up, Disable Member | ✅ | ✅ | ❌ |
| Record `COACH_PAYOUT` / `STAFF_SALARY` Expenses | ✅ | ✅ | ❌ |
| Record `SUPPLIES_RESTOCK` / `EQUIPMENT_MAINTENANCE` / `OTHER` Expenses | ✅ | ✅ | ✅ |
| Open & Close Own/Active Shift + Count Cash Drawer | ✅ | ✅ | ✅ |
| Register New Member & Edit Contact Info / Notes | ✅ | ✅ | ✅ |
| Sell Subscription Plan, POS Checkout, Wallet Top-Up (no bonus) | ✅ | ✅ | ✅ |
| Check-In, Assign/Release Locker, Check-Out, Freeze/Unfreeze Sub | ✅ | ✅ | ✅ |
| PIN Quick-Switch on Shared Reception Device | ❌ *(Full login)* | ✅ | ✅ |
