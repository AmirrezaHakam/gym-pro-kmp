# AGENTS.md — Permanent Repository Rules (`gym-pro-kmp`)

These rules are mandatory across all agent sessions and tasks in this repository.

## 1. Host Environment & KMP Target Rules
- **Windows host:** Always invoke Gradle with `gradlew.bat` (or `./gradlew` in Git Bash).
- **No iOS/Xcode tasks on Windows:** Never run iOS or Xcode Gradle tasks (`*Ios*`, `link*Framework*`, `pod*`, etc.).
- **Preserve Apple targets:** Keep `iosArm64()` and `iosSimulatorArm64()` declared in `:shared:domain`, `:shared:data`, and `:composeApp` Gradle build scripts so `commonMain` source set boundaries remain strictly enforced.

## 2. Strict `commonMain` & Domain Purity
- **Forbidden imports in `:shared:domain` and any `commonMain` source set:** Zero `java.*`, `javax.*`, `android.*`, `UIKit`/`Foundation`, `io.ktor.*`, `androidx.room.*`, or `org.jetbrains.exposed.*` imports.
- **Currency representation:** All monetary values MUST be `Long` in Toman (`*Toman`). Never use `Double` or `Float` for currency.
- **Timestamps & Calendar:** All stored and transmitted timestamps MUST be UTC epoch milliseconds (`Long`, `*Ms`). Conversion to/from Shamsi (Jalali) dates in `Asia/Tehran` (UTC+03:30, no DST) happens strictly at UI/report boundaries via pure-Kotlin `JalaliCalendar`.

## 3. Server Database & Migration Rules
- **SQLite Lock:** `:server` uses SQLite in WAL mode (`PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;`) via Exposed + HikariCP + Flyway.
- **SQLite-valid migrations:** All Flyway migrations (`server/src/main/resources/db/migration/V*.sql`) MUST use valid SQLite DDL—no PostgreSQL-only types (`JSONB`, `SERIAL`, `TIMESTAMPTZ`, `UUID`, etc.) or syntax.

## 4. Assets & Specs
- **Read-only specifications:** Never modify any file under `docs/target-spec/` unless explicitly instructed by the user.
- **No fake binary assets:** Never create placeholder/dummy `.ttf`, `.png`, or other binary asset files.

## 5. Mandatory Verification Before Completion
- Every implementation task MUST run and pass Gradle verification before finishing:
  - `gradlew.bat :shared:domain:jvmTest :server:test :composeApp:compileKotlinDesktop`
  - Plus Android/data compilation checks when `:shared:data` or `:composeApp` Android sources are touched (e.g., `gradlew.bat :shared:data:compileDebugKotlinAndroid :composeApp:compileDebugKotlinAndroid`).
