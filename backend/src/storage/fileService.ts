import { randomUUID } from "node:crypto";
import type { BackendConfig } from "../config/env.js";
import type { ConversationStore } from "../db/repository.js";
import type { Logger } from "../lib/logger.js";
import type { FileMetadataStore, FileObjectRecord, FileUploadStatus } from "./fileRepository.js";
import {
  buildOwnerObjectKey,
  normalizeAndValidateMimeType,
  sanitizeFilename,
  StorageError,
  validateFileSize,
  validateSha256Base64,
  type ObjectStorageClient,
} from "./types.js";

export type FileServiceErrorCode =
  | "FILE_NOT_FOUND"
  | "CONVERSATION_NOT_FOUND"
  | "FILE_NOT_READY"
  | "FILE_DELETED"
  | "UPLOAD_FAILED"
  | "UPLOAD_EXPIRED"
  | "UPLOAD_NOT_FOUND"
  | "UPLOAD_VERIFICATION_FAILED"
  | "FILE_STATE_CONFLICT";

export class FileServiceError extends Error {
  readonly code: FileServiceErrorCode;
  readonly statusCode: number;

  constructor(code: FileServiceErrorCode, statusCode: number, message: string) {
    super(message);
    this.name = "FileServiceError";
    this.code = code;
    this.statusCode = statusCode;
  }
}

export interface PublicFileDto {
  id: string;
  conversationId: string | null;
  messageId: string | null;
  filename: string;
  mimeType: string;
  sizeBytes: number;
  etag: string | null;
  status: FileUploadStatus;
  uploadedAt: string | null;
  createdAt: string;
}

export interface PresignUploadResponseDto {
  file: PublicFileDto;
  upload: {
    url: string;
    method: "PUT";
    expiresAt: string;
    expiresInSeconds: number;
    requiredHeaders: Record<string, string>;
  };
}

export interface PresignDownloadResponseDto {
  fileId: string;
  filename: string;
  mimeType: string;
  sizeBytes: number;
  downloadUrl: string;
  expiresAt: string;
  expiresInSeconds: number;
}

export function toPublicFileDto(record: FileObjectRecord): PublicFileDto {
  return {
    id: record.id,
    conversationId: record.conversationId,
    messageId: record.messageId,
    filename: record.originalFilename,
    mimeType: record.mimeType,
    sizeBytes: record.sizeBytes,
    etag: record.etag,
    status: record.status,
    uploadedAt: record.uploadedAt,
    createdAt: record.createdAt,
  };
}

export class FileStorageService {
  constructor(
    private readonly config: BackendConfig,
    private readonly storage: ObjectStorageClient,
    private readonly now: () => number = Date.now,
  ) {}

  private requireStorage(): void {
    if (!this.storage.isConfigured()) {
      throw new StorageError({
        code: "STORAGE_NOT_CONFIGURED",
        message: "Cloudflare R2 file storage is not configured on the backend.",
      });
    }
  }

  async presignUpload(params: {
    ownerId: string;
    filename: string;
    mimeType: string;
    sizeBytes: number;
    sha256Base64?: string;
    conversationId?: string | null;
    fileStore: FileMetadataStore;
    conversationStore: ConversationStore;
  }): Promise<PresignUploadResponseDto> {
    this.requireStorage();

    const sanitizedFilename = sanitizeFilename(params.filename);
    const mimeType = normalizeAndValidateMimeType(params.mimeType, this.config.r2AllowedMimeTypes);
    const sizeBytes = validateFileSize(params.sizeBytes, this.config.r2MaxFileSizeBytes);
    const sha256Base64 = validateSha256Base64(params.sha256Base64);

    if (params.conversationId) {
      const conversation = await params.conversationStore.getConversation(
        params.ownerId,
        params.conversationId,
      );
      if (!conversation) {
        throw new FileServiceError("CONVERSATION_NOT_FOUND", 404, "Conversation not found.");
      }
    }

    const fileId = randomUUID();
    const objectKey = buildOwnerObjectKey(params.ownerId, fileId);
    const uploadExpiresAt = new Date(
      this.now() + this.config.r2UploadPresignTtlSeconds * 1_000,
    );

    const record = await params.fileStore.createPendingFile({
      id: fileId,
      ownerId: params.ownerId,
      conversationId: params.conversationId ?? null,
      objectKey,
      originalFilename: sanitizedFilename,
      mimeType,
      sizeBytes,
      sha256Base64: sha256Base64 ?? null,
      uploadExpiresAt,
    });

    try {
      const presigned = await this.storage.createPresignedUpload({
        ownerId: params.ownerId,
        filename: sanitizedFilename,
        mimeType,
        sizeBytes,
        sha256Base64,
        ttlSeconds: this.config.r2UploadPresignTtlSeconds,
        objectUuid: fileId,
      });

      return {
        file: toPublicFileDto(record),
        upload: {
          url: presigned.uploadUrl,
          method: presigned.method,
          expiresAt: presigned.expiresAt,
          expiresInSeconds: presigned.expiresInSeconds,
          requiredHeaders: presigned.requiredHeaders,
        },
      };
    } catch (err) {
      await params.fileStore.markFailed(params.ownerId, fileId, new Date(this.now())).catch(() => {});
      throw err;
    }
  }

