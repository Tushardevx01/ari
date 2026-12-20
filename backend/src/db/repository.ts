import { randomUUID } from "node:crypto";
import { and, asc, desc, eq } from "drizzle-orm";
import type { AriDatabase } from "./client.js";
import { conversations, messages, providerAttempts } from "./schema.js";

export type StoredRole = "user" | "assistant" | "system";
export type StoredProvider = "gemini" | "groq";
export type StoredMessageStatus = "completed" | "failed";
export type StoredAttemptOutcome =
  | "ok"
  | "rate_limited"
  | "timeout"
  | "auth"
  | "upstream_unavailable"
  | "network"
  | "cancelled"
  | "error";

export interface ConversationRecord {
  id: string;
  ownerId: string;
  title: string;
  createdAt: string;
  updatedAt: string;
}

export interface ConversationSummary extends ConversationRecord {
  messageCount: number;
  lastMessagePreview: string | null;
}

export interface MessageRecord {
  id: string;
  conversationId: string;
  role: StoredRole;
  content: string;
  provider: StoredProvider | null;
  model: string | null;
  status: StoredMessageStatus;
  errorCode: string | null;
  latencyMs: number | null;
  createdAt: string;
}

export interface NewMessageInput {
  id?: string;
  conversationId: string;
  role: StoredRole;
  content: string;
  provider?: StoredProvider | null;
  model?: string | null;
  status?: StoredMessageStatus;
  errorCode?: string | null;
  latencyMs?: number | null;
}

export interface NewAttemptInput {
  conversationId: string;
  messageId?: string | null;
  provider: StoredProvider;
  model: string;
  attemptOrder: number;
  outcome: StoredAttemptOutcome;
  statusCode?: number | null;
  latencyMs: number;
}

export interface ConversationStore {
  createConversation(ownerId: string, title: string, id?: string): Promise<ConversationRecord>;
  getConversation(ownerId: string, conversationId: string): Promise<ConversationRecord | null>;
  listConversations(ownerId: string, limit?: number): Promise<ConversationSummary[]>;
  deleteConversation(ownerId: string, conversationId: string): Promise<boolean>;
  deleteAllConversations(ownerId: string): Promise<number>;
  getMessages(ownerId: string, conversationId: string): Promise<MessageRecord[]>;
  getRecentContextMessages(
    ownerId: string,
    conversationId: string,
    limit: number,
  ): Promise<MessageRecord[]>;
  appendMessage(ownerId: string, input: NewMessageInput): Promise<MessageRecord>;
  recordAttempt(input: NewAttemptInput): Promise<void>;
}

export function deriveConversationTitle(firstUserPrompt: string): string {
  const compact = firstUserPrompt.replace(/\s+/g, " ").trim();
  if (!compact) return "New conversation";
  return compact.length <= 56 ? compact : `${compact.slice(0, 53)}...`;
}

export class DrizzleConversationStore implements ConversationStore {
  constructor(private readonly db: AriDatabase) {}

  async createConversation(ownerId: string, title: string, id?: string): Promise<ConversationRecord> {
    const [row] = await this.db
      .insert(conversations)
      .values({
        ...(id ? { id } : {}),
        ownerId,
        title: deriveConversationTitle(title),
      })
      .returning();

    return {
      id: row.id,
      ownerId: row.ownerId,
      title: row.title,
      createdAt: row.createdAt.toISOString(),
      updatedAt: row.updatedAt.toISOString(),
    };
  }

  async getConversation(ownerId: string, conversationId: string): Promise<ConversationRecord | null> {
    const [row] = await this.db
      .select()
      .from(conversations)
      .where(and(eq(conversations.id, conversationId), eq(conversations.ownerId, ownerId)))
      .limit(1);

    if (!row) return null;
    return {
      id: row.id,
      ownerId: row.ownerId,
      title: row.title,
      createdAt: row.createdAt.toISOString(),
      updatedAt: row.updatedAt.toISOString(),
    };
  }

