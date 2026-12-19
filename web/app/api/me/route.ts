import { z } from "zod";
import { overview, requireUser, setupAccount, updateProfile } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** Everything the signed-in user sees: profile, family, children with their devices, recent activity. */
export async function GET(req: Request) {
  return handle(async () => json(await overview(await requireUser(req))));
}

const SetupSchema = z.object({
  name: z.string().trim().max(60).default(""),
  account_type: z.enum(["parent", "self"]).optional(),
});

/** First-run setup (name and account type) or a profile edit. */
export async function POST(req: Request) {
  return handle(async () => {
    const s = await requireUser(req);
    const data = SetupSchema.parse(await body(req));
    if (!s.profile?.family_id) await setupAccount(s.user, data.name, data.account_type ?? "parent");
    else await updateProfile(s.user.id, { name: data.name });
    return json(await overview(await requireUser(req)));
  });
}
