export interface BackendMetricsSnapshot {
  startedAt: string;
  requestsTotal: number;
  auth: {
    issuedTotal: number;
    rejectedTotal: number;
  };
  ai: {
    requestsTotal: number;
    successTotal: number;
    failureTotal: number;
    fallbackTotal: number;
    avgLatencyMs: number;
  };
  storage: {
    presignTotal: number;
    completeSuccessTotal: number;
    completeFailedTotal: number;
    deleteTotal: number;
  };
  rateLimitHitsTotal: number;
}

/**
 * In-process non-secret operational metrics tracker for health/readiness telemetry.
 * Tracks only aggregate counts and timings — never prompts, tokens, keys, or URLs.
 */
export class BackendMetricsTracker {
  private readonly startedAtIso: string;
  private requestsTotal = 0;
  private authIssuedTotal = 0;
  private authRejectedTotal = 0;
  private aiRequestsTotal = 0;
  private aiSuccessTotal = 0;
  private aiFailureTotal = 0;
  private aiFallbackTotal = 0;
  private aiLatencySumMs = 0;
  private storagePresignTotal = 0;
  private storageCompleteSuccessTotal = 0;
  private storageCompleteFailedTotal = 0;
  private storageDeleteTotal = 0;
  private rateLimitHitsTotal = 0;

  constructor(now: () => number = Date.now) {
    this.startedAtIso = new Date(now()).toISOString();
  }

  recordRequest(): void {
    this.requestsTotal++;
  }

  recordAuthIssued(): void {
    this.authIssuedTotal++;
  }

  recordAuthRejected(): void {
    this.authRejectedTotal++;
  }

  recordRateLimitHit(): void {
    this.rateLimitHitsTotal++;
  }

  recordAiStart(): void {
    this.aiRequestsTotal++;
  }

  recordAiFallback(): void {
    this.aiFallbackTotal++;
  }

  recordAiSuccess(latencyMs: number): void {
    this.aiSuccessTotal++;
    if (Number.isFinite(latencyMs) && latencyMs >= 0) {
      this.aiLatencySumMs += Math.round(latencyMs);
    }
  }

  recordAiFailure(): void {
    this.aiFailureTotal++;
  }

  recordStoragePresign(): void {
    this.storagePresignTotal++;
  }

  recordStorageCompleteSuccess(): void {
    this.storageCompleteSuccessTotal++;
  }

  recordStorageCompleteFailed(): void {
    this.storageCompleteFailedTotal++;
  }

  recordStorageDelete(): void {
    this.storageDeleteTotal++;
  }

  snapshot(): BackendMetricsSnapshot {
    return {
      startedAt: this.startedAtIso,
      requestsTotal: this.requestsTotal,
      auth: {
        issuedTotal: this.authIssuedTotal,
        rejectedTotal: this.authRejectedTotal,
      },
      ai: {
        requestsTotal: this.aiRequestsTotal,
        successTotal: this.aiSuccessTotal,
        failureTotal: this.aiFailureTotal,
        fallbackTotal: this.aiFallbackTotal,
        avgLatencyMs:
          this.aiSuccessTotal > 0 ? Math.round(this.aiLatencySumMs / this.aiSuccessTotal) : 0,
      },
      storage: {
        presignTotal: this.storagePresignTotal,
        completeSuccessTotal: this.storageCompleteSuccessTotal,
        completeFailedTotal: this.storageCompleteFailedTotal,
        deleteTotal: this.storageDeleteTotal,
      },
      rateLimitHitsTotal: this.rateLimitHitsTotal,
    };
  }
}
