# Animal Battle Online — Auto-Deploy Status, Suggestions & Bug Report Template

> **Security Rule:** Never paste passwords, keystores (`.jks`), `google-services.json`, or Firebase Service Account JSON keys into chat, GitHub Issues, or Git commits.

---

## 1. What Auto-Updates on Every Push to `main` vs. Manual Owner Steps

| Component | Auto-Update? | How It Works |
| --- | --- | --- |
| App code, 10 fighters, Auto-Landscape Arena, UI, AdMob IDs | **YES** | Push to `main` → `ci.yml` & `auto-deploy-pages.yml` run tests & build APK |
| GitHub Hosting (Pages, `sitemap.xml`, `robots.txt`, `app-ads.txt`, `privacy-policy.html`) | **YES** *(once Pages is ON)* | `auto-deploy-pages.yml` deploys `_site/` automatically |
| Rolling Debug APK Download (`latest-debug` Release) | **YES** | `auto-deploy-pages.yml` uploads `animal-battle-online-debug.apk` + `.sha256` |
| Signed Play Store Release APK (`release.yml`) | **Manual tag / dispatch** | Triggered by pushing a `v*.*.*` tag or running `release.yml` (uses `release` environment secrets) |
| Firestore Security Rules (`firestore.rules`) | **Manual owner approval** | Run `deploy-firebase-rules.yml` with `firebase-production` secret (`gptgamestudioph@gmail.com`) |
| Cloud Functions (`functions-animal-battle`) | **Manual owner approval** | Requires Firebase **Blaze** plan + `deploy-firebase-functions.yml` |
| GitHub Secrets & Variables | **Manual (one-time)** | Added by owner in *Settings → Secrets and variables → Actions* |
| Google AdMob Dashboard & `app-ads.txt` verification | **Manual (one-time)** | Managed inside AdMob Console (`pub-9786472984542330`) |

---

## 2. Verified Public Project Identifiers (Safe to Reference)

- **Repo:** `gptgamestudio/animal-battle-online` (private)
- **Package Name:** `com.aistudio.animalbattle.kxmpzq`
- **Firebase Project ID:** `gen-lang-client-0431487205`
- **Firestore Database ID:** `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`
- **Cloud Functions Region:** `asia-east1` (codebase `animal-battle`)
- **Owner Admin Gmail:** `gptgamestudioph@gmail.com`
- **AdMob Publisher ID:** `pub-9786472984542330`
- **AdMob App ID:** `ca-app-pub-9786472984542330~4942492290`
- **AdMob Banner ID:** `ca-app-pub-9786472984542330/5708779058`
- **AdMob Interstitial ID:** `ca-app-pub-9786472984542330/1881214687`
- **GitHub Pages URL:** `https://gptgamestudio.github.io/animal-battle-online/`
- **Sitemap URL:** `https://gptgamestudio.github.io/animal-battle-online/sitemap.xml`

---

## 3. Copy-Paste Bug Report / Suggestion Template

```text
[TYPE]: Bug Report / Feature Suggestion / Security Update
[SCREEN / FEATURE]: (e.g., Main Screen / Online Lobby / Battle Arena / AdMob / Firebase)
[DEVICE & BUILD]: (e.g., Android 14 phone / Debug APK or GitHub Release v1.0.0)
[WHAT HAPPENED]:
(Describe clearly what you saw)

[EXPECTED BEHAVIOR]:
(Describe what should happen)

[ERROR LOG / SCREENSHOT]:
(Paste non-secret error text only — remove passwords/keys/tokens)

[SUGGESTED CHANGE]:
(Optional: what new feature or improvement you want next)
```
