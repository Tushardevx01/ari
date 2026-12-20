/**
 * Tracks revoked session IDs until token expiry.
 * Note: For multi-instance production deployments on Vercel, back this with
 * Neon PostgreSQL or Redis so revocations apply immediately across all isolates.
 */
export class SessionRevocationStore {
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
