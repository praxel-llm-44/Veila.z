import { NextResponse } from "next/server";
import { db } from "@/lib/server/supabase";

export const dynamic = "force-dynamic";

/** Up check, plus whether the database has every migration this version needs. */
export async function GET() {
  const has = (table: string, cols: string) => db.select(table, `select=${cols}&limit=1`).then(() => true, () => false);
  const [pin, requests, free, push] = await Promise.all([
    has("families", "pin_hash,pin_salt"),
    has("requests", "id,kind,status"),
    has("children", "free_until"),
    has("push_subs", "endpoint"),
  ]);
  return NextResponse.json({
    ok: true,
    service: "veila",
    ai_configured: Boolean(process.env.ANTHROPIC_API_KEY),
    push_configured: Boolean(process.env.VAPID_PRIVATE_KEY && process.env.NEXT_PUBLIC_VAPID_PUBLIC_KEY),
    // Without the push_subs table, subscriptions are kept in the activity table: works either way.
    db: { parent_code: pin, requests, pause: free, push_store: push ? "table" : "activity", up_to_date: pin && requests && free },
  });
}
