import { DbMissingError } from "./db";

export const json = (body: unknown, status = 200) =>
  Response.json(body, { status, headers: { "Cache-Control": "no-store", ...cors } });

/** The browser extension on a child's computer calls the device API from its own origin. */
export const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
};

export const preflight = () => new Response(null, { status: 204, headers: cors });

export async function handle(fn: () => Promise<Response>) {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof DbMissingError) {
      return json({ error: "שליטת ההורים עוד לא הופעלה בשרת (חסר מסד נתונים)" }, 503);
    }
    console.error(e);
    return json({ error: "שגיאת שרת" }, 500);
  }
}

export async function body(req: Request): Promise<unknown> {
  try {
    return await req.json();
  } catch {
    return {};
  }
}
