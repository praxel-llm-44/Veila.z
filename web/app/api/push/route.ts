import { z } from "zod";
import { requireFamily } from "@/lib/server/accounts";
import { pushConfigured, VAPID_PUBLIC } from "@/lib/server/push";
import { db, eq, HttpError } from "@/lib/server/supabase";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** The key a browser needs to subscribe, and whether instant notifications are available. */
export async function GET() {
  return json({ key: VAPID_PUBLIC, enabled: pushConfigured() || Boolean(process.env.PUSH_TEST_SINK) });
}

const Sub = z.object({
  endpoint: z.string().url().max(1000),
  keys: z.object({ p256dh: z.string().min(10).max(200), auth: z.string().min(4).max(100) }),
});

/** This browser (a parent's phone or computer) gets a notification the moment a child asks. */
export async function POST(req: Request) {
  return handle(async () => {
    const s = await requireFamily(req);
    if (s.profile.account_type !== "parent") throw new HttpError(400, "התראות הן לחשבון הורה");
    const sub = Sub.parse(await body(req));
    await db.remove("push_subs", `endpoint=${eq(sub.endpoint)}`).catch(() => {});
    try {
      await db.insert("push_subs", { endpoint: sub.endpoint, user_id: s.user.id, family_id: s.familyId, p256dh: sub.keys.p256dh, auth: sub.keys.auth });
    } catch {
      throw new HttpError(503, "התראות מיידיות עוד לא הופעלו בשרת (צריך לעדכן את מסד הנתונים)");
    }
    return json({ ok: true });
  });
}

/** Stop notifications on this browser. */
export async function DELETE(req: Request) {
  return handle(async () => {
    const s = await requireFamily(req);
    const { endpoint } = z.object({ endpoint: z.string().max(1000) }).parse(await body(req));
    await db.remove("push_subs", `endpoint=${eq(endpoint)}&user_id=${eq(s.user.id)}`).catch(() => {});
    return json({ ok: true });
  });
}
