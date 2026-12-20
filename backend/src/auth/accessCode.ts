import { createHash, timingSafeEqual } from "node:crypto";

/**
 * Compares candidate and expected access codes using SHA-256 digests + timingSafeEqual
 * so neither contents nor length leak through timing.
 */
export function verifyAccessCode(candidate: string, expected: string): boolean {
  if (!expected || !candidate) return false;
  const candidateDigest = createHash("sha256").update(candidate, "utf8").digest();
  const expectedDigest = createHash("sha256").update(expected, "utf8").digest();
  return timingSafeEqual(candidateDigest, expectedDigest);
}
