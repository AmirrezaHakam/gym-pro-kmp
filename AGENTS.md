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

## Commands

Use `.\gradlew.bat` in PowerShell and `./gradlew` in Git Bash. These focused checks supplement the mandatory verification in section 6.

| Check | PowerShell command |
| --- | --- |
| Pre-commit | `.\gradlew.bat :shared:domain:lintDebug :shared:domain:jvmTest` |
| Android app lint | `.\gradlew.bat :composeApp:lintDebug` |
| Kotlin typecheck | `.\gradlew.bat :composeApp:compileDebugKotlinAndroid :composeApp:compileKotlinDesktop :composeApp:compileKotlinWasmJs :server:compileKotlin` |
| JVM tests | `.\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test` |
| Android unit tests | `.\gradlew.bat testDebugUnitTest` |
| Build (CI) | `.\gradlew.bat :server:buildFatJar :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDistribution` |

- Run the narrowest relevant check while iterating, then all applicable checks before declaring done.
- If a command is not configured yet, say so explicitly; never invent a passing result.

## Workflow

1. Before non-trivial work, copy `SPECS/000-template.md` to the next `SPECS/NNN-<slug>.md` and fill it in. That file is the active spec for the task.
2. If the task touches more than 3 files, present a short plan (files, changes, verification) and wait for approval before editing.
3. Read the relevant code first. Keep changes minimal and limited to the active spec's **Files Allowed to Edit**.
4. Implement in small vertical slices. Add happy-path, edge/invalid-input, and offline/error-state tests.
5. Review your diff adversarially for bugs, security issues, and portability, especially Windows paths and line endings.

## Boundaries

- Audit state mutations, concurrency/coroutine scopes, and offline persistence changes before merging; never alter signing configs or release keys.

- **Never weaken, skip, or delete existing tests.** Do not disable, loosen, or mark expected-fail any existing test, snapshot, assertion, or coverage threshold to make a change pass. Fix the code or add tests.
- **Ask before protected edits.** Never modify `.env*`, lockfiles (`package-lock.json`, `pnpm-lock.yaml`, `yarn.lock`, `gradle.lockfile`), `.github/`, or `.githooks/` without explicit human approval. If blocked, stop and ask; never bypass hooks or deny rules.
- **Plan large changes first.** Never edit more than 3 files without first presenting a short plan and receiving approval.
- **Respect spec scope.** Do not edit files outside **Files Allowed to Edit** in the active spec. If scope must grow, update the spec and get approval first.
- **No silent failures.** Do not add bare `except`, `except: pass`, swallowed errors, or empty `catch {}` blocks. Handle, log with context, or re-raise. Never hide failures with fake fallback data.
- **No drive-by changes.** Do not refactor unrelated code, reformat untouched files, or add dependencies without approval.
- **No secrets or bypasses.** Never commit credentials, disable checks, or use `--no-verify` to get past a failure.

## Review Focus

Lifecycle leaks, thread safety, and release-readiness diffs.

## Done-When Checklist

- [ ] The active file in `SPECS/` is complete and its acceptance tests are satisfied.
- [ ] The diff is scoped strictly to the active file in `SPECS/`: only its **Files Allowed to Edit** changed, with no unrelated edits.
- [ ] Lint, typecheck, and tests were run and all exited with code `0`; build also exits `0` when the repo defines one.
- [ ] New and changed behavior is covered for happy path, edge/invalid input, and offline/error state.
- [ ] No existing test was weakened, skipped, or deleted.
- [ ] No silent `except: pass`, empty `catch {}`, or swallowed error was introduced.
- [ ] Protected paths were untouched unless explicit approval is recorded in the task or spec.
- [ ] Final diff was self-reviewed; risks and anything not verified are stated plainly.

## Living Rules (Append When a Mistake Repeats)

When the same mistake repeats, prevent it at the most durable layer:

1. Prefer a deterministic fix first: add a linter rule, a type constraint, or a regression test.
2. Otherwise, add one imperative bullet below with the exact reason the mistake happened.

<!-- Example: Always normalize Windows backslashes before matching file paths. -->

## Tool Routing

- **Context7 (MCP):** Query before writing code against fast-moving libraries (Next.js, Compose Multiplatform, Tailwind, PyTorch).
- **Spec / Track Workflow (Conductor adaptation):** Use `spec-architect` / `spec-and-contract-first` for specs and `track-plan` / `track-status` / `track-revert` under `SPECS/<track-id>/plan.md` before multi-file implementation.
- **Single-Task Loop Mode (Ralph Loop adaptation):** Only run inside `track-plan` when explicitly requested, one `[ ]` task per iteration, with a max-iteration cap, verification gate, and no auto-commits.
- **CodeRabbit:** Configured via `.coderabbit.yaml` for PR-level security (OWASP Top 10:2025) and logic reviews.
- **Mobbin:** Manual reference screenshots attached by the user when building/refactoring a screen, mapped to repo design tokens (`DESIGN.md`, `design-system-tokens`, `ui-accessibility-and-states`).
