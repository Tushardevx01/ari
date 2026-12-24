<div align="center">

```text
 █████╗ ██████╗ ██╗
██╔══██╗██╔══██╗██║
███████║██████╔╝██║
██╔══██║██╔══██╗██║
██║  ██║██║  ██║██║
╚═╝  ╚═╝╚═╝  ╚═╝╚═╝
```

### Personal AI Assistant · Native Android + Serverless Multi-Provider Backend

*Multi-Provider · Private Storage · Local-First Offline*

---

[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![TypeScript](https://img.shields.io/badge/TypeScript-5.9-3178C6?style=for-the-badge&logo=typescript&logoColor=white)](https://www.typescriptlang.org/)
[![Vercel](https://img.shields.io/badge/Vercel-Functions-000000?style=for-the-badge&logo=vercel&logoColor=white)](https://vercel.com/)
[![Neon](https://img.shields.io/badge/Neon-PostgreSQL-00E599?style=for-the-badge&logo=postgresql&logoColor=0A0D12)](https://neon.tech/)
[![Cloudflare R2](https://img.shields.io/badge/Cloudflare-R2%20Private-F38020?style=for-the-badge&logo=cloudflare&logoColor=white)](https://www.cloudflare.com/developer-platform/products/r2/)

</div>

---

## What is ARI?

> **ARI** (`tech.tushardevx01.ari`) is a native Android personal AI assistant built with **Kotlin** and **Jetpack Compose**, paired with a consolidated **Node.js / TypeScript** serverless control plane on **Vercel Functions**.

All AI keys, access codes, database credentials, and object storage credentials remain strictly on the backend — never embedded in the APK. The Android client communicates over HTTPS with short-lived Keystore-encrypted session tokens (`AES/GCM/NoPadding`), streams real-time SSE responses from **Google Gemini** and **Groq**, persists conversation history in **Neon PostgreSQL**, transfers private attachments directly to **Cloudflare R2** via SigV4 presigned URLs, and handles deterministic local commands offline.

---

## Core Capabilities

| Capability | Description |
|---|---|
| Ice-Blue & Gradient UI | Light-first UI (`#F3F7FD`, `#FFFFFF` cards, `#246BFD` → `#3CA3FF` accents) across Splash, Home Dashboard, Assistant, Settings & sheets, plus Dark/System modes |
| Multi-Provider AI Router | Routes across Google Gemini and Groq in `Auto`, `Gemini`, `Groq`, or `Local Only` modes with pre-stream automatic fallback |
| SSE Streaming & Cancellation | Incremental response rendering with client disconnect propagation via OkHttp + Kotlin Coroutines (`CoroutineStart.LAZY` lifecycle guard) |
| Neon Persistence | Server-side source of truth for conversations, messages, provider telemetry, distributed rate limits, and session revocations |
| Private R2 File Transfers | Direct Android ↔ Cloudflare R2 streaming via short-lived SigV4 presigned `PUT`/`GET` URLs with MIME/size validation & SHA-256 checksums |
| Offline Command Engine | Instant zero-network execution for `/help`, `/time`, `/date`, `/status`, `/device`, and `/clear` with live `ConnectivityManager` state |
| Explicit Voice Mode | Tap-triggered `SpeechRecognizer` input and `TextToSpeech` spoken replies (configurable rate/pitch/haptics); wake-word disabled |
| Backup & Release Hardening | `KeystoreSessionStore`, HTTPS-only release enforcement, private backup exclusions (`files/attachments/` & session cache), and fail-closed APK signing |

---

## Architecture

```mermaid
graph TD
    Android["ARI Android App (Kotlin / Compose)"]
    Vercel["Vercel Serverless Router (/api/index.ts)"]
    Neon[("Neon PostgreSQL (Drizzle ORM)")]
    R2[("Cloudflare R2 (Private Bucket)")]
    Gemini["Google Gemini API"]
    Groq["Groq API"]

    Android -- "HTTPS + Bearer JWT + SSE" --> Vercel
    Android -- "Direct Presigned PUT / GET (No Bearer Token)" --> R2
    Vercel -- "SQL / Pool / Migrations" --> Neon
    Vercel -- "HeadObject / DeleteObject / Presign" --> R2
    Vercel -- "Streaming Chat" --> Gemini
    Vercel -- "Streaming Chat" --> Groq
```

---

## Deep Architecture Flow

```mermaid
graph TD
    subgraph AndroidApp ["Native Android Client (MVVM + Clean Architecture)"]
        UI["Splash / Home / Assistant / Settings"]
        VM["AssistantViewModel & SettingsViewModel"]
        LocalCmd["LocalCommandEngine (/help, /time, /status...)"]
        AuthStore["KeystoreSessionStore (AES-256-GCM)"]
        NetClient["OkHttpAriBackendClient & OkHttpR2TransferClient"]
        FileGw["AndroidAttachmentFileGateway (FileProvider + Canonical Cleanup)"]
    end

    subgraph ServerlessBackend ["Backend API (Node.js 22 / TypeScript)"]
        Router["routeAriHttpRequest (backend/api/index.ts)"]
        Auth["Auth & Revocation + Distributed Rate Limiter"]
        AIRouter["AI Provider Router (Gemini / Groq + Pre-Stream Fallback)"]
        FileSvc["R2 Storage Service (SigV4 WHEN_REQUIRED + Zod Validation)"]
    end

    subgraph CloudInfra ["Cloud Infrastructure"]
        NeonDB[("Neon PostgreSQL")]
        Bucket[("Private R2 Bucket")]
        Providers["Gemini / Groq LLM APIs"]
    end

    UI --> VM
    VM --> LocalCmd
    VM --> AuthStore
    VM --> NetClient
    VM --> FileGw
    NetClient -- "POST /api/chat (SSE)" --> Router
    NetClient -- "GET/POST /api/files/*" --> Router
    NetClient -- "Direct Presigned PUT/GET" --> Bucket
    Router --> Auth
    Router --> AIRouter
    Router --> FileSvc
    Auth --> NeonDB
    AIRouter -- "Before First Delta Only" --> Providers
    AIRouter --> NeonDB
    FileSvc --> NeonDB
    FileSvc --> Bucket
```

---

## Tech Stack

### Android Application
- **Kotlin 2.2.10** + **Jetpack Compose** (`Material 3`, Compose BOM `2026.09.00`)
- **MVVM + Clean Architecture** (`core/`, `data/`, `domain/`, `presentation/`, `ai/`, `voice/`, `device/`, `permissions/`)
- **OkHttp 4.12.0** & **Kotlinx Serialization 1.7.3** — SSE streaming & strict HTTPS validation
- **Android Keystore (`AES/GCM/NoPadding`)** — encrypted short-lived session storage
- **Android SDK** — `minSdk 29`, `targetSdk 37`, Gradle Kotlin DSL (`AGP 9.4.0`, Gradle `9.6.0`)

### Backend Control Plane
- **Node.js 22.x** + **TypeScript 5.9**
- **Vercel Functions** — consolidated single-function entrypoint (`api/index.ts`, `maxDuration: 60`) with Vercel URL rewrites (`backend/vercel.json`)
- **Zod 4.6.7** — strict request/env schema validation & secret-redacting structured logger

### Data, Storage & AI
- **Neon PostgreSQL** + **Drizzle ORM 0.45.4** (additive SQL migrations `0000`–`0002`)
- **Cloudflare R2** via **@aws-sdk/client-s3** + **@aws-sdk/s3-request-presigner** (`WHEN_REQUIRED` checksums, signed `content-type` / `content-length` / optional `x-amz-checksum-sha256`)
- **Google Gemini** (`gemini-3-flash-preview` in prod env; `gemini-3.6-flash` code fallback default) & **Groq** (`openai/gpt-oss-120b`)

---

## Repository Layout

```text
ari/
├── app/
│   ├── proguard-rules.pro                 # R8 keep rules for BuildConfig & serialization
│   └── src/
│       ├── debug/res/xml/                 # Debug loopback HTTP exception for 10.0.2.2 / localhost
│       ├── main/
│       │   ├── AndroidManifest.xml        # INTERNET, ACCESS_NETWORK_STATE, runtime RECORD_AUDIO, FileProvider
│       │   ├── res/xml/                   # Release HTTPS-only config, FileProvider paths, backup exclusions
│       │   └── java/tech/tushardevx01/ari/
│       │       ├── ai/                    # OkHttpAriBackendClient, SseEventParser, BackendUrlValidator, AiProviderRouter
│       │       ├── core/                  # AppContainer DI, AriColors/AriTheme/AriTypography, AriIcons, AriBrandMark
│       │       ├── data/                  # KeystoreSessionStore, OkHttpR2TransferClient, FileGateway, prefs & cache
│       │       ├── device/                # AndroidConnectivityMonitor, AndroidDeviceInfoProvider
│       │       ├── domain/                # LocalCommandEngine, use cases, repository interfaces & models
│       │       ├── permissions/           # AriPermissionInspector
│       │       ├── presentation/          # SplashScreen, HomeScreen, AssistantScreen, SettingsScreen, AriNavGraph
│       │       └── voice/                 # AndroidVoiceController (STT/TTS), VoiceStateMachine
│       └── test/                          # 43 JVM unit tests across 10 suites
├── backend/
│   ├── api/index.ts                       # Consolidated Vercel Functions HTTP handler
│   ├── drizzle/                           # Migrations 0000, 0001, 0002 + Drizzle meta snapshots
│   ├── public/robots.txt                  # Output directory assets for Vercel static check
│   ├── src/                               # AI providers, router, auth, rate limiter, Neon repos, R2 service, http/router
│   ├── test/                              # 46 automated tests across 9 suites
│   ├── package.json
│   └── vercel.json                        # /api/* -> /api/index rewrite, maxDuration: 60, cron (0 3 * * *)
├── docs/                                  # Architecture, DB, storage, deployment, security, benchmarks & ops guides
├── build.gradle.kts
├── gradle.properties                      # Default production backend URL (ari.backendUrl)
└── settings.gradle.kts
```

---

## Local & Release Setup

### Prerequisites

```text
Node.js     >= 22.x (backend runtime & typecheck/tests)
JDK         >= 17 (Android Gradle build)
Android SDK API 29–37 (compileSdk / targetSdk 37, Build Tools 36.0.0)
```

### 1. Backend Development & Tests

```bash
cd backend
npm install
npm run typecheck
npm run build
npm test
npm run dev           # Local dev server on http://127.0.0.1:3001 (uses backend/.env)
```

### 2. Android Debug Build & Unit Tests

```bash
./gradlew testDebugUnitTest assembleDebug
```

### 3. Private Signed Android Release Build

Release signing in `app/build.gradle.kts` reads credentials from environment variables first, or falls back to a Git-ignored root `keystore.properties` file, and **fails closed** (never falls back to debug signing) if any value or keystore file is missing:

```bash
export ARI_RELEASE_STORE_FILE=/path/to/ari-release.p12
export ARI_RELEASE_STORE_PASSWORD="<store-password>"
export ARI_RELEASE_KEY_ALIAS="ari-release"
export ARI_RELEASE_KEY_PASSWORD="<key-password>"

./gradlew assembleRelease
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

Override the baked-in `BuildConfig.ARI_BACKEND_URL` (`https://ari-backend-fawn.vercel.app` in `gradle.properties`) at build time if targeting another deployment:

```bash
./gradlew assembleRelease -Pari.backendUrl=https://your-ari-backend.vercel.app
```

---

## AI Streaming & Fallback Flow

```text
(1) User sends prompt in AssistantScreen
        |
(2) LocalCommandEngine checks for offline command (/help, /time, /date, /status, /device, /clear)
        |
(3) Authenticated HTTPS POST /api/chat (with Bearer JWT + conversationId + provider preference)
        |
(4) Backend appends user message in Neon & invokes primary provider (Gemini or Groq)
        |
(5) Pre-stream failure (429 / 5xx / timeout / network)?
        |--> YES (before first delta): switch to fallback provider & emit fallback event
        |--> NO  (after first delta): never mix providers mid-stream
        |
(6) SSE tokens stream to UI; client disconnect / Stop aborts OkHttp call + upstream provider request
        |
(7) Assistant response & provider_attempts persisted to Neon PostgreSQL
```

---

## Neon PostgreSQL Ledger

Drizzle migrations (`0000`, `0001`, `0002`) manage six PostgreSQL tables:

- **`conversations`** — owner-scoped conversation metadata and timestamps
- **`messages`** — `user` / `assistant` / `system` messages, provider/model attribution, delivery status, latency
- **`provider_attempts`** — per-attempt provider outcome telemetry (`ok`, `rate_limited`, `timeout`, `auth`, `cancelled`, etc.)
- **`file_objects`** — R2 object metadata, SHA-256 checksum, ETag, and lifecycle states (`pending`, `ready`, `failed`, `pending_delete`, `deleted`)
- **`revoked_sessions`** — distributed JWT revocation ledger indexed by `expires_at`
- **`rate_limit_counters`** — atomic fixed-window rate-limit counters for serverless isolates

---

## Security & Privacy Model

- **Zero Secrets in APK**: Provider API keys, `DATABASE_URL`, `SESSION_SECRET`, `CRON_SECRET`, and `R2_*` credentials live strictly in server environment variables.
- **Encrypted Session Storage**: `KeystoreSessionStore` encrypts session tokens with an `AES/GCM/NoPadding` 256-bit key in `AndroidKeyStore`.
- **Backup Exclusions**: `backup_rules.xml` and `data_extraction_rules.xml` exclude `files/attachments/`, `ari_secure_session.xml`, `ari_conversation_cache.xml`, databases, and external storage from both cloud backup and device transfer while keeping non-sensitive UI/voice preferences (`ari_preferences.xml`).
- **HTTPS & Cleartext Blocking**: Release builds enforce `<base-config cleartextTrafficPermitted="false" />`, gate debug HTTP strictly behind `BuildConfig.DEBUG`, and validate runtime backend overrides via `BackendUrlValidator`.
- **Direct Private R2 Isolation**: Backend issues server-generated UUID object keys and enforces owner checks; Android never sends ARI `Authorization` Bearer headers to Cloudflare R2 presigned URLs.
- **Canonical Cache Cleanup**: Deleting single files, single conversations, or all cloud history validates safe file IDs and canonical paths strictly inside app-private `files/attachments/` (blocking `..` traversal and symlinks).

---

## Local Offline Commands Reference

Available in `AssistantScreen` without network connectivity or backend sign-in:

```text
/help                 List available local offline commands
/time                 Display current local device time
/date                 Display today's local date
/status               Show connectivity, active AI mode, fallback, backend URL & session state
/device               Show app version, package ID, device model, and Android OS/API level
/clear                Clear the current local conversation buffer (preserves cloud history)
```

---

## REST & Streaming API Endpoints

All routes are served through the consolidated Vercel function [`backend/api/index.ts`](backend/api/index.ts) via `backend/vercel.json` rewrites:

| Endpoint | Method | Description |
|---|---|---|
| `/api/health` | `GET` | Public capability booleans (`gemini`, `groq`, `r2`, `database`, `authConfigured`) and default models |
| `/api/ready` | `GET` | Readiness probe verifying database connectivity (`503` if degraded) and telemetry |
| `/api/auth/session` | `POST` | Exchanges `{ accessCode }` (`SHA-256` + `timingSafeEqual`) for a signed HS256 token |
| `/api/auth/logout` | `POST` | Revokes the active session token in `revoked_sessions` |
| `/api/chat` | `POST` | Authenticated SSE chat stream (`meta`, `fallback`, `delta`, `done`, `error`) |
| `/api/conversations` | `GET` | Lists authenticated owner conversations |
| `/api/conversations` | `DELETE` | Deletes all owner conversations and attached R2/file metadata |
| `/api/conversations/:id` | `GET` | Returns conversation metadata and persisted messages |
| `/api/conversations/:id` | `DELETE` | Deletes a single conversation and cleans up its attached R2 objects |
| `/api/files/presign-upload` | `POST` | Validates filename/MIME/size and returns a short-lived SigV4 presigned `PUT` URL |
| `/api/files` | `GET` | Lists `ready` uploaded files (optional `?conversationId=` filter) |
| `/api/files/:id/complete` | `POST` | Verifies uploaded object in R2 via `HeadObject` and marks metadata `ready` |
| `/api/files/:id/download-url` | `GET` | Generates a short-lived attachment-disposition presigned `GET` URL |
| `/api/files/:id` | `DELETE` | Transitions metadata through `pending_delete` → deletes R2 object → marks `deleted` |
| `/api/cron/cleanup-pending` | `GET` / `POST` | `CRON_SECRET`-authenticated cleanup of expired `pending` uploads (daily `0 3 * * *`) |

---

## Environment Variables

Configure backend secrets in Vercel / `backend/.env` (never commit `.env` or `keystore.properties`):

```env
# AI Providers (Backend Only)
GEMINI_API_KEY=<your-gemini-api-key>
GEMINI_MODEL=gemini-3-flash-preview
GROQ_API_KEY=<your-groq-api-key>
GROQ_MODEL=openai/gpt-oss-120b
DEFAULT_PROVIDER_ORDER=gemini,groq
PROVIDER_TIMEOUT_MS=25000
MAX_CONTEXT_MESSAGES=20

# Authentication & Security
ARI_ACCESS_CODE=<private-access-code>
SESSION_SECRET=<32+-char-random-secret>
SESSION_TTL_SECONDS=86400
CRON_SECRET=<cron-bearer-secret>

# Database (Neon PostgreSQL)
DATABASE_URL=<neon-postgresql-connection-string>

# Private Object Storage (Cloudflare R2)
R2_ACCOUNT_ID=<cloudflare-account-id>
R2_ACCESS_KEY_ID=<r2-access-key-id>
R2_SECRET_ACCESS_KEY=<r2-secret-access-key>
R2_BUCKET_NAME=ari
R2_UPLOAD_PRESIGN_TTL_SECONDS=300
R2_DOWNLOAD_PRESIGN_TTL_SECONDS=120
R2_MAX_FILE_SIZE_BYTES=26214400
```

Android release signing variables (env vars or Git-ignored `keystore.properties`):

```properties
ARI_RELEASE_STORE_FILE=/path/to/ari-release.p12
ARI_RELEASE_STORE_PASSWORD=<keystore-password>
ARI_RELEASE_KEY_ALIAS=ari-release
ARI_RELEASE_KEY_PASSWORD=<key-password>
```

---

## NPM & Gradle Scripts

```bash
# Backend (cd backend)
npm run typecheck         # TypeScript check (tsc --noEmit)
npm run build             # Compile TypeScript to dist/
npm test                  # Run backend test suite (tsx --test test/**/*.test.ts)
npm run dev               # Start local dev server with .env on port 3001
npm run db:generate       # Generate Drizzle SQL migrations from src/db/schema.ts
npm run db:migrate        # Apply pending SQL migrations safely

# Android (repository root)
./gradlew testDebugUnitTest   # Run JVM unit tests (43 tests across 10 suites)
./gradlew assembleDebug       # Build debug APK (tech.tushardevx01.ari.debug)
./gradlew assembleRelease     # Build R8-minified signed release APK (tech.tushardevx01.ari)
```

---

## Verification Status

| Component | Verified Result |
|---|---|
| Backend Suite (`npm run typecheck && npm test`) | **46 / 46 tests passed** across 9 suites |
| Android Suite (`./gradlew testDebugUnitTest`) | **43 / 43 tests passed** across 10 suites |
| Release Build (`./gradlew assembleRelease`) | R8-minified & resource-shrunk APK (`app-release.apk`, APK v3 signature verified via `apksigner`) |
| Production Infrastructure | Vercel deployment, Neon PostgreSQL (`0000`–`0002`), Gemini/Groq SSE streaming, and Cloudflare R2 transfers verified |
| Emulator UI QA (`ARI_Pixel_Emulator`) | Light-first UI, Home, Assistant Orb/Chat, Settings, and local `/help` execution verified with zero Logcat crashes |

---

## Documentation

Additional technical documentation lives in [`docs/`](docs/):

- [`docs/architecture.md`](docs/architecture.md) — System & module architecture
- [`docs/environment-variables.md`](docs/environment-variables.md) — Full environment variable reference
- [`docs/database.md`](docs/database.md) — Neon PostgreSQL schema & Drizzle migration guide
- [`docs/storage.md`](docs/storage.md) — Cloudflare R2 lifecycle & SigV4 presigning details
- [`docs/deployment.md`](docs/deployment.md) — Vercel deployment & configuration checklist
- [`docs/security-audit.md`](docs/security-audit.md) — Authentication, rate-limiting & Android Keystore audit
- [`docs/performance-report.md`](docs/performance-report.md) — Streaming latency & benchmark notes
- [`docs/testing.md`](docs/testing.md) — Unit, integration, and emulator test coverage
- [`docs/production-operations.md`](docs/production-operations.md) — Production runbook & cron maintenance
- [`docs/release-notes.md`](docs/release-notes.md) — `v0.1.0` milestone release notes

---

# 👨‍💻 Developed By

## Tushar Kanti Dey

*Full Stack Developer · DevOps Engineer · Android & AI Infrastructure*

[![Email](https://img.shields.io/badge/Email-t.k.d.dey2033929837%40gmail.com-D14836?style=for-the-badge&logo=gmail&logoColor=white)](mailto:t.k.d.dey2033929837@gmail.com)
[![GitHub](https://img.shields.io/badge/GitHub-Tushardevx01-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Tushardevx01)
[![Portfolio](https://img.shields.io/badge/Portfolio-tushardevx01.tech-0A0A0A?style=for-the-badge&logo=vercel&logoColor=white)](https://www.tushardevx01.tech)
[![Instagram](https://img.shields.io/badge/Instagram-tushardevx01-E4405F?style=for-the-badge&logo=instagram&logoColor=white)](https://www.instagram.com/tushardevx01/)
