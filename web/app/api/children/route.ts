import { z } from "zod";
import { createChild, requireFamily } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";
import { PRESETS } from "@/lib/server/settings";

export const OPTIONS = preflight;

const Schema = z.object({ name: z.string().trim().min(1).max(40), preset: z.enum(PRESETS).default("kids") });

export async function POST(req: Request) {
  return handle(async () => {
    const { familyId } = await requireFamily(req);
    const data = Schema.parse(await body(req));
    return json({ child: await createChild(familyId, data.name, data.preset) });
  });
}
