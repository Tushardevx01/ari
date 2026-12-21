# ARI Production Operations & Runbook

---

## 1. Health & Readiness Endpoints

- **Liveness**: `GET /api/health`
  - Returns HTTP `200` with non-secret capability booleans (`providers.gemini`, `providers.groq`, `storage.r2`, `database`, `authConfigured`) and default model names. Does not hit external services or Neon.
- **Readiness & Telemetry**: `GET /api/ready`
  - Executes `SELECT 1` against Neon PostgreSQL.
  - Returns HTTP `200` (`"status": "ready"`, `"ready": true`) when database + auth are healthy, or HTTP `503` (`"status": "degraded"`) if database connectivity fails.
  - Includes a sanitized in-process `metrics` snapshot (`requestsTotal`, `auth`, `ai.successTotal`, `ai.fallbackTotal`, `ai.avgLatencyMs`, `storage`, `rateLimitHitsTotal`).

---

## 2. Log Correlation & Redaction

- Every HTTP response includes an `X-Request-Id` header (honors safe incoming caller `X-Request-Id` matching `^[A-Za-z0-9._-]{1,64}$`, or issues a new UUID).
- Structured JSON logs (`backend/src/lib/logger.ts`) attach `requestId` to auth, rate-limit, AI fallback, AI failure, and storage lifecycle events while automatically stripping secrets, prompts, tokens, and `X-Amz-*` query signatures.
- When triaging a client failure, search Vercel Function logs by the response `X-Request-Id` or `conversationId` / `fileId`.

---

## 3. Scheduled Cleanup (`cleanup-pending`)

Abandoned client uploads create a `pending` row in `file_objects` (expiry bounded to `<= 900` seconds). Run `GET` or `POST /api/cron/cleanup-pending` hourly with `Authorization: Bearer $CRON_SECRET`:

- Queries index `(status, upload_expires_at)` for up to 50 expired `pending` entries per invocation.
- Deletes any partially uploaded R2 objects and marks metadata `failed`.
- Never modifies `ready` files.

---

## 4. Incident Playbooks

### A. Provider Throttling (`429`) or Outage (`5xx`)
- Ensure **Auto Mode** & **Automatic Fallback** remain enabled; `AiProviderRouter` fails over before streaming begins.
- If a primary model hits persistent quota issues, update `GEMINI_MODEL` or `GROQ_MODEL` or `DEFAULT_PROVIDER_ORDER=groq,gemini` in Vercel Environment Variables and redeploy without touching the Android APK.

### B. Session Token / Access Code Compromise
1. Rotate `SESSION_SECRET` and `ARI_ACCESS_CODE` immediately in Vercel Environment Variables and redeploy.
2. Rotating `SESSION_SECRET` invalidates all active tokens globally on the next request; Android clears stored Keystore sessions automatically on `401`.
3. Individual sign-outs revoke specific `sid` entries in `revoked_sessions` across isolates.

### C. Database Degradation
- Endpoints catch PostgreSQL transport/query errors cleanly and return HTTP `503` (`DATABASE_UNAVAILABLE`) without leaking connection strings or stack traces.
- Inspect Neon branch compute/pooler metrics and `/api/ready`.

### D. R2 Storage Issues
- Verify private bucket status and scoped API credentials (`R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET_NAME`, `R2_ENDPOINT`).
- Failed deletions remain safely in `pending_delete` so retrying `DELETE /api/files/:id` is idempotent.