  async listConversations(ownerId: string, limit = 50): Promise<ConversationSummary[]> {
    const rows = await this.db
      .select()
      .from(conversations)
      .where(eq(conversations.ownerId, ownerId))
      .orderBy(desc(conversations.updatedAt))
      .limit(limit);

    const summaries: ConversationSummary[] = [];
    for (const row of rows) {
      const convMessages = await this.db
        .select({
          content: messages.content,
          role: messages.role,
          createdAt: messages.createdAt,
        })
        .from(messages)
        .where(eq(messages.conversationId, row.id))
        .orderBy(desc(messages.createdAt));

      const latest = convMessages[0]?.content ?? null;
      const preview = latest
        ? latest.replace(/\s+/g, " ").trim().slice(0, 96)
        : null;

      summaries.push({
        id: row.id,
        ownerId: row.ownerId,
        title: row.title,
        createdAt: row.createdAt.toISOString(),
        updatedAt: row.updatedAt.toISOString(),
        messageCount: convMessages.length,
        lastMessagePreview: preview,
      });
    }

    return summaries;
  }

  async deleteConversation(ownerId: string, conversationId: string): Promise<boolean> {
    const deleted = await this.db
      .delete(conversations)
      .where(and(eq(conversations.id, conversationId), eq(conversations.ownerId, ownerId)))
      .returning({ id: conversations.id });
    return deleted.length > 0;
  }

  async deleteAllConversations(ownerId: string): Promise<number> {
    const deleted = await this.db
      .delete(conversations)
      .where(eq(conversations.ownerId, ownerId))
      .returning({ id: conversations.id });
    return deleted.length;
  }

  async getMessages(ownerId: string, conversationId: string): Promise<MessageRecord[]> {
    const conv = await this.getConversation(ownerId, conversationId);
    if (!conv) return [];

    const rows = await this.db
      .select()
      .from(messages)
      .where(eq(messages.conversationId, conversationId))
      .orderBy(asc(messages.createdAt));

    return rows.map((row) => ({
      id: row.id,
      conversationId: row.conversationId,
      role: row.role,
      content: row.content,
      provider: row.provider,
      model: row.model,
      status: row.status,
      errorCode: row.errorCode,
      latencyMs: row.latencyMs,
      createdAt: row.createdAt.toISOString(),
    }));
  }

  async getRecentContextMessages(
    ownerId: string,
    conversationId: string,
    limit: number,
  ): Promise<MessageRecord[]> {
    const conv = await this.getConversation(ownerId, conversationId);
    if (!conv) return [];

    const rows = await this.db
      .select()
      .from(messages)
      .where(
        and(eq(messages.conversationId, conversationId), eq(messages.status, "completed")),
      )
      .orderBy(desc(messages.createdAt))
      .limit(limit);

    return rows.reverse().map((row) => ({
      id: row.id,
      conversationId: row.conversationId,
      role: row.role,
      content: row.content,
      provider: row.provider,
      model: row.model,
      status: row.status,
      errorCode: row.errorCode,
      latencyMs: row.latencyMs,
      createdAt: row.createdAt.toISOString(),
    }));
  }

  async appendMessage(ownerId: string, input: NewMessageInput): Promise<MessageRecord> {
    const conv = await this.getConversation(ownerId, input.conversationId);
    if (!conv) {
      throw new Error("Conversation not found for owner.");
    }

    const [row] = await this.db
      .insert(messages)
      .values({
        ...(input.id ? { id: input.id } : {}),
        conversationId: input.conversationId,
        role: input.role,
        content: input.content,
        provider: input.provider ?? null,
        model: input.model ?? null,
        status: input.status ?? "completed",
        errorCode: input.errorCode ?? null,
        latencyMs: input.latencyMs ?? null,
      })
      .returning();

    await this.db
      .update(conversations)
      .set({ updatedAt: new Date() })
      .where(eq(conversations.id, input.conversationId));

    return {
      id: row.id,
      conversationId: row.conversationId,
      role: row.role,
      content: row.content,
      provider: row.provider,
      model: row.model,
      status: row.status,
      errorCode: row.errorCode,
      latencyMs: row.latencyMs,
      createdAt: row.createdAt.toISOString(),
    };
  }

