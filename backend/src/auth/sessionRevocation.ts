import { eq, gt, lte, and } from "drizzle-orm";
import type { AriDatabase } from "../db/client.js";
import { revokedSessions } from "../db/schema.js";
import type { Logger } from "../lib/logger.js";

export interface SessionRevocationTracker {
  revoke(sessionId: string, expiresAtEpochSeconds: number): Promise<void> | void;
  isRevoked(sessionId: string, nowEpochSeconds?: number): Promise<boolean> | boolean;
}

/**
 * In-memory revocation store for local development and isolated unit tests.
 */
export class SessionRevocationStore implements SessionRevocationTracker {
  private readonly revoked = new Map<string, number>();

  revoke(sessionId: string, expiresAtEpochSeconds: number): void {
    this.prune();
    this.revoked.set(sessionId, expiresAtEpochSeconds);
  }

  isRevoked(sessionId: string, nowEpochSeconds: number = Math.floor(Date.now() / 1_000)): boolean {
    const exp = this.revoked.get(sessionId);
    if (exp === undefined) return false;
    if (exp <= nowEpochSeconds) {
      this.revoked.delete(sessionId);
      return false;
    }
    return true;
  }

  private prune(nowEpochSeconds: number = Math.floor(Date.now() / 1_000)): void {
    for (const [sid, exp] of this.revoked.entries()) {
      if (exp <= nowEpochSeconds) {
        this.revoked.delete(sid);
      }
    }
  }
}

function isMissingTableError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const candidate = err as { code?: string; message?: string; cause?: { code?: string } };
  return (
    candidate.code === "42P01" ||
    candidate.cause?.code === "42P01" ||
    Boolean(candidate.message?.includes("revoked_sessions"))
  );
}

/**
 * Shared Neon PostgreSQL session revocation store synchronized across Vercel serverless isolates.
 * Keeps a short-lived local cache to speed up repeat checks while remaining consistent via DB writes.
 */
export class DrizzleSessionRevocationStore implements SessionRevocationTracker {
  private readonly localMirror = new SessionRevocationStore();

  constructor(
    private readonly db: AriDatabase,
    private readonly logger?: Logger,
  ) {}

  async revoke(sessionId: string, expiresAtEpochSeconds: number): Promise<void> {
    this.localMirror.revoke(sessionId, expiresAtEpochSeconds);
    const expiresAt = new Date(expiresAtEpochSeconds * 1_000);
    try {
      await this.db
        .insert(revokedSessions)
        .values({
          sid: sessionId,
          expiresAt,
        })
        .onConflictDoUpdate({
          target: revokedSessions.sid,
          set: { expiresAt },
        });
      // Opportunistic cleanup of stale expired entries.
      await this.db
        .delete(revokedSessions)
        .where(lte(revokedSessions.expiresAt, new Date()))
        .catch(() => {});
    } catch (err) {
      this.logger?.warn("auth.revocation.db_write_fallback", {
        reason: isMissingTableError(err) ? "migration_pending" : "db_error",
      });
    }
  }

  async isRevoked(
    sessionId: string,
    nowEpochSeconds: number = Math.floor(Date.now() / 1_000),
  ): Promise<boolean> {
    if (this.localMirror.isRevoked(sessionId, nowEpochSeconds)) {
      return true;
    }

    try {
      const nowDate = new Date(nowEpochSeconds * 1_000);
      const rows = await this.db
        .select({
          sid: revokedSessions.sid,
          expiresAt: revokedSessions.expiresAt,
        })
        .from(revokedSessions)
        .where(and(eq(revokedSessions.sid, sessionId), gt(revokedSessions.expiresAt, nowDate)))
        .limit(1);

      const hit = rows[0];
      if (!hit) return false;
      this.localMirror.revoke(hit.sid, Math.floor(hit.expiresAt.getTime() / 1_000));
      return true;
    } catch (err) {
      this.logger?.warn("auth.revocation.db_read_fallback", {
        reason: isMissingTableError(err) ? "migration_pending" : "db_error",
      });
      return false;
    }
  }
}
