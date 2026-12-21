import { randomUUID } from "node:crypto";
import { and, asc, desc, eq, inArray, isNotNull, lte, ne } from "drizzle-orm";
import type { AriDatabase } from "../db/client.js";
import { fileObjects, type FileObjectRow } from "../db/schema.js";

export type FileUploadStatus = "pending" | "ready" | "failed" | "deleted" | "pending_delete";

export interface FileObjectRecord {
  id: string;
  ownerId: string;
  conversationId: string | null;
  messageId: string | null;
  objectKey: string;
  originalFilename: string;
  mimeType: string;
  sizeBytes: number;
  sha256Base64: string | null;
  etag: string | null;
  status: FileUploadStatus;
  uploadExpiresAt: string;
  uploadedAt: string | null;
  deletedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CreatePendingFileInput {
  id?: string;
  ownerId: string;
  conversationId?: string | null;
  messageId?: string | null;
  objectKey: string;
  originalFilename: string;
  mimeType: string;
  sizeBytes: number;
  sha256Base64?: string | null;
  uploadExpiresAt: Date;
}

export interface FileMetadataStore {
  createPendingFile(input: CreatePendingFileInput): Promise<FileObjectRecord>;
  getFile(ownerId: string, fileId: string): Promise<FileObjectRecord | null>;
  listFiles(
    ownerId: string,
    options?: { conversationId?: string | null; limit?: number },
  ): Promise<FileObjectRecord[]>;
  listConversationFiles(ownerId: string, conversationId: string): Promise<FileObjectRecord[]>;
  listAttachedFiles(ownerId: string): Promise<FileObjectRecord[]>;
  listExpiredPendingFiles(cutoff: Date, limit?: number): Promise<FileObjectRecord[]>;
  transitionPendingToReady(params: {
    ownerId: string;
    fileId: string;
    etag: string | null;
    uploadedAt: Date;
  }): Promise<FileObjectRecord | null>;
  markFailed(ownerId: string, fileId: string, now?: Date): Promise<FileObjectRecord | null>;
  transitionToPendingDelete(
    ownerId: string,
    fileId: string,
    now?: Date,
  ): Promise<FileObjectRecord | null>;
  markDeleted(ownerId: string, fileId: string, deletedAt: Date): Promise<FileObjectRecord | null>;
}

function toRecord(row: FileObjectRow): FileObjectRecord {
  return {
    id: row.id,
    ownerId: row.ownerId,
    conversationId: row.conversationId,
    messageId: row.messageId,
    objectKey: row.objectKey,
    originalFilename: row.originalFilename,
    mimeType: row.mimeType,
    sizeBytes: row.sizeBytes,
    sha256Base64: row.sha256Base64,
    etag: row.etag,
    status: row.status,
    uploadExpiresAt: row.uploadExpiresAt.toISOString(),
    uploadedAt: row.uploadedAt ? row.uploadedAt.toISOString() : null,
    deletedAt: row.deletedAt ? row.deletedAt.toISOString() : null,
    createdAt: row.createdAt.toISOString(),
    updatedAt: row.updatedAt.toISOString(),
  };
}

export class DrizzleFileMetadataStore implements FileMetadataStore {
  constructor(private readonly db: AriDatabase) {}

  async createPendingFile(input: CreatePendingFileInput): Promise<FileObjectRecord> {
    const [row] = await this.db
      .insert(fileObjects)
      .values({
        ...(input.id ? { id: input.id } : {}),
        ownerId: input.ownerId,
        conversationId: input.conversationId ?? null,
        messageId: input.messageId ?? null,
        objectKey: input.objectKey,
        originalFilename: input.originalFilename,
        mimeType: input.mimeType,
        sizeBytes: input.sizeBytes,
        sha256Base64: input.sha256Base64 ?? null,
        status: "pending",
        uploadExpiresAt: input.uploadExpiresAt,
      })
      .returning();

    return toRecord(row);
  }

  async getFile(ownerId: string, fileId: string): Promise<FileObjectRecord | null> {
    const [row] = await this.db
      .select()
      .from(fileObjects)
      .where(and(eq(fileObjects.id, fileId), eq(fileObjects.ownerId, ownerId)))
      .limit(1);

    return row ? toRecord(row) : null;
  }

