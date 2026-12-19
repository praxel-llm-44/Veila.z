import { authDevice, syncDevice } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/**
 * Called by each device every few minutes: stores its report (screen time, status) and
 * returns the child's settings when they changed, plus the current lock and extra time.
 */
export async function POST(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    const res = await syncDevice(dev, await body(req));
    if (!res) return json({ error: "unpaired" }, 401);
    return json(res);
  });
}
