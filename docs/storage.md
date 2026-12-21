# ARI Object Storage Architecture (Cloudflare R2)

ARI stores uploaded attachments in a **private Cloudflare R2 bucket** accessed via S3-compatible presigned HTTPS URLs generated exclusively on the backend.

---

## Security & Protocol Guarantees

1. **Private Bucket Only**: No public bucket ACLs (`ACL` never set) and no `r2.dev` public URLs. Downloads use short-lived presigned `GET` URLs (`120s` default) forcing `Content-Disposition: attachment; filename="<sanitized>"`.
2. **Backend-Controlled Object Keys**: Android cannot specify object keys. Server generates `owners/<sha256_prefix(ownerId)>/files/<uuid>` ensuring cross-owner isolation and zero path traversal.
3. **SigV4 Presigning Hardening (`backend/src/storage/r2Client.ts`)**:
   - Configures `@aws-sdk/client-s3` with `requestChecksumCalculation: "WHEN_REQUIRED"` and `responseChecksumValidation: "WHEN_REQUIRED"` to prevent unnecessary zero-byte CRC32 query parameter injection on presigned PUT URLs.
   - Uses `unhoistableHeaders` + `signableHeaders` so `content-type`, `content-length`, and optional `x-amz-checksum-sha256` remain cryptographically bound in `X-Amz-SignedHeaders` rather than client-bypassable headers.
   - Enforces HTTPS endpoints in production (`https://<accountId>.r2.cloudflarestorage.com`, `region: "auto"`).
4. **Zero ARI Auth Leakage to R2**: `OkHttpR2TransferClient.kt` explicitly strips `Authorization` and `Host` headers when executing direct PUT/GET calls against presigned R2 URLs, and never logs presigned URLs.

---

## File Lifecycle & Integrity State Machine

```text
             presign-upload              HEAD verified
  [Client] -----------------> (pending) ---------------> (ready)
                                  |                         |
                    expired /     |                         | DELETE /api/files/:id
                    bad metadata  v                         v
                              (failed)              (pending_delete)
                                                            |
                                              R2 Delete OK  v
                                                        (deleted)
```

- **Strict Validation**: Enforced consistently on both Android (`FileValidationRules.kt`) and Backend (`storage/types.ts`):
  - Max size: **25 MiB** (`26,214,400` bytes), positive integer only (0-byte files rejected).
  - Allowed MIME types: `image/jpeg`, `image/png`, `image/webp`, `application/pdf`, `text/plain`, `text/markdown`, `audio/mp4`, `audio/mpeg`, `audio/wav`, `audio/webm`.
- **Atomic Completion**: `POST /api/files/:id/complete` executes `HeadObject(ChecksumMode: "ENABLED")`, verifies byte length, normalized MIME type, and SHA-256 checksum (when supplied), deletes mismatched objects, and atomically transitions `pending -> ready`.
- **Resilient Deletion & Cleanup**: Conversation deletion cleans attached R2 objects before row deletion; failed R2 deletes remain `pending_delete` for safe idempotent retry; `/api/cron/cleanup-pending` cleans expired `pending` rows via bounded index lookup (`(status, upload_expires_at)`) without touching `ready` files.

---

## Live Cloud Status

- Unit tests, cryptographic SDK presigning checks, API lifecycle tests, and Android OkHttp streaming transfer tests all passed locally against mocks/local HTTP servers.
- Live upload/download verification against a provisioned Cloudflare R2 bucket remains **pending bucket creation and `R2_*` credential configuration**.
