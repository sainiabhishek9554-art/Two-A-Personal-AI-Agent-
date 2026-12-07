# Two AI — Free Lifetime APK Download Link & GitHub Pages Setup

Iss project mein aapke liye **GitHub Releases + GitHub Pages** ka poora setup ready kar diya gaya hai.

## Built-in Files Added
1. `docs/index.html` — Two AI ka dark-mode download landing page jo GitHub Pages par host hote hi automatically aapki repo ke **latest release `.apk`** se link ho jata hai.
2. `.github/workflows/release-apk.yml` — Optional one-click GitHub Action jo aapke push kiye code se `two-ai.apk` build karke GitHub Release me publish kar deta hai.

---

## Step-by-Step Setup (Sirf 3–4 Minutes)

### Step 1: Repo ko GitHub par Push / Upload karein
- AI Studio ke **Settings / Share → Push to GitHub** se apna project GitHub par ek **public** repository me push karein (ya nayi public repo banakar files upload karein).
- *(Optional)* Agar aapko apna source code private rakhna hai, toh ek alag khali **public** repo banayein aur usme sirf `docs/index.html` + GitHub Release `.apk` rakhein.

### Step 2: APK Publish karein (2 Aasaan Tarike)
- **Tarika A (Manual Drag & Drop — Sabse Fast):**
  1. AI Studio ke **Settings → Generate / Export APK** se signed `.apk` download karein (ya project ke `.build-outputs/app-debug.apk` ka use karein).
  2. File ko rename karke `two-ai.apk` naam dein.
  3. GitHub repo me **Releases → Create a new release** par jayein, tag `v1.0.0` dalein, `two-ai.apk` drag-drop karein aur **Publish release** dabaiye.
- **Tarika B (Auto-Build via GitHub Actions):**
  1. GitHub repo me **Actions → Build & Release Two AI APK → Run workflow** click karein.
  2. *(Optional Release Signing)* Agar Play/Production keystore se sign karwana ho toh repo **Settings → Secrets and variables → Actions** me `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD` add karein. Secrets na hone par workflow automatically `debug.keystore` se installable `two-ai.apk` release bana dega.

### Step 3: Free Download Website (GitHub Pages) On karein
1. GitHub repo me **Settings → Pages** par jayein.
2. **Source**: `Deploy from a branch` select karein.
3. **Branch**: `main` aur folder **`/docs`** select karke **Save** karein.
4. 1 minute me aapke dono lifetime links live ho jayenge:
   - **Download Landing Page:** `https://<username>.github.io/<repo-name>/`
   - **Direct Lifetime APK Link:** `https://github.com/<username>/<repo-name>/releases/latest/download/two-ai.apk`
