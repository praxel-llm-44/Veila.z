import { ConfigError, HttpError } from "./supabase";

export const json = (body: unknown, status = 200) =>
  Response.json(body, { status, headers: { "Cache-Control": "no-store", ...cors } });

/** The apps and the browser extension call the API from their own origins. */
export const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type, x-parent-token, x-parent-pin",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
};

export const preflight = () => new Response(null, { status: 204, headers: cors });

/** Supabase answers like this when a migration (new column or table) was not run yet. */
export const SCHEMA_MISSING = /PGRST20[45]|schema cache|does not exist|42P01|42703/;

export async function handle(fn: () => Promise<Response>) {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof HttpError) return json({ error: e.message }, e.status);
    if (e instanceof ConfigError) return json({ error: "השרת עוד לא חובר למסד הנתונים" }, 503);
    if (e && typeof e === "object" && "issues" in e) return json({ error: "נתונים לא תקינים" }, 400);
    console.error(e);
    if (e instanceof Error && SCHEMA_MISSING.test(e.message))
      return json({ error: "מסד הנתונים עוד לא עודכן לגרסה החדשה. צריך להריץ את קובץ העדכון (SQL) ב-Supabase." }, 503);
    return json({ error: "שגיאת שרת, נסו שוב" }, 500);
  }
}

/** The request's JSON. No body at all is an empty object; a broken body is a clear 400. */
export async function body(req: Request): Promise<unknown> {
  let text = "";
  try {
    text = await req.text();
  } catch {
    return {};
  }
  if (!text.trim()) return {};
  try {
    return JSON.parse(text);
  } catch {
    throw new HttpError(400, "הבקשה לא תקינה");
  }
}
