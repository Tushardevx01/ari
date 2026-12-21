# ARI Testing & Verification Report

This report records the **exact scope, counts, and environment conditions** of all automated and manual verification runs performed for ARI.

---

## 1. Automated Backend Suite (`backend/`)

Command: `cd backend && npm run typecheck && npm run build && npm test`

- **Typecheck (`tsc --noEmit`)**: PASS
- **Production Build (`tsc` -> `dist/`)**: PASS
- **Unit & Integration Tests (`tsx --test test/**/*.test.ts`)**: **43 / 43 passed**, 0 failed, 0 skipped across **8 suites**:
  - `authAndApi.test.ts` (7 tests: access codes, HS256 tokens, tamper/expiry, log redaction, health checks, SSE fallback/cancellation, auth `429` + `Retry-After`)
  - `fileApi.test.ts` (8 tests: unauthorized rejection, owner isolation, MIME/size limits, expiration & metadata verification mismatches, client `objectKey` spoof rejection, failed R2 delete retry via `pending_delete`, conversation delete R2 cleanup, expired pending upload cleanup, dedicated storage rate limits)
  - `hardeningAndDistributed.test.ts` (4 tests: `X-Request-Id` normalization, `/api/ready` + metrics snapshot, `503` degraded/DB unavailability handling, `CRON_SECRET` protection on `/api/cron/cleanup-pending`, `DrizzleSessionRevocationStore` + `DrizzleRateLimiter` missing-table fallback & atomic limit enforcement)
  - `providerRouter.test.ts` (11 tests: auto order selection, 429/5xx/timeout/network pre-stream fallback, strict no-switch after first delta, `fallbackEnabled=false`, non-retryable auth errors, manual selection, unconfigured handling, cancellation propagation)
  - `providers.test.ts` (5 tests: Gemini header auth & SSE parsing, 429 `Retry-After`, timeout mapping; Groq SSE & `[DONE]`, 401 mapping)
  - `r2Storage.test.ts` (8 tests: unconfigured R2 resilience, MIME allowlist, file-size limits, filename sanitization, owner UUID object-key isolation, presigned TTL bounds, log/signature redaction, **real AWS SDK v3** SigV4 URL verification for `content-type`, `content-length`, `x-amz-checksum-sha256`, absence of CRC32 injection, and cryptographic signature sensitivity)

*Scope condition*: Backend integration suites run against local HTTP servers with `InMemoryConversationStore`, `InMemoryFileMetadataStore`, and mocked upstream HTTP/S3 doubles. Live AI APIs were separately tested in `run_benchmarks.py`. Live Neon schema & Cloudflare R2 buckets were not written to.

---

## 2. Automated Android JVM Suite (`app/`)

Command: `./gradlew testDebugUnitTest assembleDebug assembleRelease`

- **Unit Tests (`testDebugUnitTest`)**: **35 / 35 passed**, 0 failed, 0 skipped across **9 suites**:
  - `AiProviderRouterTest` (6 tests)
  - `AssistantAttachmentViewModelTest` (5 tests)
  - `AssistantViewModelTest` (1 test)
  - `FileTransferIntegrationTest` (7 tests)
  - `HomeDashboardTest` (4 tests)
  - `OfflineAndVoiceTest` (4 tests: deterministic `/help`, `/time`, `/date`, `/status`, `/device`, `/clear` commands; offline AI failure & reconnect recovery; explicit STT -> `/time` -> TTS spoken replies with rate/pitch & stop-speaking; `SpeechErrorMapper` & `AriPermissionInspector`)
  - `SendUserMessageUseCaseTest` (4 tests)
  - `SseEventParserTest` (2 tests)
  - `VoiceStateMachineTest` (2 tests)
- **Debug Build (`assembleDebug`)**: PASS (`app-debug.apk`, 33 MB)
- **Release R8 Build (`assembleRelease` + `lintVitalRelease`)**: PASS (`app-release-unsigned.apk`, 3.1 MB minified/shrunk; unsigned pending private keystore)

---

## 3. Emulator Verification (`ARI_Pixel_Emulator`)

- Installed `app-debug.apk` cleanly on `emulator-5554` (Android 17 / API 37).
- Verified visually via captured screenshots:
  - Compose `SplashScreen` animation & brand aura
  - `HomeScreen` (Dark & Light themes, Quick Access 2x2 bento grid, Meet ARI banner, Recent Conversations, Start New Chat pill)
  - `AssistantScreen` Empty Luminous Orb stage (Dark & Light themes, full non-clipped `Standby / Listening / Thinking / Speaking` pill row)
  - `AssistantScreen` Active Chat (Dark & Light themes, local `/time` and `/device` command bubbles, ARI gradient badge, Copy action pill, `"Ask anything…"` elevated composer)
  - `SettingsScreen` (Dark & Light themes, Theme switcher, AI provider selection, Backend URL/Health/Session status, Voice rate/pitch/spoken-replies controls, Permissions status)
  - Offline Airplane Mode toggle cleanly displaying `"Offline"` badge and offline command banner.
- Inspected Logcat (`adb logcat -d`) confirming **zero fatal exceptions (`FATAL EXCEPTION`)**.

---

## 4. Deferred Cloud & Hardware Tests (Blocked Outside Workspace)

- Live end-to-end **Android <-> Vercel <-> Neon (`0000`–`0002`)** production deployment smoke test.
- Live **Android <-> Private Cloudflare R2** file upload/download/delete across MIME types (`JPEG`, `PNG`, `PDF`, `TXT`, `MP4/WAV/WebM`) — pending R2 bucket provisioning.
- Physical-device microphone hardware STT capture and audio hardware TTS playback verification (emulator voice tests ran via JVM fakes; device `SpeechRecognizer` availability varies by Google Play Services / OEM image).
