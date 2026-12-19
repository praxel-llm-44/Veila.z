import { authDevice, parentForDevice, syncDevice } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/**
 * A parent signed in on the child's own device (from the lock screen). The device sends its
 * token and the parent's session token; if they belong to the same family the app opens.
 */
export async function POST(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    const s = await parentForDevice(dev, req.headers.get("x-parent-token") ?? "");
    const state = await syncDevice(dev, {});
    return json({ ok: true, parent_name: s.profile?.name ?? "", child_id: dev.child_id, state });
  });
}
