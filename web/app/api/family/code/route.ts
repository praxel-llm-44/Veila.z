import { authParent, newPairCode } from "@/lib/server/family";
import { handle, json } from "@/lib/server/http";

/** A one-time code (15 minutes) that connects a child's phone or computer. */
export async function POST(req: Request) {
  return handle(async () => {
    const auth = await authParent(req);
    if (!auth) return json({ error: "קישור ההורים לא תקין" }, 401);
    return json(await newPairCode(auth.id));
  });
}
