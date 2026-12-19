import { deviceCode, requireFamily } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** A one-day code (and link) that connects a phone or computer to this child. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    const res = await deviceCode(familyId, (await ctx.params).id);
    const origin = new URL(req.url).origin;
    return json({ ...res, link: `${origin}/join?code=${res.code}` });
  });
}
