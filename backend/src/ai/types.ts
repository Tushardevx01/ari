export type ProviderId = "gemini" | "groq";
export type RequestedProvider = "auto" | ProviderId;

export type AiErrorCode =
  | "RATE_LIMITED"
  | "TIMEOUT"
  | "AUTH"
  | "UPSTREAM_UNAVAILABLE"
  | "NETWORK"
  | "CANCELLED"
  | "INVALID_REQUEST"
  | "NOT_CONFIGURED"
  | "UNKNOWN";

export class AiProviderError extends Error {
  readonly code: AiErrorCode;
  readonly provider: ProviderId | null;
  readonly statusCode: number | null;
  readonly retryable: boolean;
  readonly retryAfterMs: number | null;

  constructor(params: {
    code: AiErrorCode;
    message: string;
    provider?: ProviderId | null;
    statusCode?: number | null;
    retryable?: boolean;
    retryAfterMs?: number | null;
    cause?: unknown;
  }) {
    super(params.message, params.cause !== undefined ? { cause: params.cause } : undefined);
    this.name = "AiProviderError";
    this.code = params.code;
    this.provider = params.provider ?? null;
    this.statusCode = params.statusCode ?? null;
    this.retryable =
      params.retryable ??
      (params.code === "RATE_LIMITED" ||
        params.code === "TIMEOUT" ||
        params.code === "UPSTREAM_UNAVAILABLE" ||
        params.code === "NETWORK");
    this.retryAfterMs = params.retryAfterMs ?? null;
  }
}

export interface ChatMessage {
  role: "user" | "assistant" | "system";
  content: string;
}

export interface AiChatRequest {
  systemPrompt: string;
  messages: ReadonlyArray<ChatMessage>;
  temperature?: number;
  maxOutputTokens?: number;
}

export type ProviderStreamChunk =
  | { type: "delta"; text: string }
  | { type: "done"; finishReason?: string };

export interface AiChatProvider {
  readonly id: ProviderId;
  readonly model: string;
  isConfigured(): boolean;
  streamChat(request: AiChatRequest, signal: AbortSignal): AsyncIterable<ProviderStreamChunk>;
}

export type RouterStreamEvent =
  | { type: "attempt_start"; provider: ProviderId; model: string; attemptOrder: number }
  | { type: "delta"; provider: ProviderId; model: string; text: string }
  | {
      type: "fallback";
      fromProvider: ProviderId;
      toProvider: ProviderId;
      reason: AiErrorCode;
      message: string;
    }
  | {
      type: "done";
      provider: ProviderId;
      model: string;
      latencyMs: number;
      finishReason?: string;
    }
  | {
      type: "attempt_result";
      provider: ProviderId;
      model: string;
      attemptOrder: number;
      outcome:
        | "ok"
        | "rate_limited"
        | "timeout"
        | "auth"
        | "upstream_unavailable"
        | "network"
        | "cancelled"
        | "error";
      statusCode: number | null;
      latencyMs: number;
    };

export function mapErrorCodeToOutcome(
  code: AiErrorCode,
):
  | "rate_limited"
  | "timeout"
  | "auth"
  | "upstream_unavailable"
  | "network"
  | "cancelled"
  | "error" {
  switch (code) {
    case "RATE_LIMITED":
      return "rate_limited";
    case "TIMEOUT":
      return "timeout";
    case "AUTH":
      return "auth";
    case "UPSTREAM_UNAVAILABLE":
      return "upstream_unavailable";
    case "NETWORK":
      return "network";
    case "CANCELLED":
      return "cancelled";
    default:
      return "error";
  }
}

export function parseRetryAfterMs(headerValue: string | null): number | null {
  if (!headerValue) return null;
  const seconds = Number(headerValue.trim());
  if (Number.isFinite(seconds) && seconds >= 0) {
    return Math.round(seconds * 1_000);
  }
  const dateMs = Date.parse(headerValue);
  if (Number.isFinite(dateMs)) {
    return Math.max(0, dateMs - Date.now());
  }
  return null;
}

export function classifyHttpStatus(
  provider: ProviderId,
  status: number,
  retryAfterHeader: string | null,
): AiProviderError {
  if (status === 429) {
    return new AiProviderError({
      code: "RATE_LIMITED",
      provider,
      statusCode: status,
      retryable: true,
      retryAfterMs: parseRetryAfterMs(retryAfterHeader),
      message: `${provider} rate limit reached. Please retry shortly.`,
    });
  }
  if (status === 401 || status === 403) {
    return new AiProviderError({
      code: "AUTH",
      provider,
      statusCode: status,
      retryable: false,
      message: `${provider} authentication failed. Verify backend API key configuration.`,
    });
  }
  if (status === 400 || status === 404 || status === 422) {
    return new AiProviderError({
      code: "INVALID_REQUEST",
      provider,
      statusCode: status,
      retryable: false,
      message: `${provider} rejected the request (HTTP ${status}).`,
    });
  }
  if (status >= 500 || status === 408) {
    return new AiProviderError({
      code: status === 408 ? "TIMEOUT" : "UPSTREAM_UNAVAILABLE",
      provider,
      statusCode: status,
      retryable: true,
      message: `${provider} is temporarily unavailable (HTTP ${status}).`,
    });
  }
  return new AiProviderError({
    code: "UNKNOWN",
    provider,
    statusCode: status,
    retryable: false,
    message: `${provider} returned unexpected HTTP status ${status}.`,
  });
}

export function combineAbortSignals(
  parentSignal: AbortSignal,
  timeoutMs: number,
): { signal: AbortSignal; didTimeout: () => boolean; cleanup: () => void } {
  const controller = new AbortController();
  let timedOut = false;

  const onParentAbort = () => {
    controller.abort(parentSignal.reason);
  };

  if (parentSignal.aborted) {
    controller.abort(parentSignal.reason);
  } else {
    parentSignal.addEventListener("abort", onParentAbort, { once: true });
  }

  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort(new Error("timeout"));
  }, timeoutMs);

  return {
    signal: controller.signal,
    didTimeout: () => timedOut,
    cleanup: () => {
      clearTimeout(timer);
      parentSignal.removeEventListener("abort", onParentAbort);
    },
  };
}
