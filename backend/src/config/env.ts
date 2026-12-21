import { z } from "zod";
import {
  DEFAULT_ALLOWED_MIME_TYPES,
  DEFAULT_MAX_FILE_SIZE_BYTES,
  MAX_DOWNLOAD_PRESIGN_TTL_SECONDS,
  MAX_UPLOAD_PRESIGN_TTL_SECONDS,
  MIN_PRESIGN_TTL_SECONDS,
  normalizeMimeAllowlist,
} from "../storage/types.js";

const providerOrderSchema = z
  .string()
  .default("gemini,groq")
  .transform((raw) => {
    const parsed = raw
      .split(",")
      .map((item) => item.trim().toLowerCase())
      .filter((item): item is "gemini" | "groq" => item === "gemini" || item === "groq");
    return parsed.length > 0 ? Array.from(new Set(parsed)) : (["gemini", "groq"] as const);
  });

const envSchema = z.object({
  GEMINI_API_KEY: z.string().trim().optional().default(""),
  GEMINI_MODEL: z.string().trim().min(1).default("gemini-3.6-flash"),
  GEMINI_BASE_URL: z
    .string()
    .trim()
    .url()
    .default("https://generativelanguage.googleapis.com/v1beta"),

  GROQ_API_KEY: z.string().trim().optional().default(""),
  GROQ_MODEL: z.string().trim().min(1).default("openai/gpt-oss-120b"),
  GROQ_BASE_URL: z.string().trim().url().default("https://api.groq.com/openai/v1"),

  DEFAULT_PROVIDER_ORDER: providerOrderSchema,
  PROVIDER_TIMEOUT_MS: z.coerce.number().int().min(1_000).max(55_000).default(25_000),
  MAX_CONTEXT_MESSAGES: z.coerce.number().int().min(2).max(100).default(20),
  ARI_SYSTEM_PROMPT: z
    .string()
    .trim()
    .min(1)
    .default("You are ARI, a concise, accurate, and thoughtful personal AI assistant."),

  DATABASE_URL: z.string().trim().optional().default(""),

  ARI_ACCESS_CODE: z.string().optional().default(""),
  SESSION_SECRET: z.string().optional().default(""),
  SESSION_TTL_SECONDS: z.coerce.number().int().min(300).max(604_800).default(86_400),
  ARI_OWNER_ID: z.string().trim().min(1).default("owner-primary"),
  CRON_SECRET: z.string().optional().default(""),

  RATE_LIMIT_WINDOW_MS: z.coerce.number().int().min(1_000).max(3_600_000).default(60_000),
  RATE_LIMIT_MAX_REQUESTS: z.coerce.number().int().min(1).max(1_000).default(30),
  AUTH_RATE_LIMIT_MAX_REQUESTS: z.coerce.number().int().min(1).max(100).default(8),
  STORAGE_RATE_LIMIT_MAX_REQUESTS: z.coerce.number().int().min(1).max(500).default(20),

  R2_ACCOUNT_ID: z.string().trim().optional().default(""),
  R2_ACCESS_KEY_ID: z.string().trim().optional().default(""),
  R2_SECRET_ACCESS_KEY: z.string().trim().optional().default(""),
  R2_BUCKET_NAME: z.string().trim().optional().default(""),
  R2_ENDPOINT: z
    .string()
    .trim()
    .optional()
    .default("")
    .refine(
      (value) => {
        if (!value) return true;
        try {
          const url = new URL(value);
          return url.protocol === "https:" || url.protocol === "http:";
        } catch {
          return false;
        }
      },
      { message: "R2_ENDPOINT must be a valid HTTP(S) URL." },
    ),
  R2_UPLOAD_PRESIGN_TTL_SECONDS: z.coerce
    .number()
    .int()
    .min(MIN_PRESIGN_TTL_SECONDS)
    .max(MAX_UPLOAD_PRESIGN_TTL_SECONDS)
    .default(300),
  R2_DOWNLOAD_PRESIGN_TTL_SECONDS: z.coerce
    .number()
    .int()
    .min(MIN_PRESIGN_TTL_SECONDS)
    .max(MAX_DOWNLOAD_PRESIGN_TTL_SECONDS)
    .default(120),
  R2_MAX_FILE_SIZE_BYTES: z.coerce
    .number()
    .int()
    .min(1)
    .max(524_288_000)
    .default(DEFAULT_MAX_FILE_SIZE_BYTES),
  R2_ALLOWED_MIME_TYPES: z
    .string()
    .optional()
    .default(DEFAULT_ALLOWED_MIME_TYPES.join(","))
    .transform((raw) => normalizeMimeAllowlist(raw)),
});

