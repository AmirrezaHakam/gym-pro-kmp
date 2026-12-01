# AGENTS.md — Permanent Repository Rules (`gym-pro-kmp`)

These rules are mandatory across all agent sessions and tasks in this repository.

## 1. Host Environment & Locked Target Lineup
- **Windows host:** Always invoke Gradle with `gradlew.bat` (or `./gradlew` in Git Bash).
- **Locked three-platform client lineup:** **Web (`wasmJs` browser)**, **Android**, and **Desktop (Windows JVM)**.
- **No iOS or macOS targets:** iOS and macOS are permanently dropped. Never add `iosArm64`, `iosSimulatorArm64`, `macos*`, `Darwin`, `UIKit`/`Foundation`, or `iosMain` source sets.

## 2. Strict `commonMain` & Domain Purity
- **Forbidden imports in `:shared:domain` and any `commonMain` source set:** Zero `java.*`, `javax.*`, `android.*`, `UIKit`/`Foundation`, `androidx.room.*`, `org.jetbrains.exposed.*`, or browser DOM imports.
- **Currency representation:** All monetary values MUST be `Long` in Toman (`*Toman`). Never use `Double` or `Float` for currency.
- **Timestamps & Calendar:** All stored and transmitted timestamps MUST be UTC epoch milliseconds (`Long`, `*Ms`). Conversion to/from Shamsi (Jalali) dates in `Asia/Tehran` (UTC+03:30, no DST) happens strictly at UI/report boundaries via pure-Kotlin `JalaliCalendar`.

## 3. `:shared:data` Cache & Transport Split
- **`commonMain`:** Defines the pure-Kotlin `GymLocalCache` interface (`shared/data/src/commonMain/kotlin/com/gympro/data/local/GymLocalCache.kt`), Ktor `HttpClientFactory`, `LiveMetricsSocketClient` (passing `?token=<accessToken>` for browser WebSocket compatibility), and repository implementations.
- **`jvmAndAndroidMain`:** Houses Room KMP (`2.8.1`), `sqlite-bundled`, `GymCacheDatabase`, entities/DAOs, `RoomGymLocalCache`, and Ktor `CIO` (`kspAndroid` + `kspDesktop` only).
- **`wasmJsMain`:** Uses `WebGymLocalCache` (in-memory), browser `localStorage`-backed `WebTokenStore` and `WebAppConfigStore`, and Ktor `ktor-client-js` (`Js.create()`).

## 4. Server Database & Migration Rules
- **SQLite Lock:** `:server` uses SQLite in WAL mode (`PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;`) via Exposed + HikariCP + Flyway.
- **SQLite-valid migrations:** All Flyway migrations (`server/src/main/resources/db/migration/V*.sql`) MUST use valid SQLite DDL—no PostgreSQL-only types (`JSONB`, `SERIAL`, `TIMESTAMPTZ`, `UUID`, etc.) or syntax.

## 5. Assets & Specs
- **Read-only baseline specs:** Never modify `docs/target-spec/01..04` unless explicitly instructed by the user. Platform pivot updates live in `docs/target-spec/05-platform-pivot.md`.
- **No fake binary assets:** Never create placeholder/dummy `.ttf`, `.png`, or other binary asset files.

## 6. Mandatory Verification Before Completion
- Every implementation task MUST run and pass Gradle verification before finishing:
  - `gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDevelopmentWebpack --console=plain`
  - Plus `:composeApp:compileKotlinWasmJs` / `:shared:domain:compileKotlinWasmJs` when isolating Web compilation issues.
