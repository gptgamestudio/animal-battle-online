# Post-Phase 3C Application Error Diagnosis Report

**Project:** ANIMAL BATTLE ONLINE  
**Date (UTC):** 2026-12-20  
**Scope:** Genuine application error investigation, surgical remediation of verified defects, and full regression verification  
**Live Firebase Deployment / Billing:** **NONE**

---

## 1. Investigation Scope & Logcat Availability

- **Live ADB / Logcat:** `adb devices` returned **zero attached devices or emulators** in this cloud build container, and no saved `.log`, Logcat dump, crash report, or tombstone files were found in the workspace.
- **Verification performed instead:** Full source-level audit of startup, Firebase/Auth/Firestore, Cloud Functions callable parity, AdMob integration, lobby/fighter/battle/rematch workflows, and rendering/bitmap caching, followed by all automated Firestore emulator, backend, unit, and APK build checks.
- **Honest limitation:** Because no live device Logcat was accessible in this environment, runtime device-only events (such as live `FATAL EXCEPTION`, ANRs, or Play Services responses on physical hardware) could not be observed directly.

---

## 2. Reported Warning Assessment

- **Log line:** `E/chromium: [1219/181919.515485:ERROR:variations_seed_loader.cc(37)] Seed missing signature.`
- **Classification:** **Harmless Android System WebView / Chromium internal warning** (not an app crash or exception).
- **Root cause:** The app does **not** instantiate `WebView` directly. Android System WebView is loaded internally by the Google Mobile Ads (`AdMob`) SDK during initialization; when the cached Chromium Finch experiment seed lacks a signature on an emulator/device, Chromium logs this error line, discards the unsigned seed, and continues normally.
- **Action taken:** **None.** No code was changed to suppress or hide this log message.

---

## 3. Subsystem Audit Results

| Subsystem | Findings | Status |
| --- | --- | --- |
| Startup & `AndroidManifest.xml` | Edge-to-edge enabled, `INTERNET` & `ACCESS_NETWORK_STATE` only, `FirebaseAppCheck` safely installed with debug/Play Integrity selection, `AdMob` `APPLICATION_ID` and optimization flags configured. | Clean |
| Firebase Auth (`AuthManager.kt`) | Google Sign-In via Credential Manager (`GetGoogleIdOption` / `GetSignInWithGoogleOption`), zero anonymous/email auth, proper cancellation handling (`CancellationException` rethrown), clean sign-out and re-auth flows. | Clean |
| Firestore & Callables (`GameRepository.kt`) | Explicit database ID (`ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`), region (`asia-east1`) matches `functions-animal-battle`, and **all 21** `abo*` callable names match `functions-animal-battle/src/index.ts`. No Sogo Chat and Meet database references. | Clean |
| AdMob (`AdMobManager.kt`, `AdaptiveBannerBar.kt`, `AdConfig.kt`) | Verified two genuine defects (**APP-ERR-1** and **APP-ERR-2**, detailed below). Debug builds strictly use Google's official test banner/interstitial unit IDs (`isTestMode = true`). Existing compiler deprecation warning noted on `getCurrentOrientationAnchoredAdaptiveBannerAdSize` (non-fatal; left unchanged). | **2 bugs fixed** |
| Battle / Lobby / Rematch (`GameViewModel.kt`, `BattleViewModel.kt`, `MainActivity.kt`, `BattleScreen.kt`) | Safe `outcomeReported` / `processedCompletedMatchIds` guards prevent duplicate completion handling; clean `stopBattle()` before navigation; valid `BackHandler` behavior; `AppRoot` properly resets `ViewModel` scope on user UID change. | Clean |
| Memory & Rendering (`SpriteFighterRenderer.kt`) | `ConcurrentHashMap` cache with safe `clearReferencesSafely()` (no premature `recycle()` crashes), `BitmapFactory.decodeResource` guarded by `runCatching`, and all 10 official fighter PNG assets present in `app/src/main/assets/fighters/`. | Clean |

---

## 4. Genuine Application Errors Found & Fixed

