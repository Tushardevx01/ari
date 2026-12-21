import { randomUUID } from "node:crypto";
import type { IncomingMessage, ServerResponse } from "node:http";
import { z } from "zod";
import { formatSseEvent } from "../ai/sse.js";
import { AiProviderRouter } from "../ai/providerRouter.js";
import { AiProviderError, type ChatMessage } from "../ai/types.js";
import { verifyAccessCode } from "../auth/accessCode.js";
import { SlidingWindowRateLimiter, type RateLimiter } from "../auth/rateLimiter.js";
import type { SessionRevocationTracker } from "../auth/sessionRevocation.js";
import {
  extractBearerToken,
  issueSessionToken,
  verifySessionToken,
  type SessionClaims,
} from "../auth/token.js";
import { getPublicCapabilities, type BackendConfig } from "../config/env.js";
import type { ConversationStore, StoredAttemptOutcome } from "../db/repository.js";
import { defaultLogger, type Logger } from "../lib/logger.js";
import { BackendMetricsTracker } from "../lib/metrics.js";
import {
  InMemoryFileMetadataStore,
  type FileMetadataStore,
} from "../storage/fileRepository.js";
import {
  cleanupExpiredPendingUploads,
  FileServiceError,
  FileStorageService,
} from "../storage/fileService.js";
import { createR2ClientFromConfig } from "../storage/r2Client.js";
import { StorageError, type ObjectStorageClient } from "../storage/types.js";

export interface AriHttpDependencies {
  config: BackendConfig;
  router: AiProviderRouter;
  getStore: () => ConversationStore;
  getFileStore?: () => FileMetadataStore;
  checkDatabaseReady?: () => Promise<boolean>;
  storage?: ObjectStorageClient;
  rateLimiter: RateLimiter;
  authRateLimiter: RateLimiter;
  storageRateLimiter?: RateLimiter;
  revocations: SessionRevocationTracker;
  metrics?: BackendMetricsTracker;
  logger?: Logger;
  now?: () => number;
}

const sessionRequestSchema = z.object({
  accessCode: z.string().min(1).max(256),
});

const chatRequestSchema = z.object({
  conversationId: z.string().uuid().optional().nullable(),
  message: z.string().trim().min(1).max(16_000),
  provider: z.enum(["auto", "gemini", "groq"]).default("auto"),
  fallbackEnabled: z.boolean().default(true),
  retry: z.boolean().optional().default(false),
});

const uuidSchema = z.string().uuid();

const presignUploadRequestSchema = z.object({
  filename: z.string().trim().min(1).max(255),
  mimeType: z.string().trim().min(1).max(128),
  sizeBytes: z.number().finite(),
  sha256Base64: z.string().trim().min(1).max(128).optional().nullable(),
  conversationId: z.string().uuid().optional().nullable(),
});

const MAX_BODY_BYTES = 128 * 1_024;

function setSecurityHeaders(res: ServerResponse): void {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Referrer-Policy", "no-referrer");
}

function sendJson(res: ServerResponse, statusCode: number, body: unknown): void {
  setSecurityHeaders(res);
  res.statusCode = statusCode;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.end(JSON.stringify(body));
}

function getClientIp(req: IncomingMessage): string {
  const forwarded = req.headers["x-forwarded-for"];
  if (typeof forwarded === "string" && forwarded.trim()) {
    return forwarded.split(",")[0].trim();
  }
  if (Array.isArray(forwarded) && forwarded[0]) {
    return forwarded[0].split(",")[0].trim();
  }
  return req.socket?.remoteAddress ?? "unknown";
}

function applyRateLimitHeaders(
  res: ServerResponse,
  limit: number,
  remaining: number,
  retryAfterSeconds: number,
): void {
  res.setHeader("X-RateLimit-Limit", String(limit));
  res.setHeader("X-RateLimit-Remaining", String(remaining));
  if (retryAfterSeconds > 0) {
    res.setHeader("Retry-After", String(retryAfterSeconds));
  }
}

