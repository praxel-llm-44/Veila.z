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

export async function handle(fn: () => Promise<Response>) {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof HttpError) return json({ error: e.message }, e.status);
    if (e instanceof ConfigError) return json({ error: "השרת עוד לא חובר למסד הנתונים" }, 503);
    if (e && typeof e === "object" && "issues" in e) return json({ error: "נתונים לא תקינים" }, 400);
    console.error(e);
    return json({ error: "שגיאת שרת, נסו שוב" }, 500);
  }
}

export async function body(req: Request): Promise<unknown> {
  try {
    return await req.json();
  } catch {
    return {};
  }
}
