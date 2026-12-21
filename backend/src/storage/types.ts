import { createHash, randomUUID } from "node:crypto";

export const DEFAULT_ALLOWED_MIME_TYPES: ReadonlyArray<string> = [
  "image/jpeg",
  "image/png",
  "image/webp",
  "application/pdf",
  "text/plain",
  "text/markdown",
  "audio/mp4",
  "audio/mpeg",
  "audio/wav",
  "audio/webm",
];

export const MIN_PRESIGN_TTL_SECONDS = 30;
export const MAX_UPLOAD_PRESIGN_TTL_SECONDS = 900;
export const MAX_DOWNLOAD_PRESIGN_TTL_SECONDS = 600;
export const DEFAULT_MAX_FILE_SIZE_BYTES = 26_214_400; // 25 MiB
const MAX_FILENAME_LENGTH = 180;
const MIME_TYPE_REGEX = /^[a-z0-9!#$&^_.+-]+\/[a-z0-9!#$&^_.+-]+$/;
const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const BASE64_SHA256_REGEX = /^[A-Za-z0-9+/]{43}=$/;

export type StorageErrorCode =
  | "STORAGE_NOT_CONFIGURED"
  | "INVALID_MIME_TYPE"
  | "FILE_TOO_LARGE"
  | "INVALID_FILE_SIZE"
  | "INVALID_FILENAME"
  | "INVALID_OWNER"
  | "INVALID_TTL"
  | "INVALID_CHECKSUM"
  | "OBJECT_NOT_FOUND"
  | "STORAGE_UPSTREAM_ERROR";

export class StorageError extends Error {
  readonly code: StorageErrorCode;
  readonly statusCode: number;

  constructor(params: {
    code: StorageErrorCode;
    message: string;
    statusCode?: number;
    cause?: unknown;
  }) {
    super(params.message, params.cause !== undefined ? { cause: params.cause } : undefined);
    this.name = "StorageError";
    this.code = params.code;
    this.statusCode = params.statusCode ?? defaultStatusForStorageError(params.code);
  }
}

function defaultStatusForStorageError(code: StorageErrorCode): number {
  switch (code) {
    case "STORAGE_NOT_CONFIGURED":
      return 503;
    case "INVALID_MIME_TYPE":
      return 415;
    case "FILE_TOO_LARGE":
      return 413;
    case "OBJECT_NOT_FOUND":
      return 404;
    case "STORAGE_UPSTREAM_ERROR":
      return 502;
    case "INVALID_FILE_SIZE":
    case "INVALID_FILENAME":
    case "INVALID_OWNER":
    case "INVALID_TTL":
    case "INVALID_CHECKSUM":
      return 400;
  }
}

export function normalizeMimeAllowlist(raw?: string): ReadonlyArray<string> {
  if (!raw || raw.trim().length === 0) {
    return DEFAULT_ALLOWED_MIME_TYPES;
  }
  const normalized = raw
    .split(",")
    .map((entry) => entry.trim().toLowerCase())
    .filter((entry) => MIME_TYPE_REGEX.test(entry));

  return normalized.length > 0 ? Array.from(new Set(normalized)) : DEFAULT_ALLOWED_MIME_TYPES;
}

export function normalizeAndValidateMimeType(
  rawMimeType: string,
  allowedMimeTypes: ReadonlyArray<string>,
): string {
  const normalized = rawMimeType.trim().toLowerCase();
  if (!MIME_TYPE_REGEX.test(normalized)) {
    throw new StorageError({
      code: "INVALID_MIME_TYPE",
      message: "Invalid MIME type format.",
    });
  }
  if (!allowedMimeTypes.includes(normalized)) {
    throw new StorageError({
      code: "INVALID_MIME_TYPE",
      message: `MIME type '${normalized}' is not permitted.`,
    });
  }
  return normalized;
}

export function validateFileSize(sizeBytes: number, maxFileSizeBytes: number): number {
  if (!Number.isFinite(sizeBytes) || !Number.isInteger(sizeBytes) || sizeBytes <= 0) {
    throw new StorageError({
      code: "INVALID_FILE_SIZE",
      message: "File size must be a positive integer byte count.",
    });
  }
  if (sizeBytes > maxFileSizeBytes) {
    throw new StorageError({
      code: "FILE_TOO_LARGE",
      message: `File exceeds maximum allowed size of ${maxFileSizeBytes} bytes.`,
    });
  }
  return sizeBytes;
}

export function validateSha256Base64(checksum?: string | null): string | undefined {
  const trimmed = checksum?.trim();
  if (!trimmed) return undefined;
  if (!BASE64_SHA256_REGEX.test(trimmed)) {
    throw new StorageError({
      code: "INVALID_CHECKSUM",
      message: "sha256Base64 must be a valid base64-encoded SHA-256 digest.",
    });
  }
  return trimmed;
}

export function validatePresignTtl(ttlSeconds: number, maxTtlSeconds: number): number {
  if (
    !Number.isFinite(ttlSeconds) ||
    !Number.isInteger(ttlSeconds) ||
    ttlSeconds < MIN_PRESIGN_TTL_SECONDS ||
    ttlSeconds > maxTtlSeconds
  ) {
    throw new StorageError({
      code: "INVALID_TTL",
      message: `Presigned URL expiration must be between ${MIN_PRESIGN_TTL_SECONDS} and ${maxTtlSeconds} seconds.`,
    });
  }
  return ttlSeconds;
}

/**
 * Normalizes a user-supplied filename to a safe basename suitable for metadata
 * and Content-Disposition headers without altering or trusting client paths.
 */
export function sanitizeFilename(rawFilename: string): string {
  const trimmed = rawFilename.trim();
  if (!trimmed) {
    throw new StorageError({
      code: "INVALID_FILENAME",
      message: "Filename cannot be empty.",
    });
  }

  // Extract the final segment across both POSIX and Windows separators.
  const segments = trimmed.split(/[\\/]+/).filter((part) => part.length > 0 && part !== "." && part !== "..");
  const candidate = segments[segments.length - 1] ?? "";

  const cleaned = candidate
    .replace(/[\u0000-\u001f\u007f]/g, "")
    .replace(/["';<>`|:*?]/g, "_")
    .replace(/\.{2,}/g, ".")
    .replace(/^\.+/, "")
    .trim();

  if (!cleaned) {
    return "attachment";
  }

  if (cleaned.length <= MAX_FILENAME_LENGTH) {
    return cleaned;
  }

  const lastDot = cleaned.lastIndexOf(".");
  if (lastDot > 0 && cleaned.length - lastDot <= 16) {
    const ext = cleaned.slice(lastDot);
    const stem = cleaned.slice(0, MAX_FILENAME_LENGTH - ext.length);
    return `${stem}${ext}`;
  }
  return cleaned.slice(0, MAX_FILENAME_LENGTH);
}

/**
 * Builds an isolated, server-controlled object key using a hashed owner
 * namespace and a server-generated UUIDv4 object identifier.
 */
export function buildOwnerObjectKey(ownerId: string, objectUuid: string = randomUUID()): string {
  const normalizedOwner = ownerId.trim();
  if (!normalizedOwner) {
    throw new StorageError({
      code: "INVALID_OWNER",
      message: "Owner ID is required to generate an object key.",
    });
  }
  if (!UUID_REGEX.test(objectUuid)) {
    throw new StorageError({
      code: "INVALID_FILENAME",
      message: "Object key suffix must be a valid UUID.",
    });
  }

  const ownerNamespace = createHash("sha256")
    .update(normalizedOwner, "utf8")
    .digest("hex")
    .slice(0, 32);

  return `owners/${ownerNamespace}/files/${objectUuid.toLowerCase()}`;
}

export interface PresignUploadParams {
  ownerId: string;
  filename: string;
  mimeType: string;
  sizeBytes: number;
  sha256Base64?: string;
  ttlSeconds?: number;
  objectUuid?: string;
}

export interface PresignedUploadResult {
  objectKey: string;
  sanitizedFilename: string;
  mimeType: string;
  sizeBytes: number;
  uploadUrl: string;
  method: "PUT";
  expiresAt: string;
  expiresInSeconds: number;
  requiredHeaders: Record<string, string>;
}

export interface PresignDownloadParams {
  objectKey: string;
  filename: string;
  mimeType: string;
  ttlSeconds?: number;
}

export interface PresignedDownloadResult {
  downloadUrl: string;
  expiresAt: string;
  expiresInSeconds: number;
}

export interface StoredObjectMetadata {
  etag: string | null;
  contentLength: number | null;
  contentType: string | null;
  checksumSha256: string | null;
  lastModified: string | null;
}

export interface ObjectStorageClient {
  isConfigured(): boolean;
  createPresignedUpload(params: PresignUploadParams): Promise<PresignedUploadResult>;
  createPresignedDownload(params: PresignDownloadParams): Promise<PresignedDownloadResult>;
  headObject(objectKey: string): Promise<StoredObjectMetadata | null>;
  deleteObject(objectKey: string): Promise<void>;
}
