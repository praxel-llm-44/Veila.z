import { z } from "zod";
import { deleteChild, requireFamily, updateChild } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";
import { SettingsSchema } from "@/lib/server/settings";

export const OPTIONS = preflight;

const Schema = z.object({
  name: z.string().trim().min(1).max(40).optional(),
  color: z.string().regex(/^#[0-9a-fA-F]{6}$/).optional(),
  settings: SettingsSchema.optional(),
  lock_minutes: z.number().int().min(0).max(7 * 24 * 60).optional(),
  pass_minutes: z.number().int().min(0).max(24 * 60).optional(),
  free_minutes: z.number().int().min(0).max(24 * 60).optional(),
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
