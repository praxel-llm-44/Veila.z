import { z } from "zod";
import { removeDevice, renameDevice, requireFamily } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;
type Ctx = { params: Promise<{ id: string }> };

export async function PUT(req: Request, ctx: Ctx) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    const { name } = z.object({ name: z.string().trim().min(1).max(40) }).parse(await body(req));
    await renameDevice(familyId, (await ctx.params).id, name);
    return json({ ok: true });
  });
}

/** Disconnects the device: on its next sync it leaves parent control. */
export async function DELETE(req: Request, ctx: Ctx) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    await removeDevice(familyId, (await ctx.params).id);
    return json({ ok: true });
  });
}
