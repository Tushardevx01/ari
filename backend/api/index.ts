import type { IncomingMessage, ServerResponse } from "node:http";
import { routeAriHttpRequest } from "../src/http/router.js";
import { getAriHandlers } from "../src/http/runtime.js";

export default async function handler(req: IncomingMessage, res: ServerResponse): Promise<void> {
  await routeAriHttpRequest(req, res, getAriHandlers());
}
