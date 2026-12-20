# ARI Backend (Phase 3)

Serverless TypeScript backend designed for **Vercel Functions**, **Neon PostgreSQL**, and **Drizzle ORM**.

All AI provider API keys remain strictly on the backend and are never compiled into the Android APK.

## Default Models (env-configurable)
- **Gemini**: `gemini-3.6-flash` (`GEMINI_MODEL`)
- **Groq**: `openai/gpt-oss-120b` (`GROQ_MODEL`)

## Endpoints
- `GET /api/health` — public readiness booleans (`gemini`, `groq`, `database`, `authConfigured`) and default model IDs. Never returns secrets.
- `POST /api/auth/session` — exchanges `{ accessCode }` (validated with SHA-256 + `timingSafeEqual`) for a short-lived HS256-signed session token.
- `POST /api/auth/logout` — revokes the active session token.
- `POST /api/chat` — authenticated SSE endpoint (`meta`, `fallback`, `delta`, `done`, `error`). Persists messages & provider attempt metadata in Neon PostgreSQL.
- `GET /api/conversations` — lists conversations for the authenticated owner.
- `DELETE /api/conversations` — permanently deletes all cloud conversations for the authenticated owner.
- `GET /api/conversations/:id` — returns conversation metadata and messages.
- `DELETE /api/conversations/:id` — permanently deletes a single conversation and cascaded messages.

## Local Development & Verification
```bash
cp .env.example .env
npm install
npm run typecheck
npm test
npm run db:generate   # requires DATABASE_URL in environment when pushing
npm run dev           # runs local server on http://127.0.0.1:3001
```

## Security Notes
- `GEMINI_API_KEY` is passed via the `x-goog-api-key` header (never URL query parameters).
- Structured logs automatically redact `authorization`, `accessCode`, `token`, `apiKey`, `prompt`, `content`, and `messages`.
- In-memory rate limiting and session revocation are isolate-scoped on serverless platforms; for multi-region production deployments, back both with Neon PostgreSQL or Redis.
- Provider fallback happens **only before any content delta has been streamed** so responses from different providers are never stitched together.
