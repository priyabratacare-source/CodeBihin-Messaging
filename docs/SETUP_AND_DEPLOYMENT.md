# CodeBihin — Complete Setup, Configuration & Deployment Guide

> **Existing Firebase Project:** `codebihin-messaging` (Project `#849465329627`)  
> **Firestore Database:** `nam5`  
> **Authorized Owner Account:** `priyabratapatra2007@gmail.com`  
> **Android Package:** `in.codebihin.messaging`  
> **Owner Portal Domain:** `owner.messaging.codebihin.in`

---

## 1. Prerequisites & Missing Configuration Identified During Audit
1. **Google Cloud Account Switch (Required for live deployment):**  
   The connected session account during generation did not have IAM access to `codebihin-messaging`. Deploy commands must be run signed in as **`priyabratapatra2007@gmail.com`**.
2. **Firebase Console — SHA-1 & Google Sign-In OAuth (`app/google-services.json`):**  
   The existing `app/google-services.json` has `"oauth_client": []` and `"other_platform_oauth_client": []`. To enable Android Credential Manager Google Sign-In:
   - Open Firebase Console → **Project Settings → General → Your apps → Android (`in.codebihin.messaging`)**.
   - Add your **debug SHA-1** and **release SHA-1** fingerprints (`keytool -list -v -keystore ...`).
   - Enable **Authentication → Sign-in method → Google**, **Email/Password**, and **Phone**.
   - Download the updated `google-services.json` into `app/google-services.json`.
   - Copy the **Web Client ID** (`*.apps.googleusercontent.com`) and set it in `gradle.properties` (or CI secret):
     ```properties
     CODEBIHIN_WEB_CLIENT_ID=<YOUR_WEB_CLIENT_ID>
     ```
3. **Firebase Blaze Plan & Budget Alerts:**  
   Cloud Functions v2, Secret Manager, and Google Cloud KMS require the **Blaze (pay-as-you-go)** billing plan.
   - Enable Blaze billing on `codebihin-messaging`.
   - Set **Google Cloud Billing → Budgets & alerts** (e.g. ₹200 / \$5 monthly threshold alerts at 50%, 90%, 100%).

---

## 2. Google Cloud KMS Key Ring & Rotation Setup
Run under `priyabratapatra2007@gmail.com`:
```bash
gcloud services enable cloudkms.googleapis.com secretmanager.googleapis.com cloudfunctions.googleapis.com --project=codebihin-messaging --quiet

gcloud kms keyrings create codebihin-keyring \
  --location=nam5 --project=codebihin-messaging --quiet

gcloud kms keys create messages-kek \
  --location=nam5 \
  --keyring=codebihin-keyring \
  --purpose=encryption \
  --rotation-period=90d \
  --next-rotation-time="$(date -u -d '+90 days' +%Y-%m-%dT%H:%M:%SZ)" \
  --project=codebihin-messaging --quiet
```
Resource path:
```
projects/codebihin-messaging/locations/nam5/keyRings/codebihin-keyring/cryptoKeys/messages-kek
```
Grant the Cloud Functions runtime service account `roles/cloudkms.cryptoKeyEncrypterDecrypter` ONLY on that key (least privilege).

---

## 3. Configure Secret Manager (`PHONE_HMAC_SECRET`) & Deploy Backend
```bash
# Generate a strong 32-byte random secret for HMAC-SHA256 phone hashing
openssl rand -hex 32 | npx -y firebase-tools@latest functions:secrets:set PHONE_HMAC_SECRET --project codebihin-messaging

# Create functions/.env (DO NOT commit secrets)
cat <<EOF > functions/.env
KMS_KEY_RESOURCE=projects/codebihin-messaging/locations/nam5/keyRings/codebihin-keyring/cryptoKeys/messages-kek
EOF

# Install & verify backend dependencies
cd functions && npm install && npm run lint && cd ..

# Deploy Firestore rules, indexes, and Cloud Functions v2
npx -y firebase-tools@latest deploy --only firestore:rules,firestore:indexes,functions --project codebihin-messaging --non-interactive
```

---

## 4. Provision the Owner Custom Claim (`owner: true`)
Sign in once on `owner.messaging.codebihin.in` (or Firebase Auth) with `priyabratapatra2007@gmail.com` so the Auth user exists. Then run locally (never commit the service account JSON!):
```bash
GOOGLE_APPLICATION_CREDENTIALS=/secure/local/codebihin-sa.json \
  node functions/scripts/set-owner-claim.js
```
After running, sign out and back into the Owner Portal so the fresh ID token carries `{ owner: true }`.

---

## 5. Google Drive OAuth (`drive.file` scope)
1. In Google Cloud Console → **APIs & Services → Library**, enable **Google Drive API**.
2. Configure **OAuth Consent Screen** (External or Testing) with ONLY the narrow scope:
   - `https://www.googleapis.com/auth/drive.file`
3. Add Android OAuth client(s) matching package `in.codebihin.messaging` and your debug/release SHA-1 fingerprints.
4. No Drive tokens are ever stored in Firestore; each user uploads profile photos and AES-256-GCM backups strictly into their own Drive.

---

## 6. Owner Website — GitHub Pages & Custom Domain
1. Create GitHub repo: `priyabratacare-source/CodeBihin-Owner`.
2. Push the generated `/home/antigravity/CodeBihin-Owner` directory to `main`:
   ```bash
   git init && git add . && git commit -m "Initial CodeBihin Owner control portal"
   git branch -M main
   git remote add origin https://github.com/priyabratacare-source/CodeBihin-Owner.git
   git push -u origin main
   ```
3. In GitHub → **Settings → Pages**:
   - Source: **GitHub Actions**
   - Custom domain: `owner.messaging.codebihin.in` (matches `CNAME`)
   - Enable **Enforce HTTPS**.
4. In your DNS provider for `codebihin.in`, add:
   - Type: `CNAME` | Name: `owner.messaging` | Value: `priyabratacare-source.github.io`
5. In Firebase Console → **Authentication → Settings → Authorized domains**, add:
   - `owner.messaging.codebihin.in`

---

## 7. Android Debug & Signed Release APK Build
Debug APK:
```bash
gradle --no-daemon assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```
Signed Release APK:
1. Generate an upload keystore **outside** Git:
   ```bash
   keytool -genkeypair -v -keystore ~/codebihin-release.jks -alias codebihin -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Configure `signingConfigs.release` via environment variables / local `keystore.properties` (gitignored!).
3. Build release:
   ```bash
   gradle --no-daemon assembleRelease
   # Output: app/build/outputs/apk/release/app-release.apk
   ```
4. Register the release SHA-1 in Firebase Console so Credential Manager Google Sign-In & Drive OAuth work in release builds.

---

## 8. Firestore Rules Emulator Testing
```bash
cd firebase/tests && npm install && cd ../..
npx -y firebase-tools@latest emulators:exec --only firestore "node --test firebase/tests/firestore.rules.test.js"
```
