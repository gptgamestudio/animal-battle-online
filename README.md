# Animal Battle Online

![Animal Battle Online — Solar Lion vs Titan Elephant](./docs/store/feature-graphic.jpg)

2.5D armored animal fighting game built with **Kotlin / Jetpack Compose**, a pure Kotlin `:combat-core` module, **Firebase Cloud Functions (Node.js 22 / TypeScript)**, and **Cloud Firestore**.

---

## Featured Fighters & Play Store Visuals

![Animal Battle Online — 10 Wild Fighters Lineup](./docs/store/fighter-roster.jpg)

| Solar Lion | Titan Elephant |
| :---: | :---: |
| ![Solar Lion Portrait](./app/src/main/res/drawable-nodpi/lion_portrait.png) | ![Titan Elephant Portrait](./app/src/main/res/drawable-nodpi/elephant_portrait.png) |
| Striker • 16 Sprite Sheets | Bruiser • 16 Sprite Sheets |

---

## Test APK Download & Links

| Resource | Link / Location |
| --- | --- |
| **GitHub Releases Debug APK (Rolling)** | [Download `latest-debug`](https://github.com/gptgamestudio/animal-battle-online/releases/tag/latest-debug) *(auto-published on push to `main` by `auto-deploy-pages.yml`)* |
| **GitHub CI Debug APK (Auto-Updated)** | [Open CI Runs](https://github.com/gptgamestudio/animal-battle-online/actions/workflows/ci.yml) → click latest green run → Artifacts → **`animal-battle-online-debug-apk`** |
| **Pages Bundle (APK + Sitemap + `app-ads.txt`)** | [Open Auto-Build Runs](https://github.com/gptgamestudio/animal-battle-online/actions/workflows/auto-deploy-pages.yml) → Artifacts → **`animal-battle-online-pages-bundle`** |
| **Official Signed Releases** | [GitHub Releases](https://github.com/gptgamestudio/animal-battle-online/releases) *(populated when a `v*.*.*` tag is pushed)* |
| **GitHub Pages Portal URL** | `https://gptgamestudio.github.io/animal-battle-online/` *(live once enabled in Settings → Pages → Source: GitHub Actions)* |
| **Local AI Studio File Explorer** | `ANIMAL_BATTLE_ONLINE_TEST.apk` (root directory, gitignored) |
| Build Type | Debug APK (Google official **test** AdMob ad unit IDs) |
| Package Name | `com.aistudio.animalbattle.kxmpzq` |
| File Size | ~47 MB |
| SHA-256 | `8fcbbbcaa5605d24a26fefbb33fc4c8eee659b169e6b729060d4c01edf97336d` |
| Built From | Latest source including all 10 clickable vertical animal fighters on Main Screen, **Loser-only interstitial → 5-4-3-2-1 Challenger Countdown → Auto AI Fighter**, upgraded auto-landscape arcade arena & Pause/Move Guide, **Auto Arena** default ON, **Owner Gmail-only** `/appConfig/global`, live green online player counter, and GitHub Releases APK publishing |

### Install on Android Device
1. Download `ANIMAL_BATTLE_ONLINE_TEST.apk` from the project file explorer (or from GitHub Releases `latest-debug` after pushing to `main`).
2. Enable **Install unknown apps** for your file manager/browser on Android.
3. Install and launch **Animal Battle Online**. *(If an older build is already installed with a different signing key, uninstall it first.)*

### What You Can Play Right Now
- **After Google Sign-In:** Home Hub with **all 10 selectable animal fighters vertically scrollable & clickable**, Fighter Select/Upgrade, **Auto Arena** (app automatically picks the best arena per match), **VS AI**, **Training Mode**, all 6 Living 2.5D arenas (auto-landscape), joystick/A-B-C-D controls, Super Power VFX, Pause/Exit/Resume + Move Guide, Banner Ads (non-battle screens only), **Loser-only Interstitial → 5-4-3-2-1 Wait for Another Challenger → Auto AI**, clickable **FIGHT ONLINE** launcher, Ranks/Profile UI with live green online count, and **Owner Controls** (visible & writable strictly for verified `gptgamestudioph@gmail.com`).
- **Not yet live (requires owner deploy approval):** Updated Phase 3C `firestore.rules` (including owner-only `/appConfig/global`) and Cloud Functions (`functions-animal-battle`) have **not** been deployed to live Firebase yet, so full online PvP/matchmaking and live owner config saves depend on those live deployments.
- **Verification note:** Unit tests pass (`app`: `107/107` across 16 suites including `HomeFightersAndChallengerCountdownTest`, `ArcadeArenaAndPauseTest`, `AutoArenaAndOwnerAccessTest`, `OnlinePresenceAndFightOnlineTest`, `MainActivityStartupTest`, and `Phase3BR2SecurityAndGameplayTest`; `combat-core`: `7/7`; Cloud Functions: `11/11`). Local Firestore emulator execution requires JDK 25+ (configured in GitHub CI). Live device/emulator gameplay has not yet been tested inside this container.

*Note: `*.apk` is excluded by `.gitignore` so large binaries are not committed to Git. Once pushed to GitHub, `.github/workflows/ci.yml` and `.github/workflows/auto-deploy-pages.yml` automatically build fresh APKs as downloadable Actions artifacts (and publish to GitHub Pages once Pages is enabled).*

---

## Repository Structure

| Path | Description |
| --- | --- |
| `app/` | Android app module (`com.aistudio.animalbattle.kxmpzq`) |
| `combat-core/` | Pure Kotlin combat engine and deterministic unit tests |
| `functions-animal-battle/` | Isolated 2nd Gen Cloud Functions (`codebase: animal-battle`) |
| `firestore.rules` | Firestore security rules (scoped to Animal Battle Online DB) |
| `firestore.indexes.json` | Firestore composite indexes |
| `firestore.test.js` | Local Firestore emulator rules unit tests |
| `app-ads.txt` | Authorized digital sellers file for Google AdMob verification |
| `docs/store/` | Play Store & Google Search character showcase artwork (`feature-graphic.jpg`, `fighter-roster.jpg`) |
| `docs/pages/` | Static `privacy-policy.html`, Google Search/Image `sitemap.xml`, and `robots.txt` for GitHub Pages |
| `docs/SECRETS_VARIABLES_AND_POLICY.md` | Exact GitHub Secrets/Variables checklist, AdMob policy, security rules summary, and admin-only access guide |
| `.github/workflows/` | Automated CI, GitHub Pages auto-build portal, release, and manual Firebase deploy templates |

---

## Google AdMob `app-ads.txt` Setup

This project uses the verified publisher ID `pub-9786472984542330` (matching the existing `gptgamestudio/app-ads` repository and `app/build.gradle.kts`).

### Exact `app-ads.txt` Entry

```text
google.com, pub-9786472984542330, DIRECT, f08c47fec0942fa0
```

### Existing Repository Reference

- Existing file: `https://github.com/gptgamestudio/app-ads/blob/main/app-ads.txt`
- Local copy included in this repo: [`app-ads.txt`](./app-ads.txt)

### Important Root-Domain Rule for AdMob Crawlers

Google AdMob crawls `app-ads.txt` at the **root domain** of the Developer Website URL listed in your Google Play Console store listing:

- **Correct (user site root):** `https://gptgamestudio.github.io/app-ads.txt`  
  *(Host `app-ads.txt` in a repository named **`gptgamestudio.github.io`** with GitHub Pages enabled, OR attach a custom domain root such as `https://yourdomain.com/app-ads.txt`.)*
- **Note for project repos:** A project subpath URL like `https://gptgamestudio.github.io/app-ads/app-ads.txt` or `https://gptgamestudio.github.io/animal-battle-online/app-ads.txt` may **not** be crawled by AdMob because IAB `app-ads.txt` checks the domain root. Keep the Play Store Developer Website URL pointing to `https://gptgamestudio.github.io/` (or your custom domain) and place `app-ads.txt` at its root.

### Verify `app-ads.txt`

1. Open `https://<your-developer-domain>/app-ads.txt` in a browser — confirm it returns HTTP `200` and displays the exact line above as plain text.
2. In **Google Play Console** → **Store presence → Store settings**, set **Website** to `https://<your-developer-domain>`.
3. In **Google AdMob** → **Apps → View all apps → app-ads.txt**, wait up to **24 hours** (or trigger re-check) for status **Authorized / Verified**.

---

## Google Search Console & Sitemap Setup

When **GitHub Pages** is enabled (**Repository Settings → Pages → Build and deployment → Source: GitHub Actions**), `.github/workflows/auto-deploy-pages.yml` automatically publishes:

- `index.html` — Visual showcase portal with Play Store character artwork, Open Graph, Twitter Card, JSON-LD `VideoGame` structured data, and latest debug APK download link
- `assets/feature-graphic.jpg` & `assets/fighter-roster.jpg` — Character showcase art copied from `docs/store/`
- `app-ads.txt` — Copied from the repo root
- `robots.txt` — Points Googlebot directly to the live `sitemap.xml` URL
- `sitemap.xml` — Google Image Sitemap (`xmlns:image`) referencing the portal URL and character showcase images
- `build-info.json` — Build metadata (branch, commit SHA, timestamp, APK SHA-256)

### Example `sitemap.xml` (for a root site such as `https://gptgamestudio.github.io/`)

```xml
<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
  <url>
    <loc>https://gptgamestudio.github.io/</loc>
    <changefreq>weekly</changefreq>
    <priority>1.0</priority>
  </url>
  <url>
    <loc>https://gptgamestudio.github.io/animal-battle-online/</loc>
    <changefreq>daily</changefreq>
    <priority>0.8</priority>
  </url>
</urlset>
```

### Example `robots.txt`

```text
User-agent: *
Allow: /
Sitemap: https://gptgamestudio.github.io/sitemap.xml
```

### Submit Sitemap in Google Search Console

1. Go to [Google Search Console](https://search.google.com/search-console).
2. Click **Add property** and choose **URL prefix** (e.g., `https://gptgamestudio.github.io/animal-battle-online/` or `https://gptgamestudio.github.io/`) or **Domain** (if using a custom domain).
3. Verify ownership using **HTML file**, **HTML meta tag** (inside `index.html` `<head>`), or **DNS TXT record**.
4. Open **Indexing → Sitemaps**, enter `sitemap.xml`, and click **Submit**.
5. Confirm status shows **Success** and inspect your homepage URL to request indexing.

> **Important:** Do **not** submit a URL containing `google-services.json`, secrets, or private builds. On GitHub Free, GitHub Pages sites are **publicly accessible** even if the repository is private.

---

## Automated CI/CD Workflows

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| `.github/workflows/ci.yml` | Push (`main`, `feat/**`, `feature/**`, `fix/**`), PR to `main`, manual | Validates Gradle wrapper, runs `:combat-core:test`, `:app:testDebugUnitTest`, Functions lint/build/unit tests, Firestore rules emulator tests, builds debug APK + SHA-256, and uploads APK & `lib/` artifacts. |
| `.github/workflows/auto-deploy-pages.yml` | Push to `main`, manual | Runs tests, builds debug APK, packages `index.html`, `sitemap.xml`, `robots.txt`, and `app-ads.txt` as an Actions artifact (`animal-battle-online-pages-bundle`), and deploys automatically whenever GitHub Pages is enabled (skips deploy gracefully if not enabled yet). |
| `.github/workflows/release.yml` | Tag `v*.*.*` or manual | Runs full test gate first, builds signed release APK using GitHub Environment `release` secrets, and publishes to GitHub Releases. |
| `.github/workflows/deploy-firebase-rules.yml` | Manual only (`workflow_dispatch`) | Protected template requiring `firebase-production` approval and exact target DB ID confirmation. |
| `.github/workflows/deploy-firebase-functions.yml` | Manual only (`workflow_dispatch`) | Protected template requiring `firebase-production` approval and confirmation phrase; deploys only `functions:animal-battle`. |

---

## Security & Secrets Policy

Never commit:
- Keystores (`debug.keystore`, `debug.keystore.base64`, `*.jks`, `*.keystore`)
- Service account keys (`*firebase-adminsdk*.json`, `*service-account*.json`)
- Environment secrets (`.env`, API tokens, passwords)
- Firebase client config containing sibling app entries (`app/google-services.json`)

Provide optional/release credentials strictly via **GitHub Actions Secrets & Environments**:
- `GOOGLE_SERVICES_JSON_BASE64` (optional CI/release secret)
- `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD` (`release` environment; keystore alias must be `upload`)
- `FIREBASE_SERVICE_ACCOUNT_JSON` (`firebase-production` environment, manual-only deploys)
