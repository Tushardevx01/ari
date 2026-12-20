import type { IncomingMessage, ServerResponse } from "node:http";
import { getAriHandlers } from "../../src/http/runtime.js";

export default async function handler(req: IncomingMessage, res: ServerResponse): Promise<void> {
  await getAriHandlers().handleConversationsCollection(req, res);
}
