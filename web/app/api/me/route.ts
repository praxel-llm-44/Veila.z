import { z } from "zod";
import { overview, PIN_RE, requireUser, setPin, setupAccount, updateProfile } from "@/lib/server/accounts";
import { HttpError } from "@/lib/server/supabase";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** Everything the signed-in user sees: profile, family, children with their devices, recent activity. */
export async function GET(req: Request) {
  return handle(async () => json(await overview(await requireUser(req))));
}

const SetupSchema = z.object({
  name: z.string().trim().max(60).default(""),
  account_type: z.enum(["parent", "self"]).optional(),
  /** The parent code that unlocks the children's devices (4–8 digits). */
  pin: z.string().regex(PIN_RE, "קוד הורה הוא 4 עד 8 ספרות").optional(),
});

/** First-run setup (name and account type) or a profile edit. */
export async function POST(req: Request) {
  return handle(async () => {
    const s = await requireUser(req);
    const raw = (await body(req)) as Record<string, unknown>;
    const data = SetupSchema.parse(raw);
    if (!s.profile?.family_id) await setupAccount(s.user, data.name, data.account_type ?? "parent", data.pin);
    else {
      if ("name" in raw) await updateProfile(s.user.id, { name: data.name });
      if (data.pin) {
        if (s.profile.account_type !== "parent") throw new HttpError(400, "קוד הורה הוא לחשבון הורה");
        await setPin(s.profile.family_id, data.pin);
      }
    }
    return json(await overview(await requireUser(req)));
  });
}
