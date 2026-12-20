import { createHmac, randomUUID, timingSafeEqual } from "node:crypto";

export interface SessionClaims {
  sub: string;
  sid: string;
  iat: number;
  exp: number;
}

export interface IssuedSessionToken {
  token: string;
  sessionId: string;
  issuedAtEpochSeconds: number;
  expiresAtEpochSeconds: number;
  expiresAtIso: string;
}

const TOKEN_HEADER = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" })).toString(
  "base64url",
);

function sign(input: string, secret: string): string {
  return createHmac("sha256", secret).update(input, "utf8").digest("base64url");
}

export function issueSessionToken(params: {
  ownerId: string;
  secret: string;
  ttlSeconds: number;
  nowEpochSeconds?: number;
}): IssuedSessionToken {
  if (params.secret.length < 16) {
    throw new Error("SESSION_SECRET must be at least 16 characters.");
  }
  const now = params.nowEpochSeconds ?? Math.floor(Date.now() / 1_000);
  const exp = now + params.ttlSeconds;
  const sessionId = randomUUID();

  const claims: SessionClaims = {
    sub: params.ownerId,
    sid: sessionId,
    iat: now,
    exp,
  };

  const payload = Buffer.from(JSON.stringify(claims)).toString("base64url");
  const signingInput = `${TOKEN_HEADER}.${payload}`;
  const signature = sign(signingInput, params.secret);

  return {
    token: `${signingInput}.${signature}`,
    sessionId,
    issuedAtEpochSeconds: now,
    expiresAtEpochSeconds: exp,
    expiresAtIso: new Date(exp * 1_000).toISOString(),
  };
}

export type TokenVerifyResult =
  | { ok: true; claims: SessionClaims }
  | { ok: false; reason: "MALFORMED" | "INVALID_SIGNATURE" | "EXPIRED" };

export function verifySessionToken(
  token: string,
  secret: string,
  nowEpochSeconds: number = Math.floor(Date.now() / 1_000),
): TokenVerifyResult {
  if (!secret || secret.length < 16) {
    return { ok: false, reason: "INVALID_SIGNATURE" };
  }
  const parts = token.split(".");
  if (parts.length !== 3) {
    return { ok: false, reason: "MALFORMED" };
  }
  const [header, payload, signature] = parts;
  if (!header || !payload || !signature) {
    return { ok: false, reason: "MALFORMED" };
  }

  const expectedSig = sign(`${header}.${payload}`, secret);
  const sigBuf = Buffer.from(signature, "utf8");
  const expectedBuf = Buffer.from(expectedSig, "utf8");
  if (sigBuf.length !== expectedBuf.length || !timingSafeEqual(sigBuf, expectedBuf)) {
    return { ok: false, reason: "INVALID_SIGNATURE" };
  }

  try {
    const parsedHeader = JSON.parse(Buffer.from(header, "base64url").toString("utf8")) as {
      alg?: string;
    };
    if (parsedHeader.alg !== "HS256") {
      return { ok: false, reason: "MALFORMED" };
    }
    const claims = JSON.parse(Buffer.from(payload, "base64url").toString("utf8")) as Partial<SessionClaims>;
    if (
      typeof claims.sub !== "string" ||
      typeof claims.sid !== "string" ||
      typeof claims.iat !== "number" ||
      typeof claims.exp !== "number"
    ) {
      return { ok: false, reason: "MALFORMED" };
    }
    if (claims.exp <= nowEpochSeconds) {
      return { ok: false, reason: "EXPIRED" };
    }
    return { ok: true, claims: claims as SessionClaims };
  } catch {
    return { ok: false, reason: "MALFORMED" };
  }
}

export function extractBearerToken(authHeader: string | string[] | undefined): string | null {
  const raw = Array.isArray(authHeader) ? authHeader[0] : authHeader;
  if (!raw) return null;
  const match = raw.match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : null;
}