  async listFiles(
    ownerId: string,
    options: { conversationId?: string | null; limit?: number } = {},
  ): Promise<FileObjectRecord[]> {
    const limit = Math.min(Math.max(options.limit ?? 50, 1), 100);
    const conditions = [eq(fileObjects.ownerId, ownerId), eq(fileObjects.status, "ready")];
    if (options.conversationId) {
      conditions.push(eq(fileObjects.conversationId, options.conversationId));
    }

    const rows = await this.db
      .select()
      .from(fileObjects)
      .where(and(...conditions))
      .orderBy(desc(fileObjects.createdAt))
      .limit(limit);

    return rows.map(toRecord);
  }

  async listConversationFiles(ownerId: string, conversationId: string): Promise<FileObjectRecord[]> {
    const rows = await this.db
      .select()
      .from(fileObjects)
      .where(
        and(
          eq(fileObjects.ownerId, ownerId),
          eq(fileObjects.conversationId, conversationId),
          ne(fileObjects.status, "deleted"),
        ),
      );
    return rows.map(toRecord);
  }

  async listAttachedFiles(ownerId: string): Promise<FileObjectRecord[]> {
    const rows = await this.db
      .select()
      .from(fileObjects)
      .where(
        and(
          eq(fileObjects.ownerId, ownerId),
          isNotNull(fileObjects.conversationId),
          ne(fileObjects.status, "deleted"),
        ),
      );
    return rows.map(toRecord);
  }

  async listExpiredPendingFiles(cutoff: Date, limit = 50): Promise<FileObjectRecord[]> {
    const safeLimit = Math.min(Math.max(limit, 1), 200);
    const rows = await this.db
      .select()
      .from(fileObjects)
      .where(and(eq(fileObjects.status, "pending"), lte(fileObjects.uploadExpiresAt, cutoff)))
      .orderBy(asc(fileObjects.uploadExpiresAt))
      .limit(safeLimit);

    return rows.map(toRecord);
  }

  async transitionPendingToReady(params: {
    ownerId: string;
    fileId: string;
    etag: string | null;
    uploadedAt: Date;
  }): Promise<FileObjectRecord | null> {
    const [row] = await this.db
      .update(fileObjects)
      .set({
        status: "ready",
        etag: params.etag,
        uploadedAt: params.uploadedAt,
        updatedAt: params.uploadedAt,
      })
      .where(
        and(
          eq(fileObjects.id, params.fileId),
          eq(fileObjects.ownerId, params.ownerId),
          eq(fileObjects.status, "pending"),
        ),
      )
      .returning();

    return row ? toRecord(row) : null;
  }

  async markFailed(ownerId: string, fileId: string, now = new Date()): Promise<FileObjectRecord | null> {
    const [row] = await this.db
      .update(fileObjects)
      .set({
        status: "failed",
        updatedAt: now,
      })
      .where(
        and(
          eq(fileObjects.id, fileId),
          eq(fileObjects.ownerId, ownerId),
          eq(fileObjects.status, "pending"),
        ),
      )
      .returning();

    return row ? toRecord(row) : null;
  }

  async transitionToPendingDelete(
    ownerId: string,
    fileId: string,
    now = new Date(),
  ): Promise<FileObjectRecord | null> {
    const [row] = await this.db
      .update(fileObjects)
      .set({
        status: "pending_delete",
        updatedAt: now,
      })
      .where(
        and(
          eq(fileObjects.id, fileId),
          eq(fileObjects.ownerId, ownerId),
          inArray(fileObjects.status, ["pending", "ready", "failed", "pending_delete"]),
        ),
      )
      .returning();

    return row ? toRecord(row) : null;
  }

  async markDeleted(
    ownerId: string,
    fileId: string,
    deletedAt: Date,
  ): Promise<FileObjectRecord | null> {
    const [row] = await this.db
      .update(fileObjects)
      .set({
        status: "deleted",
        deletedAt,
        updatedAt: deletedAt,
      })
      .where(
        and(
          eq(fileObjects.id, fileId),
          eq(fileObjects.ownerId, ownerId),
          eq(fileObjects.status, "pending_delete"),
        ),
      )
      .returning();

    return row ? toRecord(row) : null;
  }
}

/**
 * In-memory metadata store strictly for local development and automated tests.
 */
export class InMemoryFileMetadataStore implements FileMetadataStore {
  private readonly files = new Map<string, FileObjectRecord>();

  constructor(private readonly now: () => number = Date.now) {}

