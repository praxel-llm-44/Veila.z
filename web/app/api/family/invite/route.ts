import { parentInvite, requireFamily } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** An invite code (and link) for a second parent. */
export async function POST(req: Request) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    const res = await parentInvite(familyId);
    return json({ ...res, link: `${new URL(req.url).origin}/login?invite=${res.code}` });
  });
}
