/**
 * Minimal Supabase access over HTTP (no SDK): Auth to identify users, and the
 * REST API with the secret key for the tables (all of which have RLS with no policies).
 */

export const SUPABASE_URL = process.env.SUPABASE_URL ?? "https://rxibebuzchrdqtuuuswm.supabase.co";
export const SUPABASE_PUBLISHABLE_KEY =
  process.env.SUPABASE_PUBLISHABLE_KEY ?? "sb_publishable_ZGQbWvQRiJDdWSDsiKRXLA_uGrCGpNW";
const SECRET = process.env.SUPABASE_SECRET_KEY;

export class ConfigError extends Error {}
export class HttpError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

export function secretHeaders(): Record<string, string> {
  if (!SECRET) throw new ConfigError("SUPABASE_SECRET_KEY is missing");
  // New keys (sb_secret_) go in apikey only; legacy service_role JWTs also as Bearer.
  return SECRET.startsWith("eyJ") ? { apikey: SECRET, Authorization: `Bearer ${SECRET}` } : { apikey: SECRET };
}

async function rest<T>(path: string, init: { method?: string; body?: unknown; prefer?: string } = {}): Promise<T> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    method: init.method ?? "GET",
    headers: {
      ...secretHeaders(),
      "Content-Type": "application/json",
      Prefer: init.prefer ?? "return=representation",
    },
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
    cache: "no-store",
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`supabase ${res.status} ${path.split("?")[0]}: ${text.slice(0, 300)}`);
  return (text ? JSON.parse(text) : null) as T;
}

export const db = {
  select: <T>(table: string, query: string) => rest<T[]>(`${table}?${query}`),
  one: async <T>(table: string, query: string) => (await rest<T[]>(`${table}?${query}&limit=1`))[0] ?? null,
  insert: <T>(table: string, row: object | object[]) => rest<T[]>(table, { method: "POST", body: row }),
  upsert: <T>(table: string, row: object | object[]) =>
    rest<T[]>(table, { method: "POST", body: row, prefer: "return=representation,resolution=merge-duplicates" }),
  update: <T>(table: string, filter: string, patch: object) => rest<T[]>(`${table}?${filter}`, { method: "PATCH", body: patch }),
  remove: (table: string, filter: string) => rest<null>(`${table}?${filter}`, { method: "DELETE", prefer: "return=minimal" }),
};

export const eq = (v: string) => `eq.${encodeURIComponent(v)}`;

export type AuthUser = { id: string; email: string; name?: string };

/** The signed-in user behind an access token from Supabase Auth, or null. */
export async function userFromToken(token: string): Promise<AuthUser | null> {
  if (!token) return null;
  const res = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: SUPABASE_PUBLISHABLE_KEY, Authorization: `Bearer ${token}` },
    cache: "no-store",
  });
  if (!res.ok) return null;
  const u = (await res.json()) as { id?: string; email?: string; user_metadata?: { name?: unknown } };
  const name = typeof u.user_metadata?.name === "string" ? u.user_metadata.name.trim().slice(0, 60) : "";
  return u.id ? { id: u.id, email: u.email ?? "", name } : null;
}

/** Deletes a sign-in for good (admin API, secret key). */
export async function deleteAuthUser(userId: string): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/auth/v1/admin/users/${userId}`, { method: "DELETE", headers: secretHeaders(), cache: "no-store" });
  if (!res.ok && res.status !== 404) throw new HttpError(502, "מחיקת החשבון לא הושלמה. נסו שוב בעוד דקה.");
}

/** Emails of family members, for the profile screen (admin API, secret key). */
export async function emailOf(userId: string): Promise<string> {
  try {
    const res = await fetch(`${SUPABASE_URL}/auth/v1/admin/users/${userId}`, { headers: secretHeaders(), cache: "no-store" });
    if (!res.ok) return "";
    return ((await res.json()) as { email?: string }).email ?? "";
  } catch {
    return "";
  }
}
