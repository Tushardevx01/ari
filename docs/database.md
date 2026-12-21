# ARI Database & Migration Architecture (Neon PostgreSQL + Drizzle ORM)

ARI uses **Neon PostgreSQL** (`@neondatabase/serverless`) with **Drizzle ORM (`0.45.4`)** and strict additive SQL migrations stored in [backend/drizzle/](../backend/drizzle/).

---

## Read-Only Target Database Audit

Verified via read-only inspection against `neondb`:
- **Host / Region**: Neon AWS `ap-southeast-1` (`-pooler` HTTPS serverless endpoint).
- **Database**: `neondb`, PostgreSQL **18.7**.
- **Transport**: `sslmode=require`, `channel_binding=require`.
- **Current Live State** (prior to migration approval):
  - `public` tables: `[]` (empty — zero tables yet)
  - `public` enums: `[]`
  - `drizzle.__drizzle_migrations`: not yet initialized

---

## Schema Overview (`backend/src/db/schema.ts`)

| Table | Purpose | Key Foreign Keys & Cascades | Key Indexes |
|---|---|---|---|
| `conversations` | User conversation threads scoped by `owner_id` | `—` | `(owner_id, updated_at)` |
| `messages` | User, assistant & failed/system turn history with `provider`, `model`, `latency_ms` | `conversation_id -> conversations.id` (`ON DELETE CASCADE`) | `(conversation_id, created_at)` |
| `provider_attempts` | Per-provider diagnostic outcomes (`ok`, `rate_limited`, `timeout`, etc.) | `conversation_id -> conversations.id` (`ON DELETE CASCADE`), `message_id -> messages.id` (`ON DELETE SET NULL`) | `(conversation_id)`, `(message_id)` |
| `file_objects` | Private R2 file metadata lifecycle (`pending`, `ready`, `failed`, `deleted`, `pending_delete`) | `conversation_id -> conversations.id` (`ON DELETE SET NULL`), `message_id -> messages.id` (`ON DELETE SET NULL`) | `(owner_id, created_at)`, `(owner_id, status, created_at)`, `(conversation_id)`, `(message_id)`, `(status, upload_expires_at)` |
| `revoked_sessions` | Distributed token revocation (`sid`, `expires_at`) synchronized across Vercel isolates | `—` | `(expires_at)` |
| `rate_limit_counters` | Atomic fixed-window distributed rate limiting (`bucket_key`, `window_start`, `request_count`) | `—` | `(updated_at)` |

---

## Pending Additive Migration Plan

All three generated migrations contain **purely additive DDL** (`CREATE TYPE`, `CREATE TABLE`, `ALTER TABLE ... ADD CONSTRAINT`, `CREATE INDEX`) with zero `DROP` or destructive statements:

1. **`0000_peaceful_night_thrasher.sql`**: Creates enums (`ai_provider`, `attempt_outcome`, `message_role`, `message_status`) and core chat tables (`conversations`, `messages`, `provider_attempts`) with indexes and cascades.
2. **`0001_aberrant_caretaker.sql`**: Creates `file_upload_status` enum and `file_objects` table (`object_key` unique constraint, owner/status/expiry indexes, optional conversation/message links).
3. **`0002_mean_venus.sql`**: Creates `revoked_sessions` and `rate_limit_counters` tables for multi-isolate consistency on Vercel serverless functions.

### Execution Command (After Approval)
```bash
cd backend
npm run db:migrate
```

**Policy**: Never execute `npm run db:push` on staging or production Neon branches; always generate additive migrations with `npm run db:generate` and apply with `npm run db:migrate`.