  async completeUpload(params: {
    ownerId: string;
    fileId: string;
    fileStore: FileMetadataStore;
  }): Promise<PublicFileDto> {
    this.requireStorage();

    const file = await params.fileStore.getFile(params.ownerId, params.fileId);
    if (!file) {
      throw new FileServiceError("FILE_NOT_FOUND", 404, "File not found.");
    }

    if (file.status === "ready") {
      return toPublicFileDto(file);
    }
    if (file.status === "deleted" || file.status === "pending_delete") {
      throw new FileServiceError("FILE_DELETED", 409, "File has been deleted.");
    }
    if (file.status === "failed") {
      throw new FileServiceError("UPLOAD_FAILED", 409, "Upload has already failed.");
    }

    const currentMs = this.now();
    if (Date.parse(file.uploadExpiresAt) <= currentMs) {
      await this.storage.deleteObject(file.objectKey).catch(() => {});
      await params.fileStore.markFailed(params.ownerId, file.id, new Date(currentMs));
      throw new FileServiceError("UPLOAD_EXPIRED", 410, "Upload URL has expired.");
    }

    const head = await this.storage.headObject(file.objectKey);
    if (!head) {
      throw new FileServiceError(
        "UPLOAD_NOT_FOUND",
        422,
        "Uploaded object was not found in storage.",
      );
    }

    const actualMime = head.contentType?.split(";")[0]?.trim().toLowerCase() ?? null;
    const sizeMismatch = head.contentLength !== file.sizeBytes;
    const mimeMismatch = !actualMime || actualMime !== file.mimeType;
    const checksumMismatch =
      Boolean(file.sha256Base64) &&
      Boolean(head.checksumSha256) &&
      head.checksumSha256 !== file.sha256Base64;

    if (sizeMismatch || mimeMismatch || checksumMismatch) {
      await this.storage.deleteObject(file.objectKey).catch(() => {});
      await params.fileStore.markFailed(params.ownerId, file.id, new Date(currentMs));
      throw new FileServiceError(
        "UPLOAD_VERIFICATION_FAILED",
        422,
        "Uploaded file metadata failed verification.",
      );
    }

    const updated = await params.fileStore.transitionPendingToReady({
      ownerId: params.ownerId,
      fileId: file.id,
      etag: head.etag,
      uploadedAt: new Date(currentMs),
    });

    if (!updated) {
      const reloaded = await params.fileStore.getFile(params.ownerId, file.id);
      if (reloaded?.status === "ready") {
        return toPublicFileDto(reloaded);
      }
      throw new FileServiceError(
        "FILE_STATE_CONFLICT",
        409,
        "File state changed concurrently before completion.",
      );
    }

    return toPublicFileDto(updated);
  }

  async getDownloadUrl(params: {
    ownerId: string;
    fileId: string;
    fileStore: FileMetadataStore;
  }): Promise<PresignDownloadResponseDto> {
    this.requireStorage();

    const file = await params.fileStore.getFile(params.ownerId, params.fileId);
    if (!file) {
      throw new FileServiceError("FILE_NOT_FOUND", 404, "File not found.");
    }
    if (file.status === "deleted" || file.status === "pending_delete") {
      throw new FileServiceError("FILE_DELETED", 410, "File has been deleted.");
    }
    if (file.status !== "ready") {
      throw new FileServiceError("FILE_NOT_READY", 409, "File upload is not complete yet.");
    }

    const presigned = await this.storage.createPresignedDownload({
      objectKey: file.objectKey,
      filename: file.originalFilename,
      mimeType: file.mimeType,
      ttlSeconds: this.config.r2DownloadPresignTtlSeconds,
    });

    return {
      fileId: file.id,
      filename: file.originalFilename,
      mimeType: file.mimeType,
      sizeBytes: file.sizeBytes,
      downloadUrl: presigned.downloadUrl,
      expiresAt: presigned.expiresAt,
      expiresInSeconds: presigned.expiresInSeconds,
    };
  }

