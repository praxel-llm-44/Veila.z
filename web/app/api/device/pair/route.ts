import { z } from "zod";
import { pairDevice } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

const PairSchema = z.object({
  code: z.string().trim().min(4).max(20),
  name: z.string().max(60).default(""),
  platform: z.enum(["android", "browser"]).default("android"),
});

export const OPTIONS = preflight;

/** The child's phone or computer exchanges the parent's code for its own device token. */
export async function POST(req: Request) {
  return handle(async () => {
    const parsed = PairSchema.safeParse(await body(req));
    if (!parsed.success) return json({ error: "הקוד לא תקין" }, 400);
    const res = await pairDevice(parsed.data.code, parsed.data.name, parsed.data.platform);
    if (!res) return json({ error: "הקוד לא נמצא או שפג תוקפו. בקשו קוד חדש מההורה." }, 404);
    return json({ device_token: res.token, child_name: res.child_name, kind: res.kind });
  });
}
