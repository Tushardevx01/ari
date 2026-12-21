# ARI — Personal AI Assistant

ARI is a native Android personal AI assistant built with **Kotlin** and **Jetpack Compose**, backed by a **Node.js / TypeScript** serverless API for **Vercel Functions**, **Neon PostgreSQL**, **Cloudflare R2**, **Google Gemini**, and **Groq**.

---

## Key Capabilities

- **Cohesive Light & Dark Visual System**: Luminous frosted Voice Orb sphere, soft sky-blue/deep-navy ambient gradient surfaces, rounded elevated cards, and blue-to-cyan accents across Splash, Home Dashboard, Voice/Chat Assistant, and Settings.
- **Multi-Provider AI Intelligence**: Server-side routing across Google Gemini (`gemini-3-flash-preview` in production env config; `gemini-3.6-flash` code fallback default) and Groq (`openai/gpt-oss-120b`) with SSE streaming, cancellation propagation, and pre-stream automatic fallback (`Auto` mode default).
- **Offline Local Commands**: Deterministic on-device commands (`/help`, `/time`, `/date`, `/status`, `/device`, `/clear`) operate with zero network dependency alongside clear offline connectivity detection (`ConnectivityManager`).
- **Explicit-Permission Voice Interaction**: Tap-triggered `SpeechRecognizer` Speech-to-Text and `TextToSpeech` spoken replies (respecting rate/pitch preferences in Settings). No wake-word detection and no background audio capture.
- **Private Cloud File Attachments**: Direct Android-to-Cloudflare-R2 presigned transfers (`PUT`/`GET`) backed by SigV4 signed headers, metadata tracking in Neon PostgreSQL, MIME/25 MiB allowlist enforcement, and scheduled cleanup for abandoned pending uploads.
- **Zero Secrets in APK**: API keys, database URLs, R2 credentials, access codes, and signing secrets stay exclusively on the backend; sessions use short-lived HS256 tokens encrypted on-device via Android Keystore (`AES/GCM/NoPadding`).

---

## Repository Layout

```text
ari/
├── app/                         # Native Android Kotlin + Jetpack Compose app (minSdk 29, targetSdk 37)
│   └── src/
│       ├── main/java/tech/tushardevx01/ari/
│       │   ├── ai/              # OkHttp backend & SSE client, provider router
│       │   ├── core/            # AppContainer DI, theme, typography, icons, clock, dispatchers
│       │   ├── data/            # KeystoreSessionStore, R2 transfer client, prefs & bounded cache
│       │   ├── device/          # ConnectivityMonitor, DeviceInfoProvider
│       │   ├── domain/          # LocalCommandEngine, use cases, repository contracts, models
│       │   ├── permissions/     # Runtime & declared permission inspector
│       │   ├── presentation/    # Splash, Home Dashboard, Assistant (Orb + Chat), Settings
│       │   └── voice/           # AndroidVoiceController (STT/TTS), PreviewVoiceController
│       └── test/                # JVM unit tests (35 tests across 9 suites)
├── backend/                     # Serverless TypeScript API (Vercel Functions)
│   ├── api/                     # HTTP & Cron entrypoints (health, ready, auth, chat, conversations, files, cron)
│   ├── drizzle/                 # Additive PostgreSQL migrations (0000, 0001, 0002)
│   ├── src/                     # AI adapters, auth, rate limiter, Neon repositories, R2 client, metrics, logger
│   └── test/                    # Automated unit & integration tests (43 tests across 8 suites)
└── docs/                        # Architecture, deployment, database, storage, security, benchmarks & ops guides
```

---

## Quick Verification Commands

### Backend
```bash
cd backend
npm install
npm run typecheck
npm run build
npm test
```

### Android
```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

---

## Documentation Index

- [Architecture Overview](docs/architecture.md)
- [Environment Variables Reference](docs/environment-variables.md)
- [Database & Migration Guide (Neon PostgreSQL)](docs/database.md)
- [Object Storage Guide (Cloudflare R2)](docs/storage.md)
- [Production Deployment Guide](docs/deployment.md)
- [Security Audit Summary](docs/security-audit.md)
- [Performance & Benchmark Report](docs/performance-report.md)
- [Testing & Verification Report](docs/testing.md)
- [Production Operations & Runbook](docs/production-operations.md)
- [Release Notes (v0.1.0)](docs/release-notes.md)

---

## Production Readiness Summary

- **Code, Tests & R8 Release Build**: Complete and verified locally (`43/43` backend tests, `35/35` Android tests, R8 minified unsigned release APK built cleanly, `ARI_Pixel_Emulator` UI verified across Dark/Light/Offline modes).
- **Pending Cloud Provisioning (Blocked on Credentials / User Approvals)**:
  1. Applying additive Drizzle migrations `0000`–`0002` to Neon (`neondb`) after explicit approval.
  2. Creating private Cloudflare R2 bucket and configuring `R2_*` backend environment variables.
  3. Linking and deploying `backend/` to Vercel and configuring production environment variables.
  4. Providing a private Android release keystore to produce the final signed release APK.
