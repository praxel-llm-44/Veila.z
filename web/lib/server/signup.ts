/**
 * Sign-up and sign-in through the Veila server.
 *
 * Supabase's built-in mailer only reaches the project's own team (and a few mails an hour), so a
 * confirmation mail never reached new parents. The server now creates accounts already confirmed
 * (admin API, secret key), and an account that was opened but never confirmed is confirmed the
 * first time its owner signs in with the right password.
 */
import { HttpError, SUPABASE_PUBLISHABLE_KEY, SUPABASE_URL, secretHeaders } from "./supabase";

export type AuthAnswer = { status: number; body: Record<string, unknown> };

async function call(path: string, init: { method?: string; body?: unknown; admin?: boolean }): Promise<AuthAnswer> {
  const res = await fetch(`${SUPABASE_URL}/auth/v1/${path}`, {
    method: init.method ?? "POST",
    headers: { ...(init.admin ? secretHeaders() : { apikey: SUPABASE_PUBLISHABLE_KEY }), "Content-Type": "application/json" },
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
    cache: "no-store",
  });
  const body = (await res.json().catch(() => ({}))) as Record<string, unknown>;
  return { status: res.status, body };
}

const code = (a: AuthAnswer) => String(a.body.error_code ?? a.body.code ?? a.body.error ?? "");

const passwordGrant = (email: string, password: string) => call("token?grant_type=password", { body: { email, password } });

/** Marks the account behind this e-mail as confirmed. Only called after Supabase said the password is right. */
async function confirm(email: string): Promise<boolean> {
  const id = await userId(email);
  if (!id) return false;
  const r = await call(`admin/users/${encodeURIComponent(id)}`, { admin: true, method: "PUT", body: { email_confirm: true } });
  return r.status < 300;
}

/** The account id behind an e-mail (admin API): from a sign-in link (sends nothing), else from the user list. */
async function userId(email: string): Promise<string | undefined> {
  const link = await call("admin/generate_link", { admin: true, body: { type: "magiclink", email } });
  const id = (link.body.id ?? (link.body.user as { id?: string } | undefined)?.id) as string | undefined;
  if (id) return id;
  const want = email.trim().toLowerCase();
  for (let page = 1; page <= 20; page++) {
    const r = await call(`admin/users?page=${page}&per_page=1000`, { admin: true, method: "GET" });
    const users = (r.body.users ?? []) as { id: string; email?: string }[];
    const u = users.find((x) => (x.email ?? "").toLowerCase() === want);
    if (u) return u.id;
    if (r.status >= 300 || users.length < 1000) return undefined;
  }
  return undefined;
}

/** Signs in; an unconfirmed account with the right password is confirmed on the way. */
export async function signIn(email: string, password: string): Promise<AuthAnswer> {
  const first = await passwordGrant(email, password);
  // Supabase checks the password before it says "not confirmed", so this answer means the password is right.
  if (first.status >= 400 && code(first) === "email_not_confirmed" && (await confirm(email))) return passwordGrant(email, password);
  return first;
}

/**
 * Opens a new account, already confirmed. The app then signs in by itself, straight with Supabase
 * (sign-ins stay spread over the families' own addresses instead of all coming from this server).
 */
export async function signUp(email: string, password: string, name: string): Promise<AuthAnswer> {
  const made = await call("admin/users", { admin: true, body: { email, password, email_confirm: true, user_metadata: { name } } });
  if (made.status < 300) return { status: 200, body: { created: true } };
  const c = code(made);
  const msg = String(made.body.msg ?? made.body.message ?? "");
  if (c === "email_exists" || c === "user_already_exists" || /already/i.test(msg))
    return { status: 422, body: { error_code: "user_already_exists", msg: "כבר יש חשבון עם האימייל הזה" } };
  if (c === "weak_password" || /password/i.test(msg)) return { status: 422, body: { error_code: "weak_password", msg: "הסיסמה קצרה מדי (לפחות 6 תווים)" } };
  if (c === "email_address_invalid" || c === "validation_failed" || /email/i.test(msg)) return { status: 422, body: { error_code: "email_address_invalid", msg: "האימייל לא תקין" } };
  console.error("signup", made.status, made.body);
  throw new HttpError(502, "ההרשמה לא הושלמה. נסו שוב בעוד דקה.");
}

/** A few tries per minute from one address: enough for a family, too few for a robot. */
const tries = new Map<string, number[]>();
export function limit(key: string, max: number, windowMs: number) {
  // Behind Vercel every request carries the caller's address; without one (a local test run) there is nothing to count.
  if (/:(local|::1|127\.0\.0\.1|::ffff:127\.0\.0\.1)$/.test(key)) return;
  const now = Date.now();
  const list = (tries.get(key) ?? []).filter((t) => now - t < windowMs);
  if (list.length >= max) throw new HttpError(429, "יותר מדי ניסיונות. נסו שוב בעוד כמה דקות.");
  list.push(now);
  tries.set(key, list);
  if (tries.size > 5000) for (const [k, v] of tries) if (!v.some((t) => now - t < windowMs)) tries.delete(k);
}
