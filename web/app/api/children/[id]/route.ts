import { z } from "zod";
import { deleteChild, requireFamily, updateChild } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";
import { SettingsSchema } from "@/lib/server/settings";

export const OPTIONS = preflight;

/** Minutes, with a fraction for seconds (4.5 = 4 minutes 30 seconds); 0 ends it. */
const mins = (max: number) => z.number().min(0).max(max).refine((v) => v === 0 || v >= 1 / 60, "לפחות שנייה").optional();

const Schema = z.object({
  name: z.string().trim().min(1).max(40).optional(),
  color: z.string().regex(/^#[0-9a-fA-F]{6}$/).optional(),
  settings: SettingsSchema.optional(),
  lock_minutes: mins(7 * 24 * 60),
  pass_minutes: mins(24 * 60),
  free_minutes: mins(24 * 60),
  cancel_pending: z.boolean().optional(),
});

type Ctx = { params: Promise<{ id: string }> };

export async function PUT(req: Request, ctx: Ctx) {
  return handle(async () => {
    const s = await requireFamily(req);
    const patch = Schema.parse(await body(req));
    const who = s.profile.name || "הורה";
    return json(await updateChild(s.familyId, (await ctx.params).id, patch, who));
  });
}

export async function DELETE(req: Request, ctx: Ctx) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    await deleteChild(familyId, (await ctx.params).id);
    return json({ ok: true });
  });
}
