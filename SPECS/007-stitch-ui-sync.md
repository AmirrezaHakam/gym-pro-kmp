# Spec 007: Stitch v1.5 UI Design System & Core Screens Sync

- **Status:** Completed
- **Owner:** UI/UX Engineering
- **Date:** 2026-12-22

## Goal

Sync the approved Google Stitch `GymPro v1.5` design system (`projects/2322088416687863399`) into Compose Multiplatform (`Theme.kt`, reusable UI primitives, Navigation Shell, Access Gate Kiosk, Locker Grid, and Member Biometrics) on branch `feat/stitch-ui-sync` without altering any backend, database migration, dependency lock, or Phase 1–3 ViewModel/business logic.

## In-Scope / Non-Goals

### In scope

- Freeze exact Stitch v1.5 Light & Dark Material 3 colors, semantic status pairs, radii, spacing, typography (`Vazirmatn` + `tnum`), and RTL rules in `docs/design/stitch-spec.md`.
- Update `GymProTheme.kt` with exact Stitch tokens and semantic pairs (`success`, `warning`, `danger`, `info`, `maintenance`, `neutral`).
- Add/update shared primitives in `composeApp/src/commonMain/kotlin/com/gympro/app/ui/components/`:
  - `StateViews.kt` (`LoadingState`, `EmptyState`, `ErrorState` with retry, `OfflineBanner`)
  - `StatusBadge` & `LockerChip` (in `CommonUi.kt` / `LockerPrimitives.kt`)
  - `LockerCard` & `KpiMetricCard` (in `LockerPrimitives.kt` / `GymCards.kt`)
- Refactor `MainShell.kt`, `GateKioskScreen.kt`, `LockerGridScreen.kt`, and the Member Biometrics section/dialog of `MembersScreen.kt` to match Stitch hierarchy, tokens, `tnum`, logical RTL layout, and explicit Loading/Empty/Error/Offline states.
- Run full Gradle verification gate across JVM tests, Desktop, Android Debug, and Web (`wasmJs`).

### Non-Goals

- Modifying `V1`–`V6` migrations, `gradle/libs.versions.toml`, `docs/target-spec/*`, `:server`, `:shared:domain`, or `:shared:data`.
- Changing ViewModel contracts, API endpoints, or business logic.
- Adding Apple targets (`ios*`, `macos*`).

## Files Allowed to Edit

- `SPECS/007-stitch-ui-sync.md`
- `docs/design/stitch-spec.md`
- `composeApp/src/commonMain/kotlin/com/gympro/app/ui/theme/GymProTheme.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/ui/components/CommonUi.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/ui/components/GymCards.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/ui/components/StateViews.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/ui/components/LockerPrimitives.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/shell/MainShell.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/gate/GateKioskScreen.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/lockers/LockerGridScreen.kt`
- `composeApp/src/commonMain/kotlin/com/gympro/app/feature/members/MembersScreen.kt`

## Acceptance Tests

### Happy path

- [x] Given Light and Dark theme modes, `GymProTheme` supplies exact Stitch v1.5 M3 and semantic tokens (`success`, `warning`, `danger`, `info`, `maintenance`, `neutral`) with `Vazirmatn` + `tnum` on numeric styles.
- [x] Given wide Desktop/Web viewports (`>= 840dp`), `MainShell` renders an RTL start-edge sidebar/rail and persistent top operator/shift bar; given narrow Android viewports (`< 840dp`), `MainShell` renders an adaptive bottom navigation bar without horizontal overflow.
- [x] Given `GateKioskScreen`, top KPI strip (`KpiMetricCard`), scan bar, prominent `CHECK_IN` / `CHECK_OUT` / `DENIED` / `LOCKERS_FULL` banner with large locker badge, live feed panel on wide screens, and recent scans table render with `tnum` and zero hardcoded hex colors.
- [x] Given `LockerGridScreen`, responsive grid renders `LockerCard` items with `همه` / `آزاد` / `اشغال` / `تعمیرات` filter chips and clean detail dialog for `آزادسازی دستی` and maintenance toggling.
- [x] Given `MembersScreen` biometrics section/dialog, privacy guarantee notice, explicit consent checkbox, metadata-only credential list with `StatusBadge`, and revoke flow render without ever displaying `template_encrypted`.

### Edge case / invalid input

- [x] Given empty scan history, empty locker list, filtered-empty lockers, or zero member biometrics, each screen renders `EmptyState` with clear Persian copy and contextual action.
- [x] Given narrow widths (`< 600dp`), chips, headers, and bottom navigation wrap or adapt without clipping or overflow.

### Offline / error state

- [x] Given offline state, `OfflineBanner` is visibly rendered in the shell and passed/reflected on data-driven screens.
- [x] Given load or scan error, `ErrorState` (with retry button) or inline error banner renders explicitly without silent fallback data.
- [x] Full Gradle verification gate exits `0`, with `0` forbidden imports in `commonMain` and `0` protected-path violations.
