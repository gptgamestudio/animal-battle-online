# Animal Battle Online — Secrets, Variables, Security Rules, AdMob & Search Policy

> **Never commit private keys, keystores, passwords, service account JSON files, or `app/google-services.json` into Git.**
> Configure them only in **GitHub Secrets / Environments** (and AI Studio **Secrets** panel for any future private API keys).

---

## 1. GitHub Repository **Secrets** (`Settings → Secrets and variables → Actions → Secrets`)

| Scope | Secret Name | Source / Purpose |
| --- | --- | --- |
| Repository Secret | `GOOGLE_SERVICES_JSON_BASE64` | Base64 of updated `app/google-services.json` (contains both debug + release SHA-1 for `com.aistudio.animalbattle.kxmpzq`) |
| Repository Secret *(recommended for CI Google Sign-In)* | `DEBUG_KEYSTORE_BASE64` | Base64 of the registered AI Studio `debug.keystore` (`SHA-1: 06:0A:90:71:...`) so GitHub Pages/Releases debug APKs can pass Google Sign-In |
| Environment: `release` | `RELEASE_KEYSTORE_BASE64` | Base64 of your upload keystore (`my-upload-key.jks`) |
| Environment: `release` | `STORE_PASSWORD` | Keystore password for `my-upload-key.jks` |
| Environment: `release` | `KEY_PASSWORD` | Key password for alias `upload` |
| Environment: `release` *(optional override)* | `ADMOB_APP_ID` | Production AdMob App ID (defaults to `ca-app-pub-9786472984542330~4942492290` in `app/build.gradle.kts`) |
| Environment: `release` *(optional override)* | `ADMOB_BANNER_AD_UNIT_ID` | Production Banner Unit ID (defaults to `ca-app-pub-9786472984542330/5708779058`) |
| Environment: `release` *(optional override)* | `ADMOB_INTERSTITIAL_AD_UNIT_ID` | Production Interstitial Unit ID (defaults to `ca-app-pub-9786472984542330/1881214687`) |
| Environment: `firebase-production` | `FIREBASE_SERVICE_ACCOUNT_JSON` | Private key JSON from Firebase Console → Service accounts (required for manual rules/functions deploy workflows) |

---

## 2. GitHub Repository **Variables** (`Settings → Secrets and variables → Actions → Variables`)

Non-secret public configuration values for reference and automation:

| Variable Name | Exact Value |
| --- | --- |
| `FIREBASE_PROJECT_ID` | `gen-lang-client-0431487205` |
| `FIRESTORE_DATABASE_ID` | `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` |
| `ANDROID_PACKAGE_NAME` | `com.aistudio.animalbattle.kxmpzq` |
| `ADMOB_PUBLISHER_ID` | `pub-9786472984542330` |
| `OWNER_ADMIN_EMAIL` | `gptgamestudioph@gmail.com` |
| `PAGES_SITE_URL` | `https://gptgamestudio.github.io/animal-battle-online/` |

*Note: `.env.example` intentionally leaves `GEMINI_API_KEY` commented out because this app does not call the Gemini API. Keeping it commented preserves unrestricted APK sharing.*

---

## 3. Admin Gmail-Only Access (`gptgamestudioph@gmail.com`)

Real authorization is enforced across **four independent layers**:

1. **Cloud Firestore (`firestore.rules`):** `isOwnerAdmin()` checks `request.auth != null && request.auth.token.email == 'gptgamestudioph@gmail.com' && request.auth.token.email_verified == true`. Only this verified account can create or update `/appConfig/global` (`autoArenaDefault`, `allowedStages`, `newFeaturesEnabled`, `maintenanceMode`). Deletes and collection lists are denied.
2. **Android App (`OwnerAccess.kt`):** The **Owner Controls (Verified)** card in *Ranks → Profile & History* only appears for the verified `gptgamestudioph@gmail.com` Google account. All actual writes are still verified by `firestore.rules`.
3. **GitHub Repository & Environments:**
   - Keep `gptgamestudio/animal-battle-online` **private**.
   - Enable **Branch protection** on `main` (require status checks + owner review).
   - In **`Settings → Environments`**, enable **Required reviewers** on both **`release`** and **`firebase-production`** set strictly to the owner account.
4. **Firebase / Google Cloud IAM:** Keep **`gptgamestudioph@gmail.com`** as the sole project **Owner** in Firebase Console (`gen-lang-client-0431487205`). Do not touch `com.sogo.chatandmeet`.

---

## 4. Firestore Security Rules Policy Summary (`firestore.rules`)

- **Global default deny** on all unmatched paths.
- **`/users/{uid}` & `/users/{uid}/battles/{battleId}`:** Owner-only read; all writes server-exclusive via Cloud Functions.
- **`/presence/{uid}`:** Signed-in list requires `lobbyVisible == true`; users may only toggle their own `online`/`offline` availability.
- **`/invites/{inviteId}`:** Sender/recipient read only; creates/updates server-exclusive.
- **`/matches/{matchId}`:** Strictly 2-player (`memberUids.size() == 2`); clients can only update their own combat sync slot fields with monotonic `seq`, bounded HP/X/Y/Super, and server timestamps.
- **`/leaderboard/{uid}`:** Signed-in read-only (`rankPoints >= 0`); writes server-exclusive.
- **`/privateRoomLookup`, `/rateLimits`, `/pairCooldowns`, `/anticheatFlags`, `/userRestrictions`:** Server-exclusive (client read/write denied).
- **`/appConfig/global`:** Signed-in `get` allowed; `create`/`update` strictly restricted to verified `gptgamestudioph@gmail.com` with strict schema validation (only the 6 valid `ArenaStage` IDs allowed).

---

## 5. Google AdMob & Play Store Compliance

- **Verified `app-ads.txt` entry** (in root `app-ads.txt` and auto-published by GitHub Pages):
  ```text
  google.com, pub-9786472984542330, DIRECT, f08c47fec0942fa0
  ```
- **Ad unit separation:** `debug` builds strictly use Google official **test** AdMob IDs (`ADMOB_IS_TEST_MODE = true`); `release` builds use production IDs (`pub-9786472984542330`).
- **Consent & placement:** Google UMP consent gating, retry cooldown, atomic double-show prevention, loser-only interstitials, and zero ads during active gameplay.

---

## 6. Google Search Sitemap, `robots.txt` & Privacy Policy URLs

Static source files live in [`docs/pages/`](./pages/) and are auto-bundled to GitHub Pages by `.github/workflows/auto-deploy-pages.yml`:

| Resource | Live URL (once GitHub Pages is set to *Source: GitHub Actions*) |
| --- | --- |
| Download Portal | `https://gptgamestudio.github.io/animal-battle-online/` |
| Google Search & Image Sitemap | `https://gptgamestudio.github.io/animal-battle-online/sitemap.xml` |
| `robots.txt` | `https://gptgamestudio.github.io/animal-battle-online/robots.txt` |
| AdMob `app-ads.txt` | `https://gptgamestudio.github.io/animal-battle-online/app-ads.txt` |
| Privacy Policy (for Play Console & AdMob) | `https://gptgamestudio.github.io/animal-battle-online/privacy-policy.html` |

*Submit `sitemap.xml` inside **Google Search Console** after enabling GitHub Pages.*
