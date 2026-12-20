import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { GeminiProvider } from "../src/ai/geminiProvider.js";
import { GroqProvider } from "../src/ai/groqProvider.js";
import { AiProviderError } from "../src/ai/types.js";

function sseResponse(frames: string[], status = 200, headers: Record<string, string> = {}): Response {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const frame of frames) {
        controller.enqueue(encoder.encode(frame));
      }
      controller.close();
    },
  });
  return new Response(stream, {
    status,
    headers: { "Content-Type": "text/event-stream", ...headers },
  });
}

describe("GeminiProvider", () => {
  it("streams SSE deltas and passes API key in header (not URL)", async () => {
    let seenUrl = "";
    let seenApiKeyHeader: string | null = null;
    const provider = new GeminiProvider({
      apiKey: "test-gemini-key",
      model: "gemini-3.6-flash",
      baseUrl: "https://example.test/v1beta",
      timeoutMs: 5_000,
      fetchImpl: async (input, init) => {
        seenUrl = String(input);
        seenApiKeyHeader = new Headers(init?.headers).get("x-goog-api-key");
        return sseResponse([
          'data: {"candidates":[{"content":{"parts":[{"text":"Hello "}]}}]}\n\n',
          'data: {"candidates":[{"content":{"parts":[{"text":"ARI"}]},"finishReason":"STOP"}]}\n\n',
        ]);
      },
    });

    const parts: string[] = [];
    let finishReason: string | undefined;
    for await (const chunk of provider.streamChat(
      {
        systemPrompt: "You are ARI",
        messages: [
          { role: "user", content: "Ping" },
          { role: "assistant", content: "Pong" },
          { role: "user", content: "Again" },
        ],
      },
      new AbortController().signal,
    )) {
      if (chunk.type === "delta") parts.push(chunk.text);
      if (chunk.type === "done") finishReason = chunk.finishReason;
    }

    assert.equal(seenUrl, "https://example.test/v1beta/models/gemini-3.6-flash:streamGenerateContent?alt=sse");
    assert.equal(seenUrl.includes("test-gemini-key"), false);
    assert.equal(seenApiKeyHeader, "test-gemini-key");
    assert.equal(parts.join(""), "Hello ARI");
    assert.equal(finishReason, "STOP");
  });

  it("maps HTTP 429 with Retry-After to RATE_LIMITED", async () => {
    const provider = new GeminiProvider({
      apiKey: "test-gemini-key",
      model: "gemini-3.6-flash",
      baseUrl: "https://example.test/v1beta",
      timeoutMs: 5_000,
      fetchImpl: async () => new Response("rate limited", { status: 429, headers: { "retry-after": "12" } }),
    });

    await assert.rejects(
      async () => {
        for await (const _ of provider.streamChat(
          { systemPrompt: "ARI", messages: [{ role: "user", content: "Hi" }] },
          new AbortController().signal,
        )) {
          // consume
        }
      },
      (err: unknown) =>
        err instanceof AiProviderError &&
        err.code === "RATE_LIMITED" &&
        err.retryable === true &&
        err.retryAfterMs === 12_000,
    );
  });

  it("maps stalled request to TIMEOUT", async () => {
    const provider = new GeminiProvider({
      apiKey: "test-gemini-key",
      model: "gemini-3.6-flash",
      baseUrl: "https://example.test/v1beta",
      timeoutMs: 30,
      fetchImpl: async (_url, init) =>
        new Promise<Response>((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => reject(new Error("aborted")));
        }),
    });

    await assert.rejects(
      async () => {
        for await (const _ of provider.streamChat(
          { systemPrompt: "ARI", messages: [{ role: "user", content: "Hi" }] },
          new AbortController().signal,
        )) {
          // consume
        }
      },
      (err: unknown) => err instanceof AiProviderError && err.code === "TIMEOUT",
    );
  });
});

describe("GroqProvider", () => {
  it("streams OpenAI-compatible SSE chunks and stops at [DONE]", async () => {
    let seenBody: Record<string, unknown> = {};
    let seenAuth: string | null = null;
    const provider = new GroqProvider({
      apiKey: "test-groq-key",
      model: "openai/gpt-oss-120b",
      baseUrl: "https://groq.test/openai/v1",
      timeoutMs: 5_000,
      fetchImpl: async (_input, init) => {
        seenAuth = new Headers(init?.headers).get("authorization");
        seenBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
        return sseResponse([
          'data: {"choices":[{"delta":{"content":"Fast "}}]}\n\n',
          'data: {"choices":[{"delta":{"content":"reply"},"finish_reason":"stop"}]}\n\n',
          "data: [DONE]\n\n",
        ]);
      },
    });

    const parts: string[] = [];
    for await (const chunk of provider.streamChat(
      {
        systemPrompt: "You are ARI",
        messages: [{ role: "user", content: "Status?" }],
      },
      new AbortController().signal,
    )) {
      if (chunk.type === "delta") parts.push(chunk.text);
    }

    assert.equal(seenAuth, "Bearer test-groq-key");
    assert.equal(seenBody.model, "openai/gpt-oss-120b");
    assert.equal(seenBody.stream, true);
    assert.equal(parts.join(""), "Fast reply");
  });

  it("maps HTTP 401 to non-retryable AUTH error", async () => {
    const provider = new GroqProvider({
      apiKey: "bad-key",
      model: "openai/gpt-oss-120b",
      baseUrl: "https://groq.test/openai/v1",
      timeoutMs: 5_000,
      fetchImpl: async () => new Response("unauthorized", { status: 401 }),
    });

    await assert.rejects(
      async () => {
        for await (const _ of provider.streamChat(
          { systemPrompt: "ARI", messages: [{ role: "user", content: "Hi" }] },
          new AbortController().signal,
        )) {
          // consume
        }
      },
      (err: unknown) =>
        err instanceof AiProviderError && err.code === "AUTH" && err.retryable === false,
    );
  });
});
