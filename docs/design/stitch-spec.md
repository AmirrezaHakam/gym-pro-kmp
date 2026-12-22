# GymPro v1.5 — Frozen Stitch Design Token & Screen Spec

- **Source:** Google Stitch MCP Project `GymPro v1.5` (`projects/2322088416687863399`)
- **Primary References:** `DESIGN.md`, `tailwind.config.js`, `AccessGateKioskDesktop.html`, `LockerGridDesktop.html`, `MemberBiometricDesktop.html` (Light & Dark, Desktop & Mobile)
- **Frozen Date:** 2026-12-22
- **Direction:** Strict Persian RTL (`LayoutDirection.Rtl`, logical `start`/`end` only — zero physical `left`/`right` alignments).

---

## 1. Material 3 ColorScheme Tokens (Light / Dark)

| M3 Role | Light Hex | Dark Hex | Usage |
| --- | --- | --- | --- |
| `primary` | `#212529` | `#F8F9FA` | Primary buttons, active borders, focal badges |
| `onPrimary` | `#F8F9FA` | `#212529` | Text/icons on primary |
| `primaryContainer` | `#E9ECEF` | `#343A40` | Selected nav item, subtle primary chips |
| `onPrimaryContainer` | `#212529` | `#F8F9FA` | Text/icons on primaryContainer |
| `secondary` | `#495057` | `#ADB5BD` | Secondary labels and accents |
| `onSecondary` | `#F8F9FA` | `#212529` | Text/icons on secondary |
| `secondaryContainer` | `#DEE2E6` | `#495057` | Neutral pill / secondary container |
| `onSecondaryContainer` | `#212529` | `#F8F9FA` | Text on secondaryContainer |
| `background` | `#F8F9FA` | `#212529` | Root viewport canvas |
| `onBackground` | `#212529` | `#F8F9FA` | Primary text on background |
| `surface` | `#FFFFFF` | `#343A40` | Cards, top bar, sidebar, dialogs |
| `onSurface` | `#212529` | `#F8F9FA` | Primary text on surface |
| `surfaceVariant` | `#E9ECEF` | `#495057` | Input containers, inactive chips, inset blocks |
| `onSurfaceVariant` | `#495057` | `#E9ECEF` | Muted metadata, captions, inactive nav labels |
| `surfaceContainerLow` | `#F8F9FA` | `#212529` | Low-emphasis container |
| `surfaceContainerLowest` | `#FFFFFF` | `#343A40` | Base surface |
| `outline` | `#CED4DA` | `#6C757D` | Focused borders, prominent dividers |
| `outlineVariant` | `#DEE2E6` | `#495057` | Hairline 1dp card/pane borders and dividers |
| `error` | `#6E2E32` | `#E0B4AC` | Destructive outline/icon/text accent |
| `onError` | `#FFFFFF` | `#382D2B` | Text/icon on error |
| `errorContainer` | `#F3E9E9` | `#41262A` | Destructive/error container |
| `onErrorContainer` | `#5C282B` | `#F2CFD4` | Text/icon on errorContainer |

---

## 2. Semantic Status Token Pairs (Light / Dark)

| Semantic Role | Stitch Palette Name | Light Container / OnContainer | Dark Container / OnContainer | Domain Mapping |
| --- | --- | --- | --- | --- |
| `success` | Mist-Eucalyptus / Elevated Slate-Mint | `#EAEFEE` / `#223A36` | `#323B39` / `#CFE3DC` | `CHECK_IN`, `AVAILABLE`, active biometric, open shift |
| `warning` | Stone-Ochre | `#F2EDE4` / `#4A3B22` | `#3D3324` / `#EAE0CE` | `LOCKERS_FULL`, `OfflineBanner`, expiring soon, audit notice |
| `maintenance` | Stone-Ochre (Maintenance alias) | `#F2EDE4` / `#4A3B22` | `#3D3324` / `#EAE0CE` | `MAINTENANCE` / `OUT_OF_SERVICE` lockers |
| `danger` | Ash-Garnet / Deep Crimson-Ash | `#F3E9E9` / `#5C282B` | `#41262A` / `#F2CFD4` | `DENIED`, `OCCUPIED` lockers, `ErrorState`, revoke actions |
| `info` | Steel Mist | `#E8EDF2` / `#25384B` | `#243240` / `#D4DFE9` | `CHECK_OUT`, biometric privacy guarantee, male zone badge |
| `neutral` | Slate | `#DEE2E6` / `#212529` | `#495057` / `#F8F9FA` | Total counts, `ANY` gender badge, revoked credentials |

---

## 3. Spacing Scale (`GymSpacing`)

| Token | Value | Usage |
| --- | --- | --- |
| `xxs` | `4.dp` | Tight inline gap, badge vertical padding |
| `xs` | `6.dp` | Compact element gap |
| `sm` | `8.dp` | Chip spacing, icon-to-label gap |
| `md` / `item` | `10.dp` | List item spacing, compact row padding |
| `base` | `12.dp` | Card internal spacing, compact viewport padding |
| `card` | `14.dp` | Standard card content spacing |
| `lg` / `xl` (`md`) | `16.dp` | Panel padding, standard grid gap |
| `cardLg` / `xxl` | `18.dp` | Elevated section card padding |
| `section` | `24.dp` | Page outer padding on desktop, major section gaps |
| `minTouchTarget` | `48.dp` | Minimum height/width for all interactive controls |

---

## 4. Corner Radii (`GymRadii` & `GymShapes`)

