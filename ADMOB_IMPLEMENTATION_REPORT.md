# ANIMAL BATTLE ONLINE — Google AdMob Monetization Implementation Report

> **STATUS: VERIFIED IDs CONFIGURED FOR RELEASE — MONETIZATION IS NOT LIVE YET.**  
> The owner-authorized AdMob App ID (`ca-app-pub-9786472984542330~9189990963`) is configured in `AndroidManifest.xml`, and the owner-authorized production ad unit IDs are bound exclusively to the **`release`** build type. The **`debug`** build type and all automated tests strictly request **Google's official test ad unit IDs** (`ADMOB_IS_TEST_MODE = true`) so no live ads are requested during development or testing. The app has **not** been published, no Firebase rules or backend resources were modified, `:combat-core` remains pure Kotlin, and `com.sogo.chatandmeet` was not touched.

---

## 1. Executive Summary

- **Target Application:** `com.aistudio.animalbattle.kxmpzq` (namespace `com.example`, `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36.1`)
- **Publisher ID:** `pub-9786472984542330`
- **Configured AdMob App ID:** `ca-app-pub-9786472984542330~9189990963` (verified in both `debug` and merged `release` `AndroidManifest.xml`)
- **Configured Release Banner Ad Unit ID:** `ca-app-pub-9786472984542330/3207549893`
- **Configured Release Interstitial Ad Unit ID:** `ca-app-pub-9786472984542330/5474620589`
- **Debug / Test Runtime Ad Unit IDs (Official Google Test Units):**
  - Banner: `ca-app-pub-3940256099942544/9214589741`
  - Interstitial: `ca-app-pub-3940256099942544/1033173712`
- **Build Verification:** `compile_applet` succeeded (`Build succeeded - the applet is compiled`); `:app:generateReleaseBuildConfig` and `:app:processReleaseMainManifest` succeeded (no release APK/AAB signed or published).
- **Test Result:** **74/74 tests passed** (`0` failures, `0` errors, `0` skipped) across `:combat-core` (`7`) and `:app` (`67`).
- **Backups Verified:**
  - `.build-outputs/backup_admob_20261218T211300Z/` (`8/8` OK)
  - `.build-outputs/backup_admob_prod_ids_20261218T212646Z/` (`4/4` OK)

---

## 2. SDK & Dependency Configuration

Added strictly to `:app` (via `gradle/libs.versions.toml` and `app/build.gradle.kts`):

| Library | Coordinate | Version | Module |
| :--- | :--- | :--- | :--- |
| Google Mobile Ads SDK | `com.google.android.gms:play-services-ads` | `25.6.0` | `:app` only |
| Google UMP SDK | `com.google.android.ump:user-messaging-platform` | `4.0.0` | `:app` only |

### Compiler Deprecation Note (`play-services-ads:25.6.0`)

During `:app:compileDebugKotlin`, the compiler emits two deprecation warnings on `AdaptiveBannerBar.kt`:

```text
w: AdaptiveBannerBar.kt:198:16 'static fun getCurrentOrientationAnchoredAdaptiveBannerAdSize(p0: Context, p1: Int): AdSize' is deprecated.
w: AdaptiveBannerBar.kt:216:24 'static fun getCurrentOrientationAnchoredAdaptiveBannerAdSize(p0: Context, p1: Int): AdSize' is deprecated.
```

In `play-services-ads:25.6.0`, `getCurrentOrientationAnchoredAdaptiveBannerAdSize` is deprecated in favor of `getLargeAnchoredAdaptiveBannerAdSize` (taller rich-media/video banners). It is intentionally retained to keep the banner compact (~50–60 dp) and avoid crowding navigation or gameplay.

### Pure-Kotlin `:combat-core` Verification

- Import scan (`play.services.ads`, `google.android.gms.ads`, `google.android.ump`, `android.` in `combat-core/src`): **CLEAN**.
- `:combat-core` `compileClasspath`: strictly `org.jetbrains.kotlin:kotlin-stdlib:2.4.21` (transitive `org.jetbrains:annotations:13.0`).

---

## 3. Verified BuildConfig & Manifest Configuration

In `app/build.gradle.kts`, `resolveAdMobId(key, fallback)` reads Gradle properties → environment variables → owner-authorized defaults (without modifying `signingConfigs` or `signingConfig` assignments).

### Generated `BuildConfig` Verification

