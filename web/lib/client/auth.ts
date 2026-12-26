"use client";

/* Sign-in with Supabase Auth over plain HTTP. Only public values live here. */

export const SUPABASE_URL = process.env.NEXT_PUBLIC_SUPABASE_URL ?? "https://rxibebuzchrdqtuuuswm.supabase.co";
export const SUPABASE_KEY = "sb_publishable_ZGQbWvQRiJDdWSDsiKRXLA_uGrCGpNW";
const STORE = "veila.session";

export type AuthSession = { access_token: string; refresh_token: string; expires_at: number; email: string };

const HE: Record<string, string> = {
  invalid_credentials: "האימייל או הסיסמה לא נכונים",
  email_not_confirmed: "צריך לאשר את האימייל קודם. חפשו את המייל מ-Veila (גם בספאם).",
  user_already_exists: "כבר יש חשבון עם האימייל הזה. נסו להתחבר.",
  email_exists: "כבר יש חשבון עם האימייל הזה. נסו להתחבר.",
  weak_password: "הסיסמה חלשה מדי. לפחות 8 תווים, עם אותיות ומספרים.",
  over_email_send_rate_limit: "נשלחו יותר מדי מיילים. חכו כמה דקות ונסו שוב.",
  over_request_rate_limit: "יותר מדי ניסיונות. חכו דקה ונסו שוב.",
  validation_failed: "האימייל לא תקין",
  email_address_invalid: "האימייל לא תקין",
  signup_disabled: "ההרשמה סגורה כרגע",
  same_password: "זו כבר הסיסמה הנוכחית",
};

async function auth<T>(path: string, body?: object, token?: string, method = "POST"): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`${SUPABASE_URL}/auth/v1/${path}`, {
      method,
      headers: { apikey: SUPABASE_KEY, "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new Error("אין חיבור לאינטרנט");
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const code = data.error_code ?? data.code ?? data.error;
    throw Object.assign(new Error(HE[code] ?? data.msg ?? data.error_description ?? "משהו השתבש, נסו שוב"), { code });
  }
  return data as T;
}

type TokenRes = { access_token: string; refresh_token: string; expires_in: number; user: { email: string } };

function save(t: TokenRes): AuthSession {
  const s = { access_token: t.access_token, refresh_token: t.refresh_token, expires_at: Date.now() + t.expires_in * 1000, email: t.user?.email ?? "" };
  localStorage.setItem(STORE, JSON.stringify(s));
  authChanged();
  return s;
}

/** Tells the page header to switch between "sign in" and the account links. */
export const AUTH_EVENT = "veila-auth";
const authChanged = () => window.dispatchEvent(new Event(AUTH_EVENT));

export function storedSession(): AuthSession | null {
  try {
    return JSON.parse(localStorage.getItem(STORE) ?? "null");
  } catch {
    return null;
  }
}

/** Veila's own server (sign-up without a confirmation mail). */
async function veila<T>(path: string, payload: object): Promise<T> {
  let res: Response;
  try {
    res = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(payload) });
  } catch {
    throw new Error("אין חיבור לאינטרנט");
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const code = data.error_code ?? data.code;
    throw Object.assign(new Error(HE[code] ?? data.msg ?? data.error ?? "משהו השתבש, נסו שוב"), { code });
  }
  return data as T;
}

const codeOf = (e: unknown) => (e as { code?: string })?.code;

export async function signIn(email: string, password: string) {
  try {
    return save(await auth<TokenRes>("token?grant_type=password", { email: email.trim(), password }));
  } catch (e) {
    // Opened before mails were dropped and never confirmed: the server confirms it (the password was right).
    if (codeOf(e) !== "email_not_confirmed") throw e;
    return save(await veila<TokenRes>("/api/auth/login", { email: email.trim(), password }));
  }
}

/** Opens the account (confirmed at once, no mail to wait for) and signs in. */
export async function signUp(email: string, password: string, name: string): Promise<AuthSession> {
  let existed = false;
  try {
    await veila("/api/auth/signup", { email: email.trim(), password, name });
  } catch (e) {
    if (codeOf(e) !== "user_already_exists") throw e;
    existed = true;
  }
  try {
    return await signIn(email, password);
  } catch (e) {
    if (existed && codeOf(e) === "invalid_credentials") throw new Error("כבר יש חשבון עם האימייל הזה. התחברו אליו, או לחצו \"שכחתי סיסמה\".");
    throw e;
  }
}

export const resendConfirm = (email: string) => auth("resend", { type: "signup", email: email.trim() });

export const sendReset = (email: string) =>
  auth(`recover?redirect_to=${encodeURIComponent(`${location.origin}/login?reset=1`)}`, { email: email.trim() });

export async function setPassword(password: string) {
  const s = await validSession();
  if (!s) throw new Error("הקישור פג תוקף. בקשו קישור חדש.");
  await auth("user", { password }, s.access_token, "PUT");
}

/** Tokens Supabase puts in the URL hash after a confirmation or reset link. */
export function sessionFromHash(): AuthSession | null {
  const h = new URLSearchParams(location.hash.slice(1));
  const access = h.get("access_token"), refresh = h.get("refresh_token");
  if (!access || !refresh) return null;
  history.replaceState(null, "", location.pathname + location.search);
  return save({ access_token: access, refresh_token: refresh, expires_in: Number(h.get("expires_in") ?? 3600), user: { email: "" } });
}

let refreshing: Promise<AuthSession | null> | null = null;

export async function validSession(): Promise<AuthSession | null> {
  const s = storedSession();
  if (!s) return null;
  if (s.expires_at - Date.now() > 60_000) return s;
  refreshing ??= auth<TokenRes>("token?grant_type=refresh_token", { refresh_token: s.refresh_token })
    .then(save)
    .catch(() => {
      localStorage.removeItem(STORE);
      authChanged();
      return null;
    })
    .finally(() => (refreshing = null));
  return refreshing;
}

export async function signOut() {
  const s = storedSession();
  localStorage.removeItem(STORE);
  authChanged();
  if (s) await auth("logout", {}, s.access_token).catch(() => {});
}

export class AuthError extends Error {}

/** Calls the Veila API as the signed-in user. */
export async function api<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const s = await validSession();
  if (!s) throw new AuthError("צריך להתחבר");
  const res = await fetch(path, {
    method: init.method ?? "GET",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${s.access_token}` },
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
    cache: "no-store",
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401) throw new AuthError(data.error ?? "צריך להתחבר");
  if (!res.ok) throw new Error(data.error ?? `שגיאה ${res.status}`);
  return data as T;
}