| Token | Value | Usage |
| --- | --- | --- |
| `xs` | `4.dp` | Micro indicators, skeleton bars |
| `control` (`sm`) | `8.dp` | Buttons, status badges, filter chips, nav pills |
| `banner` (`md`) | `10.dp` | Inline banners, consent rows, compact feed rows |
| `card` (`iconContainer`) | `12.dp` | Locker tiles, financial cards, icon containers, scan input |
| `pane` (`lg`) | `14.dp` | Major panes, KPI cards, section containers |
| `sheet` (`xl`) | `20.dp` | Dialogs and bottom sheets |
| `full` | `9999.dp` | Status dots, circular avatars |

---

## 5. Typography Scale (`Vazirmatn` + Tabular Numerals)

- Font family: `Vazirmatn` (`Vazirmatn_Regular` 400, `Vazirmatn_Bold` 700).
- Tabular numerals: `fontFeatureSettings = "tnum"` applied to all headline, title, and label styles plus helper `TextStyle.withTabularNums()` for every locker number, timestamp, count, percentage, and Toman amount.

| Stitch Token | Material 3 Role | Size / Line Height | Weight | Tabular |
| --- | --- | --- | --- | --- |
| `display-md` | `displayMedium` | `28.sp` / `36.sp` | Bold (700) | Yes (`tnum`) |
| `headline-lg` | `headlineLarge` | `22.sp` / `30.sp` | Bold (700) | Yes (`tnum`) |
| `headline-md` | `headlineMedium` / `headlineSmall` | `18.sp` / `26.sp` | Bold (700) | Yes (`tnum`) |
| `title-md` | `titleMedium` / `titleLarge` | `16.sp` / `24.sp` (`titleLarge` `18.sp`) | Bold (700) | Yes (`tnum`) |
| `body-lg` | `bodyLarge` | `15.sp` / `24.sp` | Regular (400) | Opt-in via `.withTabularNums()` |
| `body-md` | `bodyMedium` | `14.sp` / `22.sp` | Regular (400) | Opt-in via `.withTabularNums()` |
| `body-sm` | `bodySmall` | `12.sp` / `18.sp` | Regular (400) | Opt-in via `.withTabularNums()` |
| `label-lg` | `labelLarge` | `14.sp` / `20.sp` | Bold (700) | Yes (`tnum`) |
| `label-md` | `labelMedium` | `12.sp` / `16.sp` | Bold (700) | Yes (`tnum`) |
| `label-sm` | `labelSmall` | `11.sp` / `16.sp` | Regular (400) | Yes (`tnum`) |

---

## 6. RTL Layout & Screen Architecture Notes

1. **Navigation Shell (`MainShell.kt`):**
   - Persistent top operator/shift bar (`surface` background, `1.dp` bottom `outlineVariant` divider) with brand mark (`جیم‌پرو` + `v1.5`), operator pill, open-shift badge (`successContainer`), and quick actions (PIN switch, refresh, settings on compact, logout).
   - Desktop/Web (`>= 840.dp`): Start-edge (right in RTL) sidebar (`220.dp` wide, `surface`, `1.dp` end border) with `48.dp` pill items (`primaryContainer` when selected) and a bottom live gate status indicator.
   - Narrow Android (`< 840.dp`): Adaptive bottom `NavigationBar` with concise single-line Persian labels and `TextOverflow.Ellipsis` to prevent horizontal overflow; Settings accessible from top bar.
   - `OfflineBanner` pinned immediately beneath the top bar whenever offline.

2. **Access Gate Kiosk (`GateKioskScreen.kt`):**
   - Top KPI strip using `KpiMetricCard` (session check-ins, check-outs, denied/warnings, total scans — all tabular).
   - Auto-focused scan bar pane with method chips (`دستی`, `QR`, `چهره`, `اثر انگشت`) and action selector (`ورود` / `خروج`) + primary submit button.
   - Prominent result banner styled per state (`CHECK_IN` success, `CHECK_OUT` info, `DENIED` danger, `LOCKERS_FULL` warning) with large tabular locker badge.
   - Wide screens (`>= 840.dp`): 2-column split with scan controls + hero banner on the primary column and a live session feed / recent scans table alongside or cleanly structured below, with `LoadingState`, `EmptyState`, `ErrorState` (with retry), and `OfflineBanner`.

3. **Locker Grid (`LockerGridScreen.kt`):**
   - Header with title, live count KPI chips (`کل`, `آزاد`, `اشغال`, `تعمیرات`), and `+ کمد جدید` primary button.
   - Filter bar pane with `همه` / `آزاد` / `اشغال` / `تعمیرات`, gender (`همه` / `آقایان` / `بانوان` / `مشترک`), and zone filter chips.
   - Responsive `LazyVerticalGrid` of `LockerCard` items displaying tabular locker number, zone, gender badge, occupant summary, and semantic status styling.
   - Clean `LockerDetailDialog` with SHA-256 audit notice, `آزادسازی دستی` for occupied lockers, and `انتقال به تعمیرات` / `بازگشت به آزاد` toggle.

4. **Member Biometrics (`MembersScreen.kt`):**
   - Privacy guarantee banner (`infoContainer` / `onInfoContainer`) explicitly stating raw templates/images are never returned or displayed.
   - Active credentials list displaying metadata only (`type`, `provider`, `qualityScore`, `createdAtMs`, `StatusBadge` `"فعال"`) with per-row revoke button — never displaying `template_encrypted`.
   - Clean `EnrollBiometricDialog` with type/provider chips, explicit `48.dp` consent checkbox row, and disabled submit until consent is checked.
   - Explicit `LoadingState`, `EmptyState`, `ErrorState` (with retry), and `OfflineBanner` support.
