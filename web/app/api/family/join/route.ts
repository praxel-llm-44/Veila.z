import { z } from "zod";
import { joinFamily, overview, requireUser } from "@/lib/server/accounts";
import { body, handle, json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

export async function POST(req: Request) {
  return handle(async () => {
    const { code } = z.object({ code: z.string().trim().min(4).max(20) }).parse(await body(req));
    await joinFamily(await requireUser(req), code);
    return json(await overview(await requireUser(req)));
  });
}