  async listFiles(params: {
    ownerId: string;
    conversationId?: string | null;
    fileStore: FileMetadataStore;
  }): Promise<PublicFileDto[]> {
    const rows = await params.fileStore.listFiles(params.ownerId, {
      conversationId: params.conversationId ?? null,
    });
    return rows.map(toPublicFileDto);
  }

  async deleteFile(params: {
    ownerId: string;
    fileId: string;
    fileStore: FileMetadataStore;
  }): Promise<{ deleted: true; id: string; status: "deleted" }> {
    this.requireStorage();

    const file = await params.fileStore.getFile(params.ownerId, params.fileId);
    if (!file) {
      throw new FileServiceError("FILE_NOT_FOUND", 404, "File not found.");
    }
    if (file.status === "deleted") {
      return { deleted: true, id: file.id, status: "deleted" };
    }

    const pendingDelete = await params.fileStore.transitionToPendingDelete(
      params.ownerId,
      file.id,
      new Date(this.now()),
    );
    if (!pendingDelete) {
      const reloaded = await params.fileStore.getFile(params.ownerId, file.id);
      if (reloaded?.status === "deleted") {
        return { deleted: true, id: file.id, status: "deleted" };
      }
      throw new FileServiceError("FILE_NOT_FOUND", 404, "File not found.");
    }

    // Only transition to deleted once R2 deletion succeeds; failures stay pending_delete for safe retry.
    await this.storage.deleteObject(pendingDelete.objectKey);
    await params.fileStore.markDeleted(params.ownerId, pendingDelete.id, new Date(this.now()));
    return { deleted: true, id: pendingDelete.id, status: "deleted" };
  }

  /**
   * Transitions attached files to pending_delete and deletes R2 objects before
   * deleting conversation rows, avoiding orphaned R2 objects.
   */
  async cleanupConversationFiles(params: {
    ownerId: string;
    files: ReadonlyArray<FileObjectRecord>;
    fileStore: FileMetadataStore;
    logger?: Logger;
  }): Promise<void> {
    for (const file of params.files) {
      const pending = await params.fileStore.transitionToPendingDelete(
        params.ownerId,
        file.id,
        new Date(this.now()),
      );
      if (!pending || !this.storage.isConfigured()) continue;

      try {
        await this.storage.deleteObject(pending.objectKey);
        await params.fileStore.markDeleted(params.ownerId, pending.id, new Date(this.now()));
      } catch {
        params.logger?.warn("storage.conversation_cleanup_deferred", {
          fileId: pending.id,
        });
      }
    }
  }
}

export interface PendingCleanupSummary {
  scanned: number;
  cleaned: number;
  deferred: number;
}

/**
 * Bounded, index-backed cleanup for expired pending uploads (suitable for a scheduled Vercel cron).
 * Never touches ready files.
 */
export async function cleanupExpiredPendingUploads(params: {
  fileStore: FileMetadataStore;
  storage: ObjectStorageClient;
  now?: () => number;
  batchSize?: number;
  logger?: Logger;
}): Promise<PendingCleanupSummary> {
  const nowFn = params.now ?? Date.now;
  const cutoff = new Date(nowFn());
  const expired = await params.fileStore.listExpiredPendingFiles(cutoff, params.batchSize ?? 50);

  let cleaned = 0;
  let deferred = 0;

  for (const row of expired) {
    if (row.status !== "pending") continue;
    try {
      if (params.storage.isConfigured()) {
        await params.storage.deleteObject(row.objectKey);
      }
      await params.fileStore.markFailed(row.ownerId, row.id, cutoff);
      cleaned++;
    } catch {
      deferred++;
      params.logger?.warn("storage.pending_cleanup_deferred", { fileId: row.id });
    }
  }

  return {
    scanned: expired.length,
    cleaned,
    deferred,
  };
}
