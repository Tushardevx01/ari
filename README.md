# ARI — Personal AI Assistant

ARI is a native Android personal AI assistant built with **Kotlin** and **Jetpack Compose**, paired with a serverless **TypeScript / Node.js** backend designed for **Vercel Functions**, **Neon PostgreSQL**, and **Drizzle ORM**.

---

## Project Overview

- **Package**: `tech.tushardevx01.ari`
- **Android UI**: Jetpack Compose (Material 3), dark mode default with cyan / electric-blue accents, plus light & system theme modes
- **Android Architecture**: MVVM + Clean Architecture (`core/`, `domain/`, `data/`, `ai/`, `voice/`, `device/`, `permissions/`, `presentation/`)
- **Android SDKs**: `minSdk = 29`, `compileSdk = 37`, `targetSdk = 37`
- **Build System**: Gradle Kotlin DSL (AGP `9.4.0`, Gradle `9.6.0`, Kotlin `2.2.10`, Compose BOM `2026.09.00`)
- **Backend Stack**: Node.js, TypeScript, Vercel Functions, Drizzle ORM (`0.45.4`), Neon PostgreSQL (`@neondatabase/serverless`), Zod (`4.6.7`)
- **Default Models** (env-configurable on the backend, never hardcoded in the APK):
  - **Gemini**: `gemini-3.6-flash` (`GEMINI_MODEL`)
  - **Groq**: `openai/gpt-oss-120b` (`GROQ_MODEL`)

---

## Repository Structure

```text
ari/
├── app/                                  # Native Android application (Kotlin + Compose)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # Minimal permissions (INTERNET only)
│       │   ├── res/xml/                  # HTTPS-only release network_security_config.xml
│       │   └── java/tech/tushardevx01/ari/
│       │       ├── core/                 # Manual DI container, theme, typography, icons, brand mark
│       │       ├── domain/               # Models, repository interfaces, use cases
│       │       ├── data/                 # Keystore AES-256-GCM session store & bounded local cache
│       │       ├── ai/                   # Unified AiEngine, router, Gemini/Groq providers, SSE client
│       │       ├── voice/                # VoiceStateMachine & Phase 2 preview controller
│       │       ├── device/               # Device & app metadata provider
│       │       ├── permissions/          # Read-only permission status inspector
│       │       └── presentation/         # Splash, Assistant (streaming + history), Settings screens
│       ├── debug/res/xml/                # Loopback HTTP exception for local emulator testing
│       └── test/                         # JVM unit tests (router, SSE parser, use cases, ViewModel)
├── backend/                              # Serverless API & AI provider router
│   ├── api/                              # Vercel Function entrypoints (health, auth, chat, conversations)
│   ├── drizzle/                          # Generated PostgreSQL SQL migrations & snapshots
│   ├── src/
│   │   ├── ai/                           # GeminiProvider, GroqProvider, AiProviderRouter, SSE helpers
│   │   ├── auth/                         # Access code verification, HS256 tokens, revocation, rate limiter
│   │   ├── config/                       # Zod-validated environment loader
│   │   ├── db/                           # Drizzle schema, Neon client, ConversationStore
│   │   ├── http/                         # Request handlers & runtime wiring
│   │   └── lib/                          # Secret-redacting structured JSON logger
│   ├── test/                             # Mocked provider, router, auth, and API integration tests
│   └── README.md                         # Backend endpoint & deployment reference
├── gradle/libs.versions.toml
├── build.gradle.kts
└── settings.gradle.kts
```

---

## Security & Architecture Principles

1. **Zero Secrets in the APK**: `GEMINI_API_KEY`, `GROQ_API_KEY`, `DATABASE_URL`, `ARI_ACCESS_CODE`, and `SESSION_SECRET` live strictly on the backend. `BuildConfig.ARI_BACKEND_URL` holds only a non-secret URL (empty by default).
2. **Access-Code Session Auth**: The app exchanges a user-entered private access code via `POST /api/auth/session` (validated with SHA-256 + `timingSafeEqual`) for a short-lived HS256-signed Bearer token encrypted on-device with **Android Keystore (`AES/GCM/NoPadding`)**.
3. **Transport Security**: Release builds enforce HTTPS-only at both the OS (`network_security_config.xml`) and application (`OkHttpAriBackendClient.normalizeUrl`) layers. Debug builds allow loopback HTTP only for `10.0.2.2`, `127.0.0.1`, and `localhost`.
4. **No Mid-Stream Provider Stitching**: `AiProviderRouter` supports `Auto` mode and automatic fallback on retryable pre-stream failures (`429`, `5xx`, `TIMEOUT`), and never switches providers once a response delta has been streamed.
5. **Log Redaction**: Backend structured logs automatically redact `authorization`, `accessCode`, `token`, `apiKey`, `prompt`, `content`, and `messages`.

---

## Local Development Setup

### 1. Backend
See [backend/README.md](backend/README.md) for full backend and endpoint details.

```bash
cd backend
cp .env.example .env
# Edit backend/.env with your local ARI_ACCESS_CODE, SESSION_SECRET, and provider keys
npm install
npm run typecheck
npm test
npm run dev   # Starts local server on http://127.0.0.1:3001 (uses in-memory store if DATABASE_URL is empty)
```

### 2. Android Build & Unit Tests
```bash
# Use JDK 21 for Gradle/AGP
./gradlew testDebugUnitTest assembleDebug
```

### 3. Running in `ARI_Pixel_Emulator`
On Android 17 (`targetSdk = 37`), route the emulator to the local backend using `adb reverse`:

```bash
adb reverse tcp:3001 tcp:3001
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then in ARI:
1. Open **Settings → Backend Connection → Backend URL** and enter `http://127.0.0.1:3001`.
2. Tap **Check Backend Health** to confirm model availability.
3. Tap **Sign In with Access Code** and enter your `ARI_ACCESS_CODE`.

---

## Current Phase Status

- **Phase 1–2**: Native Jetpack Compose app scaffold, dark/light theme, Splash, Assistant (voice orb state preview + local text messaging), and Settings — **Complete**.
- **Phase 3 & 3.1–3.2**: Unified Gemini/Groq provider router, Option A auth, SSE streaming, Neon + Drizzle schema & initial migration, Android networking, Keystore session storage, and security/dependency audit — **Complete** (mocked/unit tests verified locally; not yet deployed).
- **Phase 4 (Local Integration)**: In progress on branch `phase-3/ai-integration` (voice recognition remains out of scope for this phase).