async function readJsonBody(req: IncomingMessage): Promise<unknown> {
  // Vercel Node runtime may pre-parse req.body on JSON requests.
  const preParsed = (req as IncomingMessage & { body?: unknown }).body;
  if (preParsed !== undefined && preParsed !== null) {
    if (typeof preParsed === "string") {
      return preParsed.length === 0 ? {} : JSON.parse(preParsed);
    }
    return preParsed;
  }

  const chunks: Buffer[] = [];
  let totalBytes = 0;

  for await (const chunk of req) {
    const buffer = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    totalBytes += buffer.length;
    if (totalBytes > MAX_BODY_BYTES) {
      throw new AiProviderError({
        code: "INVALID_REQUEST",
        statusCode: 413,
        retryable: false,
        message: "Request body exceeds maximum allowed size.",
      });
    }
    chunks.push(buffer);
  }

  if (chunks.length === 0) return {};
  const raw = Buffer.concat(chunks).toString("utf8").trim();
  if (!raw) return {};
  return JSON.parse(raw);
}

function normalizeRequestId(req: IncomingMessage): string {
  const raw = req.headers["x-request-id"];
  const candidate = Array.isArray(raw) ? raw[0] : raw;
  if (typeof candidate === "string" && /^[A-Za-z0-9._-]{1,64}$/.test(candidate.trim())) {
    return candidate.trim();
  }
  return randomUUID();
}

function beginRequest(
  req: IncomingMessage,
  res: ServerResponse,
  metrics: BackendMetricsTracker,
): string {
  const requestId = normalizeRequestId(req);
  res.setHeader("X-Request-Id", requestId);
  metrics.recordRequest();
  return requestId;
}

function isDatabaseError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  if (err instanceof StorageError || err instanceof FileServiceError || err instanceof AiProviderError) {
    return false;
  }
  const candidate = err as { name?: string; code?: string; message?: string };
  const name = candidate.name ?? "";
  const message = candidate.message ?? "";
  return (
    name.includes("Neon") ||
    name.includes("Drizzle") ||
    typeof candidate.code === "string" && /^[0-9A-Z]{5}$/.test(candidate.code) ||
    message.includes("DATABASE_URL") ||
    message.includes("connection") ||
    message.includes("ECONNREFUSED")
  );
}

async function authenticateRequest(
  req: IncomingMessage,
  res: ServerResponse,
  deps: AriHttpDependencies,
  metrics: BackendMetricsTracker,
  requestId: string,
): Promise<SessionClaims | null> {
  const token = extractBearerToken(req.headers.authorization);
  if (!token) {
    metrics.recordAuthRejected();
    sendJson(res, 401, {
      error: { code: "UNAUTHORIZED", message: "Missing bearer session token." },
    });
    return null;
  }

  const nowSeconds = Math.floor((deps.now ?? Date.now)() / 1_000);
  const result = verifySessionToken(token, deps.config.sessionSecret, nowSeconds);
  if (!result.ok) {
    metrics.recordAuthRejected();
    const message =
      result.reason === "EXPIRED"
        ? "Session token expired. Please sign in again."
        : "Invalid session token.";
    deps.logger?.warn("auth.token.rejected", { requestId, reason: result.reason });
    sendJson(res, 401, {
      error: {
        code: result.reason === "EXPIRED" ? "TOKEN_EXPIRED" : "UNAUTHORIZED",
        message,
      },
    });
    return null;
  }

  if (await deps.revocations.isRevoked(result.claims.sid, nowSeconds)) {
    metrics.recordAuthRejected();
    sendJson(res, 401, {
      error: { code: "TOKEN_REVOKED", message: "Session has been signed out." },
    });
    return null;
  }

  return result.claims;
}

async function enforceRateLimit(
  res: ServerResponse,
  limiter: RateLimiter,
  key: string,
  metrics: BackendMetricsTracker,
  logger: Logger,
  requestId: string,
): Promise<boolean> {
  const decision = await limiter.check(key);
  applyRateLimitHeaders(res, decision.limit, decision.remaining, decision.retryAfterSeconds);
  if (!decision.allowed) {
    metrics.recordRateLimitHit();
    logger.warn("http.rate_limit_exceeded", {
      requestId,
      scope: key.split(":")[0] ?? "unknown",
      retryAfterSeconds: decision.retryAfterSeconds,
    });
    sendJson(res, 429, {
      error: {
        code: "RATE_LIMITED",
        message: "Too many requests. Please wait before retrying.",
        retryAfterSeconds: decision.retryAfterSeconds,
      },
    });
    return false;
  }
  return true;
}

