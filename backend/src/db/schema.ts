import { integer, pgEnum, pgTable, text, timestamp, uuid } from "drizzle-orm/pg-core";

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

export const conversations = pgTable("conversations", {
  id: uuid("id").defaultRandom().primaryKey(),
  ownerId: text("owner_id").notNull(),
  title: text("title").notNull(),
  createdAt: timestamp("created_at", { withTimezone: true }).defaultNow().notNull(),
  updatedAt: timestamp("updated_at", { withTimezone: true }).defaultNow().notNull(),
});

export const messages = pgTable("messages", {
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
});

export const providerAttempts = pgTable("provider_attempts", {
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
});

export type ConversationRow = typeof conversations.$inferSelect;
export type MessageRow = typeof messages.$inferSelect;
export type ProviderAttemptRow = typeof providerAttempts.$inferSelect;
