import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { AiProviderRouter } from "../src/ai/providerRouter.js";
import {
  AiProviderError,
  type AiChatProvider,
  type AiChatRequest,
  type ProviderId,
  type ProviderStreamChunk,
  type RouterStreamEvent,
} from "../src/ai/types.js";

function createFakeProvider(params: {
  id: ProviderId;
  model: string;
  configured?: boolean;
  behavior: (request: AiChatRequest, signal: AbortSignal) => AsyncIterable<ProviderStreamChunk>;
}): AiChatProvider {
  return {
    id: params.id,
    model: params.model,
    isConfigured: () => params.configured ?? true,
    streamChat: params.behavior,
  };
}

const sampleRequest: AiChatRequest = {
  systemPrompt: "You are ARI.",
  messages: [{ role: "user", content: "Hello" }],
};

async function collect(iterable: AsyncIterable<RouterStreamEvent>): Promise<RouterStreamEvent[]> {
  const out: RouterStreamEvent[] = [];
  for await (const event of iterable) {
    out.push(event);
  }
  return out;
}

describe("AiProviderRouter", () => {
  it("selects primary configured provider in auto mode", async () => {
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        yield { type: "delta", text: "Hi " };
        yield { type: "delta", text: "there" };
        yield { type: "done", finishReason: "STOP" };
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        throw new Error("Should not be called");
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    const events = await collect(
      router.stream(
        sampleRequest,
        { requestedProvider: "auto", fallbackEnabled: true },
        new AbortController().signal,
      ),
    );

    const deltas = events.filter((e) => e.type === "delta").map((e) => e.text).join("");
    assert.equal(deltas, "Hi there");
    assert.equal(events.some((e) => e.type === "fallback"), false);
    const done = events.find((e) => e.type === "done");
    assert.ok(done && done.type === "done");
    assert.equal(done.provider, "gemini");
  });

  it("falls back from gemini to groq on 429 before any delta is emitted", async () => {
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        throw new AiProviderError({
          code: "RATE_LIMITED",
          provider: "gemini",
          statusCode: 429,
          retryable: true,
          message: "Rate limited",
        });
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        yield { type: "delta", text: "Fallback answer" };
        yield { type: "done", finishReason: "stop" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    const events = await collect(
      router.stream(
        sampleRequest,
        { requestedProvider: "auto", fallbackEnabled: true },
        new AbortController().signal,
      ),
    );

    const fallback = events.find((e) => e.type === "fallback");
    assert.ok(fallback && fallback.type === "fallback");
    assert.equal(fallback.fromProvider, "gemini");
    assert.equal(fallback.toProvider, "groq");
    assert.equal(fallback.reason, "RATE_LIMITED");

    const deltas = events.filter((e) => e.type === "delta").map((e) => e.text).join("");
    assert.equal(deltas, "Fallback answer");
    const attempts = events.filter((e) => e.type === "attempt_result");
    assert.equal(attempts.length, 2);
  });

  it("NEVER switches providers after a delta has already been emitted", async () => {
    let groqCalled = false;
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        yield { type: "delta", text: "Partial " };
        throw new AiProviderError({
          code: "UPSTREAM_UNAVAILABLE",
          provider: "gemini",
          statusCode: 503,
          retryable: true,
          message: "Connection dropped mid-stream",
        });
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        groqCalled = true;
        yield { type: "delta", text: "Should never appear" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    await assert.rejects(
      () =>
        collect(
          router.stream(
            sampleRequest,
            { requestedProvider: "auto", fallbackEnabled: true },
            new AbortController().signal,
          ),
        ),
      (err: unknown) => err instanceof AiProviderError && err.code === "UPSTREAM_UNAVAILABLE",
    );
    assert.equal(groqCalled, false);
  });

  it("does not fall back when fallbackEnabled is false", async () => {
    let groqCalled = false;
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        throw new AiProviderError({
          code: "TIMEOUT",
          provider: "gemini",
          retryable: true,
          message: "Timed out",
        });
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        groqCalled = true;
        yield { type: "delta", text: "Nope" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    await assert.rejects(
      () =>
        collect(
          router.stream(
            sampleRequest,
            { requestedProvider: "gemini", fallbackEnabled: false },
            new AbortController().signal,
          ),
        ),
      (err: unknown) => err instanceof AiProviderError && err.code === "TIMEOUT",
    );
    assert.equal(groqCalled, false);
  });

  it("does not fall back on non-retryable auth errors", async () => {
    let groqCalled = false;
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        throw new AiProviderError({
          code: "AUTH",
          provider: "gemini",
          statusCode: 401,
          retryable: false,
          message: "Bad key",
        });
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        groqCalled = true;
        yield { type: "delta", text: "Nope" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    await assert.rejects(
      () =>
        collect(
          router.stream(
            sampleRequest,
            { requestedProvider: "auto", fallbackEnabled: true },
            new AbortController().signal,
          ),
        ),
      (err: unknown) => err instanceof AiProviderError && err.code === "AUTH",
    );
    assert.equal(groqCalled, false);
  });

  it("skips unconfigured providers and respects explicit groq selection", async () => {
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      configured: false,
      async *behavior() {
        throw new Error("Should not run");
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      configured: true,
      async *behavior() {
        yield { type: "delta", text: "From Groq" };
        yield { type: "done" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    const events = await collect(
      router.stream(
        sampleRequest,
        { requestedProvider: "auto", fallbackEnabled: true },
        new AbortController().signal,
      ),
    );
    const done = events.find((e) => e.type === "done");
    assert.ok(done && done.type === "done");
    assert.equal(done.provider, "groq");
  });

  it("throws NOT_CONFIGURED when no providers are configured", async () => {
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      configured: false,
      async *behavior() {},
    });
    const router = new AiProviderRouter([gemini], ["gemini", "groq"]);
    await assert.rejects(
      () =>
        collect(
          router.stream(
            sampleRequest,
            { requestedProvider: "auto", fallbackEnabled: true },
            new AbortController().signal,
          ),
        ),
      (err: unknown) => err instanceof AiProviderError && err.code === "NOT_CONFIGURED",
    );
  });

  it("propagates cancellation without falling back", async () => {
    let groqCalled = false;
    const controller = new AbortController();
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        controller.abort();
        throw new AiProviderError({
          code: "CANCELLED",
          provider: "gemini",
          retryable: false,
          message: "Cancelled",
        });
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        groqCalled = true;
        yield { type: "delta", text: "Nope" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    await assert.rejects(
      () =>
        collect(
          router.stream(
            sampleRequest,
            { requestedProvider: "auto", fallbackEnabled: true },
            controller.signal,
          ),
        ),
      (err: unknown) => err instanceof AiProviderError && err.code === "CANCELLED",
    );
    assert.equal(groqCalled, false);
  });

  it("routes directly to Gemini when Groq is unavailable in auto mode", async () => {
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      configured: true,
      async *behavior() {
        yield { type: "delta", text: "From Gemini" };
        yield { type: "done", finishReason: "STOP" };
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      configured: false,
      async *behavior() {
        throw new Error("Should not run");
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    const events = await collect(
      router.stream(
        sampleRequest,
        { requestedProvider: "auto", fallbackEnabled: true },
        new AbortController().signal,
      ),
    );
    const done = events.find((e) => e.type === "done");
    assert.ok(done && done.type === "done");
    assert.equal(done.provider, "gemini");
    assert.equal(events.some((e) => e.type === "fallback"), false);
  });

  it("falls back on HTTP 5xx, timeout, and network errors before first token", async () => {
    for (const code of ["UPSTREAM_UNAVAILABLE", "TIMEOUT", "NETWORK"] as const) {
      const gemini = createFakeProvider({
        id: "gemini",
        model: "gemini-3.6-flash",
        async *behavior() {
          throw new AiProviderError({
            code,
            provider: "gemini",
            statusCode: code === "UPSTREAM_UNAVAILABLE" ? 503 : null,
            retryable: true,
            message: `Simulated ${code}`,
          });
        },
      });
      const groq = createFakeProvider({
        id: "groq",
        model: "openai/gpt-oss-120b",
        async *behavior() {
          yield { type: "delta", text: `Recovered:${code}` };
          yield { type: "done", finishReason: "stop" };
        },
      });

      const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
      const events = await collect(
        router.stream(
          sampleRequest,
          { requestedProvider: "auto", fallbackEnabled: true },
          new AbortController().signal,
        ),
      );
      const fallback = events.find((e) => e.type === "fallback");
      assert.ok(fallback && fallback.type === "fallback");
      assert.equal(fallback.reason, code);
      assert.equal(
        events.filter((e) => e.type === "delta").map((e) => e.text).join(""),
        `Recovered:${code}`,
      );
    }
  });

  it("honors manual groq selection even when gemini is primary in auto order", async () => {
    let geminiCalled = false;
    const gemini = createFakeProvider({
      id: "gemini",
      model: "gemini-3.6-flash",
      async *behavior() {
        geminiCalled = true;
        yield { type: "delta", text: "Gemini" };
      },
    });
    const groq = createFakeProvider({
      id: "groq",
      model: "openai/gpt-oss-120b",
      async *behavior() {
        yield { type: "delta", text: "Manual Groq" };
        yield { type: "done", finishReason: "stop" };
      },
    });

    const router = new AiProviderRouter([gemini, groq], ["gemini", "groq"]);
    const events = await collect(
      router.stream(
        sampleRequest,
        { requestedProvider: "groq", fallbackEnabled: true },
        new AbortController().signal,
      ),
    );
    assert.equal(geminiCalled, false);
    const done = events.find((e) => e.type === "done");
    assert.ok(done && done.type === "done");
    assert.equal(done.provider, "groq");
    assert.equal(done.model, "openai/gpt-oss-120b");
  });
});
