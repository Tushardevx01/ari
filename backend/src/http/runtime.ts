import { sql } from "drizzle-orm";
import { GeminiProvider } from "../ai/geminiProvider.js";
import { GroqProvider } from "../ai/groqProvider.js";
import { AiProviderRouter } from "../ai/providerRouter.js";
import {
  DrizzleRateLimiter,
  SlidingWindowRateLimiter,
  type RateLimiter,
} from "../auth/rateLimiter.js";
import {
  DrizzleSessionRevocationStore,
  SessionRevocationStore,
  type SessionRevocationTracker,
} from "../auth/sessionRevocation.js";
import { loadConfig } from "../config/env.js";
import { getDb } from "../db/client.js";
import {
  DrizzleConversationStore,
  InMemoryConversationStore,
  type ConversationStore,
} from "../db/repository.js";
import { defaultLogger } from "../lib/logger.js";
import { BackendMetricsTracker } from "../lib/metrics.js";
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
  // Only devServer may opt into in-memory stores via ARI_LOCAL_IN_MEMORY=true; production Vercel
  // functions pass allowFallback=false and never substitute an in-memory store.
  const forceLocalInMemory = allowFallback && process.env.ARI_LOCAL_IN_MEMORY === "true";
  const useDatabase = config.databaseUrl.length > 0 && !forceLocalInMemory;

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
  const metrics = new BackendMetricsTracker();

  const revocations: SessionRevocationTracker = useDatabase
    ? new DrizzleSessionRevocationStore(getDb(config.databaseUrl), defaultLogger)
    : new SessionRevocationStore();

  const rateLimiter: RateLimiter = useDatabase
    ? new DrizzleRateLimiter(
        getDb(config.databaseUrl),
        config.rateLimitWindowMs,
        config.rateLimitMaxRequests,
        Date.now,
        defaultLogger,
      )
    : new SlidingWindowRateLimiter(config.rateLimitWindowMs, config.rateLimitMaxRequests);

  const authRateLimiter: RateLimiter = useDatabase
    ? new DrizzleRateLimiter(
        getDb(config.databaseUrl),
        config.rateLimitWindowMs,
        config.authRateLimitMaxRequests,
        Date.now,
        defaultLogger,
      )
    : new SlidingWindowRateLimiter(config.rateLimitWindowMs, config.authRateLimitMaxRequests);

  const storageRateLimiter: RateLimiter = useDatabase
    ? new DrizzleRateLimiter(
        getDb(config.databaseUrl),
        config.rateLimitWindowMs,
        config.storageRateLimitMaxRequests,
        Date.now,
        defaultLogger,
      )
    : new SlidingWindowRateLimiter(config.rateLimitWindowMs, config.storageRateLimitMaxRequests);

  let fallbackStore: InMemoryConversationStore | null = null;
  const getStore = (): ConversationStore => {
    if (useDatabase) {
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
    if (useDatabase) {
      return new DrizzleFileMetadataStore(getDb(config.databaseUrl));
    }
    if (allowFallback) {
      fallbackFileStore ??= new InMemoryFileMetadataStore();
      return fallbackFileStore;
    }
    return new DrizzleFileMetadataStore(getDb(config.databaseUrl));
  };

  const checkDatabaseReady = async (): Promise<boolean> => {
    if (!useDatabase) {
      return allowFallback;
    }
    const db = getDb(config.databaseUrl);
    await db.execute(sql`SELECT 1`);
    return true;
  };

  const handlers = createAriHandlers({
    config,
    router,
    getStore,
    getFileStore,
    checkDatabaseReady,
    storage,
    rateLimiter,
    authRateLimiter,
    storageRateLimiter,
    revocations,
    metrics,
  });

  if (!allowFallback) {
    cachedProdHandlers = handlers;
  }
  return handlers;
}
