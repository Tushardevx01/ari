import type { IncomingMessage, ServerResponse } from "node:http";
import { getAriHandlers } from "../../src/http/runtime.js";

export default async function handler(req: IncomingMessage, res: ServerResponse): Promise<void> {
  const url = new URL(req.url ?? "/", "http://localhost");
  const segments = url.pathname.split("/").filter(Boolean);
  const id = segments[segments.length - 1] ?? "";
  await getAriHandlers().handleConversationItem(req, res, id);
}
