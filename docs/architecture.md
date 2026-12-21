# ARI Architecture Overview

ARI separates client presentation, cloud orchestration, persistent state, AI inference, and binary file storage so no third-party secrets or direct database credentials ever ship in the Android application.

---

## High-Level System Topology

```text
+--------------------------+
|   Android ARI App        |
|  (Kotlin + Compose +     |
|   Keystore + OkHttp)     |
+------------+-------------+
             |
   1. HTTPS + Bearer Session Token (/api/auth/session, /api/chat, /api/conversations, /api/files)
             v
+--------------------------+        2. Read/Write Metadata        +------------------------+
|   Vercel Functions       | -----------------------------------> |   Neon PostgreSQL      |
|  (Node.js + TypeScript)  |                                      |  (Drizzle ORM + SSL)   |
+------------+-------------+                                      +------------------------+
             |
             +--- 3. SSE AI Inference ---> Gemini API / Groq API (server-side API keys)
             |
             +--- 4. Presign PUT/GET + HEAD/DELETE ---> Private Cloudflare R2 (SigV4)

Direct Client Binary Data Plane:
Android ARI App ---- 5. Streamed PUT / GET (Presigned HTTPS URLs, NO ARI Bearer Token) ---> Cloudflare R2
```

---

## Android Architecture (`app/`)

Organized around MVVM and Clean Architecture with manual dependency injection in [AppContainer.kt](../app/src/main/java/tech/tushardevx01/ari/core/AppContainer.kt):

- **`core/`**: Dependency container (`AppContainer`), `AriTheme` (`DarkCyan`, `DarkBlue`, `LightCyan`, `LightBlue`), typography, vector icon set (`AriIcons`), vector aperture logo (`AriBrandMark`), clock, and dispatcher abstractions.
- **`domain/`**:
  - `model/`: Immutable domain entities (`UserPreferences`, `ConversationMessage`, `ConversationSummary`, `StoredFile`, `AssistantState`, `FileValidationRules`).
  - `local/`: `LocalCommandEngine` handling deterministic offline commands (`/help`, `/time`, `/date`, `/status`, `/device`, `/clear`) without network I/O.
  - `usecase/`: `SendUserMessageUseCase` (evaluates local commands, checks connectivity, streams SSE responses), `SyncCloudConversationsUseCase`, `ObserveConversationUseCase`, `ObservePreferencesUseCase`, `UpdatePreferencesUseCase`, `ClearConversationUseCase`.
- **`data/`**:
  - `security/KeystoreSessionStore.kt`: Encrypts session tokens in Android Keystore (`AES/GCM/NoPadding`).
  - `local/`: `SharedPreferencesRepository`, `SharedPrefsConversationCache` (bounded cache for fast cold render), `InMemoryConversationRepository`.
  - `remote/`: `OkHttpR2TransferClient` (chunked streaming `RequestBody` PUT & temp-file verified GET with cancellation support), `AriFileTransferRepository`, `AndroidContentResolverSource`, `AndroidAttachmentFileGateway`.
- **`ai/`**: `OkHttpAriBackendClient` (SSE parser, health, session, history, file endpoints), `AiProviderRouter`, `GeminiProvider`, `GroqProvider`, `UnconfiguredAiEngine`.
- **`voice/`**: `AndroidVoiceController` (main-looper `SpeechRecognizer` STT + `TextToSpeech` TTS with explicit permission checks and no wake-word) and `PreviewVoiceController` for JVM tests.
- **`device/`**: `AndroidConnectivityMonitor` (`ConnectivityManager` network callback) and `AndroidDeviceInfoProvider`.
- **`permissions/`**: `AriPermissionInspector` reporting actual declared/runtime permission states.
- **`presentation/`**:
  - `SplashScreen` -> `HomeScreen` (Dashboard) <-> `AssistantScreen` (Empty Luminous Orb stage & Active Chat) -> `SettingsScreen`.
  - `AssistantViewModel` shared across Home and Assistant screens via `AriNavGraph` so streaming, conversation state, and attachment uploads survive navigation smoothly.

---

## Backend Architecture (`backend/`)

Designed for stateless serverless execution on `@vercel/node@5`:

- **Entrypoints (`api/`)**:
  - `GET /api/health` — Fast capability booleans and model defaults (never reveals secrets).
  - `GET /api/ready` — Live DB readiness probe (`SELECT 1`), check status, `X-Request-Id`, and aggregate in-process metrics.
  - `POST /api/auth/session` & `POST /api/auth/logout` — Access-code authentication (`SHA-256` + `timingSafeEqual`), HS256 token issuance, and session revocation.
  - `POST /api/chat` — SSE streaming endpoint delegating to `AiProviderRouter`. Never switches providers once a delta token has been emitted.
  - `GET|DELETE /api/conversations` & `GET|DELETE /api/conversations/[id]` — Owner-scoped history CRUD + cascaded R2 attachment cleanup.
  - `POST /api/files/presign-upload`, `POST /api/files/[id]/complete`, `GET /api/files/[id]/download-url`, `GET /api/files`, `DELETE /api/files/[id]` — Complete private R2 lifecycle.
  - `GET|POST /api/cron/cleanup-pending` — `CRON_SECRET`-authenticated bounded cleanup for expired pending uploads.
- **Reliability & Security Infrastructure**:
  - Every HTTP request gets a validated/generated `X-Request-Id` header and structured JSON logging via `sanitizeForLog` (automatic redaction of keys, tokens, prompts, and presigned signatures).
  - `runtime.ts` uses `DrizzleSessionRevocationStore` and `DrizzleRateLimiter` backed by Neon PostgreSQL when `DATABASE_URL` is active, preventing multi-isolate bypass on Vercel while allowing local `InMemory*` stores exclusively in `devServer.ts`.
