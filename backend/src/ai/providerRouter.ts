import {
  AiProviderError,
  mapErrorCodeToOutcome,
  type AiChatProvider,
  type AiChatRequest,
  type ProviderId,
  type RequestedProvider,
  type RouterStreamEvent,
} from "./types.js";

export interface RouteOptions {
  requestedProvider: RequestedProvider;
  fallbackEnabled: boolean;
}

export class AiProviderRouter {
  private readonly providersById: Map<ProviderId, AiChatProvider>;
  private readonly defaultOrder: ReadonlyArray<ProviderId>;
  private readonly now: () => number;

  constructor(
    providers: ReadonlyArray<AiChatProvider>,
    defaultOrder: ReadonlyArray<ProviderId> = ["gemini", "groq"],
    now: () => number = Date.now,
  ) {
    this.providersById = new Map(providers.map((p) => [p.id, p]));
    this.defaultOrder = defaultOrder;
    this.now = now;
  }

  resolveChain(options: RouteOptions): AiChatProvider[] {
    const orderedIds: ProviderId[] =
      options.requestedProvider === "auto"
        ? [...this.defaultOrder]
        : options.fallbackEnabled
          ? [
              options.requestedProvider,
              ...this.defaultOrder.filter((id) => id !== options.requestedProvider),
            ]
          : [options.requestedProvider];

    return orderedIds
      .map((id) => this.providersById.get(id))
      .filter((provider): provider is AiChatProvider => Boolean(provider && provider.isConfigured()));
  }

  async *stream(
    request: AiChatRequest,
    options: RouteOptions,
    signal: AbortSignal,
  ): AsyncIterable<RouterStreamEvent> {
    const chain = this.resolveChain(options);
    if (chain.length === 0) {
      throw new AiProviderError({
        code: "NOT_CONFIGURED",
        retryable: false,
        message: "No AI providers are configured on the backend.",
      });
    }

    let lastError: AiProviderError | null = null;

    for (let index = 0; index < chain.length; index++) {
      const provider = chain[index];
      const attemptOrder = index + 1;
      const startedAt = this.now();
      let hasEmittedDelta = false;
      let finishReason: string | undefined;

      yield {
        type: "attempt_start",
        provider: provider.id,
        model: provider.model,
        attemptOrder,
      };

      try {
        for await (const chunk of provider.streamChat(request, signal)) {
          if (chunk.type === "delta" && chunk.text.length > 0) {
            hasEmittedDelta = true;
            yield {
              type: "delta",
              provider: provider.id,
              model: provider.model,
              text: chunk.text,
            };
          } else if (chunk.type === "done") {
            finishReason = chunk.finishReason;
          }
        }

        const latencyMs = Math.max(0, this.now() - startedAt);
        yield {
          type: "attempt_result",
          provider: provider.id,
          model: provider.model,
          attemptOrder,
          outcome: "ok",
          statusCode: 200,
          latencyMs,
        };
        yield {
          type: "done",
          provider: provider.id,
          model: provider.model,
          latencyMs,
          finishReason,
        };
        return;
      } catch (err) {
        const latencyMs = Math.max(0, this.now() - startedAt);
        const providerError =
          err instanceof AiProviderError
            ? err
            : new AiProviderError({
                code: signal.aborted ? "CANCELLED" : "UNKNOWN",
                provider: provider.id,
                retryable: false,
                message: `${provider.id} failed unexpectedly.`,
                cause: err,
              });

        yield {
          type: "attempt_result",
          provider: provider.id,
          model: provider.model,
          attemptOrder,
          outcome: mapErrorCodeToOutcome(providerError.code),
          statusCode: providerError.statusCode,
          latencyMs,
        };

        // Never stitch responses from two different providers mid-stream.
        if (hasEmittedDelta || !providerError.retryable || providerError.code === "CANCELLED") {
          throw providerError;
        }

        lastError = providerError;
        const nextProvider = chain[index + 1];
        if (nextProvider && options.fallbackEnabled) {
          yield {
            type: "fallback",
            fromProvider: provider.id,
            toProvider: nextProvider.id,
            reason: providerError.code,
            message: `${provider.id} unavailable (${providerError.code.toLowerCase()}); switching to ${nextProvider.id}.`,
          };
          continue;
        }

        throw providerError;
      }
    }

    throw (
      lastError ??
      new AiProviderError({
        code: "UPSTREAM_UNAVAILABLE",
        retryable: false,
        message: "All configured AI providers failed.",
      })
    );
  }
}
