import {
  DeleteObjectCommand,
  GetObjectCommand,
  HeadObjectCommand,
  PutObjectCommand,
  S3Client,
  type S3ClientConfig,
} from "@aws-sdk/client-s3";
import { getSignedUrl } from "@aws-sdk/s3-request-presigner";
import type { BackendConfig } from "../config/env.js";
import {
  buildOwnerObjectKey,
  DEFAULT_ALLOWED_MIME_TYPES,
  DEFAULT_MAX_FILE_SIZE_BYTES,
  MAX_DOWNLOAD_PRESIGN_TTL_SECONDS,
  MAX_UPLOAD_PRESIGN_TTL_SECONDS,
  normalizeAndValidateMimeType,
  sanitizeFilename,
  StorageError,
  validateFileSize,
  validatePresignTtl,
  validateSha256Base64,
  type ObjectStorageClient,
  type PresignDownloadParams,
  type PresignedDownloadResult,
  type PresignedUploadResult,
  type PresignUploadParams,
  type StoredObjectMetadata,
} from "./types.js";

export type UrlPresignOptions = {
  expiresIn: number;
  unhoistableHeaders?: Set<string>;
  signableHeaders?: Set<string>;
};

export type UrlPresigner = (
  client: S3Client,
  command: PutObjectCommand | GetObjectCommand,
  options: UrlPresignOptions,
) => Promise<string>;

export interface R2ClientOptions {
  accountId: string;
  accessKeyId: string;
  secretAccessKey: string;
  bucketName: string;
  endpoint?: string;
  uploadPresignTtlSeconds?: number;
  downloadPresignTtlSeconds?: number;
  maxFileSizeBytes?: number;
  allowedMimeTypes?: ReadonlyArray<string>;
  allowInsecureEndpoint?: boolean;
  now?: () => number;
  s3Client?: S3Client;
  presigner?: UrlPresigner;
}

function resolveEndpoint(accountId: string, explicitEndpoint?: string): string {
  const trimmedExplicit = explicitEndpoint?.trim().replace(/\/+$/, "") ?? "";
  if (trimmedExplicit.length > 0) {
    return trimmedExplicit;
  }
  const trimmedAccount = accountId.trim();
  return trimmedAccount.length > 0 ? `https://${trimmedAccount}.r2.cloudflarestorage.com` : "";
}

function isLocalhostHttp(endpoint: string): boolean {
  try {
    const parsed = new URL(endpoint);
    return (
      parsed.protocol === "http:" &&
      (parsed.hostname === "127.0.0.1" || parsed.hostname === "localhost")
    );
  } catch {
    return false;
  }
}

function isNotFoundError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const candidate = err as {
    name?: string;
    Code?: string;
    $metadata?: { httpStatusCode?: number };
  };
  return (
    candidate.$metadata?.httpStatusCode === 404 ||
    candidate.name === "NotFound" ||
    candidate.name === "NoSuchKey" ||
    candidate.Code === "NoSuchKey"
  );
}

/**
 * Private Cloudflare R2 storage client backed by AWS S3-compatible presigned URLs.
 * Never configures public-read ACLs and keeps credentials strictly on the server.
 */
export class R2ObjectStorageClient implements ObjectStorageClient {
  private readonly bucketName: string;
  private readonly endpoint: string;
  private readonly uploadTtlSeconds: number;
  private readonly downloadTtlSeconds: number;
  private readonly maxFileSizeBytes: number;
  private readonly allowedMimeTypes: ReadonlyArray<string>;
  private readonly configured: boolean;
  private readonly now: () => number;
  private readonly s3Client: S3Client | null;
  private readonly presigner: UrlPresigner;

