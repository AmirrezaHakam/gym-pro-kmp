# 01 — Target KMP Architecture, Security & Offline Strategy

This specification defines the clean-room architecture for the **Fitness & Bodybuilding Gym Admin Panel** built with Kotlin Multiplatform (KMP), Compose Multiplatform (CMP), and Ktor Server, replacing the client-only legacy PWA documented in `docs/spec/`.

---

## 1. Gradle Module Dependency Graph & Boundaries

```text
                +--------------------+
                |    :composeApp     |  (Android, iOS, Windows JVM Desktop)
                |  Compose UI + VM   |
                +---------+----------+
                          |
            +-------------+-------------+
            |                           |
            v                           v
   +-----------------+         +-----------------+
   |  :shared:data   |         | :shared:domain  |
   | Room KMP + Ktor |-------->| Pure Kotlin     |
   | Client + Sync   |         | Models/UseCases |
   +-----------------+         +--------+--------+
                                        ^
                                        |
                               +--------+--------+
                               |     :server     |  (JVM: Ktor 3.6 + Exposed
                               | REST + WS + DB  |   SQLite/PostgreSQL + JWT)
                               +-----------------+
```

### Module Responsibilities & Strict Dependency Rules

1. **`:shared:domain` (Pure Kotlin Multiplatform — `commonMain` only)**
   - **Allowed dependencies:** `kotlin-stdlib`, `kotlinx-coroutines-core`, `kotlinx-datetime`, `kotlinx-serialization-core` (annotations only, or pure DTOs).
   - **Forbidden:** Any `java.*`, `javax.*`, `android.*`, `UIKit`/`Foundation`, `io.ktor.*`, `androidx.room.*`, or `org.jetbrains.exposed.*` imports.
   - **Contents:**
     - Domain entities and value objects (all monetary amounts as `Long` Toman; all timestamps as UTC `Long` epoch-ms).
     - Pure-Kotlin **Shamsi (Jalali)** calendar converter (`JalaliCalendar.toJalali(epochMs, timeZoneOffsetMinutes = 210)` and `toEpochMs(...)` for `Asia/Tehran` UTC+03:30 without DST or `java.time`).
     - Business calculators & validators: `SubscriptionValidityCalculator`, `FreezeQuotaCalculator`, `WacInventoryCalculator`, `CashDrawerReconciler`, `AuditHashPayloadBuilder`, `RbacPolicy`.
     - Repository interfaces (`MemberRepository`, `SubscriptionRepository`, `CheckInRepository`, `PosRepository`, `ShiftRepository`, `AuditRepository`, `AuthRepository`).
     - Hardware v2 extension interfaces with v1 no-op stubs:
       ```kotlin
       interface ReceiptPrinter {
           suspend fun printInvoice(receipt: PrintableReceipt): Result<Unit>
           suspend fun isConnected(): Boolean
       }

       interface AccessControlBridge {
           suspend fun unlockTurnstile(memberId: String, checkInId: String): Result<Unit>
           suspend fun releaseLockerLock(lockerCode: String): Result<Unit>
       }
       ```
       V1 ships `NoOpReceiptPrinter` and `NoOpAccessControlBridge` bound via Koin in `:composeApp`.

2. **`:shared:data` (KMP Targets: `androidTarget`, `iosArm64`/`iosSimulatorArm64`, `jvm("desktop")`)**
   - **Contents:**
     - `Ktor HttpClient` (`CIO` on JVM/Android, `Darwin` on iOS) with JSON `ContentNegotiation`, `Auth` bearer + auto-refresh plugin, `WebSockets`, and `Idempotency-Key` header injection.
     - `Room KMP` local cache database (`GymCacheDatabase`) + `PendingMutationEntity` outbox for Reception offline resilience.
     - Repository implementations combining remote Ktor API calls, WebSocket live event updates, and Room KMP cache reads/outbox writes.

3. **`:server` (JVM Target — Ktor 3.6 Server)**
   - **Contents:**
     - Ktor 3.6 Netty/CIO server (`Routing`, `Authentication` JWT, `WebSockets`, `StatusPages`, `CallLogging`, `CORS`, `Compression`).
     - Exposed ORM + HikariCP connection pool supporting **SQLite** (single-branch local/VPS) or **PostgreSQL** (multi-device/cloud deployment) via config flag.
     - Flyway database migrations (`db/migration/V1__init.sql`, etc.).
     - Server-side authoritative transaction services (subscription activation/freeze, check-in/locker allocation, WAC stock/POS checkout, invoice voiding, shift close, SHA-256 audit hash chaining, idempotency deduplication).
     - Hardware/Backup scheduler (daily encrypted/compressed DB dump).