| Field | `debug` BuildConfig (Dev / Tests) | `release` BuildConfig (Production Config) |
| :--- | :--- | :--- |
| `ADMOB_PUBLISHER_ID` | `"pub-9786472984542330"` | `"pub-9786472984542330"` |
| `ADMOB_APP_ID` | `"ca-app-pub-9786472984542330~9189990963"` | `"ca-app-pub-9786472984542330~9189990963"` |
| `ADMOB_BANNER_AD_UNIT_ID` | `"ca-app-pub-3940256099942544/9214589741"` *(test)* | `"ca-app-pub-9786472984542330/3207549893"` |
| `ADMOB_INTERSTITIAL_AD_UNIT_ID` | `"ca-app-pub-3940256099942544/1033173712"` *(test)* | `"ca-app-pub-9786472984542330/5474620589"` |
| `ADMOB_IS_TEST_MODE` | `true` | `false` |
| `ADMOB_PROD_BANNER_AD_UNIT_ID` | `"ca-app-pub-9786472984542330/3207549893"` | `"ca-app-pub-9786472984542330/3207549893"` |
| `ADMOB_PROD_INTERSTITIAL_AD_UNIT_ID` | `"ca-app-pub-9786472984542330/5474620589"` | `"ca-app-pub-9786472984542330/5474620589"` |

### Merged `release` `AndroidManifest.xml` Verification

- `com.google.android.gms.ads.APPLICATION_ID` = `ca-app-pub-9786472984542330~9189990963`
- `com.google.android.gms.ads.flag.OPTIMIZE_INITIALIZATION` = `true`
- `com.google.android.gms.ads.flag.OPTIMIZE_AD_LOADING` = `true`
- App-declared permissions (`app/src/main/AndroidManifest.xml`): strictly `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE`.
- SDK-merged permissions observed in `processReleaseMainManifest`: `com.google.android.gms.permission.AD_ID`, `android.permission.ACCESS_ADSERVICES_AD_ID`, `android.permission.ACCESS_ADSERVICES_ATTRIBUTION`, `android.permission.ACCESS_ADSERVICES_TOPICS`, and `android.permission.FOREGROUND_SERVICE` (plus pre-existing auth/Firebase/biometric library permissions). Ensure these are reflected in Play Console's **Advertising ID** and **Data safety** declarations prior to release.

### ProGuard / R8 Rules (`app/proguard-rules.pro`)

- Safe `-keep public class` rules retained for `com.google.android.gms.ads.**`, `com.google.ads.mediation.**`, and `com.google.android.ump.**`.

---

## 4. Ad Placement Behavior & Privacy Implementation

### Anchored Adaptive Banner (`AdaptiveBannerBar.kt` + `MainActivity.kt`)

- Placed outside the active battle arena below `NavigationBar` inside an outer `Column(Modifier.navigationBarsPadding())` with `NavigationBar(..., windowInsets = WindowInsets(0, 0, 0, 0))` (and below the content pane in rail layout when not in battle).
- Completely omitted on `ROUTE_BATTLE` so joystick, buttons, HP bars, and fighter actions are never overlapped.
- Visually separated by a hairline divider and attribution label (`Ad • TEST` in debug/test mode, `Ad` in release mode).
- Width calculated dynamically via `BoxWithConstraints` with `AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize`, observes `ON_RESUME`/`ON_PAUSE`, calls `destroy()` on dispose, and collapses cleanly when offline, load-failed, SDK not ready, or consent missing.

### Loser-Only Post-Match Interstitials (`InterstitialEligibilityPolicy.kt` + `AdMobManager.kt` + `GameViewModel.kt`)

- Shown **exclusively** to the **losing player** after a **completed** match at a natural post-match transition (Hub return, Private Room lobby return, or `VS_AI` loss rematch/exit).
- Winners, draws, disputes, `TRAINING`, and active gameplay are strictly excluded; skipped evaluations never consume the preloaded interstitial.
- Duplicate impressions prevented by a bounded `LinkedHashSet` of 200 completed `matchId`s (`markMatchShown` runs before `show()` to prevent double-show races).
- Missing consent, offline state, load failure, or display failure (`onFailedToShow`) invoke the completion callback non-blockingly and immediately so match flow and navigation are never stalled.
- Load failures and `onFailedToShow` record `lastLoadFailureMs = clockMs()` and enforce a `15_000 ms` reload cooldown (`minReloadCooldownMs`) while preserving diagnostic error state.

