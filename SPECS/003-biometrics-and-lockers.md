# Spec 003: Biometrics & Lockers — Phase 1 (schema + domain contracts)

- **Status:** Acceptance tests passed
- **Owner:** GymPro maintainers
- **Date:** 2026-12-21

## Goal

Deliver the Phase 1 persistence schema and pure-Kotlin domain contracts for lockers, locker assignments, encrypted biometric credentials, biometric consent, and a provider-agnostic check-in/out access scan.

## Decisions and repository constraints

- `V5__scoped_idempotency_reservations.sql` and `SPECS/002-approved-audit-fixes.md` already belong to an in-flight audit-fixes task. This phase therefore ships as `V6__biometrics_and_lockers.sql` and `SPECS/003-biometrics-and-lockers.md`. Flyway migrates V1 through V6.
- V1 already creates `lockers` with `locker_number`, `zone` (`DEFAULT 'GENERAL'`), `status` (`AVAILABLE`, `OCCUPIED`, `OUT_OF_SERVICE`), `current_check_in_id`, and `updated_at_ms`. The table is evolved in place: `locker_number` remains the unique physical "number" column, and the new `status`/`gender`/`zone` lookup index is added.
- There is no `attendance` table; `check_ins` is the attendance/check-in record and already has `checked_out_at_ms`. The Phase 1 access columns (`entry_method`, `exit_method`, `device_id`) are added to `check_ins`.
- New SQL timestamp columns are `TEXT` as specified for Phase 1 and store UTC epoch-millisecond strings. All public DTO timestamps remain `Long` with an `*Ms` suffix and convert at the persistence boundary.

## In-Scope / Non-Goals

### In scope

- Flyway V6 migration, matching Exposed table mappings, and pure-Kotlin DTOs/enums.
- Provider-agnostic access scan contract covering `FACE`, `FINGERPRINT`, `QR`, and `MANUAL`.
- Migration and DTO serialization tests.

### Non-Goals

- No HTTP routes, services, repositories, UI screens, or hardware/ONNX/USB integration.
- No changes to V1–V5 migrations, `gradle/libs.versions.toml`, or `docs/target-spec/*`.
- No Apple targets and no forbidden JVM/Android/Room/Exposed imports in `:shared:domain`.

## Files Allowed to Edit

- `SPECS/003-biometrics-and-lockers.md`
- `server/src/main/resources/db/migration/V6__biometrics_and_lockers.sql`
- `server/src/main/kotlin/com/gympro/server/db/Tables.kt`
- `shared/domain/src/commonMain/kotlin/com/gympro/domain/dto/BiometricsLockersDtos.kt`
- `server/src/test/kotlin/com/gympro/server/BiometricsLockersMigrationV6Test.kt`
- `shared/domain/src/commonTest/kotlin/com/gympro/domain/dto/BiometricsLockersContractTest.kt`

## Schema

### `lockers` (evolved from V1)

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | TEXT | PK (V1) |
| `locker_number` | TEXT | NOT NULL UNIQUE (V1; the logical locker `number`) |
| `zone` | TEXT | NOT NULL DEFAULT `'GENERAL'` (V1) |
| `status` | TEXT | NOT NULL CHECK `AVAILABLE` \| `OCCUPIED` \| `OUT_OF_SERVICE` (V1) |
| `current_check_in_id` | TEXT | NULL (V1) |
| `updated_at_ms` | BIGINT | NOT NULL (V1) |
| `gender` | TEXT | NOT NULL DEFAULT `'ANY'` CHECK `MALE` \| `FEMALE` \| `ANY` (new) |
| `current_member_id` | TEXT | NULL, FK -> `members(id)` (new) |
| `assigned_at` | TEXT | NULL (new) |

Index: `idx_lockers_status_gender_zone(status, gender, zone)` for atomic lookup.

Compatibility note: the V1 `status` CHECK still allows `OUT_OF_SERVICE`. Phase 2 persistence maps the domain `LockerStatus.MAINTENANCE` to legacy `OUT_OF_SERVICE` until a dedicated table rebuild is approved.

### `locker_assignments`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | TEXT | PK |
| `locker_id` | TEXT | NOT NULL, FK -> `lockers(id)` |
| `member_id` | TEXT | NOT NULL, FK -> `members(id)` |
| `attendance_id` | TEXT | NULL; logical reference to `check_ins(id)` |
| `assigned_at` | TEXT | NOT NULL |
| `released_at` | TEXT | NULL |
| `release_reason` | TEXT | NULL CHECK `CHECKOUT` \| `STAFF_OVERRIDE` \| `AUTO_EXPIRE` |

