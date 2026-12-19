import { removeMember, requireFamily } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

export async function DELETE(req: Request, ctx: { params: Promise<{ id: string }> }) {
  return handle(async () => {
    const s = await requireFamily(req);
    await removeMember(s.familyId, s.user.id, (await ctx.params).id);
    return json({ ok: true });
  });
}
