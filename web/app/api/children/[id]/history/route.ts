import { requireFamily, usageHistory } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

type Ctx = { params: Promise<{ id: string }> };

/** The child's usage history for one day: ?from=<ms>&to=<ms> (the parent's local midnight to midnight). */
export async function GET(req: Request, ctx: Ctx) {
  return handle(async () => {
    const s = await requireFamily(req);
    const q = new URL(req.url).searchParams;
    const to = Number(q.get("to")) || Date.now();
    const from = Math.max(Number(q.get("from")) || to - 864e5, to - 8 * 864e5);
    return json({ sessions: await usageHistory(s.familyId, (await ctx.params).id, from, to) });
  });
}
