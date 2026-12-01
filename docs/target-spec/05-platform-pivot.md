# 05 — Platform Pivot ADR: Web (`wasmJs`), Android & Desktop (JVM)

**Status:** Accepted (supersedes the iOS target references in `01-architecture.md` through `04-ui-and-navigation.md`, which remain preserved as historical baseline specifications).

---

## 1. Decision

We permanently drop **iOS** (`iosArm64`, `iosSimulatorArm64`) and **macOS** (`macos*`) targets across `:shared:domain`, `:shared:data`, and `:composeApp`.

The supported client targets are:
1. **Web (`wasmJs` browser target)** — primary desktop/browser admin & reception portal (`gympro-web.js`).
2. **Android (`androidTarget`)** — reception/manager tablet & mobile app.
3. **Desktop (`jvm("desktop")`)** — Windows JVM client maintained in-tree, with `.msi`/`.exe` native packaging deferred to final deployment.

---

## 2. `:shared:data` Local Cache Abstraction (`GymLocalCache`)

Room KMP (`2.8.1`) + `sqlite-bundled` (`2.6.0`) supports Android and Desktop JVM, not `wasmJs`. To keep Room active on Android and Desktop without blocking Web:

- **`commonMain`:** Declares `GymLocalCache`, a pure-Kotlin interface covering members, plans, subscriptions, lockers, active check-ins, current shift, products, invoices, expenses, shift history, and the owner dashboard snapshot. Repositories and `DataModule` depend strictly on `GymLocalCache`.
- **`jvmAndAndroidMain`:** Intermediate source set shared by `androidMain` and `desktopMain`. Contains `GymCacheDatabase`, `CacheEntities`, `CacheDaos`, `RoomGymLocalCache`, and KSP (`kspAndroid`, `kspDesktop`) configuration.
- **`wasmJsMain`:** Provides `WebGymLocalCache` (coroutine-safe in-memory cache), `WebTokenStore` / `WebAppConfigStore` backed by browser `localStorage`, and `ktor-client-js` (`Js.create()`).

---

## 3. Browser WebSocket Authentication (`?token=`)

Browser `WebSocket` APIs cannot attach custom `Authorization` headers during the upgrade handshake. `LiveMetricsSocketClient` now passes `?token=<accessToken>` in the `/ws/v1/live` query string, which `:server`'s JWT configuration (`Application.kt`) already accepts alongside standard `Bearer` headers on Android/Desktop `CIO`.