  async createPendingFile(input: CreatePendingFileInput): Promise<FileObjectRecord> {
    const timestamp = new Date(this.now()).toISOString();
    const record: FileObjectRecord = {
      id: input.id ?? randomUUID(),
      ownerId: input.ownerId,
      conversationId: input.conversationId ?? null,
      messageId: input.messageId ?? null,
      objectKey: input.objectKey,
      originalFilename: input.originalFilename,
      mimeType: input.mimeType,
      sizeBytes: input.sizeBytes,
      sha256Base64: input.sha256Base64 ?? null,
      etag: null,
      status: "pending",
      uploadExpiresAt: input.uploadExpiresAt.toISOString(),
      uploadedAt: null,
      deletedAt: null,
      createdAt: timestamp,
      updatedAt: timestamp,
    };
    this.files.set(record.id, record);
    return { ...record };
  }

  async getFile(ownerId: string, fileId: string): Promise<FileObjectRecord | null> {
    const found = this.files.get(fileId);
    if (!found || found.ownerId !== ownerId) return null;
    return { ...found };
  }

  async listFiles(
    ownerId: string,
    options: { conversationId?: string | null; limit?: number } = {},
  ): Promise<FileObjectRecord[]> {
    const limit = Math.min(Math.max(options.limit ?? 50, 1), 100);
    return Array.from(this.files.values())
      .filter(
        (item) =>
          item.ownerId === ownerId &&
          item.status === "ready" &&
          (!options.conversationId || item.conversationId === options.conversationId),
      )
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .slice(0, limit)
      .map((item) => ({ ...item }));
  }

  async listConversationFiles(ownerId: string, conversationId: string): Promise<FileObjectRecord[]> {
    return Array.from(this.files.values())
      .filter(
        (item) =>
          item.ownerId === ownerId &&
          item.conversationId === conversationId &&
          item.status !== "deleted",
      )
      .map((item) => ({ ...item }));
  }

  async listAttachedFiles(ownerId: string): Promise<FileObjectRecord[]> {
    return Array.from(this.files.values())
      .filter(
        (item) =>
          item.ownerId === ownerId && item.conversationId !== null && item.status !== "deleted",
      )
      .map((item) => ({ ...item }));
  }

  async listExpiredPendingFiles(cutoff: Date, limit = 50): Promise<FileObjectRecord[]> {
    const safeLimit = Math.min(Math.max(limit, 1), 200);
    const cutoffIso = cutoff.toISOString();
    return Array.from(this.files.values())
      .filter((item) => item.status === "pending" && item.uploadExpiresAt <= cutoffIso)
      .sort((a, b) => a.uploadExpiresAt.localeCompare(b.uploadExpiresAt))
      .slice(0, safeLimit)
      .map((item) => ({ ...item }));
  }

  async transitionPendingToReady(params: {
    ownerId: string;
    fileId: string;
    etag: string | null;
    uploadedAt: Date;
  }): Promise<FileObjectRecord | null> {
    const found = this.files.get(params.fileId);
    if (!found || found.ownerId !== params.ownerId || found.status !== "pending") {
      return null;
    }
    const iso = params.uploadedAt.toISOString();
    const updated: FileObjectRecord = {
      ...found,
      status: "ready",
      etag: params.etag,
      uploadedAt: iso,
      updatedAt: iso,
    };
    this.files.set(found.id, updated);
    return { ...updated };
  }

  async markFailed(ownerId: string, fileId: string, now = new Date()): Promise<FileObjectRecord | null> {
    const found = this.files.get(fileId);
    if (!found || found.ownerId !== ownerId || found.status !== "pending") {
      return null;
    }
    const updated: FileObjectRecord = {
      ...found,
      status: "failed",
      updatedAt: now.toISOString(),
    };
    this.files.set(found.id, updated);
    return { ...updated };
  }

  async transitionToPendingDelete(
    ownerId: string,
    fileId: string,
    now = new Date(),
  ): Promise<FileObjectRecord | null> {
    const found = this.files.get(fileId);
    if (!found || found.ownerId !== ownerId || found.status === "deleted") {
      return null;
    }
    const updated: FileObjectRecord = {
      ...found,
      status: "pending_delete",
      updatedAt: now.toISOString(),
    };
    this.files.set(found.id, updated);
    return { ...updated };
  }

  async markDeleted(
    ownerId: string,
    fileId: string,
    deletedAt: Date,
  ): Promise<FileObjectRecord | null> {
    const found = this.files.get(fileId);
    if (!found || found.ownerId !== ownerId || found.status !== "pending_delete") {
      return null;
    }
    const iso = deletedAt.toISOString();
    const updated: FileObjectRecord = {
      ...found,
      status: "deleted",
      deletedAt: iso,
      updatedAt: iso,
    };
    this.files.set(found.id, updated);
    return { ...updated };
  }
}
