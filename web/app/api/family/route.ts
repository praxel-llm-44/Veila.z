import { authParent, createFamily, familyDevices, publicDevice } from "@/lib/server/family";
import { handle, json } from "@/lib/server/http";

/** Create a new parent dashboard. */
export async function POST() {
  return handle(async () => json(await createFamily()));
}

/** The parent's devices with their settings and latest reports. */
export async function GET(req: Request) {
  return handle(async () => {
    const auth = await authParent(req);
    if (!auth) return json({ error: "קישור ההורים לא תקין" }, 401);
    const devices = await familyDevices(auth.fam);
    return json({ devices: devices.map(({ id, dev }) => publicDevice(id, dev)), now: Date.now() });
  });
}