### UMP Consent & Privacy (`AdConsentManager.kt` + `LeaderboardAndProfileScreen.kt`)

- `MobileAds.initialize` runs off the main thread (`Dispatchers.IO`) strictly after `consentManager.state.value.canRequestAds` is true.
- `TcfPrivacyEvaluator` inspects `IABTCF_TCString`, `IABTCF_PurposeConsents`, and `gad_rdp`; when personalization consent (Purposes 3/4) is missing or Restricted Data Processing is active, `AdRequestFactory.build(nonPersonalizedOnly = true)` attaches `AdMobAdapter` bundle `"npa" = "1"`.
- **"Privacy & Ad Settings"** card (`testTag("ad_privacy_card")`) in `ProfileAndHistoryTab` displays mode disclosure, consent status, and an **"Ad Privacy Options"** button (`testTag("ad_privacy_options_button")`, `48.dp` target) to reopen the UMP privacy options form.

---

## 5. Automated Test Results

Executed commands:

```bash
./gradlew :combat-core:compileKotlin :combat-core:test :app:testDebugUnitTest :app:generateReleaseBuildConfig :app:processReleaseMainManifest --rerun-tasks --console=plain
```

Result: **`BUILD SUCCESSFUL`** (exit code `0`). Exact counts from JUnit XML reports:

| Module | Test Class | Tests | Failures | Errors | Skipped | Time |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: |
| `:combat-core` | `com.example.battle.CombatCoreParityTest` | 7 | 0 | 0 | 0 | 0.304s |
| `:app` | `com.example.AdMobMonetizationTest` | 6 | 0 | 0 | 0 | 11.151s |
| `:app` | `com.example.BattleEngineTest` | 17 | 0 | 0 | 0 | 0.201s |
| `:app` | `com.example.ExampleRobolectricTest` | 10 | 0 | 0 | 0 | 6.267s |
| `:app` | `com.example.ExampleUnitTest` | 1 | 0 | 0 | 0 | 0.0s |
| `:app` | `com.example.Phase1APrivateRoomFlowTest` | 8 | 0 | 0 | 0 | 0.816s |
| `:app` | `com.example.Phase3ARobolectricValidationTest` | 4 | 0 | 0 | 0 | 2.509s |
| `:app` | `com.example.Phase3AValidationTest` | 9 | 0 | 0 | 0 | 0.528s |
| `:app` | `com.example.Phase3BR1SecurityAlignmentTest` | 5 | 0 | 0 | 0 | 0.04s |
| `:app` | `com.example.Phase3BR2SecurityAndGameplayTest` | 7 | 0 | 0 | 0 | 1.397s |
| **Total** | **10 test suites** | **74** | **0** | **0** | **0** | — |

`AdMobMonetizationTest` (6/6 passed) verifies:
1. Manifest configures verified App ID (`ca-app-pub-9786472984542330~9189990963`), `BuildConfig` stores verified publisher and release unit IDs, debug/test runtime strictly uses Google's official test ad unit IDs (`isTestMode == true`), optimization flags are enabled, and app-declared permissions remain minimal.
2. Banner visibility policy hides the banner in battle, offline, on error, and without consent.
3. Interstitial eligibility policy enforces loser-only, completed-match, non-gameplay, non-Training, consent, online, ad-available, and duplicate `matchId` rules.
4. `AdMobManager` handles offline consent refresh, load failure + cooldown throttling, privacy options + `npa=1`, winner exclusion without consuming ad, active gameplay blocking, single loser show + reload, duplicate suppression, banner state propagation, and non-blocking `onFailedToShow` error capture + cooldown.
5. `TcfPrivacyEvaluator` enforces non-personalized ads when personalization consent is missing or Restricted Data Processing is active.
6. `GameViewModel` emits `PendingLoserInterstitialEvent` strictly for defeats (`ONLINE_RANKED`, `PRIVATE_ROOM`, `VS_AI`) and never for wins, draws, or `TRAINING`.

---

## 6. Backup Checksums & File Inventory

### Verified Backups

| Backup Directory | Status |
| :--- | :--- |
| `.build-outputs/backup_admob_20261218T211300Z/` | `8/8 OK, 0 mismatches` |
| `.build-outputs/backup_admob_prod_ids_20261218T212646Z/` | `4/4 OK, 0 mismatches` |

