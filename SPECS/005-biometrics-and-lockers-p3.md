# Spec 005: Biometrics & Lockers Phase 3 — Client Gate Kiosk, Locker Grid & Member Biometrics UI

- **Status:** Implemented & Verified
- **Owner:** Agent
- **Date:** 2026-12-22

## Goal

Wire the three-platform Compose client (Web wasmJs, Android, Desktop JVM) to the Phase 2 access-scan, locker, and biometric endpoints so reception can run a live gate kiosk, manage the locker grid, and enroll/revoke member biometrics.

## In-Scope / Non-Goals

### In scope

- Typed client + repository calls for `POST /api/v1/access/scan`, locker list/create/update/force-release, and biometric enroll/list/revoke.
- Reception live gate kiosk: manual/QR input, method selector, large RTL result card for `CHECK_IN`/`CHECK_OUT`/`DENIED`, last-10 session history.
- Locker grid: status/gender/zone filter chips, responsive grid, detail dialog with force-release and maintenance toggle, add-locker dialog with `409 LOCKER_EXISTS` handling.
- Member profile biometric section: active credential list (type/provider/quality/date only), revoke, consent-gated enrollment.
- Loading, empty, and error states on every screen; Persian RTL layout using existing tokens.

### Non-Goals

- No backend route/service/schema changes, no `V1`–`V6` migration edits, no `gradle/libs.versions.toml` or `docs/target-spec/*` edits.
- No Apple targets or platform-specific biometric hardware integration; FACE/FINGERPRINT kiosk selection surfaces the server's real validation result.
- No offline persistence redesign; offline/network errors surface explicitly with retry.

## Files Allowed to Edit

- `shared/domain/src/commonMain/kotlin/com/gympro/domain/dto/BiometricsLockersDtos.kt`
- `shared/domain/src/commonMain/kotlin/com/gympro/domain/repository/Repositories.kt`
- `shared/data/src/commonMain/kotlin/com/gympro/data/remote/GymProApiClient.kt`
- `shared/data/src/commonMain/kotlin/com/gympro/data/repository/RepositoriesImpl.kt`
- `shared/data/src/commonMain/kotlin/com/gympro/data/DataModule.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/di/AppModule.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/shell/MainShell.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/gate/GateKioskViewModel.kt` (new)
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/gate/GateKioskScreen.kt` (new)
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/lockers/LockerGridViewModel.kt` (new)
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/lockers/LockerGridScreen.kt` (new)
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/members/MembersViewModel.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/members/MembersScreen.kt`
- `composeApp/src/desktopTest/kotlin/com/gympro/app/Phase3ClientLogicTest.kt` (new)

## Acceptance Tests

### Happy path

- [x] Given a member with an active subscription and an open shift, when the kiosk scans them as `MANUAL`, then a green `CHECK_IN` card shows name, membership status, and `کمد <number>` or the amber `LOCKERS_FULL` notice.
- [x] Given a checked-in member, when the kiosk scans them again after the debounce, then a blue `CHECK_OUT` card shows `کمد <number> آزاد شد`.
- [x] Given lockers, when the grid loads, then chips filter by status/gender/zone and each tile shows number, zone, gender badge, and occupant name when occupied.
- [x] Given an occupied locker, when staff confirm `آزادسازی دستی`, then the locker becomes `AVAILABLE` and the grid refreshes.
- [x] Given an available/maintenance locker, when staff toggle maintenance, then `PATCH /lockers/{id}` flips `MAINTENANCE`/`AVAILABLE` and the grid refreshes.
- [x] Given a new locker number, when staff submit `+ کمد جدید`, then the locker appears; a duplicate number shows a clear `409` message.
- [x] Given a member with consent checked and an encrypted template, when staff enroll, then the credential appears in the list; revoke removes it from the active list.

### Edge case / invalid input

- [x] Given blank input, when staff submit a scan, then the button is disabled and a field error is shown; no request is sent.
- [x] Given `consentGiven = false`, when staff try to enroll, then the enroll button stays disabled.
- [x] Given a `DENIED` scan, when the card renders, then it is red with a Persian reason and no locker badge.
- [x] Given a locker create that returns `409 LOCKER_EXISTS`, then the dialog stays open with a duplicate-number message and no crash.

### Offline / error state

- [x] Given a network failure, when any screen loads or submits, then an explicit Persian error banner appears with a retry path and no fake/partial data is rendered.
- [x] Given a missing biometric key (`500 BIOMETRIC_KEY_REQUIRED`), then the error surfaces on the biometric section without adding a credential.

### Verification Evidence (2026-12-22)

- Domain tests: 17 passed (0 failed / 0 skipped) — `shared/domain/build/test-results/jvmTest`.
- Data tests: 11 passed (0 failed / 0 skipped) — `shared/data/build/test-results/desktopTest`.
- Server tests: 71 passed (0 failed / 0 skipped) — `server/build/test-results/test`.
- Client Phase 3 desktop tests: 4 passed — `composeApp/src/desktopTest/kotlin/com/gympro/app/Phase3ClientLogicTest.kt` (kiosk blank/history/network, locker filters/release/maintenance/409, biometric consent/quality/revoke/key error).
- Forbidden imports in `shared/domain/src/commonMain`, `shared/data/src/commonMain`, `composeApp/src/commonMain`: 0.
- Apple targets added: 0.
