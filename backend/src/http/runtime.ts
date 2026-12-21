import { GeminiProvider } from "../ai/geminiProvider.js";
import { GroqProvider } from "../ai/groqProvider.js";
import { AiProviderRouter } from "../ai/providerRouter.js";
import { SlidingWindowRateLimiter } from "../auth/rateLimiter.js";
import { SessionRevocationStore } from "../auth/sessionRevocation.js";
import { loadConfig } from "../config/env.js";
import { getDb } from "../db/client.js";
import {
  DrizzleConversationStore,
  InMemoryConversationStore,
  type ConversationStore,
} from "../db/repository.js";
import {
  DrizzleFileMetadataStore,
  InMemoryFileMetadataStore,
  type FileMetadataStore,
} from "../storage/fileRepository.js";
import { createR2ClientFromConfig } from "../storage/r2Client.js";
import { createAriHandlers } from "./app.js";

export interface RuntimeHandlerOptions {
  allowInMemoryStoreFallback?: boolean;
}

let cachedProdHandlers: ReturnType<typeof createAriHandlers> | null = null;

export function getAriHandlers(
  options: RuntimeHandlerOptions = {},
): ReturnType<typeof createAriHandlers> {
  const allowFallback = options.allowInMemoryStoreFallback ?? false;
  if (!allowFallback && cachedProdHandlers) return cachedProdHandlers;

  const config = loadConfig(process.env);
  const gemini = new GeminiProvider({
    apiKey: config.geminiApiKey,
    model: config.geminiModel,
    baseUrl: config.geminiBaseUrl,
    timeoutMs: config.providerTimeoutMs,
  });
  const groq = new GroqProvider({
    apiKey: config.groqApiKey,
    model: config.groqModel,
    baseUrl: config.groqBaseUrl,
    timeoutMs: config.providerTimeoutMs,
  });

  const router = new AiProviderRouter([gemini, groq], config.defaultProviderOrder);
  const storage = createR2ClientFromConfig(config);
  const revocations = new SessionRevocationStore();
  const rateLimiter = new SlidingWindowRateLimiter(
    config.rateLimitWindowMs,
    config.rateLimitMaxRequests,
  );
  const authRateLimiter = new SlidingWindowRateLimiter(
    config.rateLimitWindowMs,
    config.authRateLimitMaxRequests,
  );
  const storageRateLimiter = new SlidingWindowRateLimiter(
    config.rateLimitWindowMs,
    config.storageRateLimitMaxRequests,
  );

  let fallbackStore: InMemoryConversationStore | null = null;
  const getStore = (): ConversationStore => {
    if (config.databaseUrl.length > 0) {
      return new DrizzleConversationStore(getDb(config.databaseUrl));
    }
    if (allowFallback) {
      fallbackStore ??= new InMemoryConversationStore();
      return fallbackStore;
    }
    return new DrizzleConversationStore(getDb(config.databaseUrl));
  };

  let fallbackFileStore: InMemoryFileMetadataStore | null = null;
  const getFileStore = (): FileMetadataStore => {
    if (config.databaseUrl.length > 0) {
      return new DrizzleFileMetadataStore(getDb(config.databaseUrl));
    }
    if (allowFallback) {
      fallbackFileStore ??= new InMemoryFileMetadataStore();
      return fallbackFileStore;
    }
    return new DrizzleFileMetadataStore(getDb(config.databaseUrl));
  };

  const handlers = createAriHandlers({
    config,
    router,
    getStore,
    getFileStore,
    storage,
    rateLimiter,
    authRateLimiter,
    storageRateLimiter,
    revocations,
  });

  if (!allowFallback) {
    cachedProdHandlers = handlers;
  }
  return handlers;
}
