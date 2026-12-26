import { z } from "zod";
import { body, cors, handle, preflight } from "@/lib/server/http";
import { limit, signIn } from "@/lib/server/signup";

export const OPTIONS = preflight;

const Schema = z.object({ email: z.string().trim().toLowerCase().max(200), password: z.string().max(200) });

/** Sign-in with e-mail and password; an account that was never confirmed is confirmed now. */
export async function POST(req: Request) {
  return handle(async () => {
    const ip = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || "local";
    limit(`login:${ip}`, 30, 10 * 60_000);
    const d = Schema.parse(await body(req));
    const r = await signIn(d.email, d.password);
    return Response.json(r.body, { status: r.status, headers: { ...cors, "Cache-Control": "no-store" } });
  });
}
