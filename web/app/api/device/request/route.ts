import { z } from "zod";
import { authDevice, createRequest } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

const Schema = z.object({
  kind: z.enum(["time", "site", "app", "content"]),
  target: z.string().trim().max(120).default(""),
});

/** The block screen on a child's device: "ask a parent to allow this". */
export async function POST(req: Request) {
  return handle(async () => {
    const dev = await authDevice(req);
    if (!dev) return json({ error: "unpaired" }, 401);
    const { kind, target } = Schema.parse(await body(req));
    return json({ request: await createRequest(dev, kind, target) });
  });
}