  constructor(options: R2ClientOptions) {
    this.bucketName = options.bucketName.trim();
    this.endpoint = resolveEndpoint(options.accountId, options.endpoint);
    this.uploadTtlSeconds = validatePresignTtl(
      options.uploadPresignTtlSeconds ?? 300,
      MAX_UPLOAD_PRESIGN_TTL_SECONDS,
    );
    this.downloadTtlSeconds = validatePresignTtl(
      options.downloadPresignTtlSeconds ?? 120,
      MAX_DOWNLOAD_PRESIGN_TTL_SECONDS,
    );
    this.maxFileSizeBytes =
      options.maxFileSizeBytes && options.maxFileSizeBytes > 0
        ? options.maxFileSizeBytes
        : DEFAULT_MAX_FILE_SIZE_BYTES;
    this.allowedMimeTypes =
      options.allowedMimeTypes && options.allowedMimeTypes.length > 0
        ? options.allowedMimeTypes
        : DEFAULT_ALLOWED_MIME_TYPES;
    this.now = options.now ?? Date.now;
    this.presigner =
      options.presigner ??
      ((client, command, presignOptions) => getSignedUrl(client, command, presignOptions));

    const hasCredentials =
      options.accountId.trim().length > 0 &&
      options.accessKeyId.trim().length > 0 &&
      options.secretAccessKey.trim().length > 0 &&
      this.bucketName.length > 0 &&
      this.endpoint.length > 0;

    if (!hasCredentials) {
      this.configured = false;
      this.s3Client = null;
      return;
    }

    const parsedUrl = new URL(this.endpoint);
    const httpsValid = parsedUrl.protocol === "https:";
    const insecureAllowed = options.allowInsecureEndpoint === true && isLocalhostHttp(this.endpoint);
    if (!httpsValid && !insecureAllowed) {
      throw new StorageError({
        code: "STORAGE_NOT_CONFIGURED",
        message: "R2 endpoint must use HTTPS.",
      });
    }

    const clientConfig: S3ClientConfig = {
      region: "auto",
      endpoint: this.endpoint,
      forcePathStyle: false,
      requestChecksumCalculation: "WHEN_REQUIRED",
      responseChecksumValidation: "WHEN_REQUIRED",
      credentials: {
        accessKeyId: options.accessKeyId.trim(),
        secretAccessKey: options.secretAccessKey.trim(),
      },
    };

    this.s3Client = options.s3Client ?? new S3Client(clientConfig);
    this.configured = true;
  }

  isConfigured(): boolean {
    return this.configured && this.s3Client !== null;
  }

  async createPresignedUpload(params: PresignUploadParams): Promise<PresignedUploadResult> {
    const client = this.requireClient();
    const sanitizedFilename = sanitizeFilename(params.filename);
    const mimeType = normalizeAndValidateMimeType(params.mimeType, this.allowedMimeTypes);
    const sizeBytes = validateFileSize(params.sizeBytes, this.maxFileSizeBytes);
    const expiresInSeconds = validatePresignTtl(
      params.ttlSeconds ?? this.uploadTtlSeconds,
      MAX_UPLOAD_PRESIGN_TTL_SECONDS,
    );

    const checksum = validateSha256Base64(params.sha256Base64);

    const objectKey = buildOwnerObjectKey(params.ownerId, params.objectUuid);

    const command = new PutObjectCommand({
      Bucket: this.bucketName,
      Key: objectKey,
      ContentType: mimeType,
      ContentLength: sizeBytes,
      ...(checksum ? { ChecksumSHA256: checksum } : {}),
    });

    const unhoistableHeaders = new Set<string>(["content-type", "content-length"]);
    const signableHeaders = new Set<string>(["content-type", "content-length", "host"]);
    if (checksum) {
      unhoistableHeaders.add("x-amz-checksum-sha256");
      signableHeaders.add("x-amz-checksum-sha256");
    }

    try {
      const uploadUrl = await this.presigner(client, command, {
        expiresIn: expiresInSeconds,
        unhoistableHeaders,
        signableHeaders,
      });
      const expiresAt = new Date(this.now() + expiresInSeconds * 1_000).toISOString();
      const requiredHeaders: Record<string, string> = {
        "Content-Type": mimeType,
        "Content-Length": String(sizeBytes),
      };
      if (checksum) {
        requiredHeaders["x-amz-checksum-sha256"] = checksum;
      }

      return {
        objectKey,
        sanitizedFilename,
        mimeType,
        sizeBytes,
        uploadUrl,
        method: "PUT",
        expiresAt,
        expiresInSeconds,
        requiredHeaders,
      };
    } catch (err) {
      if (err instanceof StorageError) throw err;
      throw new StorageError({
        code: "STORAGE_UPSTREAM_ERROR",
        message: "Failed to generate presigned R2 upload URL.",
        cause: err,
      });
    }
  }

