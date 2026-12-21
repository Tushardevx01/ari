# ARI Environment Variables & Build Configuration

All sensitive credentials live **strictly on the backend**. The Android APK accepts at most a public non-secret HTTPS backend URL (`ari.backendUrl`).

---

## Backend Variables (`backend/src/config/env.ts`)

| Variable | Required | Default | Classification | Purpose |
|---|---|---|---|---|
| `DATABASE_URL` | Prod required | `""` | **Secret** | Neon PostgreSQL pooled connection string (`postgresql://...?sslmode=require`). |
| `ARI_ACCESS_CODE` | Prod required | `""` | **Secret** | Private access code exchanged at `POST /api/auth/session`. |
| `SESSION_SECRET` | Prod required | `""` | **Secret** | HMAC-SHA256 key (`>= 16` chars, recommended `>= 64` chars) for session tokens. |
| `CRON_SECRET` | Optional (Cron) | `""` | **Secret** | Bearer token protecting `GET/POST /api/cron/cleanup-pending` (`>= 16` chars). |
| `GEMINI_API_KEY` | AI (Gemini) | `""` | **Secret** | Google Gemini API key (sent via `x-goog-api-key` header only on backend). |
| `GEMINI_MODEL` | No | `gemini-3.6-flash` | Config | Default Gemini model (`gemini-3-flash-preview` configured for current production env). |
| `GEMINI_BASE_URL` | No | `https://generativelanguage.googleapis.com/v1beta` | Config | Gemini API base URL. |
| `GROQ_API_KEY` | AI (Groq) | `""` | **Secret** | Groq API key (sent server-side only). |
| `GROQ_MODEL` | No | `openai/gpt-oss-120b` | Config | Default Groq model ID. |
| `GROQ_BASE_URL` | No | `https://api.groq.com/openai/v1` | Config | Groq OpenAI-compatible API base URL. |
| `DEFAULT_PROVIDER_ORDER` | No | `gemini,groq` | Config | Ordered provider preference for `auto` routing. |
| `PROVIDER_TIMEOUT_MS` | No | `25000` | Config | Per-provider request timeout in ms (`1000..55000`). |
| `MAX_CONTEXT_MESSAGES` | No | `20` | Config | Context window messages loaded from Neon per turn (`2..100`). |
| `ARI_SYSTEM_PROMPT` | No | *(ARI default)* | Config | System persona prompt sent to AI providers. |
| `SESSION_TTL_SECONDS` | No | `86400` | Config | Signed session token lifetime (`300..604800` sec). |
| `ARI_OWNER_ID` | No | `owner-primary` | Config | Logical owner scope (`sub` claim) stored on conversations/files. |
| `RATE_LIMIT_WINDOW_MS` | No | `60000` | Config | Rate-limit window length in ms (`1000..3600000`). |
| `RATE_LIMIT_MAX_REQUESTS` | No | `30` | Config | Max chat/history requests per window per session. |
| `AUTH_RATE_LIMIT_MAX_REQUESTS` | No | `8` | Config | Max session exchange attempts per window per client IP. |
| `STORAGE_RATE_LIMIT_MAX_REQUESTS` | No | `20` | Config | Max file API operations per window per session. |
| `R2_ACCOUNT_ID` | Files (R2) | `""` | Config / ID | Cloudflare account ID used to build R2 S3 endpoint. |
| `R2_ACCESS_KEY_ID` | Files (R2) | `""` | **Secret** | Bucket-scoped Cloudflare R2 S3 access key ID. |
| `R2_SECRET_ACCESS_KEY` | Files (R2) | `""` | **Secret** | Bucket-scoped Cloudflare R2 S3 secret access key. |
| `R2_BUCKET_NAME` | Files (R2) | `""` | Config | Private Cloudflare R2 bucket name. |
| `R2_ENDPOINT` | Optional | `https://<account>.r2.cloudflarestorage.com` | Config | Custom HTTPS S3 endpoint override (must be HTTPS in production). |
| `R2_UPLOAD_PRESIGN_TTL_SECONDS` | No | `300` | Config | Presigned PUT TTL (`30..900` sec). |
| `R2_DOWNLOAD_PRESIGN_TTL_SECONDS` | No | `120` | Config | Presigned GET TTL (`30..300` sec). |
| `R2_MAX_FILE_SIZE_BYTES` | No | `26214400` | Config | Max upload size (default 25 MiB; capped at 524,288,000). |
| `R2_ALLOWED_MIME_TYPES` | No | *(10-type allowlist)* | Config | Comma-separated strict MIME allowlist. |

### Local Development Only (Never Set on Vercel Production)
- `PORT`: Local HTTP port in `src/devServer.ts` (defaults to `3001`).
- `ARI_LOCAL_IN_MEMORY`: Set `"true"` strictly during local testing/benchmarking with `devServer.ts` to keep test chats out of `neondb`. Production `api/*.ts` handlers pass `allowInMemoryStoreFallback = false` and always reject when `DATABASE_URL` is absent.

---

## Android Build & Runtime Configuration

- **Gradle Property `ari.backendUrl`**: Optional non-secret string injected into `BuildConfig.ARI_BACKEND_URL` (default `""`). Users can also configure/edit the backend URL at runtime in **Settings -> Backend Connection**.
- **`BuildConfig` contains zero secrets** — no AI API keys, no R2 keys, no `DATABASE_URL`, and no `ARI_ACCESS_CODE`.
