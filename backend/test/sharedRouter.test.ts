import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import { afterEach, describe, it } from "node:test";
import { AiProviderRouter } from "../src/ai/providerRouter.js";
import type { AiChatProvider, AiChatRequest, ProviderStreamChunk } from "../src/ai/types.js";
import apiIndexHandler from "../api/index.js";
import { SlidingWindowRateLimiter } from "../src/auth/rateLimiter.js";
import { SessionRevocationStore } from "../src/auth/sessionRevocation.js";
import { issueSessionToken } from "../src/auth/token.js";
import { loadConfig } from "../src/config/env.js";
import { InMemoryConversationStore } from "../src/db/repository.js";
import { createAriHandlers } from "../src/http/app.js";
import { routeAriHttpRequest } from "../src/http/router.js";
import type { Logger } from "../src/lib/logger.js";
import { InMemoryFileMetadataStore } from "../src/storage/fileRepository.js";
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

const silentLogger: Logger = { info() {}, warn() {}, error() {} };

class MockStorage implements ObjectStorageClient {
  readonly objects = new Map<string, StoredObjectMetadata>();
  isConfigured(): boolean {
    return true;
  }
  async createPresignedUpload(params: PresignUploadParams) {
    const mimeType = normalizeAndValidateMimeType(params.mimeType, ["text/plain", "application/pdf"]);
    const sizeBytes = validateFileSize(params.sizeBytes, 1_048_576);
    const objectKey = buildOwnerObjectKey(params.ownerId, params.objectUuid);
    return {
      objectKey,
      sanitizedFilename: sanitizeFilename(params.filename),
      mimeType,
      sizeBytes,
      uploadUrl: `https://acct.r2.cloudflarestorage.com/ari/${objectKey}?X-Amz-Signature=sig`,
      method: "PUT" as const,
      expiresAt: new Date(Date.now() + 300_000).toISOString(),
      expiresInSeconds: 300,
      requiredHeaders: { "Content-Type": mimeType, "Content-Length": String(sizeBytes) },
    };
  }
  async createPresignedDownload(params: PresignDownloadParams) {
    return {
      downloadUrl: `https://acct.r2.cloudflarestorage.com/ari/${params.objectKey}?X-Amz-Signature=sig`,
      expiresAt: new Date(Date.now() + 120_000).toISOString(),
      expiresInSeconds: 120,
    };
  }
  async headObject(objectKey: string) {
    return this.objects.get(objectKey) ?? null;
  }
  async deleteObject(objectKey: string) {
    this.objects.delete(objectKey);
  }
  async verifyConfiguredOrThrow() {
    throw new StorageError({ code: "STORAGE_NOT_CONFIGURED", message: "unused" });
  }
}

