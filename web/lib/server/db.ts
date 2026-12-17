
/**
 * Tiny key-value store on Upstash Redis (REST API, no extra packages).
 * Vercel's Upstash integration sets KV_REST_API_URL / KV_REST_API_TOKEN
 * (or UPSTASH_REDIS_REST_URL / UPSTASH_REDIS_REST_TOKEN).
 * For local testing only, VEILA_MEMORY_DB=1 keeps everything in memory.
 */

const URL_ = process.env.KV_REST_API_URL ?? process.env.UPSTASH_REDIS_REST_URL;
const TOKEN = process.env.KV_REST_API_TOKEN ?? process.env.UPSTASH_REDIS_REST_TOKEN;
const MEMORY = !URL_ && process.env.VEILA_MEMORY_DB === "1";

const mem = new Map<string, { v: string; exp: number }>();

export class DbMissingError extends Error {}

export function dbConfigured() {
  return Boolean(URL_ && TOKEN) || MEMORY;
}

async function cmd(args: (string | number)[]): Promise<unknown> {
  if (MEMORY) return memCmd(args);
  if (!URL_ || !TOKEN) throw new DbMissingError("database not configured");
  const res = await fetch(URL_, {
    method: "POST",
    headers: { Authorization: `Bearer ${TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify(args),
    cache: "no-store",
  });
  const body = (await res.json()) as { result?: unknown; error?: string };
  if (!res.ok || body.error) throw new Error(`redis: ${body.error ?? res.status}`);
  return body.result;
}

function memCmd(args: (string | number)[]): unknown {
  const [op, key, value, , ttl] = args.map(String);
  const now = Date.now();
  const hit = mem.get(key);
  if (hit && hit.exp && hit.exp < now) mem.delete(key);
  switch (op.toUpperCase()) {
    case "GET": return mem.get(key)?.v ?? null;
    case "SET": mem.set(key, { v: value, exp: ttl ? now + Number(ttl) * 1000 : 0 }); return "OK";
    case "DEL": return mem.delete(key) ? 1 : 0;
    case "GETDEL": { const v = mem.get(key)?.v ?? null; mem.delete(key); return v; }
  }
  throw new Error(`memory db: ${op} not supported`);
}

export async function getJson<T>(key: string): Promise<T | null> {
  const raw = (await cmd(["GET", key])) as string | null;
  return raw ? (JSON.parse(raw) as T) : null;
}

export async function setJson(key: string, value: unknown, ttlSeconds?: number) {
  const args: (string | number)[] = ["SET", key, JSON.stringify(value)];
  if (ttlSeconds) args.push("EX", ttlSeconds);
  await cmd(args);
}

export async function del(key: string) {
  await cmd(["DEL", key]);
}

/** Reads and deletes in one step (pairing codes work once). */
export async function take(key: string): Promise<string | null> {
  return (await cmd(["GETDEL", key])) as string | null;
}
