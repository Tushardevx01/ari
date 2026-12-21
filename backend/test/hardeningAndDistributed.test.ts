import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import { afterEach, describe, it } from "node:test";
import { AiProviderRouter } from "../src/ai/providerRouter.js";
import type { AiChatProvider, AiChatRequest, ProviderStreamChunk } from "../src/ai/types.js";
import { DrizzleRateLimiter, SlidingWindowRateLimiter } from "../src/auth/rateLimiter.js";
import {
  DrizzleSessionRevocationStore,
  SessionRevocationStore,
} from "../src/auth/sessionRevocation.js";
import { issueSessionToken } from "../src/auth/token.js";
import { loadConfig } from "../src/config/env.js";
import type { AriDatabase } from "../src/db/client.js";
import { InMemoryConversationStore } from "../src/db/repository.js";
import { createAriHandlers } from "../src/http/app.js";
import type { Logger } from "../src/lib/logger.js";
import { BackendMetricsTracker } from "../src/lib/metrics.js";
import { InMemoryFileMetadataStore } from "../src/storage/fileRepository.js";
import {
  StorageError,
  type ObjectStorageClient,
  type PresignedDownloadResult,
  type PresignedUploadResult,
} from "../src/storage/types.js";

const servers: Server[] = [];

afterEach(async () => {
  await Promise.all(
    servers.splice(0).map(
      (server) =>
        new Promise<void>((resolve) => {
          server.close(() => resolve());
        }),
    ),
  );
});

function silentLogger(): Logger {
  return { info() {}, warn() {}, error() {} };
}

function makeFakeProvider(
  id: "gemini" | "groq",
  responseText = "ok",
): AiChatProvider {
  return {
    id,
    model: `${id}-test`,
    isConfigured: () => true,
    async *streamChat(
      _request: AiChatRequest,
      _signal: AbortSignal,
    ): AsyncGenerator<ProviderStreamChunk, void, unknown> {
      yield { type: "delta", text: responseText };
      yield { type: "done", finishReason: "STOP" };
    },
  };
}

class SimpleTestStorage implements ObjectStorageClient {
  readonly deletedKeys: string[] = [];
  isConfigured(): boolean {
    return true;
  }
  async createPresignedUpload(): Promise<PresignedUploadResult> {
    throw new StorageError({ code: "STORAGE_UPSTREAM_ERROR", message: "unused" });
  }
  async createPresignedDownload(): Promise<PresignedDownloadResult> {
    throw new StorageError({ code: "STORAGE_UPSTREAM_ERROR", message: "unused" });
  }
  async headObject() {
    return null;
  }
  async deleteObject(objectKey: string): Promise<void> {
    this.deletedKeys.push(objectKey);
  }
}

