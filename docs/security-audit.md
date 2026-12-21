# ARI Security & Privacy Audit Report

**Audit Scope**: Full Android application (`app/`), serverless TypeScript backend (`backend/`), Database schema (`drizzle/`), Object Storage (`R2`), Debug & Release R8 APKs, and Dependency audit.

---

## Summary Status

- **Source & Binary Secret Scan**: **0 leaks found** across `app/src`, `app/build/generated` (`BuildConfig.java`), `backend/src`, `backend/api`, `backend/drizzle`, `app-debug.apk` bytecode/DEX/resources, and `app-release-unsigned.apk` bytecode/DEX/resources.
- **Runtime Dependency Vulnerabilities (`npm audit --omit=dev` equivalent)**: **0 production runtime advisories**; 4 dev-only `moderate` advisories remain in `esbuild` transitive via `drizzle-kit` (build/migration tooling only, never shipped in runtime serverless bundle or Android APK).

---

## Findings & Mitigations Verified

| Area | Control Implemented | Verification |
|---|---|---|
| **Secret Isolation** | `GEMINI_API_KEY`, `GROQ_API_KEY`, `DATABASE_URL`, `ARI_ACCESS_CODE`, `SESSION_SECRET`, `CRON_SECRET`, and `R2_*` keys kept strictly backend-side; `BuildConfig.ARI_BACKEND_URL` defaults to `""`. | Verified via regex & literal `.env` secret scans across source, `BuildConfig.java`, and debug/release APKs. |
| **Access-Code Auth & Tokens** | `POST /api/auth/session` hashes inputs with SHA-256 and uses constant-time `timingSafeEqual`; issues HS256 JWT-style tokens with short TTL and `sid` revocation support. | Verified in `authAndApi.test.ts` (tamper, expiration, sign-out revocation). |
| **On-Device Token Storage** | `KeystoreSessionStore` encrypts session tokens with Android Keystore `AES/GCM/NoPadding`; clears token cleanly on `401` / expiration / sign-out. | Audited `KeystoreSessionStore.kt` & `AiProviderRouter.kt`. |
| **Multi-Isolate Revocation & Rate Limits** | Added Neon-backed `DrizzleSessionRevocationStore` and atomic `DrizzleRateLimiter` (schema migration `0002_mean_venus.sql`) with safe pre-migration fallback; dedicated `auth`, `chat`, and `storage` limits return `429` + `Retry-After`. | Verified in `hardeningAndDistributed.test.ts` + `authAndApi.test.ts`. |
| **R2 Presigned Requests** | Configured `requestChecksumCalculation: "WHEN_REQUIRED"` and `responseChecksumValidation: "WHEN_REQUIRED"`; pinned `content-type`, `content-length`, and optional `x-amz-checksum-sha256` via `unhoistableHeaders` + `signableHeaders`; backend generates `owners/<hash>/files/<uuid>` keys. | Verified cryptographic signature changes and header binding with real `@aws-sdk/s3-request-presigner` in `r2Storage.test.ts`. |
| **R2 Credential Isolation on Android** | `OkHttpR2TransferClient` validates HTTPS URLs and strips `Authorization`/`Host` headers when talking directly to R2. | Audited `OkHttpR2TransferClient.kt` & tested in `FileTransferIntegrationTest.kt`. |
| **Transport Security** | `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally; debug manifest overrides only `127.0.0.1`/`10.0.2.2`/`localhost` for emulator development; R8 minify/shrink enabled on `release`. | Verified `app-release-unsigned.apk` manifest & R8 build. |
| **Log & Telemetry Privacy** | `sanitizeForLog` redacts bearer tokens, prompts, message contents, `X-Amz-Signature`, `X-Amz-Credential`, `X-Amz-Security-Token`, and presigned URLs; in-process metrics expose counts only. | Verified in `r2Storage.test.ts`, `authAndApi.test.ts`, and `hardeningAndDistributed.test.ts`. |
| **Permission Minimization** | Only `INTERNET`, `ACCESS_NETWORK_STATE`, and explicit-tap `RECORD_AUDIO` declared. No background mic service, no wake-word listener, no broad storage permissions (`READ_MEDIA_*` / `READ_EXTERNAL_STORAGE`). Downloads open securely via `FileProvider`. | Audited `AndroidManifest.xml`, `VoicePermissionLauncher.kt`, `AriPermissionInspector.kt`. |

---

## Remaining Security Actions Before Public/Production Release

1. **Supply Private Signing Keystore**: Keep release `.jks`/`.p12` outside Git and configure secure local signing for `assembleRelease`.
2. **Apply Migration `0002` to Neon**: Enables cross-isolate persistence for `revoked_sessions` and `rate_limit_counters` once deployed on Vercel.
3. **Bucket-Scoped R2 Token**: Restrict Cloudflare API token solely to **Object Read & Write** on ARI's dedicated private bucket with `r2.dev` public access disabled.
