import { z } from "zod";
import { authDevice, checkPin, ownedChild, publicChild, updateChild } from "@/lib/server/accounts";
import { db, eq } from "@/lib/server/supabase";
import { body, handle, json, preflight } from "@/lib/server/http";
import { SettingsSchema } from "@/lib/server/settings";

export const OPTIONS = preflight;

const Schema = z.object({
  settings: SettingsSchema.optional(),
  lock_minutes: z.number().int().min(0).max(7 * 24 * 60).optional(),
  pass_minutes: z.number().int().min(0).max(24 * 60).optional(),
  free_minutes: z.number().int().min(0).max(24 * 60).optional(),
});

/**
 * A parent standing next to the child: after typing the parent code on the child's own
 * device they can give time, lock, pause the filter or change this child's settings.
 * An empty body only checks the code and returns the child's current settings.
 */
export async function POST(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    await checkPin(dev, (req.headers.get("x-parent-pin") ?? "").trim());
    const patch = Schema.parse(await body(req));
    if (Object.keys(patch).length) return json(await updateChild(dev.family_id, dev.child_id, patch, "הורה (במכשיר)"));
    const c = await ownedChild(dev.family_id, dev.child_id);
    const devices = await db.select<Parameters<typeof publicChild>[1][number]>("devices", `child_id=${eq(c.id)}`);
    return json({ child: publicChild(c, devices), note: "" });
  });
}
