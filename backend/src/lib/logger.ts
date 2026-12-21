const REDACTED_KEYS = new Set([
  "authorization",
  "accesscode",
  "token",
  "apikey",
  "gemini_api_key",
  "groq_api_key",
  "session_secret",
  "database_url",
  "prompt",
  "content",
  "messages",
  "password",
  "secret",
  "x-goog-api-key",
  "r2_access_key_id",
  "r2_secret_access_key",
  "accesskeyid",
  "secretaccesskey",
  "sessiontoken",
  "uploadurl",
  "downloadurl",
  "presignedurl",
  "signedurl",
  "x-amz-signature",
  "x-amz-credential",
  "x-amz-security-token",
]);

const PRESIGNED_PARAM_REGEX =
  /([?&](?:X-Amz-Signature|X-Amz-Credential|X-Amz-Security-Token)=)[^&\s"']+/gi;

function sanitizeStringForLog(text: string): string {
  return text.replace(PRESIGNED_PARAM_REGEX, "$1[REDACTED]");
}

export function sanitizeForLog(value: unknown): unknown {
  if (value === null || value === undefined) return value;
  if (typeof value === "string") {
    return sanitizeStringForLog(value);
  }
  if (Array.isArray(value)) {
    return `[array:${value.length}]`;
  }
  if (typeof value === "object") {
    const output: Record<string, unknown> = {};
    for (const [key, entry] of Object.entries(value as Record<string, unknown>)) {
      if (REDACTED_KEYS.has(key.toLowerCase())) {
        output[key] = "[REDACTED]";
      } else {
        output[key] = sanitizeForLog(entry);
      }
    }
    return output;
  }
  return value;
}

export interface Logger {
  info(event: string, meta?: Record<string, unknown>): void;
  warn(event: string, meta?: Record<string, unknown>): void;
  error(event: string, meta?: Record<string, unknown>): void;
}

function writeLog(
  level: "info" | "warn" | "error",
  event: string,
  meta?: Record<string, unknown>,
): void {
  const payload = {
    ts: new Date().toISOString(),
    level,
    event,
    ...(meta ? { meta: sanitizeForLog(meta) } : {}),
  };
  const line = JSON.stringify(payload);
  if (level === "error") {
    console.error(line);
  } else if (level === "warn") {
    console.warn(line);
  } else {
    console.log(line);
  }
}

export const defaultLogger: Logger = {
  info: (event, meta) => writeLog("info", event, meta),
  warn: (event, meta) => writeLog("warn", event, meta),
  error: (event, meta) => writeLog("error", event, meta),
};