  async recordAttempt(input: NewAttemptInput): Promise<void> {
    await this.db.insert(providerAttempts).values({
      conversationId: input.conversationId,
      messageId: input.messageId ?? null,
      provider: input.provider,
      model: input.model,
      attemptOrder: input.attemptOrder,
      outcome: input.outcome,
      statusCode: input.statusCode ?? null,
      latencyMs: input.latencyMs,
    });
  }
}

/**
 * In-memory store strictly for automated tests and local credential-free development.
 */
export class InMemoryConversationStore implements ConversationStore {
  private readonly conversations = new Map<string, ConversationRecord>();
  private readonly messages = new Map<string, MessageRecord[]>();
  readonly attempts: NewAttemptInput[] = [];

  async createConversation(ownerId: string, title: string, id?: string): Promise<ConversationRecord> {
    const now = new Date().toISOString();
    const record: ConversationRecord = {
      id: id ?? randomUUID(),
      ownerId,
      title: deriveConversationTitle(title),
      createdAt: now,
      updatedAt: now,
    };
    this.conversations.set(record.id, record);
    this.messages.set(record.id, []);
    return record;
  }

  async getConversation(ownerId: string, conversationId: string): Promise<ConversationRecord | null> {
    const found = this.conversations.get(conversationId);
    if (!found || found.ownerId !== ownerId) return null;
    return found;
  }

  async listConversations(ownerId: string, limit = 50): Promise<ConversationSummary[]> {
    return Array.from(this.conversations.values())
      .filter((c) => c.ownerId === ownerId)
      .sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))
      .slice(0, limit)
      .map((c) => {
        const list = this.messages.get(c.id) ?? [];
        const latest = list[list.length - 1]?.content ?? null;
        return {
          ...c,
          messageCount: list.length,
          lastMessagePreview: latest ? latest.replace(/\s+/g, " ").trim().slice(0, 96) : null,
        };
      });
  }

  async deleteConversation(ownerId: string, conversationId: string): Promise<boolean> {
    const found = this.conversations.get(conversationId);
    if (!found || found.ownerId !== ownerId) return false;
    this.conversations.delete(conversationId);
    this.messages.delete(conversationId);
    return true;
  }

  async deleteAllConversations(ownerId: string): Promise<number> {
    let count = 0;
    for (const [id, conv] of this.conversations.entries()) {
      if (conv.ownerId === ownerId) {
        this.conversations.delete(id);
        this.messages.delete(id);
        count++;
      }
    }
    return count;
  }

  async getMessages(ownerId: string, conversationId: string): Promise<MessageRecord[]> {
    const conv = await this.getConversation(ownerId, conversationId);
    if (!conv) return [];
    return [...(this.messages.get(conversationId) ?? [])];
  }

  async getRecentContextMessages(
    ownerId: string,
    conversationId: string,
    limit: number,
  ): Promise<MessageRecord[]> {
    const all = await this.getMessages(ownerId, conversationId);
    return all.filter((m) => m.status === "completed").slice(-limit);
  }

  async appendMessage(ownerId: string, input: NewMessageInput): Promise<MessageRecord> {
    const conv = await this.getConversation(ownerId, input.conversationId);
    if (!conv) {
      throw new Error("Conversation not found for owner.");
    }
    const now = new Date().toISOString();
    const record: MessageRecord = {
      id: input.id ?? randomUUID(),
      conversationId: input.conversationId,
      role: input.role,
      content: input.content,
      provider: input.provider ?? null,
      model: input.model ?? null,
      status: input.status ?? "completed",
      errorCode: input.errorCode ?? null,
      latencyMs: input.latencyMs ?? null,
      createdAt: now,
    };
    const list = this.messages.get(input.conversationId) ?? [];
    list.push(record);
    this.messages.set(input.conversationId, list);
    this.conversations.set(conv.id, { ...conv, updatedAt: now });
    return record;
  }

  async recordAttempt(input: NewAttemptInput): Promise<void> {
    this.attempts.push(input);
  }
}