*(All earlier backups—`backup_phase1a_20261218T120404Z`, `backup_phase1b_20261218T131221Z`, `backup_pre_phase2`, `backup_pre_r1`, `backup_pre_r1_patch`, and `backup_pre_r2_20261217T154329Z`—remain preserved.)*

### Modified & Created Files

| Path | Bytes | SHA-256 |
| :--- | ---: | :--- |
| `gradle/libs.versions.toml` | 7,559 | `53d7eff27225762523a8dd25b61a87ea452a54d90ba153474c0dc36586d4209d` |
| `app/build.gradle.kts` | 8,574 | `510473b151a6f7f80fa07ac905814ac0ccf2171ebe259ecef7e690cebf514da9` |
| `app/src/main/AndroidManifest.xml` | 1,667 | `b33c60ef9de7e5130446eb1a74e41804ff50ce0483bb5169e48367cc8f5644e9` |
| `app/proguard-rules.pro` | 1,037 | `5b8873a56213f4a4c6a4ae43cdf65eb5c9ffc24750603ab268ef279f899bf533` |
| `app/src/main/res/values/strings.xml` | 3,188 | `53b728f2b422648b39528f5476952ec9cc2fbc6b3fe25f2f5c9593963541f9ce` |
| `app/src/main/java/com/example/MainActivity.kt` | 37,300 | `630e0ace84ff026a278632bdacd6baef5a8e53f029ad5ac582a89f12a9c8fa6b` |
| `app/src/main/java/com/example/viewmodel/GameViewModel.kt` | 28,275 | `b3625a1de67ed213b6f95f818b54438abb4ab62cf9c6b9d5cd7c7566efff54b7` |
| `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` | 24,429 | `4349326cbabd71bfd1e01513259580340fc07d62b7716b2b2c897f63f47f8575` |
| `app/src/main/java/com/example/ads/AdConfig.kt` | 2,040 | `e48ef6242958325876bffe049ffca60ceea7278b7a1ac9d4804765fc89dee13b` |
| `app/src/main/java/com/example/ads/InterstitialEligibilityPolicy.kt` | 3,139 | `670f401cdc38d96227b3526904c696d46e764b04344a7ce8685fe5a3ed683ac6` |
| `app/src/main/java/com/example/ads/AdConsentManager.kt` | 7,191 | `38f5d33cd99ea6b3219840de15082dd99f429304c947636cfdaa142a21df54bd` |
| `app/src/main/java/com/example/ads/AdMobManager.kt` | 13,595 | `40f96ebc0a8c9d6fd3f357048bef9fab8bea4b5e459380ad8ab55517b150015b` |
| `app/src/main/java/com/example/ads/AdaptiveBannerBar.kt` | 8,616 | `1e3dabb732ed491c24024040b4dc8c3204d88e57d3f270173cd67b394b006a5e` |
| `app/src/test/java/com/example/AdMobMonetizationTest.kt` | 27,912 | `960529ca08c30c4e361b2bc8d4a80483322323d54c6a9b9ac0f509cddbe08064` |

---

## 7. Remaining Production Requirements (Do Not Claim Live Until Complete)

1. **AdMob Console App Readiness:** Link `com.aistudio.animalbattle.kxmpzq` to the Google Play listing in AdMob and wait for AdMob app verification/approval.
2. **`app-ads.txt`:** Publish `google.com, pub-9786472984542330, DIRECT, f08c47fec0942fa0` at the root of the developer website linked in Google Play and verify AdMob crawls it successfully.
3. **UMP Privacy Messages:** Publish applicable GDPR/CPRA/regional consent forms in AdMob **Privacy & Messaging** and ensure the live privacy policy covers AdMob, consent, and advertising identifiers.
4. **Google Play Console Declarations:** Declare **"Contains ads: Yes"**, update **Data safety**, and declare **`AD_ID` / AdServices usage** (merged automatically by `play-services-ads`).
5. **Physical Device QA (with Registered Test Devices):** Verify real-device adaptive banner layout, UMP form flow, non-personalized fallback, offline resilience, and loser-only interstitial pacing on release-configured builds using registered test device IDs before rollout.
6. **Release Signing & Owner Approval:** Build, sign, inspect, and publish the release bundle only after explicit owner approval.