async function startHardeningServer(overrides?: {
  cronSecret?: string;
  checkDatabaseReady?: () => Promise<boolean>;
  throwDbOnList?: boolean;
}) {
  const fixedNow = 1_700_000_000_000;
  const config = loadConfig({
    ARI_ACCESS_CODE: "test-access-code-1234",
    SESSION_SECRET: "session-secret-with-at-least-32-chars",
    CRON_SECRET: overrides?.cronSecret ?? "",
    RATE_LIMIT_MAX_REQUESTS: "50",
    AUTH_RATE_LIMIT_MAX_REQUESTS: "10",
  });
  const store = new InMemoryConversationStore();
  if (overrides?.throwDbOnList) {
    store.listConversations = async () => {
      throw new Error("NeonDbError: connection reset");
    };
  }
  const fileStore = new InMemoryFileMetadataStore(() => fixedNow);
  const storage = new SimpleTestStorage();
  const metrics = new BackendMetricsTracker(() => fixedNow);

  const handlers = createAriHandlers({
    config,
    router: new AiProviderRouter([makeFakeProvider("gemini"), makeFakeProvider("groq")]),
    getStore: () => store,
    getFileStore: () => fileStore,
    checkDatabaseReady: overrides?.checkDatabaseReady,
    storage,
    rateLimiter: new SlidingWindowRateLimiter(60_000, 50, () => fixedNow),
    authRateLimiter: new SlidingWindowRateLimiter(60_000, 10, () => fixedNow),
    revocations: new SessionRevocationStore(),
    metrics,
    logger: silentLogger(),
    now: () => fixedNow,
  });

  const server = createServer(async (req, res) => {
    const path = new URL(req.url ?? "/", "http://127.0.0.1").pathname;
    if (path === "/api/health") return handlers.handleHealth(req, res);
    if (path === "/api/ready") return handlers.handleReady(req, res);
    if (path === "/api/cron/cleanup-pending") return handlers.handleCleanupPendingUploads(req, res);
    if (path === "/api/chat") return handlers.handleChat(req, res);
    if (path === "/api/conversations") return handlers.handleConversationsCollection(req, res);
    res.statusCode = 404;
    res.end();
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  servers.push(server);
  const addr = server.address();
  assert.ok(addr && typeof addr !== "string");

  const token = issueSessionToken({
    ownerId: config.ownerId,
    secret: config.sessionSecret,
    ttlSeconds: 3600,
    nowEpochSeconds: Math.floor(fixedNow / 1_000),
  }).token;

  return {
    baseUrl: `http://127.0.0.1:${addr.port}`,
    token,
    config,
    fileStore,
    storage,
    metrics,
    fixedNow,
  };
}

describe("Backend production hardening & reliability", () => {
  it("propagates safe X-Request-Id, replaces unsafe values, and reports readiness + metrics", async () => {
    const ctx = await startHardeningServer({
      checkDatabaseReady: async () => true,
    });

    const echoed = await fetch(`${ctx.baseUrl}/api/ready`, {
      headers: { "X-Request-Id": "req_trace-123" },
    });
    assert.equal(echoed.status, 200);
    assert.equal(echoed.headers.get("x-request-id"), "req_trace-123");

    const readyBody = (await echoed.json()) as {
      status: string;
      ready: boolean;
      requestId: string;
      checks: { database: string; auth: string };
      metrics: { requestsTotal: number };
    };
    assert.equal(readyBody.status, "ready");
    assert.equal(readyBody.ready, true);
    assert.equal(readyBody.requestId, "req_trace-123");
    assert.equal(readyBody.checks.database, "ok");
    assert.equal(readyBody.checks.auth, "ok");
    assert.ok(readyBody.metrics.requestsTotal >= 1);

    // Unsafe request ID header must be replaced with a fresh UUID.
    const sanitized = await fetch(`${ctx.baseUrl}/api/health`, {
      headers: { "X-Request-Id": "bad value with spaces!!" },
    });
    assert.equal(sanitized.status, 200);
    assert.match(sanitized.headers.get("x-request-id") ?? "", /^[0-9a-f-]{36}$/);

    // Execute a chat stream and verify metrics advance cleanly without exposing prompt data.
    const chatRes = await fetch(`${ctx.baseUrl}/api/chat`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${ctx.token}`,
      },
      body: JSON.stringify({ message: "Secret user question", provider: "auto" }),
    });
    assert.equal(chatRes.status, 200);
    await chatRes.text();

    const snap = ctx.metrics.snapshot();
    assert.equal(snap.ai.requestsTotal, 1);
    assert.equal(snap.ai.successTotal, 1);
    assert.equal(JSON.stringify(snap).includes("Secret user question"), false);
  });

  it("returns 503 degraded readiness and safe 503 DATABASE_UNAVAILABLE on database failures", async () => {
    const ctx = await startHardeningServer({
      checkDatabaseReady: async () => {
        throw new Error("DATABASE_URL connection error postgres://secret");
      },
      throwDbOnList: true,
    });

    const readyRes = await fetch(`${ctx.baseUrl}/api/ready`);
    assert.equal(readyRes.status, 503);
    const readyText = await readyRes.text();
    assert.equal(readyText.includes("postgres://"), false);
    const parsedReady = JSON.parse(readyText) as { ready: boolean; checks: { database: string } };
    assert.equal(parsedReady.ready, false);
    assert.notEqual(parsedReady.checks.database, "ok");

    const listRes = await fetch(`${ctx.baseUrl}/api/conversations`, {
      headers: { Authorization: `Bearer ${ctx.token}` },
    });
    assert.equal(listRes.status, 503);
    const listErr = (await listRes.json()) as { error: { code: string; message: string } };
    assert.equal(listErr.error.code, "DATABASE_UNAVAILABLE");
    assert.equal(listErr.error.message.includes("NeonDbError"), false);
  });

  it("protects /api/cron/cleanup-pending with CRON_SECRET and cleans only expired pending files", async () => {
    const unconfigured = await startHardeningServer({ cronSecret: "" });
    const unconfiguredRes = await fetch(`${unconfigured.baseUrl}/api/cron/cleanup-pending`, {
      method: "POST",
    });
    assert.equal(unconfiguredRes.status, 503);

    const ctx = await startHardeningServer({ cronSecret: "cron-secret-value-at-least-16" });
    const unauthRes = await fetch(`${ctx.baseUrl}/api/cron/cleanup-pending`, {
      headers: { Authorization: "Bearer wrong-cron-secret" },
    });
    assert.equal(unauthRes.status, 401);

    // Seed one expired pending file and one ready file
    const expFile = await ctx.fileStore.createPendingFile({
      ownerId: ctx.config.ownerId,
      objectKey: "owners/a/files/expired-pending",
      originalFilename: "old.txt",
      mimeType: "text/plain",
      sizeBytes: 100,
      uploadExpiresAt: new Date(ctx.fixedNow - 5_000),
    });
    const readyFile = await ctx.fileStore.createPendingFile({
      ownerId: ctx.config.ownerId,
      objectKey: "owners/a/files/valid-ready",
      originalFilename: "keep.pdf",
      mimeType: "application/pdf",
      sizeBytes: 200,
      uploadExpiresAt: new Date(ctx.fixedNow - 5_000),
    });
    await ctx.fileStore.transitionPendingToReady({
      ownerId: ctx.config.ownerId,
      fileId: readyFile.id,
      etag: '"etag-ready"',
      uploadedAt: new Date(ctx.fixedNow - 10_000),
    });

    const cronRes = await fetch(`${ctx.baseUrl}/api/cron/cleanup-pending`, {
      method: "GET",
      headers: { Authorization: "Bearer cron-secret-value-at-least-16" },
    });
    assert.equal(cronRes.status, 200);
    const summary = (await cronRes.json()) as { scanned: number; cleaned: number; deferred: number };
    assert.equal(summary.scanned, 1);
    assert.equal(summary.cleaned, 1);
    assert.equal(summary.deferred, 0);
    assert.deepEqual(ctx.storage.deletedKeys, ["owners/a/files/expired-pending"]);
    assert.equal((await ctx.fileStore.getFile(ctx.config.ownerId, expFile.id))?.status, "failed");
    assert.equal((await ctx.fileStore.getFile(ctx.config.ownerId, readyFile.id))?.status, "ready");
  });

  it("supports DrizzleSessionRevocationStore & DrizzleRateLimiter with safe missing-table fallback", async () => {
    const missingTableError = Object.assign(new Error('relation "revoked_sessions" does not exist'), {
      code: "42P01",
    });

    const brokenDb = {
      insert() {
        return {
          values() {
            return {
              onConflictDoUpdate() {
                return {
                  returning() {
                    return Promise.reject(missingTableError);
                  },
                  then(_onFulfilled: unknown, onRejected: (e: unknown) => unknown) {
                    return Promise.reject(missingTableError).catch(onRejected);
                  },
                };
              },
            };
          },
        };
      },
      select() {
        return {
          from() {
            return {
              where() {
                return {
                  limit() {
                    return Promise.reject(missingTableError);
                  },
                };
              },
            };
          },
        };
      },
    } as unknown as AriDatabase;

    const revocations = new DrizzleSessionRevocationStore(brokenDb, silentLogger());
    await revocations.revoke("sid-1", Math.floor(Date.now() / 1_000) + 60);
    // Same isolate still catches local mirror revocation even if migration 0002 is pending.
    assert.equal(await revocations.isRevoked("sid-1"), true);
    assert.equal(await revocations.isRevoked("sid-other"), false);

    // Rate limiter falls back cleanly when counter table isn't migrated yet, and enforces limit when DB responds.
    let fakeCount = 0;
    const nowMs = 1_700_000_000_000;
    const workingRateDb = {
      insert() {
        return {
          values() {
            return {
              onConflictDoUpdate() {
                return {
                  async returning() {
                    fakeCount++;
                    return [{ requestCount: fakeCount, windowStart: new Date(nowMs) }];
                  },
                };
              },
            };
          },
        };
      },
    } as unknown as AriDatabase;

    const rateLimiter = new DrizzleRateLimiter(workingRateDb, 60_000, 2, () => nowMs, silentLogger());
    const d1 = await rateLimiter.check("auth:1.2.3.4");
    const d2 = await rateLimiter.check("auth:1.2.3.4");
    const d3 = await rateLimiter.check("auth:1.2.3.4");
    assert.equal(d1.allowed, true);
    assert.equal(d1.remaining, 1);
    assert.equal(d2.allowed, true);
    assert.equal(d2.remaining, 0);
    assert.equal(d3.allowed, false);
    assert.equal(d3.retryAfterSeconds, 60);

    const fallbackLimiter = new DrizzleRateLimiter(brokenDb, 60_000, 1, () => nowMs, silentLogger());
    assert.equal((await fallbackLimiter.check("chat:a")).allowed, true);
    assert.equal((await fallbackLimiter.check("chat:a")).allowed, false);
  });
});