export function createAriHandlers(deps: AriHttpDependencies) {
  const logger = deps.logger ?? defaultLogger;
  const now = deps.now ?? Date.now;
  const metrics = deps.metrics ?? new BackendMetricsTracker(now);
  const storage = deps.storage ?? createR2ClientFromConfig(deps.config);
  let fallbackFileStore: InMemoryFileMetadataStore | null = null;
  const resolveFileStore = (): FileMetadataStore => {
    if (deps.getFileStore) {
      return deps.getFileStore();
    }
    fallbackFileStore ??= new InMemoryFileMetadataStore(now);
    return fallbackFileStore;
  };
  const storageRateLimiter =
    deps.storageRateLimiter ??
    new SlidingWindowRateLimiter(
      deps.config.rateLimitWindowMs,
      deps.config.storageRateLimitMaxRequests,
      now,
    );
  const fileService = new FileStorageService(deps.config, storage, now);

  function resolveDatabases(res: ServerResponse): {
    store: ConversationStore;
    fileStore: FileMetadataStore;
  } | null {
    try {
      return {
        store: deps.getStore(),
        fileStore: resolveFileStore(),
      };
    } catch {
      sendJson(res, 503, {
        error: {
          code: "DATABASE_NOT_CONFIGURED",
          message: "Persistent conversation database is not configured.",
        },
      });
      return null;
    }
  }

  function handleFileError(res: ServerResponse, err: unknown): void {
    if (err instanceof StorageError || err instanceof FileServiceError) {
      sendJson(res, err.statusCode, {
        error: { code: err.code, message: err.message },
      });
      return;
    }
    if (isDatabaseError(err)) {
      sendJson(res, 503, {
        error: { code: "DATABASE_UNAVAILABLE", message: "Database temporarily unavailable." },
      });
      return;
    }
    sendJson(res, 500, {
      error: { code: "INTERNAL_ERROR", message: "File storage operation failed." },
    });
  }

  async function handleHealth(req: IncomingMessage, res: ServerResponse): Promise<void> {
    beginRequest(req, res, metrics);
    if (req.method !== "GET") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET." } });
      return;
    }
    sendJson(res, 200, getPublicCapabilities(deps.config));
  }

  async function handleReady(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "GET") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET." } });
      return;
    }

    const capabilities = getPublicCapabilities(deps.config);
    let databaseReady = false;
    let databaseStatus: "ok" | "unconfigured" | "error" = "error";

    try {
      if (deps.checkDatabaseReady) {
        databaseReady = await deps.checkDatabaseReady();
        databaseStatus = databaseReady ? "ok" : "error";
      } else {
        deps.getStore();
        databaseReady = true;
        databaseStatus = "ok";
      }
    } catch (err) {
      databaseReady = false;
      databaseStatus =
        err instanceof Error && err.message.includes("DATABASE_URL") ? "unconfigured" : "error";
      logger.warn("readiness.database_check_failed", {
        requestId,
        databaseStatus,
      });
    }

    const ready = databaseReady && capabilities.authConfigured;
    sendJson(res, ready ? 200 : 503, {
      status: ready ? "ready" : "degraded",
      ready,
      requestId,
      timestamp: new Date(now()).toISOString(),
      checks: {
        database: databaseStatus,
        auth: capabilities.authConfigured ? "ok" : "unconfigured",
        storage: capabilities.storage.r2 ? "ok" : "unconfigured",
        providers: capabilities.providers,
      },
      metrics: metrics.snapshot(),
    });
  }

  async function handleCreateSession(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use POST." } });
      return;
    }

    const ip = getClientIp(req);
    if (!(await enforceRateLimit(res, deps.authRateLimiter, `auth:${ip}`, metrics, logger, requestId))) {
      return;
    }

    if (!deps.config.accessCode || deps.config.sessionSecret.length < 16) {
      sendJson(res, 503, {
        error: {
          code: "AUTH_NOT_CONFIGURED",
          message: "Backend authentication is not configured yet.",
        },
      });
      return;
    }

    let rawBody: unknown;
    try {
      rawBody = await readJsonBody(req);
    } catch {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Request body must be valid JSON." },
      });
      return;
    }

    const parsed = sessionRequestSchema.safeParse(rawBody);
    if (!parsed.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Access code is required." },
      });
      return;
    }

    const valid = verifyAccessCode(parsed.data.accessCode, deps.config.accessCode);
    if (!valid) {
      metrics.recordAuthRejected();
      logger.warn("auth.session.rejected", { requestId, ip });
      sendJson(res, 401, {
        error: { code: "INVALID_ACCESS_CODE", message: "Invalid access code." },
      });
      return;
    }

    const issued = issueSessionToken({
      ownerId: deps.config.ownerId,
      secret: deps.config.sessionSecret,
      ttlSeconds: deps.config.sessionTtlSeconds,
      nowEpochSeconds: Math.floor(now() / 1_000),
    });

    metrics.recordAuthIssued();
    logger.info("auth.session.issued", {
      requestId,
      sessionId: issued.sessionId,
      expiresAt: issued.expiresAtIso,
    });

    sendJson(res, 200, {
      token: issued.token,
      tokenType: "Bearer",
      expiresAt: issued.expiresAtIso,
      expiresAtEpochSeconds: issued.expiresAtEpochSeconds,
    });
  }

  async function handleLogout(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use POST." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    await deps.revocations.revoke(claims.sid, claims.exp);
    logger.info("auth.session.revoked", { requestId, sessionId: claims.sid });
    sendJson(res, 200, { status: "signed_out" });
  }

  async function handleChat(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use POST." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        deps.rateLimiter,
        `chat:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    let rawBody: unknown;
    try {
      rawBody = await readJsonBody(req);
    } catch (err) {
      if (err instanceof AiProviderError && err.statusCode === 413) {
        sendJson(res, 413, { error: { code: "PAYLOAD_TOO_LARGE", message: err.message } });
        return;
      }
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Request body must be valid JSON." },
      });
      return;
    }

    const parsed = chatRequestSchema.safeParse(rawBody);
    if (!parsed.success) {
      sendJson(res, 400, {
        error: {
          code: "INVALID_REQUEST",
          message: "Invalid chat request payload.",
        },
      });
      return;
    }

    let store: ConversationStore;
    try {
      store = deps.getStore();
    } catch {
      sendJson(res, 503, {
        error: {
          code: "DATABASE_NOT_CONFIGURED",
          message: "Persistent conversation database is not configured.",
        },
      });
      return;
    }

    const input = parsed.data;
    let conversationId = input.conversationId ?? null;
    let contextMessages: ChatMessage[];
    let userMessageId: string;
    try {
      if (conversationId) {
        const existing = await store.getConversation(claims.sub, conversationId);
        if (!existing) {
          sendJson(res, 404, {
            error: { code: "CONVERSATION_NOT_FOUND", message: "Conversation not found." },
          });
          return;
        }
      } else {
        const created = await store.createConversation(claims.sub, input.message);
        conversationId = created.id;
      }

      // Load prior context before appending the new prompt to prevent duplication.
      const prior = await store.getRecentContextMessages(
        claims.sub,
        conversationId,
        Math.max(0, deps.config.maxContextMessages - 1),
      );

      const lastPrior = prior[prior.length - 1];
      const shouldAppendUserMessage = !(
        input.retry &&
        lastPrior &&
        lastPrior.role === "user" &&
        lastPrior.content === input.message
      );

      const userMessage = shouldAppendUserMessage
        ? await store.appendMessage(claims.sub, {
            conversationId,
            role: "user",
            content: input.message,
            status: "completed",
          })
        : lastPrior;

      userMessageId = userMessage.id;
      contextMessages = (shouldAppendUserMessage ? [...prior, userMessage] : prior)
        .filter((m) => m.role === "user" || m.role === "assistant")
        .map((m) => ({ role: m.role, content: m.content }));
    } catch (err) {
      if (isDatabaseError(err)) {
        logger.error("ai.chat.db_unavailable", { requestId });
        sendJson(res, 503, {
          error: { code: "DATABASE_UNAVAILABLE", message: "Database temporarily unavailable." },
        });
        return;
      }
      throw err;
    }

    // Open SSE stream
    setSecurityHeaders(res);
    res.statusCode = 200;
    res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
    res.setHeader("Connection", "keep-alive");
    res.setHeader("X-Accel-Buffering", "no");
    res.flushHeaders?.();

    const socket = res.socket;
    const abortController = new AbortController();
    const onClose = () => {
      if (!res.writableEnded) {
        abortController.abort(new Error("client_disconnected"));
      }
    };
    res.on("close", onClose);
    socket?.on("close", onClose);

    const writeEvent = (event: string, data: unknown) => {
      if (!res.writableEnded) {
        res.write(formatSseEvent(event, data));
      }
    };

    writeEvent("meta", {
      conversationId,
      userMessageId,
      requestedProvider: input.provider,
      fallbackEnabled: input.fallbackEnabled,
    });

    metrics.recordAiStart();
    let accumulatedText = "";
    let activeProvider: "gemini" | "groq" | null = null;
    let activeModel: string | null = null;
    const pendingAttempts: Array<{
      provider: "gemini" | "groq";
      model: string;
      attemptOrder: number;
      outcome: StoredAttemptOutcome;
      statusCode: number | null;
      latencyMs: number;
    }> = [];

    try {
      for await (const event of deps.router.stream(
        {
          systemPrompt: deps.config.systemPrompt,
          messages: contextMessages,
        },
        {
          requestedProvider: input.provider,
          fallbackEnabled: input.fallbackEnabled,
        },
        abortController.signal,
      )) {
        if (event.type === "attempt_start") {
          activeProvider = event.provider;
          activeModel = event.model;
        } else if (event.type === "attempt_result") {
          pendingAttempts.push({
            provider: event.provider,
            model: event.model,
            attemptOrder: event.attemptOrder,
            outcome: event.outcome,
            statusCode: event.statusCode,
            latencyMs: event.latencyMs,
          });
        } else if (event.type === "fallback") {
          metrics.recordAiFallback();
          logger.warn("ai.router.fallback", {
            requestId,
            conversationId,
            fromProvider: event.fromProvider,
            toProvider: event.toProvider,
            reason: event.reason,
          });
          writeEvent("fallback", {
            fromProvider: event.fromProvider,
            toProvider: event.toProvider,
            reason: event.reason,
            message: event.message,
          });
        } else if (event.type === "delta") {
          accumulatedText += event.text;
          writeEvent("delta", {
            provider: event.provider,
            model: event.model,
            text: event.text,
          });
        } else if (event.type === "done") {
          const assistantMessage = await store.appendMessage(claims.sub, {
            conversationId,
            role: "assistant",
            content: accumulatedText,
            provider: event.provider,
            model: event.model,
            status: "completed",
            latencyMs: event.latencyMs,
          });

          for (const attempt of pendingAttempts) {
            await store.recordAttempt({
              conversationId,
              messageId: assistantMessage.id,
              ...attempt,
            });
          }

          metrics.recordAiSuccess(event.latencyMs);
          logger.info("ai.chat.completed", {
            requestId,
            conversationId,
            messageId: assistantMessage.id,
            provider: event.provider,
            model: event.model,
            latencyMs: event.latencyMs,
            attemptCount: pendingAttempts.length,
          });

          writeEvent("done", {
            conversationId,
            messageId: assistantMessage.id,
            provider: event.provider,
            model: event.model,
            latencyMs: event.latencyMs,
            finishReason: event.finishReason ?? null,
          });
        }
      }
    } catch (err) {
      metrics.recordAiFailure();
      const providerError =
        err instanceof AiProviderError
          ? err
          : new AiProviderError({
              code: "UNKNOWN",
              retryable: false,
              message: isDatabaseError(err)
                ? "Conversation persistence failed while saving response."
                : "An unexpected error occurred while generating a response.",
            });

      let failedMessageId: string | null = null;
      if (providerError.code !== "CANCELLED") {
        try {
          const failedMessage = await store.appendMessage(claims.sub, {
            conversationId,
            role: "assistant",
            content: accumulatedText || providerError.message,
            provider: providerError.provider ?? activeProvider,
            model: activeModel,
            status: "failed",
            errorCode: providerError.code,
          });
          failedMessageId = failedMessage.id;
        } catch {
          logger.warn("ai.chat.failed_message_persist_error", { requestId, conversationId });
        }
      }

      for (const attempt of pendingAttempts) {
        await store
          .recordAttempt({
            conversationId,
            messageId: failedMessageId,
            ...attempt,
          })
          .catch(() => {});
      }

      logger.error("ai.chat.failed", {
        requestId,
        conversationId,
        code: providerError.code,
        provider: providerError.provider ?? activeProvider,
        statusCode: providerError.statusCode,
        hadPartialOutput: accumulatedText.length > 0,
      });

      if (!res.writableEnded) {
        writeEvent("error", {
          conversationId,
          messageId: failedMessageId,
          code: providerError.code,
          provider: providerError.provider ?? activeProvider,
          retryable: providerError.retryable,
          retryAfterMs: providerError.retryAfterMs,
          message: providerError.message,
        });
      }
    } finally {
      res.off("close", onClose);
      socket?.off("close", onClose);
      if (!res.writableEnded) {
        res.end();
      }
    }
  }

  async function handleConversationsCollection(
    req: IncomingMessage,
    res: ServerResponse,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        deps.rateLimiter,
        `conv:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    let store: ConversationStore;
    try {
      store = deps.getStore();
    } catch {
      sendJson(res, 503, {
        error: {
          code: "DATABASE_NOT_CONFIGURED",
          message: "Persistent conversation database is not configured.",
        },
      });
      return;
    }

    try {
      if (req.method === "GET") {
        const conversations = await store.listConversations(claims.sub);
        sendJson(res, 200, { conversations });
        return;
      }

      if (req.method === "DELETE") {
        const dbs = resolveDatabases(res);
        if (!dbs) return;
        const attachedFiles = await dbs.fileStore.listAttachedFiles(claims.sub);
        await fileService.cleanupConversationFiles({
          ownerId: claims.sub,
          files: attachedFiles,
          fileStore: dbs.fileStore,
          logger,
        });
        const deletedCount = await dbs.store.deleteAllConversations(claims.sub);
        logger.info("conversations.deleted_all", { requestId, deletedCount });
        sendJson(res, 200, { deletedCount });
        return;
      }
    } catch (err) {
      handleFileError(res, err);
      return;
    }

    sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET or DELETE." } });
  }

  async function handleConversationItem(
    req: IncomingMessage,
    res: ServerResponse,
    conversationId: string,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        deps.rateLimiter,
        `conv:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    const parsedId = uuidSchema.safeParse(conversationId);
    if (!parsedId.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Invalid conversation ID." },
      });
      return;
    }

    let store: ConversationStore;
    try {
      store = deps.getStore();
    } catch {
      sendJson(res, 503, {
        error: {
          code: "DATABASE_NOT_CONFIGURED",
          message: "Persistent conversation database is not configured.",
        },
      });
      return;
    }

    try {
      if (req.method === "GET") {
        const conversation = await store.getConversation(claims.sub, parsedId.data);
        if (!conversation) {
          sendJson(res, 404, {
            error: { code: "CONVERSATION_NOT_FOUND", message: "Conversation not found." },
          });
          return;
        }
        const messages = await store.getMessages(claims.sub, parsedId.data);
        sendJson(res, 200, { conversation, messages });
        return;
      }

      if (req.method === "DELETE") {
        const dbs = resolveDatabases(res);
        if (!dbs) return;
        const existing = await dbs.store.getConversation(claims.sub, parsedId.data);
        if (!existing) {
          sendJson(res, 404, {
            error: { code: "CONVERSATION_NOT_FOUND", message: "Conversation not found." },
          });
          return;
        }
        const attachedFiles = await dbs.fileStore.listConversationFiles(claims.sub, parsedId.data);
        await fileService.cleanupConversationFiles({
          ownerId: claims.sub,
          files: attachedFiles,
          fileStore: dbs.fileStore,
          logger,
        });
        const deleted = await dbs.store.deleteConversation(claims.sub, parsedId.data);
        if (!deleted) {
          sendJson(res, 404, {
            error: { code: "CONVERSATION_NOT_FOUND", message: "Conversation not found." },
          });
          return;
        }
        logger.info("conversation.deleted", { requestId, conversationId: parsedId.data });
        sendJson(res, 200, { deleted: true, id: parsedId.data });
        return;
      }
    } catch (err) {
      handleFileError(res, err);
      return;
    }

    sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET or DELETE." } });
  }

  async function handlePresignUpload(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use POST." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        storageRateLimiter,
        `storage:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    let rawBody: unknown;
    try {
      rawBody = await readJsonBody(req);
    } catch (err) {
      if (err instanceof AiProviderError && err.statusCode === 413) {
        sendJson(res, 413, { error: { code: "PAYLOAD_TOO_LARGE", message: err.message } });
        return;
      }
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Request body must be valid JSON." },
      });
      return;
    }

    const parsed = presignUploadRequestSchema.safeParse(rawBody);
    if (!parsed.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Invalid file upload presign payload." },
      });
      return;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const result = await fileService.presignUpload({
        ownerId: claims.sub,
        filename: parsed.data.filename,
        mimeType: parsed.data.mimeType,
        sizeBytes: parsed.data.sizeBytes,
        sha256Base64: parsed.data.sha256Base64 ?? undefined,
        conversationId: parsed.data.conversationId ?? null,
        fileStore: dbs.fileStore,
        conversationStore: dbs.store,
      });
      metrics.recordStoragePresign();
      logger.info("storage.upload.presigned", {
        requestId,
        fileId: result.file.id,
        mimeType: result.file.mimeType,
        sizeBytes: result.file.sizeBytes,
      });
      sendJson(res, 201, result);
    } catch (err) {
      logger.warn("storage.upload.presign_failed", {
        requestId,
        code: err instanceof StorageError || err instanceof FileServiceError ? err.code : "INTERNAL_ERROR",
      });
      handleFileError(res, err);
    }
  }

  async function handleCompleteUpload(
    req: IncomingMessage,
    res: ServerResponse,
    fileId: string,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use POST." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        storageRateLimiter,
        `storage:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    const parsedId = uuidSchema.safeParse(fileId);
    if (!parsedId.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Invalid file ID." },
      });
      return;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const file = await fileService.completeUpload({
        ownerId: claims.sub,
        fileId: parsedId.data,
        fileStore: dbs.fileStore,
      });
      metrics.recordStorageCompleteSuccess();
      logger.info("storage.upload.completed", {
        requestId,
        fileId: file.id,
        mimeType: file.mimeType,
        sizeBytes: file.sizeBytes,
      });
      sendJson(res, 200, { file });
    } catch (err) {
      metrics.recordStorageCompleteFailed();
      logger.warn("storage.upload.complete_failed", {
        requestId,
        fileId: parsedId.data,
        code: err instanceof StorageError || err instanceof FileServiceError ? err.code : "INTERNAL_ERROR",
      });
      handleFileError(res, err);
    }
  }

  async function handleDownloadFileUrl(
    req: IncomingMessage,
    res: ServerResponse,
    fileId: string,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "GET") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        storageRateLimiter,
        `storage:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    const parsedId = uuidSchema.safeParse(fileId);
    if (!parsedId.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Invalid file ID." },
      });
      return;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const download = await fileService.getDownloadUrl({
        ownerId: claims.sub,
        fileId: parsedId.data,
        fileStore: dbs.fileStore,
      });
      logger.info("storage.download.presigned", { requestId, fileId: download.fileId });
      sendJson(res, 200, download);
    } catch (err) {
      handleFileError(res, err);
    }
  }

  async function handleFilesCollection(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "GET") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        storageRateLimiter,
        `storage:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    const url = new URL(req.url ?? "/", "http://127.0.0.1");
    const conversationIdParam = url.searchParams.get("conversationId");
    let conversationId: string | null = null;
    if (conversationIdParam && conversationIdParam.trim().length > 0) {
      const parsedConv = uuidSchema.safeParse(conversationIdParam.trim());
      if (!parsedConv.success) {
        sendJson(res, 400, {
          error: { code: "INVALID_REQUEST", message: "Invalid conversationId filter." },
        });
        return;
      }
      conversationId = parsedConv.data;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const files = await fileService.listFiles({
        ownerId: claims.sub,
        conversationId,
        fileStore: dbs.fileStore,
      });
      sendJson(res, 200, { files });
    } catch (err) {
      handleFileError(res, err);
    }
  }

  async function handleFileItem(
    req: IncomingMessage,
    res: ServerResponse,
    fileId: string,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "DELETE") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use DELETE." } });
      return;
    }

    const claims = await authenticateRequest(req, res, deps, metrics, requestId);
    if (!claims) return;

    if (
      !(await enforceRateLimit(
        res,
        storageRateLimiter,
        `storage:${claims.sub}:${claims.sid}`,
        metrics,
        logger,
        requestId,
      ))
    ) {
      return;
    }

    const parsedId = uuidSchema.safeParse(fileId);
    if (!parsedId.success) {
      sendJson(res, 400, {
        error: { code: "INVALID_REQUEST", message: "Invalid file ID." },
      });
      return;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const result = await fileService.deleteFile({
        ownerId: claims.sub,
        fileId: parsedId.data,
        fileStore: dbs.fileStore,
      });
      metrics.recordStorageDelete();
      logger.info("storage.file.deleted", { requestId, fileId: result.id });
      sendJson(res, 200, result);
    } catch (err) {
      logger.warn("storage.file.delete_failed", {
        requestId,
        fileId: parsedId.data,
        code: err instanceof StorageError || err instanceof FileServiceError ? err.code : "INTERNAL_ERROR",
      });
      handleFileError(res, err);
    }
  }

  async function handleCleanupPendingUploads(
    req: IncomingMessage,
    res: ServerResponse,
  ): Promise<void> {
    const requestId = beginRequest(req, res, metrics);
    if (req.method !== "GET" && req.method !== "POST") {
      sendJson(res, 405, { error: { code: "METHOD_NOT_ALLOWED", message: "Use GET or POST." } });
      return;
    }

    if (!deps.config.cronSecret || deps.config.cronSecret.length < 16) {
      sendJson(res, 503, {
        error: {
          code: "CRON_NOT_CONFIGURED",
          message: "Scheduled cleanup endpoint is not configured.",
        },
      });
      return;
    }

    const bearer = extractBearerToken(req.headers.authorization);
    if (!bearer || !verifyAccessCode(bearer, deps.config.cronSecret)) {
      metrics.recordAuthRejected();
      logger.warn("storage.cleanup.unauthorized", { requestId });
      sendJson(res, 401, {
        error: { code: "UNAUTHORIZED", message: "Invalid cleanup authorization token." },
      });
      return;
    }

    if (!storage.isConfigured()) {
      sendJson(res, 503, {
        error: {
          code: "STORAGE_NOT_CONFIGURED",
          message: "Cloudflare R2 file storage is not configured on the backend.",
        },
      });
      return;
    }

    const dbs = resolveDatabases(res);
    if (!dbs) return;

    try {
      const summary = await cleanupExpiredPendingUploads({
        fileStore: dbs.fileStore,
        storage,
        now,
        logger,
      });
      logger.info("storage.cleanup.completed", { requestId, ...summary });
      sendJson(res, 200, { status: "ok", requestId, ...summary });
    } catch (err) {
      handleFileError(res, err);
    }
  }

  return {
    handleHealth,
    handleReady,
    handleCreateSession,
    handleLogout,
    handleChat,
    handleConversationsCollection,
    handleConversationItem,
    handlePresignUpload,
    handleCompleteUpload,
    handleDownloadFileUrl,
    handleFilesCollection,
    handleFileItem,
    handleCleanupPendingUploads,
  };
}
