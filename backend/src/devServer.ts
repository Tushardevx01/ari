import { createServer } from "node:http";
import { getAriHandlers } from "./http/runtime.js";

const port = Number(process.env.PORT ?? 3001);
// Local dev server explicitly enables the in-memory store until Neon is configured in Stage 5.
const handlers = getAriHandlers({ allowInMemoryStoreFallback: true });

const server = createServer(async (req, res) => {
  const url = new URL(req.url ?? "/", `http://127.0.0.1:${port}`);
  const path = url.pathname;

  try {
    if (path === "/api/health") {
      await handlers.handleHealth(req, res);
    } else if (path === "/api/ready") {
      await handlers.handleReady(req, res);
    } else if (path === "/api/cron/cleanup-pending") {
      await handlers.handleCleanupPendingUploads(req, res);
    } else if (path === "/api/auth/session") {
      await handlers.handleCreateSession(req, res);
    } else if (path === "/api/auth/logout") {
      await handlers.handleLogout(req, res);
    } else if (path === "/api/chat") {
      await handlers.handleChat(req, res);
    } else if (path === "/api/conversations") {
      await handlers.handleConversationsCollection(req, res);
    } else if (path.startsWith("/api/conversations/")) {
      const id = path.slice("/api/conversations/".length);
      await handlers.handleConversationItem(req, res, id);
    } else if (path === "/api/files/presign-upload") {
      await handlers.handlePresignUpload(req, res);
    } else if (path === "/api/files") {
      await handlers.handleFilesCollection(req, res);
    } else if (path.startsWith("/api/files/")) {
      const segments = path.split("/").filter(Boolean);
      if (segments.length === 3) {
        await handlers.handleFileItem(req, res, segments[2]);
      } else if (segments.length === 4 && segments[3] === "complete") {
        await handlers.handleCompleteUpload(req, res, segments[2]);
      } else if (segments.length === 4 && segments[3] === "download-url") {
        await handlers.handleDownloadFileUrl(req, res, segments[2]);
      } else {
        res.statusCode = 404;
        res.setHeader("Content-Type", "application/json; charset=utf-8");
        res.end(JSON.stringify({ error: { code: "NOT_FOUND", message: "Route not found." } }));
      }
    } else {
      res.statusCode = 404;
      res.setHeader("Content-Type", "application/json; charset=utf-8");
      res.end(JSON.stringify({ error: { code: "NOT_FOUND", message: "Route not found." } }));
    }
  } catch {
    if (!res.writableEnded) {
      res.statusCode = 500;
      res.setHeader("Content-Type", "application/json; charset=utf-8");
      res.end(JSON.stringify({ error: { code: "INTERNAL_ERROR", message: "Server error." } }));
    }
  }
});

server.listen(port, "127.0.0.1", () => {
  console.log(`ARI backend listening on http://127.0.0.1:${port}`);
});
