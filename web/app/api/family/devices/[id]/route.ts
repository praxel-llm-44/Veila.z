import { z } from "zod";
import { authParent, ownedDevice, publicDevice, removeDevice, saveDevice, SettingsSchema } from "@/lib/server/family";
import { body, handle, json } from "@/lib/server/http";

const UpdateSchema = z.object({
  settings: SettingsSchema.optional(),
  name: z.string().trim().min(1).max(60).optional(),
  /** Lock the device now for this many minutes; 0 unlocks. */
  lock_minutes: z.number().int().min(0).max(24 * 60).optional(),
});

type Ctx = { params: Promise<{ id: string }> };

export async function PUT(req: Request, { params }: Ctx) {
  return handle(async () => {
    const auth = await authParent(req);
    if (!auth) return json({ error: "קישור ההורים לא תקין" }, 401);
    const { id } = await params;
    const dev = await ownedDevice(auth.id, auth.fam, id);
    if (!dev) return json({ error: "המכשיר לא נמצא" }, 404);
    const parsed = UpdateSchema.safeParse(await body(req));
    if (!parsed.success) return json({ error: "הגדרות לא תקינות", issues: parsed.error.issues.slice(0, 5) }, 400);
    const u = parsed.data;
    if (u.settings) {
      dev.settings = u.settings;
      dev.version += 1;
    }
    if (u.name) dev.name = u.name;
    if (u.lock_minutes !== undefined) dev.lockUntil = u.lock_minutes === 0 ? 0 : Date.now() + u.lock_minutes * 60_000;
    await saveDevice(id, dev);
    return json({ device: publicDevice(id, dev) });
  });
}

export async function DELETE(req: Request, { params }: Ctx) {
  return handle(async () => {
    const auth = await authParent(req);
    if (!auth) return json({ error: "קישור ההורים לא תקין" }, 401);
    const { id } = await params;
    if (!(await ownedDevice(auth.id, auth.fam, id))) return json({ error: "המכשיר לא נמצא" }, 404);
    await removeDevice(auth.id, auth.fam, id);
    return json({ ok: true });
  });
}
