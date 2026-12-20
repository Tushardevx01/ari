import { readSseFrames } from "./sse.js";
import {
  AiProviderError,
  classifyHttpStatus,
  combineAbortSignals,
  type AiChatProvider,
  type AiChatRequest,
  type ProviderStreamChunk,
} from "./types.js";

export interface GeminiProviderOptions {
  apiKey: string;
  model: string;
  baseUrl: string;
  timeoutMs: number;
  fetchImpl?: typeof fetch;
}

interface GeminiStreamPayload {
  candidates?: Array<{
    content?: {
      parts?: Array<{ text?: string }>;
    };
    finishReason?: string;
  }>;
  error?: {
    message?: string;
    code?: number;
  };
}

export class GeminiProvider implements AiChatProvider {
  readonly id = "gemini" as const;
  readonly model: string;
  private readonly apiKey: string;
  private readonly baseUrl: string;
  private readonly timeoutMs: number;
  private readonly fetchImpl: typeof fetch;

  constructor(options: GeminiProviderOptions) {
    this.apiKey = options.apiKey;
    this.model = options.model;
    this.baseUrl = options.baseUrl.replace(/\/+$/, "");
    this.timeoutMs = options.timeoutMs;
    this.fetchImpl = options.fetchImpl ?? fetch;
  }

  isConfigured(): boolean {
    return this.apiKey.length > 0;
  }

  async *streamChat(
    request: AiChatRequest,
    parentSignal: AbortSignal,
  ): AsyncIterable<ProviderStreamChunk> {
    if (!this.isConfigured()) {
      throw new AiProviderError({
        code: "NOT_CONFIGURED",
        provider: this.id,
        retryable: true,
        message: "Gemini provider is not configured on the backend.",
      });
    }

    const { signal, didTimeout, cleanup } = combineAbortSignals(parentSignal, this.timeoutMs);
    const endpoint = `${this.baseUrl}/models/${encodeURIComponent(this.model)}:streamGenerateContent?alt=sse`;

    const contents = request.messages
      .filter((msg) => msg.role === "user" || msg.role === "assistant")
      .map((msg) => ({
        role: msg.role === "assistant" ? "model" : "user",
        parts: [{ text: msg.content }],
      }));

    const body = {
      systemInstruction: {
        parts: [{ text: request.systemPrompt }],
      },
      contents,
      generationConfig: {
        ...(request.temperature !== undefined ? { temperature: request.temperature } : {}),
        ...(request.maxOutputTokens !== undefined
          ? { maxOutputTokens: request.maxOutputTokens }
          : {}),
      },
    };

    try {
      let response: Response;
      try {
        response = await this.fetchImpl(endpoint, {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            Accept: "text/event-stream",
            // Pass API key via header so it never appears in URL/proxy logs.
            "x-goog-api-key": this.apiKey,
          },
          body: JSON.stringify(body),
          signal,
        });
      } catch (err) {
        if (didTimeout()) {
          throw new AiProviderError({
            code: "TIMEOUT",
            provider: this.id,
            message: "Gemini request timed out.",
            cause: err,
          });
        }
        if (parentSignal.aborted) {
          throw new AiProviderError({
            code: "CANCELLED",
            provider: this.id,
            retryable: false,
            message: "Request was cancelled.",
            cause: err,
          });
        }
        throw new AiProviderError({
          code: "NETWORK",
          provider: this.id,
          message: "Unable to reach Gemini API.",
          cause: err,
        });
      }

      if (!response.ok) {
        throw classifyHttpStatus(this.id, response.status, response.headers.get("retry-after"));
      }
      if (!response.body) {
        throw new AiProviderError({
          code: "UPSTREAM_UNAVAILABLE",
          provider: this.id,
          message: "Gemini returned an empty response stream.",
        });
      }

      let finishReason: string | undefined;
      for await (const frame of readSseFrames(response.body)) {
        if (frame.data === "[DONE]") break;

        let parsed: GeminiStreamPayload;
        try {
          parsed = JSON.parse(frame.data) as GeminiStreamPayload;
        } catch {
          continue;
        }

        if (parsed.error) {
          throw new AiProviderError({
            code: "UPSTREAM_UNAVAILABLE",
            provider: this.id,
            statusCode: parsed.error.code ?? null,
            message: "Gemini reported an upstream error during streaming.",
          });
        }

        const candidate = parsed.candidates?.[0];
        if (!candidate) continue;

        const text = candidate.content?.parts
          ?.map((part) => part.text ?? "")
          .join("");

        if (text) {
          yield { type: "delta", text };
        }
        if (candidate.finishReason) {
          finishReason = candidate.finishReason;
        }
      }

      yield { type: "done", finishReason };
    } catch (err) {
      if (err instanceof AiProviderError) {
        throw err;
      }
      if (didTimeout()) {
        throw new AiProviderError({
          code: "TIMEOUT",
          provider: this.id,
          message: "Gemini stream timed out.",
          cause: err,
        });
      }
      if (parentSignal.aborted) {
        throw new AiProviderError({
          code: "CANCELLED",
          provider: this.id,
          retryable: false,
          message: "Request was cancelled.",
          cause: err,
        });
      }
      throw new AiProviderError({
        code: "NETWORK",
        provider: this.id,
        message: "Gemini stream was interrupted.",
        cause: err,
      });
    } finally {
      cleanup();
    }
  }
}
