import { randomUUID } from "node:crypto";
import type { IncomingMessage, ServerResponse } from "node:http";
import type { createAriHandlers } from "./app.js";

export type AriRouteHandlers = ReturnType<typeof createAriHandlers>;

function setRouteErrorHeaders(req: IncomingMessage, res: ServerResponse): void {
  if (!res.getHeader("X-Request-Id")) {
    const raw = req.headers["x-request-id"];
    const candidate = Array.isArray(raw) ? raw[0] : raw;
    const requestId =
      typeof candidate === "string" && /^[A-Za-z0-9._-]{1,64}$/.test(candidate.trim())
        ? candidate.trim()
        : randomUUID();
    res.setHeader("X-Request-Id", requestId);
  }
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Referrer-Policy", "no-referrer");
}

function sendRouteJson(
  req: IncomingMessage,
  res: ServerResponse,
  statusCode: number,
  body: unknown,
): void {
  if (res.writableEnded) return;
  setRouteErrorHeaders(req, res);
  res.statusCode = statusCode;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.end(JSON.stringify(body));
}

function isSafeApiPath(candidate: string): boolean {
  if (!candidate.startsWith("/api/")) return false;
  if (candidate.includes("\\") || candidate.includes("\0")) return false;
  const decoded = (() => {
    try {
      return decodeURIComponent(candidate);
    } catch {
      return null;
    }
  })();
  if (!decoded) return false;
  const segments = decoded.split("/").filter(Boolean);
  return !segments.some((seg) => seg === "." || seg === "..");
}

/**
 * Resolves the effective API pathname and clean query string, restoring original paths
 * forwarded by Vercel rewrites (`/api/:path* -> /api/index?__ariPath=/api/:path*`) while
 * preserving all caller query parameters (such as `?conversationId=...`).
 */
export function normalizeAriRequestTarget(rawUrl: string | undefined): {
  path: string;
  normalizedUrl: string;
} {
  const url = new URL(rawUrl ?? "/", "http://127.0.0.1");
  let effectivePath = url.pathname;

  if (effectivePath === "/api/index" || effectivePath === "/api") {
    const rewriteValues = url.searchParams.getAll("__ariPath");
    const rewritten = rewriteValues.length > 0 ? rewriteValues[rewriteValues.length - 1] : null;
    url.searchParams.delete("__ariPath");
    if (rewritten) {
      const candidate = rewritten.startsWith("/") ? rewritten : `/${rewritten}`;
      effectivePath = candidate;
    }
  } else if (url.searchParams.has("__ariPath")) {
    url.searchParams.delete("__ariPath");
  }

  if (effectivePath.length > 1) {
    effectivePath = effectivePath.replace(/\/+$/, "");
  }

  const remainingSearch = url.searchParams.toString();
  const normalizedUrl = remainingSearch ? `${effectivePath}?${remainingSearch}` : effectivePath;
  return { path: effectivePath, normalizedUrl };
}

/**
 * Single shared HTTP router used by Vercel's consolidated `api/index.ts` function
 * and the local `devServer.ts` entrypoint so route handling never diverges.
 */
export async function routeAriHttpRequest(
  req: IncomingMessage,
  res: ServerResponse,
  handlers: AriRouteHandlers,
): Promise<void> {
  try {
    const { path, normalizedUrl } = normalizeAriRequestTarget(req.url);
    req.url = normalizedUrl;

    if (!isSafeApiPath(path)) {
      sendRouteJson(req, res, 404, {
        error: { code: "NOT_FOUND", message: "Route not found." },
      });
      return;
    }

    if (path === "/api/health") {
      await handlers.handleHealth(req, res);
      return;
    }
    if (path === "/api/ready") {
      await handlers.handleReady(req, res);
      return;
    }
    if (path === "/api/cron/cleanup-pending") {
      await handlers.handleCleanupPendingUploads(req, res);
      return;
    }
    if (path === "/api/auth/session") {
      await handlers.handleCreateSession(req, res);
      return;
    }
    if (path === "/api/auth/logout") {
      await handlers.handleLogout(req, res);
      return;
    }
    if (path === "/api/chat") {
      await handlers.handleChat(req, res);
      return;
    }
    if (path === "/api/conversations") {
      await handlers.handleConversationsCollection(req, res);
      return;
    }

    const segments = path.split("/").filter(Boolean);

    if (segments.length === 3 && segments[0] === "api" && segments[1] === "conversations") {
      await handlers.handleConversationItem(req, res, segments[2]);
      return;
    }
    if (path === "/api/files/presign-upload") {
      await handlers.handlePresignUpload(req, res);
      return;
    }
    if (path === "/api/files") {
      await handlers.handleFilesCollection(req, res);
      return;
    }
    if (segments.length === 3 && segments[0] === "api" && segments[1] === "files") {
      await handlers.handleFileItem(req, res, segments[2]);
      return;
    }
    if (
      segments.length === 4 &&
      segments[0] === "api" &&
      segments[1] === "files" &&
      segments[3] === "complete"
    ) {
      await handlers.handleCompleteUpload(req, res, segments[2]);
      return;
    }
    if (
      segments.length === 4 &&
      segments[0] === "api" &&
      segments[1] === "files" &&
      segments[3] === "download-url"
    ) {
      await handlers.handleDownloadFileUrl(req, res, segments[2]);
      return;
    }

    sendRouteJson(req, res, 404, {
      error: { code: "NOT_FOUND", message: "Route not found." },
    });
  } catch {
    sendRouteJson(req, res, 500, {
      error: { code: "INTERNAL_ERROR", message: "Server error." },
    });
  }
}