  async createPresignedDownload(params: PresignDownloadParams): Promise<PresignedDownloadResult> {
    const client = this.requireClient();
    const objectKey = params.objectKey.trim();
    if (!objectKey) {
      throw new StorageError({
        code: "OBJECT_NOT_FOUND",
        message: "Object key is required.",
      });
    }

    const sanitizedFilename = sanitizeFilename(params.filename);
    const expiresInSeconds = validatePresignTtl(
      params.ttlSeconds ?? this.downloadTtlSeconds,
      MAX_DOWNLOAD_PRESIGN_TTL_SECONDS,
    );

    const command = new GetObjectCommand({
      Bucket: this.bucketName,
      Key: objectKey,
      ResponseContentDisposition: `attachment; filename="${sanitizedFilename}"`,
      ResponseContentType: params.mimeType.trim() || "application/octet-stream",
    });

    try {
      const downloadUrl = await this.presigner(client, command, { expiresIn: expiresInSeconds });
      const expiresAt = new Date(this.now() + expiresInSeconds * 1_000).toISOString();
      return {
        downloadUrl,
        expiresAt,
        expiresInSeconds,
      };
    } catch (err) {
      if (err instanceof StorageError) throw err;
      throw new StorageError({
        code: "STORAGE_UPSTREAM_ERROR",
        message: "Failed to generate presigned R2 download URL.",
        cause: err,
      });
    }
  }

  async headObject(objectKey: string): Promise<StoredObjectMetadata | null> {
    const client = this.requireClient();
    try {
      const out = await client.send(
        new HeadObjectCommand({
          Bucket: this.bucketName,
          Key: objectKey,
          ChecksumMode: "ENABLED",
        }),
      );
      return {
        etag: out.ETag ?? null,
        contentLength: typeof out.ContentLength === "number" ? out.ContentLength : null,
        contentType: out.ContentType ?? null,
        checksumSha256: out.ChecksumSHA256 ?? null,
        lastModified: out.LastModified ? out.LastModified.toISOString() : null,
      };
    } catch (err) {
      if (isNotFoundError(err)) {
        return null;
      }
      throw new StorageError({
        code: "STORAGE_UPSTREAM_ERROR",
        message: "Failed to inspect R2 object metadata.",
        cause: err,
      });
    }
  }

  async deleteObject(objectKey: string): Promise<void> {
    const client = this.requireClient();
    try {
      await client.send(
        new DeleteObjectCommand({
          Bucket: this.bucketName,
          Key: objectKey,
        }),
      );
    } catch (err) {
      if (isNotFoundError(err)) {
        return;
      }
      throw new StorageError({
        code: "STORAGE_UPSTREAM_ERROR",
        message: "Failed to delete R2 object.",
        cause: err,
      });
    }
  }

  private requireClient(): S3Client {
    if (!this.configured || !this.s3Client) {
      throw new StorageError({
        code: "STORAGE_NOT_CONFIGURED",
        message: "Cloudflare R2 object storage is not configured on the backend.",
      });
    }
    return this.s3Client;
  }
}

export function createR2ClientFromConfig(config: BackendConfig): R2ObjectStorageClient {
  return new R2ObjectStorageClient({
    accountId: config.r2AccountId,
    accessKeyId: config.r2AccessKeyId,
    secretAccessKey: config.r2SecretAccessKey,
    bucketName: config.r2BucketName,
    endpoint: config.r2Endpoint,
    uploadPresignTtlSeconds: config.r2UploadPresignTtlSeconds,
    downloadPresignTtlSeconds: config.r2DownloadPresignTtlSeconds,
    maxFileSizeBytes: config.r2MaxFileSizeBytes,
    allowedMimeTypes: config.r2AllowedMimeTypes,
  });
}