async function startRouterServer() {
  let streamAborted = false;
  let nowMs = 1_700_000_000_000;
  const config = loadConfig({
    ARI_ACCESS_CODE: "shared-router-access-code-123",
    SESSION_SECRET: "shared-router-session-secret-32-chars",
    CRON_SECRET: "shared-router-cron-secret-32-chars",
    GEMINI_API_KEY: "test-gemini-key",
    RATE_LIMIT_MAX_REQUESTS: "100",
    AUTH_RATE_LIMIT_MAX_REQUESTS: "20",
  });

  const provider: AiChatProvider = {
    id: "gemini",
    model: "gemini-test",
    isConfigured: () => true,
    async *streamChat(
      request: AiChatRequest,
      signal: AbortSignal,
    ): AsyncGenerator<ProviderStreamChunk, void, unknown> {
      const last = request.messages[request.messages.length - 1]?.content ?? "";
      if (last === "HANG_STREAM") {
        yield { type: "delta", text: "first " };
        await new Promise<void>((_, reject) => {
          signal.addEventListener("abort", () => {
            streamAborted = true;
            reject(new Error("aborted"));
          });
        });
      }
      yield { type: "delta", text: "Hello from shared router" };
      yield { type: "done", finishReason: "STOP" };
    },
  };

  const convStore = new InMemoryConversationStore();
  const fileStore = new InMemoryFileMetadataStore(() => nowMs);
  const storage = new MockStorage();

  const handlers = createAriHandlers({
    config,
    router: new AiProviderRouter([provider]),
    getStore: () => convStore,
    getFileStore: () => fileStore,
    checkDatabaseReady: async () => true,
    storage,
    rateLimiter: new SlidingWindowRateLimiter(60_000, 100, () => nowMs),
    authRateLimiter: new SlidingWindowRateLimiter(60_000, 20, () => nowMs),
    storageRateLimiter: new SlidingWindowRateLimiter(60_000, 100, () => nowMs),
    revocations: new SessionRevocationStore(),
    logger: silentLogger,
    now: () => nowMs,
  });

  const server = createServer(async (req, res) => {
    await routeAriHttpRequest(req, res, handlers);
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  servers.push(server);
  const addr = server.address();
  assert.ok(addr && typeof addr !== "string");

  return {
    baseUrl: `http://127.0.0.1:${addr.port}`,
    config,
    convStore,
    fileStore,
    storage,
    setNow: (ms: number) => {
      nowMs = ms;
    },
    wasStreamAborted: () => streamAborted,
  };
}

describe("Consolidated Vercel shared router (/api/index)", () => {
  it("routes all 13 endpoints identically across direct paths and Vercel __ariPath rewrites", async () => {
    const ctx = await startRouterServer();

    // 1. Health & Readiness (direct + rewritten, plus method check & X-Request-Id)
    const healthDirect = await fetch(`${ctx.baseUrl}/api/health`, {
      headers: { "X-Request-Id": "trace-health-1" },
    });
    assert.equal(healthDirect.status, 200);
    assert.equal(healthDirect.headers.get("x-request-id"), "trace-health-1");

    const healthRewritten = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/health`);
    assert.equal(healthRewritten.status, 200);
    assert.equal(((await healthRewritten.json()) as { status: string }).status, "ok");

    const wrongMethod = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/ready`, {
      method: "POST",
    });
    assert.equal(wrongMethod.status, 405);
    assert.ok(wrongMethod.headers.get("x-request-id"));

    const readyRewritten = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/ready`);
    assert.equal(readyRewritten.status, 200);
    assert.equal(((await readyRewritten.json()) as { ready: boolean }).ready, true);

    // 2. Auth session via rewrite + unauthorized guard
    const unauthConv = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/conversations`);
    assert.equal(unauthConv.status, 401);

    const sessionRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: ctx.config.accessCode }),
    });
    assert.equal(sessionRes.status, 200);
    const { token } = (await sessionRes.json()) as { token: string };
    assert.ok(token);

    // 3. SSE chat via rewrite + conversation creation + get + list
    const chatRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/chat`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({ message: "Hi ARI", provider: "auto" }),
    });
    assert.equal(chatRes.status, 200);
    assert.match(chatRes.headers.get("content-type") ?? "", /text\/event-stream/);
    const sseText = await chatRes.text();
    assert.match(sseText, /Hello from shared router/);
    const convMatch = sseText.match(/"conversationId":"([0-9a-f-]+)"/);
    assert.ok(convMatch);
    const conversationId = convMatch[1];

    const listConvs = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/conversations`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(listConvs.status, 200);
    assert.equal(((await listConvs.json()) as { conversations: unknown[] }).conversations.length, 1);

    const getConv = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations/${conversationId}`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    assert.equal(getConv.status, 200);
    assert.equal(((await getConv.json()) as { messages: unknown[] }).messages.length, 2);

    // 4. File APIs + query parameter preservation (?conversationId=...) via rewrite
    const presignRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/presign-upload`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify({
          filename: "doc.txt",
          mimeType: "text/plain",
          sizeBytes: 12,
          conversationId,
        }),
      },
    );
    assert.equal(presignRes.status, 201);
    const presignBody = (await presignRes.json()) as { file: { id: string } };
    const storedFile = await ctx.fileStore.getFile(ctx.config.ownerId, presignBody.file.id);
    assert.ok(storedFile);
    ctx.storage.objects.set(storedFile.objectKey, {
      etag: '"etag-1"',
      contentLength: 12,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });

    const completeRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/${presignBody.file.id}/complete`,
      {
        method: "POST",
        headers: { Authorization: `Bearer ${token}` },
      },
    );
    assert.equal(completeRes.status, 200);

    // Unrelated UUID conversation filter proves query string survived Vercel rewrite!
    const otherFilterRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files&conversationId=00000000-0000-4000-8000-000000000000`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    assert.equal(otherFilterRes.status, 200);
    assert.equal(((await otherFilterRes.json()) as { files: unknown[] }).files.length, 0);

    const matchingFilterRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files&conversationId=${conversationId}`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    assert.equal(matchingFilterRes.status, 200);
    assert.equal(((await matchingFilterRes.json()) as { files: unknown[] }).files.length, 1);

    const dlUrlRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/${presignBody.file.id}/download-url`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    assert.equal(dlUrlRes.status, 200);

    const deleteFileRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/${presignBody.file.id}`,
      {
        method: "DELETE",
        headers: { Authorization: `Bearer ${token}` },
      },
    );
    assert.equal(deleteFileRes.status, 200);

    // 5. Delete single conversation & delete-all route via rewrite
    const deleteConvRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations/${conversationId}`,
      {
        method: "DELETE",
        headers: { Authorization: `Bearer ${token}` },
      },
    );
    assert.equal(deleteConvRes.status, 200);

    // 6. Cron endpoint preserves CRON_SECRET enforcement across rewrite
    const cronUnauth = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/cron/cleanup-pending`,
    );
    assert.equal(cronUnauth.status, 401);

    const cronOk = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/cron/cleanup-pending`,
      { headers: { Authorization: `Bearer ${ctx.config.cronSecret}` } },
    );
    assert.equal(cronOk.status, 200);

    // 7. Unknown, bare /api/index, and traversal paths cleanly return 404 with X-Request-Id
    for (const badPath of [
      "/api/index",
      "/api/unknown",
      "/api/files/123/extra/segments",
      "/api/index?__ariPath=/api/conversations/../health",
    ]) {
      const res404 = await fetch(`${ctx.baseUrl}${badPath}`);
      assert.equal(res404.status, 404, `Expected 404 for ${badPath}`);
      assert.ok(res404.headers.get("x-request-id"));
      assert.equal(res404.headers.get("x-content-type-options"), "nosniff");
    }

    // 8. Logout invalidates token cleanly through shared router
    const logoutRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/auth/logout`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(logoutRes.status, 200);

    const afterLogout = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/conversations`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(afterLogout.status, 401);
  });

  it("propagates SSE client disconnect cancellation through the shared router", async () => {
    const ctx = await startRouterServer();
    const sessionRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: ctx.config.accessCode }),
    });
    const { token } = (await sessionRes.json()) as { token: string };

    const abortController = new AbortController();
    const chatRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/chat`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({ message: "HANG_STREAM", provider: "auto" }),
      signal: abortController.signal,
    });
    assert.equal(chatRes.status, 200);
    const reader = chatRes.body?.getReader();
    assert.ok(reader);
    await reader.read();
    abortController.abort();
    await new Promise((resolve) => setTimeout(resolve, 40));
    assert.equal(ctx.wasStreamAborted(), true);
  });

  it("enforces cross-owner isolation, delete-all conversations, and exposes single Vercel handler", async () => {
    assert.equal(typeof apiIndexHandler, "function");

    const ctx = await startRouterServer();
    const ownerSession = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: ctx.config.accessCode }),
    });
    assert.equal(ownerSession.status, 200);
    const { token: ownerToken } = (await ownerSession.json()) as { token: string };

    const chatRes = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/chat`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${ownerToken}`,
      },
      body: JSON.stringify({ message: "Owner A prompt", provider: "auto" }),
    });
    assert.equal(chatRes.status, 200);
    const sseText = await chatRes.text();
    const convMatch = sseText.match(/"conversationId":"([0-9a-f-]+)"/);
    assert.ok(convMatch);
    const conversationId = convMatch[1];

    const presignRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/presign-upload`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${ownerToken}`,
        },
        body: JSON.stringify({
          filename: "private.txt",
          mimeType: "text/plain",
          sizeBytes: 8,
          conversationId,
        }),
      },
    );
    assert.equal(presignRes.status, 201);
    const { file } = (await presignRes.json()) as { file: { id: string } };
    const storedFile = await ctx.fileStore.getFile(ctx.config.ownerId, file.id);
    assert.ok(storedFile);
    ctx.storage.objects.set(storedFile.objectKey, {
      etag: '"etag-private"',
      contentLength: 8,
      contentType: "text/plain",
      checksumSha256: null,
      lastModified: new Date().toISOString(),
    });

    const completeRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/files/${file.id}/complete`,
      {
        method: "POST",
        headers: { Authorization: `Bearer ${ownerToken}` },
      },
    );
    assert.equal(completeRes.status, 200);

    const otherOwnerToken = issueSessionToken({
      ownerId: "other-owner",
      secret: ctx.config.sessionSecret,
      ttlSeconds: ctx.config.sessionTtlSeconds,
      nowEpochSeconds: 1_700_000_000,
    }).token;

    const otherConvList = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations`,
      { headers: { Authorization: `Bearer ${otherOwnerToken}` } },
    );
    assert.equal(otherConvList.status, 200);
    assert.equal(((await otherConvList.json()) as { conversations: unknown[] }).conversations.length, 0);

    const otherConvGet = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations/${conversationId}`,
      { headers: { Authorization: `Bearer ${otherOwnerToken}` } },
    );
    assert.equal(otherConvGet.status, 404);

    const otherConvDelete = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations/${conversationId}`,
      {
        method: "DELETE",
        headers: { Authorization: `Bearer ${otherOwnerToken}` },
      },
    );
    assert.equal(otherConvDelete.status, 404);

    const otherFilesList = await fetch(`${ctx.baseUrl}/api/index?__ariPath=/api/files`, {
      headers: { Authorization: `Bearer ${otherOwnerToken}` },
    });
    assert.equal(otherFilesList.status, 200);
    assert.equal(((await otherFilesList.json()) as { files: unknown[] }).files.length, 0);

    for (const check of [
      { path: `/api/files/${file.id}/download-url`, method: "GET" },
      { path: `/api/files/${file.id}/complete`, method: "POST" },
      { path: `/api/files/${file.id}`, method: "DELETE" },
    ]) {
      const res = await fetch(`${ctx.baseUrl}/api/index?__ariPath=${check.path}`, {
        method: check.method,
        headers: { Authorization: `Bearer ${otherOwnerToken}` },
      });
      assert.equal(res.status, 404, `Expected 404 for cross-owner ${check.method} ${check.path}`);
    }

    // Owner A still retains full access and can delete all conversations cleanly
    const ownerConvGet = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations/${conversationId}`,
      { headers: { Authorization: `Bearer ${ownerToken}` } },
    );
    assert.equal(ownerConvGet.status, 200);

    const deleteAllRes = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations`,
      {
        method: "DELETE",
        headers: { Authorization: `Bearer ${ownerToken}` },
      },
    );
    assert.equal(deleteAllRes.status, 200);

    const afterDeleteAll = await fetch(
      `${ctx.baseUrl}/api/index?__ariPath=/api/conversations`,
      { headers: { Authorization: `Bearer ${ownerToken}` } },
    );
    assert.equal(afterDeleteAll.status, 200);
    assert.equal(
      ((await afterDeleteAll.json()) as { conversations: unknown[] }).conversations.length,
      0,
    );
  });
});
