import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import { afterEach, describe, it } from "node:test";
import { AiProviderRouter } from "../src/ai/providerRouter.js";
import { SlidingWindowRateLimiter } from "../src/auth/rateLimiter.js";
import { SessionRevocationStore } from "../src/auth/sessionRevocation.js";
import { issueSessionToken } from "../src/auth/token.js";
import { loadConfig } from "../src/config/env.js";
import { InMemoryConversationStore } from "../src/db/repository.js";
import { createAriHandlers } from "../src/http/app.js";
import type { Logger } from "../src/lib/logger.js";
import { InMemoryFileMetadataStore } from "../src/storage/fileRepository.js";
import { cleanupExpiredPendingUploads } from "../src/storage/fileService.js";
import {
  buildOwnerObjectKey,
  normalizeAndValidateMimeType,
  sanitizeFilename,
  StorageError,
  validateFileSize,
  type ObjectStorageClient,
  type PresignDownloadParams,
  type PresignUploadParams,
  type StoredObjectMetadata,
} from "../src/storage/types.js";

class MockObjectStorage implements ObjectStorageClient {
  configured = true;
  failNextDelete = false;
  readonly objects = new Map<string, StoredObjectMetadata>();
  readonly deletedKeys: string[] = [];

  constructor(
    private readonly maxFileSizeBytes = 1_024 * 1_024,
    private readonly allowedMimeTypes: ReadonlyArray<string> = ["image/png", "application/pdf", "text/plain"],
    private readonly now: () => number = Date.now,
  ) {}

  isConfigured(): boolean {
    return this.configured;
  }

  async createPresignedUpload(params: PresignUploadParams) {
    if (!this.configured) {
      throw new StorageError({ code: "STORAGE_NOT_CONFIGURED", message: "Not configured." });
    }
    const sanitizedFilename = sanitizeFilename(params.filename);
    const mimeType = normalizeAndValidateMimeType(params.mimeType, this.allowedMimeTypes);
    const sizeBytes = validateFileSize(params.sizeBytes, this.maxFileSizeBytes);
    const objectKey = buildOwnerObjectKey(params.ownerId, params.objectUuid);
    const ttl = params.ttlSeconds ?? 300;

    return {
      objectKey,
      sanitizedFilename,
      mimeType,
      sizeBytes,
      uploadUrl: `https://acct.r2.cloudflarestorage.com/ari-private/${objectKey}?X-Amz-Signature=sig-upload-secret`,
      method: "PUT" as const,
      expiresAt: new Date(this.now() + ttl * 1_000).toISOString(),
      expiresInSeconds: ttl,
      requiredHeaders: {
        "Content-Type": mimeType,
        "Content-Length": String(sizeBytes),
      },
    };
  }

  async createPresignedDownload(params: PresignDownloadParams) {
    if (!this.configured) {
      throw new StorageError({ code: "STORAGE_NOT_CONFIGURED", message: "Not configured." });
    }
    const ttl = params.ttlSeconds ?? 120;
    return {
      downloadUrl: `https://acct.r2.cloudflarestorage.com/ari-private/${params.objectKey}?response-content-disposition=attachment&X-Amz-Signature=sig-download-secret`,
      expiresAt: new Date(this.now() + ttl * 1_000).toISOString(),
      expiresInSeconds: ttl,
    };
  }

  async headObject(objectKey: string): Promise<StoredObjectMetadata | null> {
    if (!this.configured) {
      throw new StorageError({ code: "STORAGE_NOT_CONFIGURED", message: "Not configured." });
    }
    return this.objects.get(objectKey) ?? null;
  }

  async deleteObject(objectKey: string): Promise<void> {
    if (!this.configured) {
      throw new StorageError({ code: "STORAGE_NOT_CONFIGURED", message: "Not configured." });
    }
    if (this.failNextDelete) {
      this.failNextDelete = false;
      throw new StorageError({ code: "STORAGE_UPSTREAM_ERROR", message: "Simulated R2 delete 503." });
    }
    this.deletedKeys.push(objectKey);
    this.objects.delete(objectKey);
  }
}

const servers: Server[] = [];

afterEach(async () => {
  while (servers.length > 0) {
    const srv = servers.pop();
    if (srv) {
      await new Promise<void>((resolve) => srv.close(() => resolve()));
    }
  }
});

