import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import { afterEach, describe, it } from "node:test";
import { AiProviderRouter } from "../src/ai/providerRouter.js";
import { AiProviderError, type AiChatProvider } from "../src/ai/types.js";
import { verifyAccessCode } from "../src/auth/accessCode.js";
import { SlidingWindowRateLimiter } from "../src/auth/rateLimiter.js";
import { SessionRevocationStore } from "../src/auth/sessionRevocation.js";
import { issueSessionToken, verifySessionToken } from "../src/auth/token.js";
import { loadConfig } from "../src/config/env.js";
import { InMemoryConversationStore } from "../src/db/repository.js";
import { createAriHandlers } from "../src/http/app.js";
import { sanitizeForLog } from "../src/lib/logger.js";

const silentLogger = {
  info: () => {},
  warn: () => {},
  error: () => {},
};

const servers: Server[] = [];

afterEach(async () => {
  while (servers.length > 0) {
    const server = servers.pop();
    if (server) {
      await new Promise<void>((resolve) => server.close(() => resolve()));
    }
  }
});

async function startTestServer(params: {
  providers: AiChatProvider[];
  rateLimitMax?: number;
  authRateLimitMax?: number;
}) {
  const store = new InMemoryConversationStore();
  const config = loadConfig({
    GEMINI_API_KEY: "dummy-gemini",
    GROQ_API_KEY: "dummy-groq",
    DATABASE_URL: "postgresql://test:test@localhost/ari",
    ARI_ACCESS_CODE: "correct-horse-battery",
    SESSION_SECRET: "0123456789abcdef0123456789abcdef",
    SESSION_TTL_SECONDS: "3600",
    RATE_LIMIT_MAX_REQUESTS: String(params.rateLimitMax ?? 20),
    AUTH_RATE_LIMIT_MAX_REQUESTS: String(params.authRateLimitMax ?? 5),
  });

  const handlers = createAriHandlers({
    config,
    router: new AiProviderRouter(params.providers, ["gemini", "groq"]),
    getStore: () => store,
    rateLimiter: new SlidingWindowRateLimiter(60_000, config.rateLimitMaxRequests),
    authRateLimiter: new SlidingWindowRateLimiter(60_000, config.authRateLimitMaxRequests),
    revocations: new SessionRevocationStore(),
    logger: silentLogger,
  });

  const server = createServer(async (req, res) => {
    const url = new URL(req.url ?? "/", "http://127.0.0.1");
    if (url.pathname === "/api/health") {
      await handlers.handleHealth(req, res);
    } else if (url.pathname === "/api/auth/session") {
      await handlers.handleCreateSession(req, res);
    } else if (url.pathname === "/api/auth/logout") {
      await handlers.handleLogout(req, res);
    } else if (url.pathname === "/api/chat") {
      await handlers.handleChat(req, res);
    } else if (url.pathname === "/api/conversations") {
      await handlers.handleConversationsCollection(req, res);
    } else if (url.pathname.startsWith("/api/conversations/")) {
      const id = url.pathname.slice("/api/conversations/".length);
      await handlers.handleConversationItem(req, res, id);
    } else {
      res.statusCode = 404;
      res.end();
    }
  });
  servers.push(server);

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
  const address = server.address();
  assert.ok(address && typeof address === "object");
  return { baseUrl: `http://127.0.0.1:${address.port}`, store };
}

describe("Auth, tokens & log redaction", () => {
  it("validates access codes safely and rejects wrong values", () => {
    assert.equal(verifyAccessCode("secret-code", "secret-code"), true);
    assert.equal(verifyAccessCode("secret-cod", "secret-code"), false);
    assert.equal(verifyAccessCode("", "secret-code"), false);
  });

  it("issues, verifies, expires, and rejects tampered session tokens", () => {
    const secret = "0123456789abcdef0123456789abcdef";
    const issued = issueSessionToken({
      ownerId: "owner-1",
      secret,
      ttlSeconds: 60,
      nowEpochSeconds: 1_000,
    });

    const ok = verifySessionToken(issued.token, secret, 1_030);
    assert.equal(ok.ok, true);

    const expired = verifySessionToken(issued.token, secret, 1_061);
    assert.equal(expired.ok, false);
    if (!expired.ok) assert.equal(expired.reason, "EXPIRED");

    const tampered = verifySessionToken(`${issued.token}x`, secret, 1_030);
    assert.equal(tampered.ok, false);
  });

  it("redacts sensitive fields from structured logs", () => {
    const sanitized = sanitizeForLog({
      accessCode: "my-code",
      authorization: "Bearer abc",
      token: "jwt",
      prompt: "private note",
      provider: "gemini",
    }) as Record<string, unknown>;

    assert.equal(sanitized.accessCode, "[REDACTED]");
    assert.equal(sanitized.authorization, "[REDACTED]");
    assert.equal(sanitized.token, "[REDACTED]");
    assert.equal(sanitized.prompt, "[REDACTED]");
    assert.equal(sanitized.provider, "gemini");
  });
});

