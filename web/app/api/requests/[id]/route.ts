import { z } from "zod";
import { decideRequest, requireFamily } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

const Schema = z.object({
  approve: z.boolean(),
  minutes: z.number().int().min(5).max(24 * 60).optional(),
});

/** A parent approves or declines a child's request. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  return handle(async () => {
    const s = await requireFamily(req);
    const { approve, minutes } = Schema.parse(await body(req));
    return json({ request: await decideRequest(s.familyId, (await ctx.params).id, approve, minutes ?? 30, s.profile.name || "הורה") });
  });
}