async function startFileTestServer(options: {
  storage?: MockObjectStorage;
  storageRateLimitMax?: number;
  initialNow?: number;
} = {}) {
  let currentNow = options.initialNow ?? 1_700_000_000_000;
  const nowFn = () => currentNow;
  const setNow = (next: number) => {
    currentNow = next;
  };

  const config = loadConfig({
    ARI_ACCESS_CODE: "file-test-code",
    SESSION_SECRET: "0123456789abcdef0123456789abcdef",
    R2_MAX_FILE_SIZE_BYTES: "2048",
    R2_ALLOWED_MIME_TYPES: "image/png,application/pdf,text/plain",
    R2_UPLOAD_PRESIGN_TTL_SECONDS: "300",
    R2_DOWNLOAD_PRESIGN_TTL_SECONDS: "120",
    STORAGE_RATE_LIMIT_MAX_REQUESTS: String(options.storageRateLimitMax ?? 50),
  });

  const conversationStore = new InMemoryConversationStore();
  const fileStore = new InMemoryFileMetadataStore(nowFn);
  const storage = options.storage ?? new MockObjectStorage(2048, config.r2AllowedMimeTypes, nowFn);
  const logs: Array<{ level: string; event: string; meta?: Record<string, unknown> }> = [];
  const logger: Logger = {
    info: (event, meta) => logs.push({ level: "info", event, meta }),
    warn: (event, meta) => logs.push({ level: "warn", event, meta }),
    error: (event, meta) => logs.push({ level: "error", event, meta }),
  };

  const handlers = createAriHandlers({
    config,
    router: new AiProviderRouter([], ["gemini", "groq"]),
    getStore: () => conversationStore,
    getFileStore: () => fileStore,
    storage,
    rateLimiter: new SlidingWindowRateLimiter(60_000, 50, nowFn),
    authRateLimiter: new SlidingWindowRateLimiter(60_000, 20, nowFn),
    storageRateLimiter: new SlidingWindowRateLimiter(
      60_000,
      options.storageRateLimitMax ?? 50,
      nowFn,
    ),
    revocations: new SessionRevocationStore(),
    logger,
    now: nowFn,
  });

  const server = createServer(async (req, res) => {
    const url = new URL(req.url ?? "/", "http://127.0.0.1");
    const path = url.pathname;
    if (path === "/api/health") {
      await handlers.handleHealth(req, res);
    } else if (path === "/api/conversations") {
      await handlers.handleConversationsCollection(req, res);
    } else if (path.startsWith("/api/conversations/")) {
      await handlers.handleConversationItem(req, res, path.slice("/api/conversations/".length));
    } else if (path === "/api/files/presign-upload") {
      await handlers.handlePresignUpload(req, res);
    } else if (path === "/api/files") {
      await handlers.handleFilesCollection(req, res);
    } else if (path.startsWith("/api/files/")) {
      const segments = path.split("/").filter(Boolean);
      if (segments.length === 3) {
        await handlers.handleFileItem(req, res, segments[2]);
      } else if (segments.length === 4 && segments[3] === "complete") {
        await handlers.handleCompleteUpload(req, res, segments[2]);
      } else if (segments.length === 4 && segments[3] === "download-url") {
        await handlers.handleDownloadFileUrl(req, res, segments[2]);
      } else {
        res.statusCode = 404;
        res.end();
      }
    } else {
      res.statusCode = 404;
      res.end();
    }
  });
  servers.push(server);

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
  const address = server.address();
  assert.ok(address && typeof address === "object");

  const tokenFor = (ownerId: string) =>
    issueSessionToken({
      ownerId,
      secret: config.sessionSecret,
      ttlSeconds: 3600,
      nowEpochSeconds: Math.floor(currentNow / 1_000),
    }).token;

  return {
    baseUrl: `http://127.0.0.1:${address.port}`,
    storage,
    fileStore,
    conversationStore,
    logs,
    tokenFor,
    setNow,
    getNow: nowFn,
  };
}