export interface BackendConfig {
  geminiApiKey: string;
  geminiModel: string;
  geminiBaseUrl: string;
  groqApiKey: string;
  groqModel: string;
  groqBaseUrl: string;
  defaultProviderOrder: ReadonlyArray<"gemini" | "groq">;
  providerTimeoutMs: number;
  maxContextMessages: number;
  systemPrompt: string;
  databaseUrl: string;
  accessCode: string;
  sessionSecret: string;
  sessionTtlSeconds: number;
  ownerId: string;
  cronSecret: string;
  rateLimitWindowMs: number;
  rateLimitMaxRequests: number;
  authRateLimitMaxRequests: number;
  storageRateLimitMaxRequests: number;
  r2AccountId: string;
  r2AccessKeyId: string;
  r2SecretAccessKey: string;
  r2BucketName: string;
  r2Endpoint: string;
  r2UploadPresignTtlSeconds: number;
  r2DownloadPresignTtlSeconds: number;
  r2MaxFileSizeBytes: number;
  r2AllowedMimeTypes: ReadonlyArray<string>;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): BackendConfig {
  const parsed = envSchema.parse(env);
  return {
    geminiApiKey: parsed.GEMINI_API_KEY,
    geminiModel: parsed.GEMINI_MODEL,
    geminiBaseUrl: parsed.GEMINI_BASE_URL.replace(/\/+$/, ""),
    groqApiKey: parsed.GROQ_API_KEY,
    groqModel: parsed.GROQ_MODEL,
    groqBaseUrl: parsed.GROQ_BASE_URL.replace(/\/+$/, ""),
    defaultProviderOrder: parsed.DEFAULT_PROVIDER_ORDER,
    providerTimeoutMs: parsed.PROVIDER_TIMEOUT_MS,
    maxContextMessages: parsed.MAX_CONTEXT_MESSAGES,
    systemPrompt: parsed.ARI_SYSTEM_PROMPT,
    databaseUrl: parsed.DATABASE_URL,
    accessCode: parsed.ARI_ACCESS_CODE,
    sessionSecret: parsed.SESSION_SECRET,
    sessionTtlSeconds: parsed.SESSION_TTL_SECONDS,
    ownerId: parsed.ARI_OWNER_ID,
    cronSecret: parsed.CRON_SECRET,
    rateLimitWindowMs: parsed.RATE_LIMIT_WINDOW_MS,
    rateLimitMaxRequests: parsed.RATE_LIMIT_MAX_REQUESTS,
    authRateLimitMaxRequests: parsed.AUTH_RATE_LIMIT_MAX_REQUESTS,
    storageRateLimitMaxRequests: parsed.STORAGE_RATE_LIMIT_MAX_REQUESTS,
    r2AccountId: parsed.R2_ACCOUNT_ID,
    r2AccessKeyId: parsed.R2_ACCESS_KEY_ID,
    r2SecretAccessKey: parsed.R2_SECRET_ACCESS_KEY,
    r2BucketName: parsed.R2_BUCKET_NAME,
    r2Endpoint: parsed.R2_ENDPOINT
      ? parsed.R2_ENDPOINT.replace(/\/+$/, "")
      : parsed.R2_ACCOUNT_ID
        ? `https://${parsed.R2_ACCOUNT_ID}.r2.cloudflarestorage.com`
        : "",
    r2UploadPresignTtlSeconds: parsed.R2_UPLOAD_PRESIGN_TTL_SECONDS,
    r2DownloadPresignTtlSeconds: parsed.R2_DOWNLOAD_PRESIGN_TTL_SECONDS,
    r2MaxFileSizeBytes: parsed.R2_MAX_FILE_SIZE_BYTES,
    r2AllowedMimeTypes: parsed.R2_ALLOWED_MIME_TYPES,
  };
}

export interface PublicCapabilities {
  status: "ok";
  providers: {
    gemini: boolean;
    groq: boolean;
  };
  storage: {
    r2: boolean;
  };
  database: boolean;
  authConfigured: boolean;
  defaults: {
    geminiModel: string;
    groqModel: string;
    defaultProviderOrder: ReadonlyArray<"gemini" | "groq">;
  };
}

/**
 * Returns only non-secret readiness booleans and default model IDs.
 */
export function getPublicCapabilities(config: BackendConfig): PublicCapabilities {
  return {
    status: "ok",
    providers: {
      gemini: config.geminiApiKey.length > 0,
      groq: config.groqApiKey.length > 0,
    },
    storage: {
      r2:
        config.r2AccountId.length > 0 &&
        config.r2AccessKeyId.length > 0 &&
        config.r2SecretAccessKey.length > 0 &&
        config.r2BucketName.length > 0 &&
        config.r2Endpoint.length > 0,
    },
    database: config.databaseUrl.length > 0,
    authConfigured: config.accessCode.length > 0 && config.sessionSecret.length >= 16,
    defaults: {
      geminiModel: config.geminiModel,
      groqModel: config.groqModel,
      defaultProviderOrder: config.defaultProviderOrder,
    },
  };
}