4. **`:composeApp` (Compose Multiplatform 1.12.x — Android, iOS, Windows JVM)**
   - **Contents:**
     - Adaptive Material 3 RTL (`LayoutDirection.Rtl`) UI with bundled `Vazirmatn` font (`composeResources/font/`).
     - `WindowWidthSizeClass` responsive shell (`Compact` for Phone, `Expanded` for Windows Desktop & Tablet).
     - ViewModels / state holders injected via Koin (`koin-compose-viewmodel`).
     - Platform entrypoints (`androidMain`, `iosMain`, `desktopMain` with Windows `.msi`/`.exe` packaging via Compose Desktop).

---

## 2. Recommended Version Catalog (`gradle/libs.versions.toml`)

```toml
[versions]
kotlin = "2.3.10"
compose-multiplatform = "1.12.0"
agp = "8.9.1"
ktor = "3.6.0"
coroutines = "1.10.2"
serialization = "1.9.0"
kotlinx-datetime = "0.7.1"
koin = "4.1.0"
room = "2.8.1"
sqlite-bundled = "2.6.0"
ksp = "2.3.10-1.0.31"
exposed = "1.0.0"
flyway = "11.3.0"
hikaricp = "6.2.1"
postgres-jdbc = "42.7.5"
sqlite-jdbc = "3.49.1.0"
argon2 = "2.11" # de.mkammerer:argon2-jvm (server-only)
logback = "1.5.16"

[libraries]
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }
kotlinx-datetime = { module = "org.jetbrains.kotlinx:kotlinx-datetime", version.ref = "kotlinx-datetime" }

ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-cio = { module = "io.ktor:ktor-client-cio", version.ref = "ktor" }
ktor-client-darwin = { module = "io.ktor:ktor-client-darwin", version.ref = "ktor" }
ktor-client-content-negotiation = { module = "io.ktor:ktor-client-content-negotiation", version.ref = "ktor" }
ktor-client-auth = { module = "io.ktor:ktor-client-auth", version.ref = "ktor" }
ktor-client-websockets = { module = "io.ktor:ktor-client-websockets", version.ref = "ktor" }
ktor-serialization-kotlinx-json = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }

ktor-server-core = { module = "io.ktor:ktor-server-core", version.ref = "ktor" }
ktor-server-netty = { module = "io.ktor:ktor-server-netty", version.ref = "ktor" }
ktor-server-auth = { module = "io.ktor:ktor-server-auth", version.ref = "ktor" }
ktor-server-auth-jwt = { module = "io.ktor:ktor-server-auth-jwt", version.ref = "ktor" }
ktor-server-content-negotiation = { module = "io.ktor:ktor-server-content-negotiation", version.ref = "ktor" }
ktor-server-websockets = { module = "io.ktor:ktor-server-websockets", version.ref = "ktor" }
ktor-server-status-pages = { module = "io.ktor:ktor-server-status-pages", version.ref = "ktor" }

room-runtime = { module = "androidx.room:room-runtime", version.ref = "room" }
room-compiler = { module = "androidx.room:room-compiler", version.ref = "room" }
sqlite-bundled = { module = "androidx.sqlite:sqlite-bundled", version.ref = "sqlite-bundled" }

exposed-core = { module = "org.jetbrains.exposed:exposed-core", version.ref = "exposed" }
exposed-jdbc = { module = "org.jetbrains.exposed:exposed-jdbc", version.ref = "exposed" }
hikaricp = { module = "com.zaxxer:HikariCP", version.ref = "hikaricp" }
flyway-core = { module = "org.flywaydb:flyway-core", version.ref = "flyway" }
sqlite-jdbc = { module = "org.xerial:sqlite-jdbc", version.ref = "sqlite-jdbc" }
postgres-jdbc = { module = "org.postgresql:postgresql", version.ref = "postgres-jdbc" }

koin-core = { module = "io.insert-koin:koin-core", version.ref = "koin" }
koin-compose-viewmodel = { module = "io.insert-koin:koin-compose-viewmodel", version.ref = "koin" }
```

---

## 3. Server Deployment & Security Model

### 3.1 Deployment Topology
- **Production:** Single Ktor 3.6 JVM process (`java -jar gym-server.jar`) behind a TLS-terminating reverse proxy (**Caddy** or **Nginx**) providing HTTPS (`443`) and `wss://` WebSocket upgrades.
- **Database Mode:** Configurable via `GYM_DB_URL` env var:
  - **Small/Single-Gym VPS or On-Prem Mini-PC:** SQLite in WAL mode (`PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;`).
  - **Multi-Branch / High-Concurrency Cloud:** PostgreSQL 16+ with HikariCP (`maximumPoolSize = 10`).
