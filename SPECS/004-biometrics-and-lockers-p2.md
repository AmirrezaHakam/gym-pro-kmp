# Spec 004: Biometrics & Lockers — Phase 2 (services, routes, integration tests)

- **Status:** Acceptance tests passed
- **Owner:** GymPro maintainers
- **Date:** 2026-12-21

## Goal

Expose the Phase 1 biometric, locker, and access-scan schema and contracts through transactional backend services, HTTP routes, and integration/concurrency tests while keeping Phase 1 migrations, DTO wire contracts, and baseline specs untouched.

## In-Scope / Non-Goals

### In scope

- `POST /api/v1/access/scan` transactional check-in/check-out with 60-second double-scan debounce, active-membership validation, atomic locker selection/claim, `LOCKERS_FULL` completion, audit log, and WebSocket broadcast.
- Locker management `GET/POST/PATCH /api/v1/lockers` with status/gender/zone filters, occupant summary, duplicate-number `409 Conflict`, and maintenance mapping (`MAINTENANCE` <-> DB `OUT_OF_SERVICE`).
- `POST /api/v1/lockers/{id}/force-release` with `release_reason = 'STAFF_OVERRIDE'` and audit log.
- Biometric enrollment/listing/revocation routes with explicit consent tracking, AES-256-GCM encryption at rest, fail-closed key requirement, and no template exposure in responses or logs.
- Integration and concurrency tests for the required happy, edge, error, and privacy cases.

### Non-Goals

- No changes to `V1`–`V6` migrations, `gradle/libs.versions.toml`, or `docs/target-spec/*`.
- No changes to Phase 1 DTO wire contracts (`BiometricsLockersDtos.kt`) or to client/UI code.
- No raw biometric capture, hardware/ONNX/USB integration, or biometric template matching algorithm.
- No unrelated refactors or changes outside the file list below.

## Files Allowed to Edit

- `SPECS/004-biometrics-and-lockers-p2.md`
- `server/src/main/kotlin/com/gympro/server/service/BiometricCrypto.kt`
- `server/src/main/kotlin/com/gympro/server/service/BiometricService.kt`
- `server/src/main/kotlin/com/gympro/server/service/AccessScanService.kt`
- `server/src/main/kotlin/com/gympro/server/service/CheckInAndLockerService.kt`
- `server/src/main/kotlin/com/gympro/server/routes/Phase2Routes.kt`
- `server/src/main/kotlin/com/gympro/server/routes/Slice1Routes.kt`
- `server/src/main/kotlin/com/gympro/server/Application.kt`
- `server/src/test/kotlin/com/gympro/server/BiometricsLockersIntegrationTest.kt`

## Design Notes

- Phase 1 `AccessScanRequest` has no preferred-gender/preferred-zone fields. The route accepts optional `gender`/`preferredGender` and `zone`/`preferredZone` JSON fields alongside the frozen DTO shape so matching-gender assignment is testable without changing the Phase 1 DTO.
- `MAINTENANCE` is mapped to persisted `OUT_OF_SERVICE` and back at the service boundary.
- Effective biometric encryption key is `config.backupEncryptionKey` or `GYM_BIOMETRIC_ENCRYPTION_KEY`; missing key throws `500 BIOMETRIC_KEY_REQUIRED` on enroll and biometric scan template access.
- Locker responses are a superset of legacy `Locker` and Phase 1 `LockerDto` fields so existing Slice 1 clients/tests continue to decode while Phase 2 fields are available.

## Acceptance Tests

### Happy path

- [x] CHECK_IN assigns a matching-gender/preferred-zone available locker, records `locker_assignments`, and CHECK_OUT releases it with `release_reason = 'CHECKOUT'`.
- [x] Duplicate scan within 60 seconds returns the existing check-in state without checking out.
- [x] Concurrent CHECK_IN scans for different members never share a locker.
- [x] No available locker completes check-in with `lockerNumber = null` and `reasonCode = 'LOCKERS_FULL'`.
- [x] `force-release` frees an occupied locker and marks the assignment `STAFF_OVERRIDE` with an audit log entry.
- [x] Locker create/update/list filters work and duplicate number returns `409`.
- [x] Biometric enrollment with consent stores an AES-GCM encrypted payload different from plaintext and never leaks `template_encrypted`.

### Edge case / invalid input

- [x] Biometric enrollment without consent returns `400 CONSENT_REQUIRED`.
- [x] Biometric enrollment without an encryption key fails closed with `500 BIOMETRIC_KEY_REQUIRED`.
- [x] Expired/frozen/missing membership returns a `DENIED` access scan result with a clear reason code.
- [x] Invalid/mismatched locker status transitions are rejected without corrupting locker state.

### Offline / error state

- [x] Missing encryption key on biometric scan/enrollment surfaces `500` without writing credentials.
- [x] Transaction failures roll back locker assignment, check-in, and audit writes (single SQLite transaction).

## Verification Result

- `.\\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test :composeApp:compileKotlinDesktop --max-workers=1 --console=plain` passed (exit 0).
- Test counts: domain 17, data 11, server 71 (including 10 new `BiometricsLockersIntegrationTest` cases), 0 failures/errors/skips.

## Verification

- `.\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test :composeApp:compileKotlinDesktop --max-workers=1 --console=plain`