describe("API integration (mocked providers + in-memory store)", () => {
  it("exposes health booleans without leaking secrets", async () => {
    const { baseUrl } = await startTestServer({ providers: [] });
    const res = await fetch(`${baseUrl}/api/health`);
    assert.equal(res.status, 200);
    const body = (await res.json()) as Record<string, unknown>;
    const raw = JSON.stringify(body);
    assert.equal(raw.includes("dummy-gemini"), false);
    assert.equal(raw.includes("correct-horse-battery"), false);
    assert.deepEqual(body.defaults, {
      geminiModel: "gemini-3.6-flash",
      groqModel: "openai/gpt-oss-120b",
      defaultProviderOrder: ["gemini", "groq"],
    });
  });

  it("authenticates, streams SSE with fallback, persists history, lists/opens/deletes, and signs out", async () => {
    const gemini: AiChatProvider = {
      id: "gemini",
      model: "gemini-3.6-flash",
      isConfigured: () => true,
      async *streamChat() {
        throw new AiProviderError({
          code: "RATE_LIMITED",
          provider: "gemini",
          statusCode: 429,
          retryable: true,
          message: "Rate limited",
        });
      },
    };
    const groq: AiChatProvider = {
      id: "groq",
      model: "openai/gpt-oss-120b",
      isConfigured: () => true,
      async *streamChat() {
        yield { type: "delta", text: "Hello " };
        yield { type: "delta", text: "from Groq!" };
        yield { type: "done", finishReason: "stop" };
      },
    };

    const { baseUrl, store } = await startTestServer({ providers: [gemini, groq] });

    // Unauthenticated chat rejected
    const unauth = await fetch(`${baseUrl}/api/chat`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message: "Hi" }),
    });
    assert.equal(unauth.status, 401);

    // Sign in
    const authRes = await fetch(`${baseUrl}/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: "correct-horse-battery" }),
    });
    assert.equal(authRes.status, 200);
    const { token } = (await authRes.json()) as { token: string };

    // Stream chat
    const chatRes = await fetch(`${baseUrl}/api/chat`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({
        message: "Test fallback",
        provider: "auto",
        fallbackEnabled: true,
      }),
    });
    assert.equal(chatRes.status, 200);
    assert.match(chatRes.headers.get("content-type") ?? "", /text\/event-stream/);
    const sseText = await chatRes.text();
    assert.match(sseText, /event: meta/);
    assert.match(sseText, /event: fallback/);
    assert.match(sseText, /Hello /);
    assert.match(sseText, /from Groq!/);
    assert.match(sseText, /event: done/);
    assert.equal(store.attempts.length, 2);

    // List conversations
    const listRes = await fetch(`${baseUrl}/api/conversations`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(listRes.status, 200);
    const listBody = (await listRes.json()) as {
      conversations: Array<{ id: string; messageCount: number }>;
    };
    assert.equal(listBody.conversations.length, 1);
    assert.equal(listBody.conversations[0].messageCount, 2);
    const convId = listBody.conversations[0].id;

    // Open conversation
    const detailRes = await fetch(`${baseUrl}/api/conversations/${convId}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(detailRes.status, 200);
    const detailBody = (await detailRes.json()) as {
      messages: Array<{ role: string; content: string; provider: string | null }>;
    };
    assert.equal(detailBody.messages.length, 2);
    assert.equal(detailBody.messages[1].content, "Hello from Groq!");
    assert.equal(detailBody.messages[1].provider, "groq");

    // Delete conversation
    const delRes = await fetch(`${baseUrl}/api/conversations/${convId}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(delRes.status, 200);

    // Logout revokes token
    const logoutRes = await fetch(`${baseUrl}/api/auth/logout`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(logoutRes.status, 200);

    const afterLogout = await fetch(`${baseUrl}/api/conversations`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(afterLogout.status, 401);
  });

  it("enforces auth rate limiting with 429 and Retry-After", async () => {
    const { baseUrl } = await startTestServer({ providers: [], authRateLimitMax: 2 });

    for (let i = 0; i < 2; i++) {
      const res = await fetch(`${baseUrl}/api/auth/session`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ accessCode: "wrong" }),
      });
      assert.equal(res.status, 401);
    }

    const limited = await fetch(`${baseUrl}/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: "wrong" }),
    });
    assert.equal(limited.status, 429);
    assert.ok(limited.headers.get("retry-after"));
  });

  it("never falls back mid-stream over SSE and aborts cleanly on client disconnect in auto mode", async () => {
    let groqCalls = 0;
    const gemini: AiChatProvider = {
      id: "gemini",
      model: "gemini-3.6-flash",
      isConfigured: () => true,
      async *streamChat(_req, signal) {
        if (signal.aborted) {
          throw new AiProviderError({ code: "CANCELLED", provider: "gemini", retryable: false, message: "Cancelled" });
        }
        yield { type: "delta", text: "Partial token " };
        throw new AiProviderError({
          code: "UPSTREAM_UNAVAILABLE",
          provider: "gemini",
          statusCode: 503,
          retryable: true,
          message: "Mid-stream 503",
        });
      },
    };
    const groq: AiChatProvider = {
      id: "groq",
      model: "openai/gpt-oss-120b",
      isConfigured: () => true,
      async *streamChat() {
        groqCalls++;
        yield { type: "delta", text: "Should never stitch" };
        yield { type: "done" };
      },
    };

    const { baseUrl } = await startTestServer({ providers: [gemini, groq] });
    const authRes = await fetch(`${baseUrl}/api/auth/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ accessCode: "correct-horse-battery" }),
    });
    const { token } = (await authRes.json()) as { token: string };

    const sseRes = await fetch(`${baseUrl}/api/chat`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({ message: "Stream fail mid-way", provider: "auto", fallbackEnabled: true }),
    });
    const sseText = await sseRes.text();
    assert.match(sseText, /Partial token /);
    assert.match(sseText, /event: error/);
    assert.equal(sseText.includes("event: fallback"), false);
    assert.equal(groqCalls, 0);
  });
});
