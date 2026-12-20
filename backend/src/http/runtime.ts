import { GeminiProvider } from "../ai/geminiProvider.js";
import { GroqProvider } from "../ai/groqProvider.js";
import { AiProviderRouter } from "../ai/providerRouter.js";
import { SlidingWindowRateLimiter } from "../auth/rateLimiter.js";
import { SessionRevocationStore } from "../auth/sessionRevocation.js";
import { loadConfig } from "../config/env.js";
import { getDb } from "../db/client.js";
import { DrizzleConversationStore } from "../db/repository.js";
import { createAriHandlers } from "./app.js";

let cachedHandlers: ReturnType<typeof createAriHandlers> | null = null;

export function getAriHandlers(): ReturnType<typeof createAriHandlers> {
  if (cachedHandlers) return cachedHandlers;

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
  const revocations = new SessionRevocationStore();
  const rateLimiter = new SlidingWindowRateLimiter(
    config.rateLimitWindowMs,
    config.rateLimitMaxRequests,
  );
  const authRateLimiter = new SlidingWindowRateLimiter(
    config.rateLimitWindowMs,
    config.authRateLimitMaxRequests,
  );

  cachedHandlers = createAriHandlers({
    config,
    router,
    getStore: () => new DrizzleConversationStore(getDb(config.databaseUrl)),
    rateLimiter,
    authRateLimiter,
    revocations,
  });

  return cachedHandlers;
}
