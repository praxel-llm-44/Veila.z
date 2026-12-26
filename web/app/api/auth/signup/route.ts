import { z } from "zod";
import { body, cors, handle, preflight } from "@/lib/server/http";
import { limit, signUp } from "@/lib/server/signup";

export const OPTIONS = preflight;

const Schema = z.object({
  email: z.string().trim().toLowerCase().email().max(200),
  password: z.string().min(6).max(200),
  name: z.string().trim().max(60).default(""),
});

/** A new account, confirmed at once (no mail needed), and its first session. */
export async function POST(req: Request) {
  return handle(async () => {
    const ip = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || "local";
    limit(`signup:${ip}`, 8, 10 * 60_000);
    const raw = Schema.safeParse(await body(req));
    if (!raw.success) {
      const pw = raw.error.issues.some((i) => i.path[0] === "password");
      return Response.json({ error_code: pw ? "weak_password" : "email_address_invalid", msg: pw ? "הסיסמה קצרה מדי (לפחות 6 תווים)" : "האימייל לא תקין" }, { status: 422, headers: cors });
    }
    const r = await signUp(raw.data.email, raw.data.password, raw.data.name);
    return Response.json(r.body, { status: r.status, headers: { ...cors, "Cache-Control": "no-store" } });
  });
}
