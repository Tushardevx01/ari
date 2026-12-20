import { neon } from "@neondatabase/serverless";
import { drizzle, type NeonHttpDatabase } from "drizzle-orm/neon-http";
import * as schema from "./schema.js";

export type AriDatabase = NeonHttpDatabase<typeof schema>;

let cachedDb: AriDatabase | null = null;
let cachedUrl: string | null = null;

export function getDb(databaseUrl: string): AriDatabase {
  if (!databaseUrl) {
    throw new Error("DATABASE_URL is not configured.");
  }
  if (cachedDb && cachedUrl === databaseUrl) {
    return cachedDb;
  }
  const sql = neon(databaseUrl);
  cachedDb = drizzle(sql, { schema });
  cachedUrl = databaseUrl;
  return cachedDb;
}
