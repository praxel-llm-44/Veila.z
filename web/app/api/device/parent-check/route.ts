import { authDevice, checkPin, parentForDevice, syncDevice } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/**
 * A parent on the child's own device (from the lock or block screen) proves who they are with
 * the parent code (X-Parent-Pin) or by signing in (X-Parent-Token).
 */
export async function POST(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    const pin = req.headers.get("x-parent-pin");
    let parentName = "";
    if (pin !== null) await checkPin(dev, pin.trim());
    else parentName = (await parentForDevice(dev, req.headers.get("x-parent-token") ?? "")).profile?.name ?? "";
    const state = await syncDevice(dev, {});
    return json({ ok: true, parent_name: parentName, child_id: dev.child_id, state });
  });
}