describe("File storage APIs and lifecycle", () => {
  it("rejects unauthorized file upload, listing, download, and delete requests", async () => {
    const { baseUrl } = await startFileTestServer();
    const fakeId = "11111111-1111-4111-8111-111111111111";

    for (const [method, path] of [
      ["POST", "/api/files/presign-upload"],
      ["POST", `/api/files/${fakeId}/complete`],
      ["GET", `/api/files/${fakeId}/download-url`],
      ["GET", "/api/files"],
      ["DELETE", `/api/files/${fakeId}`],
    ] as const) {
      const res = await fetch(`${baseUrl}${path}`, { method });
      assert.equal(res.status, 401);
    }
  });

  it("enforces owner isolation across complete, list, download, delete, and conversation attachment", async () => {
    const ctx = await startFileTestServer();
    const tokenA = ctx.tokenFor("owner-a");
    const tokenB = ctx.tokenFor("owner-b");

    const convA = await ctx.conversationStore.createConversation("owner-a", "Private chat");

    const crossConvRes = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${tokenB}` },
      body: JSON.stringify({
        filename: "note.txt",
        mimeType: "text/plain",
        sizeBytes: 64,
        conversationId: convA.id,
      }),
    });
    assert.equal(crossConvRes.status, 404);

    const presignRes = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${tokenA}` },
      body: JSON.stringify({
        filename: "../../secret report.pdf",
        mimeType: "application/pdf",
        sizeBytes: 512,
        conversationId: convA.id,
      }),
    });
    assert.equal(presignRes.status, 201);
    const presignBody = (await presignRes.json()) as {
      file: { id: string; filename: string; status: string };
      upload: { url: string; requiredHeaders: Record<string, string> };
    };
    assert.equal(presignBody.file.filename, "secret report.pdf");
    assert.equal(presignBody.file.status, "pending");
    assert.equal("objectKey" in (presignBody.file as Record<string, unknown>), false);

    const storedRecord = await ctx.fileStore.getFile("owner-a", presignBody.file.id);
    assert.ok(storedRecord);
    ctx.storage.objects.set(storedRecord.objectKey, {
      etag: '"etag-1"',
      contentLength: 512,
      contentType: "application/pdf",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });

    // Cross-owner completion attempt must fail with 404.
    const crossComplete = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokenB}` },
    });
    assert.equal(crossComplete.status, 404);

    // Owner A completes idempotently.
    const complete1 = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokenA}` },
    });
    assert.equal(complete1.status, 200);
    const complete2 = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokenA}` },
    });
    assert.equal(complete2.status, 200);
    const completedPayload = (await complete2.json()) as { file: { status: string } };
    assert.equal(completedPayload.file.status, "ready");

    // Cross-owner list, download, and delete must not see or touch owner-a's file.
    const listB = await fetch(`${ctx.baseUrl}/api/files`, {
      headers: { Authorization: `Bearer ${tokenB}` },
    });
    assert.equal(listB.status, 200);
    assert.deepEqual(((await listB.json()) as { files: unknown[] }).files, []);

    const downloadB = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}/download-url`, {
      headers: { Authorization: `Bearer ${tokenB}` },
    });
    assert.equal(downloadB.status, 404);

    const deleteB = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${tokenB}` },
    });
    assert.equal(deleteB.status, 404);

    // Owner A gets short-lived attachment download URL.
    const downloadA = await fetch(`${ctx.baseUrl}/api/files/${presignBody.file.id}/download-url`, {
      headers: { Authorization: `Bearer ${tokenA}` },
    });
    assert.equal(downloadA.status, 200);
    const dlBody = (await downloadA.json()) as { downloadUrl: string; expiresInSeconds: number };
    assert.match(dlBody.downloadUrl, /response-content-disposition=attachment/);
    assert.equal(dlBody.expiresInSeconds, 120);

    // Logs must never contain presigned URLs or signatures.
    const rawLogs = JSON.stringify(ctx.logs);
    assert.equal(rawLogs.includes("sig-upload-secret"), false);
    assert.equal(rawLogs.includes("sig-download-secret"), false);
  });

  it("rejects disallowed MIME types and oversized or zero-byte files", async () => {
    const ctx = await startFileTestServer();
    const token = ctx.tokenFor("owner-a");

    const badMime = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "xss.html",
        mimeType: "text/html",
        sizeBytes: 128,
      }),
    });
    assert.equal(badMime.status, 415);

    const oversized = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "big.pdf",
        mimeType: "application/pdf",
        sizeBytes: 4096,
      }),
    });
    assert.equal(oversized.status, 413);

    const zeroSize = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "empty.txt",
        mimeType: "text/plain",
        sizeBytes: 0,
      }),
    });
    assert.equal(zeroSize.status, 400);
  });

  it("rejects expired uploads and verification mismatches (size, MIME, checksum) and deletes invalid objects", async () => {
    const ctx = await startFileTestServer({ initialNow: 1_700_000_000_000 });
    const token = ctx.tokenFor("owner-a");

    // 1. Expired upload
    const p1 = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "expired.txt",
        mimeType: "text/plain",
        sizeBytes: 100,
      }),
    });
    const d1 = (await p1.json()) as { file: { id: string } };
    const r1 = await ctx.fileStore.getFile("owner-a", d1.file.id);
    assert.ok(r1);
    ctx.storage.objects.set(r1.objectKey, {
      etag: '"e1"',
      contentLength: 100,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });
    ctx.setNow(1_700_000_301_000);
    const expiredRes = await fetch(`${ctx.baseUrl}/api/files/${d1.file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(expiredRes.status, 410);
    assert.equal((await ctx.fileStore.getFile("owner-a", d1.file.id))?.status, "failed");
    assert.equal(ctx.storage.objects.has(r1.objectKey), false);

    // 2. Size/MIME/Checksum mismatch
    const validSha = `${"A".repeat(43)}=`;
    const p2 = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "tampered.png",
        mimeType: "image/png",
        sizeBytes: 500,
        sha256Base64: validSha,
      }),
    });
    const d2 = (await p2.json()) as { file: { id: string } };
    const r2 = await ctx.fileStore.getFile("owner-a", d2.file.id);
    assert.ok(r2);
    ctx.storage.objects.set(r2.objectKey, {
      etag: '"e2"',
      contentLength: 999,
      contentType: "image/png",
      checksumSha256: `${"B".repeat(43)}=`,
      lastModified: new Date().toISOString(),
    });
    const mismatchRes = await fetch(`${ctx.baseUrl}/api/files/${d2.file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(mismatchRes.status, 422);
    assert.equal((await ctx.fileStore.getFile("owner-a", d2.file.id))?.status, "failed");
    assert.equal(ctx.storage.objects.has(r2.objectKey), false);
  });

  it("handles failed R2 deletion via pending_delete and supports safe idempotent retries", async () => {
    const ctx = await startFileTestServer();
    const token = ctx.tokenFor("owner-a");

    const presign = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({ filename: "retry.txt", mimeType: "text/plain", sizeBytes: 42 }),
    });
    const { file } = (await presign.json()) as { file: { id: string } };
    const stored = await ctx.fileStore.getFile("owner-a", file.id);
    assert.ok(stored);
    ctx.storage.objects.set(stored.objectKey, {
      etag: '"e-retry"',
      contentLength: 42,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });
    await fetch(`${ctx.baseUrl}/api/files/${file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });

    // Simulate transient R2 delete failure -> remains pending_delete.
    ctx.storage.failNextDelete = true;
    const failedDel = await fetch(`${ctx.baseUrl}/api/files/${file.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(failedDel.status, 502);
    assert.equal((await ctx.fileStore.getFile("owner-a", file.id))?.status, "pending_delete");
    assert.equal(ctx.storage.objects.has(stored.objectKey), true);

    // Retry delete -> deletes R2 object and marks deleted.
    const retryDel = await fetch(`${ctx.baseUrl}/api/files/${file.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(retryDel.status, 200);
    assert.equal((await ctx.fileStore.getFile("owner-a", file.id))?.status, "deleted");
    assert.equal(ctx.storage.objects.has(stored.objectKey), false);

    // Third delete is idempotent and download returns 410.
    const idempotentDel = await fetch(`${ctx.baseUrl}/api/files/${file.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(idempotentDel.status, 200);

    const downloadDeleted = await fetch(`${ctx.baseUrl}/api/files/${file.id}/download-url`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(downloadDeleted.status, 410);
  });

  it("cleans up attached R2 objects when deleting conversations", async () => {
    const ctx = await startFileTestServer();
    const token = ctx.tokenFor("owner-a");
    const conv = await ctx.conversationStore.createConversation("owner-a", "Files thread");

    const presign = await fetch(`${ctx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        filename: "chart.png",
        mimeType: "image/png",
        sizeBytes: 120,
        conversationId: conv.id,
      }),
    });
    const { file } = (await presign.json()) as { file: { id: string } };
    const stored = await ctx.fileStore.getFile("owner-a", file.id);
    assert.ok(stored);
    ctx.storage.objects.set(stored.objectKey, {
      etag: '"e-conv"',
      contentLength: 120,
      contentType: "image/png",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });
    await fetch(`${ctx.baseUrl}/api/files/${file.id}/complete`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });

    const delConv = await fetch(`${ctx.baseUrl}/api/conversations/${conv.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(delConv.status, 200);
    assert.equal(ctx.storage.objects.has(stored.objectKey), false);
    assert.equal((await ctx.fileStore.getFile("owner-a", file.id))?.status, "deleted");
  });

  it("cleans expired pending uploads without touching valid ready or unexpired pending files", async () => {
    let nowMs = 1_700_000_000_000;
    const fileStore = new InMemoryFileMetadataStore(() => nowMs);
    const storage = new MockObjectStorage(2048, ["text/plain"], () => nowMs);

    const expiredPending = await fileStore.createPendingFile({
      ownerId: "owner-a",
      objectKey: buildOwnerObjectKey("owner-a", "11111111-1111-4111-8111-111111111111"),
      originalFilename: "old.txt",
      mimeType: "text/plain",
      sizeBytes: 10,
      uploadExpiresAt: new Date(nowMs + 1_000),
    });
    storage.objects.set(expiredPending.objectKey, {
      etag: '"e-old"',
      contentLength: 10,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date(nowMs).toISOString(),
    });

    const readyFile = await fileStore.createPendingFile({
      ownerId: "owner-a",
      objectKey: buildOwnerObjectKey("owner-a", "22222222-2222-4222-8222-222222222222"),
      originalFilename: "ready.txt",
      mimeType: "text/plain",
      sizeBytes: 20,
      uploadExpiresAt: new Date(nowMs + 1_000),
    });
    storage.objects.set(readyFile.objectKey, {
      etag: '"e-ready"',
      contentLength: 20,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date(nowMs).toISOString(),
    });
    await fileStore.transitionPendingToReady({
      ownerId: "owner-a",
      fileId: readyFile.id,
      etag: '"e-ready"',
      uploadedAt: new Date(nowMs),
    });

    const freshPending = await fileStore.createPendingFile({
      ownerId: "owner-a",
      objectKey: buildOwnerObjectKey("owner-a", "33333333-3333-4333-8333-333333333333"),
      originalFilename: "fresh.txt",
      mimeType: "text/plain",
      sizeBytes: 30,
      uploadExpiresAt: new Date(nowMs + 60_000),
    });

    nowMs += 5_000;
    const summary = await cleanupExpiredPendingUploads({
      fileStore,
      storage,
      now: () => nowMs,
      batchSize: 50,
    });

    assert.deepEqual(summary, { scanned: 1, cleaned: 1, deferred: 0 });
    assert.equal((await fileStore.getFile("owner-a", expiredPending.id))?.status, "failed");
    assert.equal(storage.objects.has(expiredPending.objectKey), false);
    assert.equal((await fileStore.getFile("owner-a", readyFile.id))?.status, "ready");
    assert.equal(storage.objects.has(readyFile.objectKey), true);
    assert.equal((await fileStore.getFile("owner-a", freshPending.id))?.status, "pending");
  });

  it("enforces dedicated storage rate limits and returns 503 when R2 is unconfigured", async () => {
    const limitedCtx = await startFileTestServer({ storageRateLimitMax: 2 });
    const limitedToken = limitedCtx.tokenFor("owner-a");
    for (let i = 0; i < 2; i++) {
      const ok = await fetch(`${limitedCtx.baseUrl}/api/files`, {
        headers: { Authorization: `Bearer ${limitedToken}` },
      });
      assert.equal(ok.status, 200);
    }
    const throttled = await fetch(`${limitedCtx.baseUrl}/api/files`, {
      headers: { Authorization: `Bearer ${limitedToken}` },
    });
    assert.equal(throttled.status, 429);
    assert.ok(throttled.headers.get("retry-after"));

    const unconfiguredStorage = new MockObjectStorage();
    unconfiguredStorage.configured = false;
    const uncfgCtx = await startFileTestServer({ storage: unconfiguredStorage });
    const uncfgToken = uncfgCtx.tokenFor("owner-a");

    const health = await fetch(`${uncfgCtx.baseUrl}/api/health`);
    assert.equal(health.status, 200);
    const healthJson = (await health.json()) as { storage: { r2: boolean } };
    assert.equal(healthJson.storage.r2, false);

    const presign503 = await fetch(`${uncfgCtx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${uncfgToken}` },
      body: JSON.stringify({ filename: "a.txt", mimeType: "text/plain", sizeBytes: 10 }),
    });
    assert.equal(presign503.status, 503);
    assert.equal(
      ((await presign503.json()) as { error: { code: string } }).error.code,
      "STORAGE_NOT_CONFIGURED",
    );

    // Client-supplied objectKey overrides are ignored in favor of backend owner UUID keys.
    const spoofCtx = await startFileTestServer();
    const spoofToken = spoofCtx.tokenFor("owner-a");
    const spoofRes = await fetch(`${spoofCtx.baseUrl}/api/files/presign-upload`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${spoofToken}` },
      body: JSON.stringify({
        filename: "report.pdf",
        mimeType: "application/pdf",
        sizeBytes: 256,
        objectKey: "../../other-owner/hijack.pdf",
      }),
    });
    assert.equal(spoofRes.status, 201);
    const spoofBody = (await spoofRes.json()) as { file: { id: string } };
    const storedRecord = await spoofCtx.fileStore.getFile("owner-a", spoofBody.file.id);
    assert.ok(storedRecord);
    assert.match(storedRecord.objectKey, /^owners\/[a-f0-9]{32}\/files\//);
    assert.equal(storedRecord.objectKey.includes("hijack"), false);
  });
});
