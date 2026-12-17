import { authDevice, ReportSchema, saveDevice } from "@/lib/server/family";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/**
 * Called by a child's device every few minutes: stores its report (screen time, status)
 * and returns the parent's settings when they changed, plus the current lock.
 */
export async function POST(req: Request) {
  return handle(async () => {
    const auth = await authDevice(req);
    if (!auth) return json({ error: "unpaired" }, 401);
    const { id, dev } = auth;
    const parsed = ReportSchema.safeParse(await body(req));
    const report = parsed.success ? parsed.data : {};
    dev.report = { ...dev.report, ...report };
    dev.lastSeen = Date.now();
    await saveDevice(id, dev);
    const fresh = report.version !== dev.version;
    return json({
      version: dev.version,
      lock_until: dev.lockUntil > Date.now() ? dev.lockUntil : 0,
      settings: fresh ? dev.settings : undefined,
      name: dev.name,
    });
  });
}
