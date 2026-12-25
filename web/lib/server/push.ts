import webpush from "web-push";
import { db, eq } from "./supabase";

/** The public half of the push key pair (also used by the browser to subscribe). */
export const VAPID_PUBLIC = process.env.NEXT_PUBLIC_VAPID_PUBLIC_KEY ?? "";
const VAPID_PRIVATE = process.env.VAPID_PRIVATE_KEY ?? "";
/** Tests: endpoints under this address get a plain POST instead of a real push. */
const TEST_SINK = process.env.PUSH_TEST_SINK ?? "";

export const pushConfigured = () => Boolean(VAPID_PUBLIC && VAPID_PRIVATE);

type Sub = { endpoint: string; p256dh: string; auth: string; user_id: string };
type ActRow = { id: number; detail: string };

/*
 * Where subscriptions live: their own table (push_subs) when the database has it, otherwise as
 * rows of kind "push_sub" in the activity table (hidden from the activity list), so instant
 * notifications work without a database update.
 */
const PUSH_KIND = "push_sub";
async function fromActivity(familyId: string): Promise<(Sub & { row: number })[]> {
  const rows = await db.select<ActRow>("activity", `family_id=${eq(familyId)}&kind=eq.${PUSH_KIND}&select=id,detail`).catch(() => [] as ActRow[]);
  return rows.flatMap((r) => { try { return [{ ...(JSON.parse(r.detail) as Sub), row: r.id }]; } catch { return []; } });
}

export async function listSubs(familyId: string): Promise<Sub[]> {
  const table = await db.select<Sub>("push_subs", `family_id=${eq(familyId)}`).catch(() => null);
  return [...(table ?? []), ...(await fromActivity(familyId))];
}

export async function addSub(familyId: string, userId: string, sub: { endpoint: string; p256dh: string; auth: string }) {
  await removeSub(familyId, (s) => s.endpoint === sub.endpoint);
  try {
    await db.insert("push_subs", { endpoint: sub.endpoint, user_id: userId, family_id: familyId, p256dh: sub.p256dh, auth: sub.auth });
  } catch {
    await db.insert("activity", { family_id: familyId, child_id: null, kind: PUSH_KIND, detail: JSON.stringify({ ...sub, user_id: userId }) });
  }
}

/** Removes the family's subscriptions that match (in either place). */
export async function removeSub(familyId: string, match: (s: Sub) => boolean) {
  const table = await db.select<Sub>("push_subs", `family_id=${eq(familyId)}`).catch(() => [] as Sub[]);
  for (const s of table.filter(match)) await db.remove("push_subs", `endpoint=${eq(s.endpoint)}`).catch(() => {});
  for (const s of (await fromActivity(familyId)).filter(match)) await db.remove("activity", `id=eq.${s.row}`).catch(() => {});
}

/**
 * Sends a notification to every parent of the family who turned notifications on, at once.
 * Never throws: a notification that can't go out must not fail the child's request.
 */
export async function notifyFamily(familyId: string, title: string, body: string, tag: string): Promise<number> {
  const subs = await listSubs(familyId);
  if (!subs.length) return 0;
  const payload = JSON.stringify({ title, body, tag, url: "/app" });
  if (pushConfigured()) webpush.setVapidDetails("mailto:no-reply@veila.app", VAPID_PUBLIC, VAPID_PRIVATE);
  const sent = await Promise.all(subs.map(async (s) => {
    try {
      if (TEST_SINK && s.endpoint.startsWith(TEST_SINK)) {
        const r = await fetch(s.endpoint, { method: "POST", body: payload, signal: AbortSignal.timeout(4000) });
        if (r.status === 404 || r.status === 410) throw Object.assign(new Error("gone"), { statusCode: r.status });
        return 1;
      }
      if (!pushConfigured()) return 0;
      await webpush.sendNotification({ endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } }, payload, { TTL: 3600, urgency: "high", timeout: 4000 });
      return 1;
    } catch (e) {
      const code = (e as { statusCode?: number }).statusCode;
      // The browser dropped this subscription (notifications turned off, app removed): forget it.
      if (code === 404 || code === 410) await removeSub(familyId, (x) => x.endpoint === s.endpoint);
      return 0;
    }
  }));
  return sent.reduce((a: number, b) => a + b, 0);
}
