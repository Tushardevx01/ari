import { createServer } from "node:http";
import { routeAriHttpRequest } from "./http/router.js";
import { getAriHandlers } from "./http/runtime.js";

const port = Number(process.env.PORT ?? 3001);
// Local dev server explicitly enables the in-memory store fallback when DATABASE_URL is absent
// or ARI_LOCAL_IN_MEMORY=true; production Vercel functions never enable this flag.
const handlers = getAriHandlers({ allowInMemoryStoreFallback: true });

const server = createServer(async (req, res) => {
  await routeAriHttpRequest(req, res, handlers);
});

server.listen(port, "127.0.0.1", () => {
  console.log(`ARI backend listening on http://127.0.0.1:${port}`);
});
