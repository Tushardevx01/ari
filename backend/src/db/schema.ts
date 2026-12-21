import { index, integer, pgEnum, pgTable, text, timestamp, uuid } from "drizzle-orm/pg-core";

export const messageRoleEnum = pgEnum("message_role", ["user", "assistant", "system"]);
export const messageStatusEnum = pgEnum("message_status", ["completed", "failed"]);
export const providerEnum = pgEnum("ai_provider", ["gemini", "groq"]);
export const attemptOutcomeEnum = pgEnum("attempt_outcome", [
  "ok",
  "rate_limited",
  "timeout",
  "auth",
  "upstream_unavailable",
  "network",
  "cancelled",
  "error",
]);
export const fileUploadStatusEnum = pgEnum("file_upload_status", [
  "pending",
  "ready",
  "failed",
  "deleted",
  "pending_delete",
]);

export const conversations = pgTable(
  "conversations",
  {
    id: uuid("id").defaultRandom().primaryKey(),
    ownerId: text("owner_id").notNull(),
    title: text("title").notNull(),
    createdAt: timestamp("created_at", { withTimezone: true }).defaultNow().notNull(),
    updatedAt: timestamp("updated_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("conversations_owner_updated_idx").on(table.ownerId, table.updatedAt),
  ],
);

export const messages = pgTable(
  "messages",
  {
    id: uuid("id").defaultRandom().primaryKey(),
    conversationId: uuid("conversation_id")
      .notNull()
      .references(() => conversations.id, { onDelete: "cascade" }),
    role: messageRoleEnum("role").notNull(),
    content: text("content").notNull(),
    provider: providerEnum("provider"),
    model: text("model"),
    status: messageStatusEnum("status").notNull().default("completed"),
    errorCode: text("error_code"),
    latencyMs: integer("latency_ms"),
    createdAt: timestamp("created_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("messages_conversation_created_idx").on(table.conversationId, table.createdAt),
  ],
);

export const providerAttempts = pgTable(
  "provider_attempts",
  {
    id: uuid("id").defaultRandom().primaryKey(),
    conversationId: uuid("conversation_id")
      .notNull()
      .references(() => conversations.id, { onDelete: "cascade" }),
    messageId: uuid("message_id").references(() => messages.id, { onDelete: "set null" }),
    provider: providerEnum("provider").notNull(),
    model: text("model").notNull(),
    attemptOrder: integer("attempt_order").notNull(),
    outcome: attemptOutcomeEnum("outcome").notNull(),
    statusCode: integer("status_code"),
    latencyMs: integer("latency_ms").notNull(),
    createdAt: timestamp("created_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("provider_attempts_conversation_idx").on(table.conversationId),
    index("provider_attempts_message_idx").on(table.messageId),
  ],
);

export const fileObjects = pgTable(
  "file_objects",
  {
    id: uuid("id").defaultRandom().primaryKey(),
    ownerId: text("owner_id").notNull(),
    conversationId: uuid("conversation_id").references(() => conversations.id, {
      onDelete: "set null",
    }),
    messageId: uuid("message_id").references(() => messages.id, {
      onDelete: "set null",
    }),
    objectKey: text("object_key").notNull().unique(),
    originalFilename: text("original_filename").notNull(),
    mimeType: text("mime_type").notNull(),
    sizeBytes: integer("size_bytes").notNull(),
    sha256Base64: text("sha256_base64"),
    etag: text("etag"),
    status: fileUploadStatusEnum("status").notNull().default("pending"),
    uploadExpiresAt: timestamp("upload_expires_at", { withTimezone: true }).notNull(),
    uploadedAt: timestamp("uploaded_at", { withTimezone: true }),
    deletedAt: timestamp("deleted_at", { withTimezone: true }),
    createdAt: timestamp("created_at", { withTimezone: true }).defaultNow().notNull(),
    updatedAt: timestamp("updated_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("file_objects_owner_created_idx").on(table.ownerId, table.createdAt),
    index("file_objects_owner_status_created_idx").on(
      table.ownerId,
      table.status,
      table.createdAt,
    ),
    index("file_objects_conversation_idx").on(table.conversationId),
    index("file_objects_message_idx").on(table.messageId),
    index("file_objects_status_expires_idx").on(table.status, table.uploadExpiresAt),
  ],
);

export const revokedSessions = pgTable(
  "revoked_sessions",
  {
    sid: text("sid").primaryKey(),
    expiresAt: timestamp("expires_at", { withTimezone: true }).notNull(),
    revokedAt: timestamp("revoked_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("revoked_sessions_expires_idx").on(table.expiresAt),
  ],
);

export const rateLimitCounters = pgTable(
  "rate_limit_counters",
  {
    bucketKey: text("bucket_key").primaryKey(),
    windowStart: timestamp("window_start", { withTimezone: true }).notNull(),
    requestCount: integer("request_count").notNull().default(1),
    updatedAt: timestamp("updated_at", { withTimezone: true }).defaultNow().notNull(),
  },
  (table) => [
    index("rate_limit_counters_updated_idx").on(table.updatedAt),
  ],
);

export type ConversationRow = typeof conversations.$inferSelect;
export type MessageRow = typeof messages.$inferSelect;
export type ProviderAttemptRow = typeof providerAttempts.$inferSelect;
export type FileObjectRow = typeof fileObjects.$inferSelect;
export type RevokedSessionRow = typeof revokedSessions.$inferSelect;
export type RateLimitCounterRow = typeof rateLimitCounters.$inferSelect;
