import { SUPABASE_PUBLISHABLE_KEY, SUPABASE_URL } from "@/lib/server/supabase";
import { json, preflight } from "@/lib/server/http";

export const OPTIONS = preflight;

/** Public client configuration (safe to expose): where sign-in happens. */
export function GET() {
  return json({ supabase_url: SUPABASE_URL, supabase_key: SUPABASE_PUBLISHABLE_KEY });
}
