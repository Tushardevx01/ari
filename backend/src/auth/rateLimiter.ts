import { sql } from "drizzle-orm";
import type { AriDatabase } from "../db/client.js";
import { rateLimitCounters } from "../db/schema.js";
import type { Logger } from "../lib/logger.js";

export interface RateLimitDecision {
  allowed: boolean;
  limit: number;
  remaining: number;
  retryAfterSeconds: number;
}

export interface RateLimiter {
  check(key: string): Promise<RateLimitDecision> | RateLimitDecision;
}

/**
 * Sliding-window per-key rate limiter for local development and isolated unit tests.
 */
export class SlidingWindowRateLimiter implements RateLimiter {
  private readonly buckets = new Map<string, number[]>();

  constructor(
    private readonly windowMs: number,
    private readonly maxRequests: number,
    private readonly now: () => number = Date.now,
  ) {}

  check(key: string): RateLimitDecision {
    const current = this.now();
    const cutoff = current - this.windowMs;
    this.pruneIfNeeded(cutoff);
    const timestamps = (this.buckets.get(key) ?? []).filter((ts) => ts > cutoff);

    if (timestamps.length >= this.maxRequests) {
      const oldest = timestamps[0] ?? current;
      const retryAfterMs = Math.max(0, oldest + this.windowMs - current);
      this.buckets.set(key, timestamps);
      return {
        allowed: false,
        limit: this.maxRequests,
        remaining: 0,
        retryAfterSeconds: Math.max(1, Math.ceil(retryAfterMs / 1_000)),
      };
    }

    timestamps.push(current);
    this.buckets.set(key, timestamps);

    return {
      allowed: true,
      limit: this.maxRequests,
      remaining: Math.max(0, this.maxRequests - timestamps.length),
      retryAfterSeconds: 0,
    };
  }

  private pruneIfNeeded(cutoff: number): void {
    if (this.buckets.size < 512) return;
    for (const [key, timestamps] of this.buckets.entries()) {
      const active = timestamps.filter((ts) => ts > cutoff);
      if (active.length === 0) {
        this.buckets.delete(key);
      } else {
        this.buckets.set(key, active);
      }
    }
  }
}

function isMissingRateLimitTable(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const candidate = err as { code?: string; message?: string; cause?: { code?: string } };
  return (
    candidate.code === "42P01" ||
    candidate.cause?.code === "42P01" ||
    Boolean(candidate.message?.includes("rate_limit_counters"))
  );
}

/**
 * Shared Neon PostgreSQL atomic fixed-window rate limiter for multi-isolate Vercel deployments.
 * Falls back safely to in-memory limiting if migration 0002 has not been applied yet or DB is unreachable.
 */
export class DrizzleRateLimiter implements RateLimiter {
  private readonly fallbackLimiter: SlidingWindowRateLimiter;

  constructor(
    private readonly db: AriDatabase,
    private readonly windowMs: number,
    private readonly maxRequests: number,
    private readonly now: () => number = Date.now,
    private readonly logger?: Logger,
  ) {
    this.fallbackLimiter = new SlidingWindowRateLimiter(windowMs, maxRequests, now);
  }

  async check(key: string): Promise<RateLimitDecision> {
    const currentMs = this.now();
    const nowDate = new Date(currentMs);
    const cutoffDate = new Date(currentMs - this.windowMs);

    try {
      const rows = await this.db
        .insert(rateLimitCounters)
        .values({
          bucketKey: key,
          windowStart: nowDate,
          requestCount: 1,
          updatedAt: nowDate,
        })
        .onConflictDoUpdate({
          target: rateLimitCounters.bucketKey,
          set: {
            requestCount: sql`CASE WHEN ${rateLimitCounters.windowStart} <= ${cutoffDate} THEN 1 ELSE ${rateLimitCounters.requestCount} + 1 END`,
            windowStart: sql`CASE WHEN ${rateLimitCounters.windowStart} <= ${cutoffDate} THEN ${nowDate} ELSE ${rateLimitCounters.windowStart} END`,
            updatedAt: nowDate,
          },
        })
        .returning({
          requestCount: rateLimitCounters.requestCount,
          windowStart: rateLimitCounters.windowStart,
        });

      const row = rows[0];
      if (!row) {
        return this.fallbackLimiter.check(key);
      }

      if (row.requestCount > this.maxRequests) {
        const retryAfterMs = Math.max(
          0,
          row.windowStart.getTime() + this.windowMs - currentMs,
        );
        return {
          allowed: false,
          limit: this.maxRequests,
          remaining: 0,
          retryAfterSeconds: Math.max(1, Math.ceil(retryAfterMs / 1_000)),
        };
      }

      return {
        allowed: true,
        limit: this.maxRequests,
        remaining: Math.max(0, this.maxRequests - row.requestCount),
        retryAfterSeconds: 0,
      };
    } catch (err) {
      this.logger?.warn("ratelimit.db_fallback", {
        reason: isMissingRateLimitTable(err) ? "migration_pending" : "db_error",
      });
      return this.fallbackLimiter.check(key);
    }
  }
}