### APP-ERR-1 — Off-main-thread `InterstitialAd.load()` risk (`app/src/main/java/com/example/ads/AdMobManager.kt`)
- **Problem:** `AdMobManager.initializeSdkIfNeeded()` invokes `MobileAds.initialize` inside `Dispatchers.IO` (recommended), and its completion callback directly triggers `preloadInterstitial()` -> `GoogleMobileAdsGateway.loadInterstitial()` -> `InterstitialAd.load(...)` without guaranteeing main-thread execution. Calling `InterstitialAd.load()` off the main thread can throw `IllegalStateException`, which was silently caught and marked interstitial preloading as `FAILED`.
- **Fix:** Dispatched `InterstitialAd.load(...)` onto `Looper.getMainLooper()` via `Handler(mainLooper).post(...)` whenever called from a background thread (executes inline when already on the main thread or when no main looper is present).

### APP-ERR-2 — State mutation during Compose composition (`app/src/main/java/com/example/ads/AdaptiveBannerBar.kt`)
- **Problem:** `AnchoredAdaptiveBannerBar` called `adMobManager.onBannerLoadStateChanged(...)` (mutating `MutableStateFlow`) synchronously inside the `@Composable` body when `!allowed`, causing side-effect mutations on every recomposition.
- **Fix:** Moved those banner load-state updates into `LaunchedEffect(allowed, inBattleRoute, consentState.canRequestAds, isOnline)`.

*(No Logcat filtering or error suppression was added. Phase 3C Firestore rules and Cloud Functions were completely untouched.)*

---

## 5. Modified Files & Backups

**Backup Directory:** `.build-outputs/backup_post_phase3c_diag_20261220T022652Z`  
**Backup Checksum Verification (`SHA256SUMS.txt`):** **OK**

| File | Before SHA-256 | After SHA-256 |
| --- | --- | --- |
| `app/src/main/java/com/example/ads/AdMobManager.kt` | `40f96ebc0a8c9d6fd3f357048bef9fab8bea4b5e459380ad8ab55517b150015b` | `606893256a26f56d21e0976f038883ccdf114eb81e0e59b30e6af04c49be8e03` |
| `app/src/main/java/com/example/ads/AdaptiveBannerBar.kt` | `1e3dabb732ed491c24024040b4dc8c3204d88e57d3f270173cd67b394b006a5e` | `2ef4ea90678eccb962facab3de65118254bdb20132f217542fa6901ada6f0c63` |

Previous backups (`backup_living_world_*`, `backup_f1_f7_remediation_*`, `backup_phase3c_security_*`) remain untouched.

---

## 6. Regression Verification Results

| Check | Command | Result |
| --- | --- | --- |
| Firestore Rules Tests | `node --test firestore.test.js` (emulator `127.0.0.1:8085`) | **5 / 5 test groups passed** (`0` failed) |
| Backend Unit Tests | `npm --prefix functions-animal-battle test` | **11 / 11 passed** (`0` failed) |
| Backend Emulator Integration Tests | `npm --prefix functions-animal-battle run test:emulator` | **5 / 5 passed** (`0` failed) |
| Combat Core JVM Tests | `./gradlew :combat-core:test` | **7 / 7 passed** (`0` failed, `0` skipped) |
| App Unit & Robolectric Tests | `./gradlew :app:testDebugUnitTest` | **88 / 88 passed** (`0` failed, `0` skipped) |
| Debug APK Assembly | `./gradlew :app:assembleDebug` | **BUILD SUCCESSFUL** |

---

## 7. Debug APK Artifact

- **Path:** `app/build/outputs/apk/debug/app-debug.apk`
- **Size:** `47,021,907` bytes
- **SHA-256:** `147c04c6f258d57dc5e22021a2bd75f66541a1bdac22880288a83071330f474f`

---

## 8. Safety & Scope Confirmation

- No Firestore rules or Cloud Functions were deployed.
- No changes were made to the Phase 3C security hardening, Sogo Chat and Meet database, or billing configuration.
- No harmless warnings were hidden or suppressed.
