import { authDevice, pingDevice } from "@/lib/server/accounts";
import { handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** About once a second from a child's device while its screen is on: did a parent change anything? */
export async function GET(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    const res = await pingDevice(dev);
    if (!res) return json({ error: "unpaired" }, 401);
    return json(res);
  });
}
