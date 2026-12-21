# ARI Production Deployment Guide

This guide covers deploying the ARI backend to Vercel, provisioning Neon PostgreSQL and private Cloudflare R2 storage, and signing the private Android release APK.

> **Important**: Never commit `.env` files, release keystores (`.jks` / `.p12`), signing passwords, or `DATABASE_URL` to Git.

---

## 1. Prerequisites

1. Verified source on branch `main` passing all backend and Android checks.
2. Accounts/access for:
   - **Neon PostgreSQL** (`neondb` project/branch)
   - **Cloudflare R2** (dedicated private bucket + bucket-scoped API token)
   - **Vercel** (project linked with Root Directory = `backend`)
   - **Google AI Studio** (`GEMINI_API_KEY`) & **Groq Cloud** (`GROQ_API_KEY`)
3. Local Java 21 / Android SDK for release APK signing.

---

## 2. Database Migration (Neon PostgreSQL)

Confirm the target `DATABASE_URL` in `backend/.env` points to the intended `neondb` branch with `sslmode=require` before running migrations.

```bash
cd backend
# Inspect SQL files first:
ls drizzle/*.sql

# Apply pending additive migrations (0000, 0001, 0002):
npm run db:migrate
```

**Never** run `npm run db:push` against production databases. Verify post-migration tables (`conversations`, `messages`, `provider_attempts`, `file_objects`, `revoked_sessions`, `rate_limit_counters`) and `drizzle.__drizzle_migrations` rows cleanly in Neon SQL Editor or via read-only query.

---

## 3. Private Cloudflare R2 Bucket Setup

1. Open **Cloudflare Dashboard -> R2 Object Storage -> Create bucket**.
   - Recommended bucket name: `ari-attachments-prod` (or `ari-private`).
   - Location hint / region: auto/nearest region (client config uses `region: "auto"`).
2. Keep **Public Access (`r2.dev` subdomain & custom public domain)** **DISABLED**.
3. Create an **R2 API Token** (`Manage R2 API Tokens -> Create Account or User API Token`):
   - Permission: **Object Read & Write** scoped **only** to the ARI bucket.
   - Save `Access Key ID`, `Secret Access Key`, and Account ID (`<account_id>`).
   - Endpoint: `https://<account_id>.r2.cloudflarestorage.com`.
4. Leave CORS disabled unless a future browser client needs direct uploads; Android native OkHttp uploads directly via HTTPS without browser CORS headers.

---

## 4. Vercel Project Setup & Deployment

1. Import `https://github.com/Tushardevx01/ari.git` into **Vercel Dashboard** (do not create duplicate projects if already imported).
2. Set **Root Directory** to `backend`.
   - Framework Preset: `Other` (uses `backend/vercel.json`: `buildCommand: "npm run typecheck"`, Node runtime `@vercel/node@5`, `maxDuration: 60`).
3. Add **all Production environment variables** in **Project Settings -> Environment Variables** (see [environment-variables.md](environment-variables.md)):
   - `DATABASE_URL`
   - `ARI_ACCESS_CODE` (strong random 32+ character code)
   - `SESSION_SECRET` (random 64+ hex/base64 secret)
   - `CRON_SECRET` (random 32+ character secret for pending upload cleanup)
   - `GEMINI_API_KEY` and `GEMINI_MODEL=gemini-3-flash-preview`
   - `GROQ_API_KEY` and `GROQ_MODEL=openai/gpt-oss-120b`
   - `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET_NAME`, `R2_ENDPOINT`
   - `R2_UPLOAD_PRESIGN_TTL_SECONDS=300`, `R2_DOWNLOAD_PRESIGN_TTL_SECONDS=120`
   - `R2_MAX_FILE_SIZE_BYTES=26214400`, `STORAGE_RATE_LIMIT_MAX_REQUESTS=20`
4. Optional scheduled cleanup cron (in `backend/vercel.json` if desired on Vercel plan):
   ```json
   "crons": [
     { "path": "/api/cron/cleanup-pending", "schedule": "0 * * * *" }
   ]
   ```
   Vercel automatically supplies `Authorization: Bearer <CRON_SECRET>` when `CRON_SECRET` is configured in project env vars.
5. Deploy via Vercel Dashboard Git integration or `vercel --prod` from `backend/`.
6. Verify live endpoints immediately:
   - `GET https://<your-app>.vercel.app/api/health` -> HTTP `200`, `database: true`, `authConfigured: true`, `providers.gemini: true`, `providers.groq: true`, `storage.r2: true`.
   - `GET https://<your-app>.vercel.app/api/ready` -> HTTP `200`, `"ready": true`, `checks.database: "ok"`.

---

## 5. Android Signed Release APK Build

Release builds enable R8 code shrinking (`isMinifyEnabled = true`), resource shrinking (`isShrinkResources = true`), and strict HTTPS (`cleartextTrafficPermitted="false"`).

### Create Private Keystore (Local Only — Outside Git Repository)
```bash
mkdir -p ~/.ari-signing
keytool -genkeypair -v \
  -keystore ~/.ari-signing/ari-release.jks \
  -alias ari-release \
  -keyalg RSA -keysize 4096 -validity 10000
```
Back up `~/.ari-signing/ari-release.jks` securely in an encrypted password manager / vault.

### Wire Signing in Local `gradle.properties` (Not Tracked in Repo) or Configure `signingConfigs` Locally
Add signing configuration temporarily or via environment variables (`ARI_KEYSTORE_PATH`, `ARI_KEYSTORE_PASSWORD`, `ARI_KEY_ALIAS`, `ARI_KEY_PASSWORD`) during build, and optionally pass your production backend URL non-secretively:

```bash
JAVA_HOME=/home/tushardevx01/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 \
  ./gradlew assembleRelease -Pari.backendUrl=https://<your-app>.vercel.app
```

Verify APK signature before distribution:
```bash
$ANDROID_HOME/build-tools/*/apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
```