- **Automated Daily Backup:**
  - Server background coroutine runs daily at `04:00 Asia/Tehran`:
    - For SQLite: executes `VACUUM INTO '/var/backups/gym/gym-YYYY-MM-DD.db'` (consistent hot snapshot without locking readers).
    - For PostgreSQL: invokes `pg_dump --format=custom` to `/var/backups/gym/`.
  - Compresses with gzip, retains last 30 daily snapshots, and optionally encrypts with AES-256-GCM using `GYM_BACKUP_PASSPHRASE` env var (for downloadable `OWNER`-only backups via `/api/v1/admin/backup`).

### 3.2 Authentication & Quick-Switch Flow
Replaces the legacy unauthenticated `AppSettings.activeOperatorId` model:

1. **Full Login (`POST /api/v1/auth/login`):**
   - Credentials: `username` (or normalized `09xxxxxxxxx` mobile) + `password` (verified via **Argon2id**).
   - Returns short-lived **JWT Access Token** (`15 min`, HS256/EdDSA, claims: `sub = staffId`, `role = OWNER|MANAGER|RECEPTIONIST`, `deviceId`) and opaque **Refresh Token** (`30 days`, stored SHA-256 hashed in `staff_refresh_tokens` with device metadata and rotation on refresh).
2. **Reception Desk PIN Quick-Switch (`POST /api/v1/auth/pin-switch`):**
   - Designed for shared Windows/Tablet reception desks where an authenticated device already holds a valid device/shift session (`Authorization: Bearer <currentAccessToken>`).
   - Receptionist enters a 4–6 digit PIN (`pinHash` verified via Argon2id on server; rate-limited to 5 failed attempts per 5 minutes).
   - Server issues a **new** JWT Access + Refresh Token pair scoped to the newly switched `staff_users` identity and logs `STAFF_SWITCHED` in `audit_logs`.
   - **Security invariant:** PIN quick-switch **cannot** elevate into an `OWNER` account unless `allowPinSwitch = true` is explicitly enabled on that user (disabled for `OWNER` by default; `OWNER` must use full password login on mobile).
3. **Token Storage on Clients:**
   - **Android:** `EncryptedSharedPreferences` / Android Keystore-backed DataStore.
   - **iOS:** iOS Keychain (`SecItemAdd` / `SecItemCopyMatching`).
   - **Windows JVM:** DPAPI-encrypted local file (`Crypt32Util.cryptProtectData`) or OS keyring.

---

## 4. Offline Caching & Idempotency Strategy

| Role / Target | Connectivity Profile | Local Cache Strategy | Offline Write / Sync Behavior |
| :--- | :--- | :--- | :--- |
| **Reception Desk** (Windows JVM / Android Tablet) | Usually LAN/broadband; occasional ISP dropouts | Room KMP mirrors `members`, `membership_plans`, `subscriptions`, `lockers`, `products`, `active_check_ins`, and `active_shift` via initial delta sync (`updatedSinceMs`) + WebSocket events. | **Check-Ins & Offline Queue:** Reads work seamlessly offline from Room KMP. Mutations generate a client UUIDv4 `idempotencyKey` and enqueue in `pending_mutations` if unreachable; UI shows an **"آفلاین — در صف ارسال"** banner and auto-flushes FIFO on reconnect. **Financial rules:** POS wallet deductions, invoice voids, and shift closing require server online confirmation (blocked offline with clear message) to guarantee single-source ledger & stock consistency; check-ins can optionally queue offline with `clientCreatedAtMs` and reconcile on reconnect. |
| **Owner Mobile App** (Android / iOS over Internet) | Remote cellular/Wi-Fi | Room KMP caches latest dashboard KPIs, member summaries, shift history, and audit log pages (stale-while-revalidate). | **Read-mostly + Admin mutations:** Remote mutations (plan edits, expense approvals, staff management) require live network + `Idempotency-Key` and display explicit retry on timeout—no silent blind offline queue for admin config changes. |

### Idempotency Guarantee (`Idempotency-Key` Header)
- Every `POST`, `PUT`, `PATCH`, and `DELETE` mutation requires header `Idempotency-Key: <UUIDv4>`.
- On the server, an `idempotency_keys` table stores `(key, staff_id, endpoint, request_hash, response_status, response_body, created_at_ms)` inside the **exact same database transaction** as the business mutation:
  - Same `key` + same `request_hash` -> immediately returns stored `response_status` and `response_body` (zero duplicate charge, zero double session deduction).
  - Same `key` + different `request_hash` -> returns `422 IDEMPOTENCY_KEY_REUSED`.
  - Records expire/prune after `7 days`.
