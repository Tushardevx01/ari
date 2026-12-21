# ARI Release Notes — v0.1.0 (Production Readiness Milestone)

**Target Package**: `tech.tushardevx01.ari` | **Minimum Android SDK**: API 29 | **Target SDK**: API 37

---

## Highlights

### 1. Unified Multi-Page Material 3 UI System
- Harmonized visual identity across **SplashScreen**, **HomeScreen**, **AssistantScreen** (Empty Luminous Orb stage + Active Chat stream), **SettingsScreen**, and modal bottom sheets.
- Distinct **Dark Navy/Electric-Cyan** (default) and **Ice-Blue/Pure-White Light** theme palettes featuring soft ambient top glow washes, elevated rounded `22dp` cards, gradient pill actions, luminous frosted Voice Orb, and one-tap reply copying.

### 2. Multi-Provider AI & Resilience
- Backend TypeScript router (`backend/`) supporting **Google Gemini** (`gemini-3-flash-preview` in prod env config) and **Groq** (`openai/gpt-oss-120b`) over Server-Sent Events (SSE).
- Configurable Auto routing, pre-stream fallback, coroutine/OkHttp/socket cancellation propagation, and Neon PostgreSQL conversation persistence.

### 3. Production Security & Observability Hardening
- Option A private access-code auth issuing short-lived HS256 tokens stored on-device with Android Keystore AES-256-GCM encryption.
- Added `X-Request-Id` trace correlation, `GET /api/ready` database readiness probe + non-secret telemetry metrics, Neon-backed distributed session revocation & atomic fixed-window rate limiting (migration `0002_mean_venus.sql`), and secret-redacting structured logs.
- Zero secrets embedded in `BuildConfig`, source files, or compiled Debug/R8 Release APKs.

### 4. Private File Attachments (Cloudflare R2 Ready)
- Complete attachment selection (`OpenMultipleDocuments`), 25 MiB & 10-MIME validation, progress streaming, download/open via `FileProvider`, and delete confirmation UI.
- Hardened AWS SDK v3 S3/R2 SigV4 presigning (`WHEN_REQUIRED` checksum mode, cryptographically pinned `content-type`, `content-length`, and optional `x-amz-checksum-sha256` headers), plus `CRON_SECRET`-protected pending upload cleanup (`/api/cron/cleanup-pending`).

### 5. Offline Commands & Explicit Voice Interaction
- Deterministic on-device commands (`/help`, `/time`, `/date`, `/status`, `/device`, `/clear`) operate cleanly offline with live connectivity status tracking (`AndroidConnectivityMonitor`).
- Explicit tap-triggered `SpeechRecognizer` Speech-to-Text and preference-driven `TextToSpeech` spoken replies (`AndroidVoiceController`) with no wake-word listener or background microphone capture.

---

## Known Release Prerequisites (External Cloud / Signing Setup Required)
1. Approve and run `npm run db:migrate` in `backend/` to apply migrations `0000`–`0002` on Neon (`neondb`).
2. Create a private Cloudflare R2 bucket and configure `R2_*` env vars.
3. Link and deploy `backend/` on Vercel with production environment variables.
4. Configure a private Android release keystore to produce the final signed `app-release.apk` (unsigned R8-minified APK verified cleanly).