Indexes: `(locker_id, released_at)` and `(member_id, released_at)`.

### `biometric_credentials`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | TEXT | PK |
| `member_id` | TEXT | NOT NULL, FK -> `members(id)` |
| `type` | TEXT | NOT NULL CHECK `FINGERPRINT` \| `FACE` |
| `provider` | TEXT | NOT NULL CHECK `LOCAL_USB` \| `ONNX_FACE` \| `EXTERNAL_TERMINAL` \| `ANDROID_BIOMETRIC` |
| `template_encrypted` | TEXT | NOT NULL, non-empty CHECK |
| `quality_score` | REAL | NULL |
| `created_at` | TEXT | NOT NULL |
| `revoked_at` | TEXT | NULL |

Index: `(member_id, type, revoked_at)`.

### `biometric_consents`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | TEXT | PK |
| `member_id` | TEXT | NOT NULL, FK -> `members(id)` |
| `consent_given` | INTEGER | NOT NULL CHECK `0` \| `1` |
| `signed_at` | TEXT | NOT NULL |
| `revoked_at` | TEXT | NULL |

Index: `(member_id, revoked_at)`.

### `check_ins` column additions

- `entry_method` TEXT NULL CHECK `FACE` \| `FINGERPRINT` \| `QR` \| `MANUAL`
- `exit_method` TEXT NULL CHECK `FACE` \| `FINGERPRINT` \| `QR` \| `MANUAL`
- `device_id` TEXT NULL

Existing rows stay valid because all three columns are nullable.

## Provider-agnostic check-in/out contract

- `AccessMethod`: `FACE`, `FINGERPRINT`, `QR`, `MANUAL`.
- `AccessAction`: `CHECK_IN`, `CHECK_OUT`, `DENIED`. Requests use `CHECK_IN` or `CHECK_OUT`; `DENIED` is emitted only by server results.
- `AccessScanRequest` fields: `action` (default `CHECK_IN`), `method`, optional `memberId`, `credentialId`, `qrPayload`, `templateEncrypted`, `deviceId`, `occurredAtMs`.
  - `FACE` / `FINGERPRINT`: require non-blank `templateEncrypted` (AES-GCM encrypted probe), optionally paired with a resolved `credentialId`.
  - `QR`: requires non-blank `qrPayload`.
  - `MANUAL`: requires non-blank `memberId`.
  - `deviceId` and `occurredAtMs` are audit metadata; the server supplies the time when omitted.
- `AccessScanResultDto`: `allowed`, effective `action` (`CHECK_IN` / `CHECK_OUT`, or `DENIED` when rejected), `method`, optional member/credential/check-in/locker identifiers, `reasonCode`, `messageFa`, and server `occurredAtMs`.
- `BiometricEnrollRequest` carries `templateEncrypted` (never a raw image), `type`, `provider`, optional `qualityScore`, and `consentGiven`; enrollment requires `consentGiven = true` and records it in `biometric_consents`.
- `BiometricCredentialSummaryDto` never exposes `template_encrypted` or any encrypted payload.

## Privacy

Only AES-GCM encrypted biometric templates/embeddings may be persisted in `template_encrypted` and transmitted in enrollment or scan requests. Raw fingerprint images, face images, and plaintext templates are forbidden. Consent is tracked explicitly in `biometric_consents` and must be verified before enrollment or biometric access. Revocation is represented by `revoked_at` on both credentials and consents.

## Acceptance Tests

### Happy path

- [x] Fresh SQLite database migrates cleanly through Flyway V1–V6 with all new tables, columns, and indexes present.
- [x] Domain DTOs and enums round-trip through `kotlinx.serialization` with exact wire names.
- [x] Lockers accept valid rows using the default `gender = 'ANY'` and valid member references.

### Edge case / invalid input

- [x] Duplicate `lockers.locker_number` (logical `number`) is rejected by the UNIQUE constraint.
- [x] Missing NOT NULL values, invalid CHECK values, and dangling foreign keys are rejected on lockers, locker assignments, biometric credentials, biometric consents, and check-in access columns.
- [x] `BiometricCredentialSummaryDto` JSON never contains template data.
- [x] Command: `.\gradlew.bat :shared:domain:jvmTest :server:test --max-workers=1 --console=plain` (domain 17 tests, server 61 tests, 0 failures/skips).

### Offline / error state

- [x] No network, hardware provider, or encryption key is required for Phase 1 schema/contract tests; migration failures surface as test failures.
