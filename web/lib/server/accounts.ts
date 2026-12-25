import { createHash, randomBytes } from "node:crypto";
import { listSubs, notifyFamily, removeSub } from "./push";
import { db, deleteAuthUser, emailOf, eq, HttpError, userFromToken, type AuthUser } from "./supabase";
import { isLooser, ReportSchema, settingsFor, SettingsSchema, type Preset, type Report, type Settings } from "./settings";

/* Accounts, families, children and devices, stored in Supabase. Only this server touches the tables. */

export type Profile = {
  user_id: string;
  name: string;
  account_type: "parent" | "self";
  family_id: string | null;
  plan: string;
  trial_ends_at: string;
  created_at: string;
};
export type Child = {
  id: string;
  family_id: string;
  name: string;
  kind: "child" | "self";
  color: string;
  settings: Settings;
  version: number;
  lock_until: string | null;
  pass_until: string | null;
  pending: Settings | null;
  pending_at: string | null;
  free_until?: string | null;
  created_at: string;
};
export type Family = { id: string; name: string; pin_hash?: string; pin_salt?: string };
export type RequestRow = {
  id: string;
  family_id: string;
  child_id: string;
  device_id: string | null;
  kind: "time" | "site" | "app" | "content";
  target: string;
  status: "pending" | "approved" | "denied";
  answer: string;
  created_at: string;
  decided_at: string | null;
};
export type DeviceRow = {
  id: string;
  child_id: string;
  family_id: string;
  token_hash: string;
  name: string;
  platform: "android" | "browser";
  report: Report;
  last_seen: string;
  created_at: string;
  pin_fails?: number;
  pin_block_until?: string | null;
};

const SELF_COOLDOWN_MS = 60 * 60 * 1000;
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const DEVICE_CODE_TTL = 24 * 60 * 60 * 1000;
const PARENT_CODE_TTL = 7 * 24 * 60 * 60 * 1000;
const PIN_MAX_FAILS = 5;
const PIN_BLOCK_MS = 5 * 60 * 1000;
const COLORS = ["#c6f432", "#7cc8ff", "#ff9f7c", "#c79bff", "#ffd36b", "#6be3c0"];

const sha = (s: string) => createHash("sha256").update(s).digest("hex");
const ms = (t: string | null) => (t ? Date.parse(t) : 0);
const iso = (n: number) => new Date(n).toISOString();
const bearer = (req: Request) => (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();

function newCode(len = 8) {
  const bytes = randomBytes(len);
  return Array.from(bytes, (b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
}

/* ------------------------------------------------------------------ users */

export type Session = { user: AuthUser; profile: Profile | null };

export async function requireUser(req: Request, token = bearer(req)): Promise<Session> {
  const user = await userFromToken(token);
  if (!user) throw new HttpError(401, "צריך להתחבר מחדש");
  const profile = await db.one<Profile>("profiles", `user_id=${eq(user.id)}`);
  return { user, profile };
}

export async function requireFamily(req: Request): Promise<Session & { profile: Profile; familyId: string }> {
  const s = await requireUser(req);
  if (!s.profile?.family_id) throw new HttpError(409, "החשבון עוד לא הוגדר");
  return { ...s, profile: s.profile, familyId: s.profile.family_id };
}

/** First run after sign-up: the user picks a name and whether Veila is for their children or for themselves. */
export async function setupAccount(user: AuthUser, name: string, type: "parent" | "self", pin?: string): Promise<void> {
  name = name || user.name || "";
  const existing = await db.one<Profile>("profiles", `user_id=${eq(user.id)}`);
  if (existing?.family_id) {
    await db.update("profiles", `user_id=${eq(user.id)}`, { name });
    return;
  }
  if (pin && !PIN_RE.test(pin)) throw new HttpError(400, "קוד הורה הוא 4 עד 8 ספרות");
  // The parent code goes in with the family, so a failure leaves no half-made account behind.
  const salt = pin ? randomBytes(8).toString("hex") : "";
  const [family] = await db.insert<{ id: string }>("families", {
    name: name ? `המשפחה של ${name}` : "",
    ...(pin ? { pin_hash: pinHash(salt, pin), pin_salt: salt } : {}),
  });
  await db.upsert("profiles", { user_id: user.id, name, account_type: type, family_id: family.id });
  await db.insert("family_members", { family_id: family.id, user_id: user.id, role: "owner" });
  if (type === "self") {
    await db.insert("children", { family_id: family.id, name: name || "אני", kind: "self", color: COLORS[0], settings: settingsFor("self") });
  }
  await log(family.id, null, "account", type === "self" ? "החשבון נוצר (שימוש עצמי)" : "החשבון נוצר");
}

export async function updateProfile(userId: string, patch: { name?: string }) {
  if (patch.name !== undefined) await db.update("profiles", `user_id=${eq(userId)}`, { name: patch.name });
}

/* ------------------------------------------------------------------ parent PIN */

export const PIN_RE = /^\d{4,8}$/;
const pinHash = (salt: string, pin: string) => sha(`${salt}:${pin}`);

/** The parent code typed on a child's device to unlock it. Kept only as a salted hash. */
export async function setPin(familyId: string, pin: string) {
  if (!PIN_RE.test(pin)) throw new HttpError(400, "קוד הורה הוא 4 עד 8 ספרות");
  const salt = randomBytes(8).toString("hex");
  await db.update("families", `id=${eq(familyId)}`, { pin_hash: pinHash(salt, pin), pin_salt: salt });
  await log(familyId, null, "account", "קוד ההורה עודכן");
}

/**
 * Checks a parent code typed on a child's device. Five wrong tries lock PIN entry on that
 * device for five minutes.
 */
export async function checkPin(d: DeviceRow, pin: string) {
  const now = Date.now();
  if (ms(d.pin_block_until ?? null) > now) {
    const min = Math.ceil((ms(d.pin_block_until ?? null) - now) / 60_000);
    throw new HttpError(429, `יותר מדי ניסיונות. נסו שוב בעוד ${min} דק׳`);
  }
  const fam = await db.one<Family>("families", `id=${eq(d.family_id)}`);
  if (!fam?.pin_hash) throw new HttpError(409, "ההורה עוד לא הגדיר קוד הורה. מגדירים אותו בפרופיל באפליקציה או באתר.");
  if (!PIN_RE.test(pin) || pinHash(fam.pin_salt ?? "", pin) !== fam.pin_hash) {
    const fails = (d.pin_fails ?? 0) + 1;
    const block = fails >= PIN_MAX_FAILS;
    await db.update("devices", `id=${eq(d.id)}`, { pin_fails: block ? 0 : fails, pin_block_until: block ? iso(now + PIN_BLOCK_MS) : null });
    if (block) await log(d.family_id, d.child_id, "guard", `5 ניסיונות שגויים של קוד הורה ב${d.name}`);
    throw new HttpError(403, block ? "קוד שגוי. הכניסה נחסמה ל-5 דקות." : `קוד שגוי (נשארו ${PIN_MAX_FAILS - fails} ניסיונות)`);
  }
  if (d.pin_fails) await db.update("devices", `id=${eq(d.id)}`, { pin_fails: 0, pin_block_until: null });
}

/* ------------------------------------------------------------------ overview */

export async function overview(s: Session) {
  if (!s.profile?.family_id) return { user: { id: s.user.id, email: s.user.email }, profile: s.profile, family: null };
  const fid = s.profile.family_id;
  const [family, members, children, devices, activity] = await Promise.all([
    db.one<Family>("families", `id=${eq(fid)}`),
    db.select<{ user_id: string; role: string; created_at: string }>("family_members", `family_id=${eq(fid)}&order=created_at`),
    db.select<Child>("children", `family_id=${eq(fid)}&order=created_at`),
    db.select<DeviceRow>("devices", `family_id=${eq(fid)}&order=created_at`),
    db.select<{ id: number; child_id: string | null; kind: string; detail: string; created_at: string }>(
      "activity",
      `family_id=${eq(fid)}&kind=neq.push_sub&kind=neq.usage&order=created_at.desc&limit=40`,
    ),
  ]);
  const requests = await db.select<RequestRow>(
    "requests",
    `family_id=${eq(fid)}&created_at=gt.${encodeURIComponent(iso(Date.now() - 3 * 864e5))}&order=created_at.desc&limit=30`,
  ).catch(() => [] as RequestRow[]);
  const ids = members.map((m) => m.user_id);
  const profiles = ids.length
    ? await db.select<Profile>("profiles", `user_id=in.(${ids.map(encodeURIComponent).join(",")})`)
    : [];
  const people = await Promise.all(
    members.map(async (m) => ({
      user_id: m.user_id,
      role: m.role,
      name: profiles.find((p) => p.user_id === m.user_id)?.name ?? "",
      email: m.user_id === s.user.id ? s.user.email : await emailOf(m.user_id),
      me: m.user_id === s.user.id,
    })),
  );
  const [fresh, subs] = await Promise.all([
    Promise.all(children.map(applyDuePending)),
    listSubs(fid).catch(() => []),
  ]);
  return {
    user: { id: s.user.id, email: s.user.email },
    profile: s.profile,
    /** This parent gets instant notifications somewhere (a browser that allowed them). */
    push_on: subs.some((x) => x.user_id === s.user.id),
    family: { id: fid, name: family?.name ?? "", members: people, has_pin: !!family?.pin_hash },
    children: fresh.map((c) => publicChild(c, devices.filter((d) => d.child_id === c.id))),
    requests: requests.map((r) => publicRequest(r, children.find((c) => c.id === r.child_id)?.name ?? "")),
    activity,
  };
}

export function publicChild(c: Child, devices: DeviceRow[]) {
  const now = Date.now();
  return {
    id: c.id,
    name: c.name,
    kind: c.kind,
    color: c.color,
    settings: c.settings,
    version: c.version,
    lock_until: ms(c.lock_until) > now ? ms(c.lock_until) : 0,
    pass_until: ms(c.pass_until) > now ? ms(c.pass_until) : 0,
    free_until: ms(c.free_until ?? null) > now ? ms(c.free_until ?? null) : 0,
    pending: c.pending,
    pending_at: c.pending ? ms(c.pending_at) : 0,
    devices: devices.map(publicDevice),
  };
}

export function publicRequest(r: RequestRow, childName = "") {
  return {
    id: r.id,
    child_id: r.child_id,
    child_name: childName,
    kind: r.kind,
    target: r.target,
    status: r.status,
    answer: r.answer,
    created_at: ms(r.created_at),
    decided_at: ms(r.decided_at),
  };
}

export function publicDevice(d: DeviceRow) {
  return { id: d.id, name: d.name, platform: d.platform, report: d.report, last_seen: ms(d.last_seen) };
}

async function recentlyLogged(familyId: string, childId: string, kind: string, withinMs: number) {
  try {
    const since = encodeURIComponent(iso(Date.now() - withinMs));
    const rows = await db.select<{ id: string }>("activity", `family_id=${eq(familyId)}&child_id=${eq(childId)}&kind=${eq(kind)}&created_at=gt.${since}&select=id&limit=1`);
    return rows.length > 0;
  } catch {
    return false;
  }
}

async function log(familyId: string, childId: string | null, kind: string, detail: string) {
  try {
    await db.insert("activity", { family_id: familyId, child_id: childId, kind, detail });
  } catch (e) {
    console.error("activity", e);
  }
}

/* ------------------------------------------------------------------ children */

export async function createChild(familyId: string, name: string, preset: Preset) {
  const count = (await db.select<{ id: string }>("children", `family_id=${eq(familyId)}&select=id`)).length;
  if (count >= 12) throw new HttpError(400, "אפשר עד 12 פרופילים");
  const [c] = await db.insert<Child>("children", {
    family_id: familyId,
    name,
    kind: "child",
    color: COLORS[count % COLORS.length],
    settings: settingsFor(preset),
  });
  await log(familyId, c.id, "child", `נוסף פרופיל: ${name}`);
  return publicChild(c, []);
}

export async function ownedChild(familyId: string, id: string): Promise<Child> {
  const c = await db.one<Child>("children", `id=${eq(id)}&family_id=${eq(familyId)}`);
  if (!c) throw new HttpError(404, "הפרופיל לא נמצא");
  return c;
}

/** Self mode: changes that protect less wait an hour; this applies them once the hour has passed. */
async function applyDuePending(c: Child): Promise<Child> {
  if (!c.pending || ms(c.pending_at) > Date.now()) return c;
  const [u] = await db.update<Child>("children", `id=${eq(c.id)}`, {
    settings: c.pending,
    version: c.version + 1,
    pending: null,
    pending_at: null,
  });
  await log(c.family_id, c.id, "settings", "השינויים שהמתינו שעה נכנסו לתוקף");
  return u ?? c;
}

export type ChildPatch = {
  name?: string;
  color?: string;
  settings?: Settings;
  lock_minutes?: number; // 0 unlocks
  pass_minutes?: number; // extra time: time limits are suspended; 0 ends it
  free_minutes?: number; // content filtering paused; 0 ends it
  cancel_pending?: boolean;
};

/** "5 דקות", "4 דקות ו-30 שניות", "45 שניות": minutes may have a fraction. */
export function durText(min: number): string {
  const secs = Math.round(min * 60);
  const h = Math.floor(secs / 3600), m = Math.floor((secs % 3600) / 60), sec = secs % 60;
  const parts: string[] = [];
  if (h) parts.push(h === 1 ? "שעה" : h === 2 ? "שעתיים" : `${h} שעות`);
  if (m) parts.push(m === 1 ? "דקה" : `${m} דקות`);
  if (sec) parts.push(`${sec} שניות`);
  if (!parts.length) return "0 שניות";
  return parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(", ")} ו-${parts[parts.length - 1]}`;
}
const msOf = (min: number) => Math.round(min * 60) * 1000;

export async function updateChild(familyId: string, id: string, patch: ChildPatch, who: string, retry = 0) {
  const c = await applyDuePending(await ownedChild(familyId, id));
  const row: Record<string, unknown> = {};
  const now = Date.now();
  let note = "";
  if (patch.name !== undefined && patch.name !== c.name) row.name = patch.name;
  if (patch.color !== undefined) row.color = patch.color;
  if (patch.lock_minutes !== undefined) {
    row.lock_until = patch.lock_minutes > 0 ? iso(now + msOf(patch.lock_minutes)) : null;
    if (patch.lock_minutes > 0) row.pass_until = null;
    if (!retry) await log(familyId, id, "lock", patch.lock_minutes > 0 ? `${who} נעל את המכשיר למשך ${durText(patch.lock_minutes)}` : `${who} ביטל את הנעילה`);
  }
  if (patch.pass_minutes !== undefined) {
    const base = Math.max(now, ms(c.pass_until));
    row.pass_until = patch.pass_minutes > 0 ? iso(base + msOf(patch.pass_minutes)) : null;
    if (patch.pass_minutes > 0) row.lock_until = null;
    if (!retry) await log(familyId, id, "pass", patch.pass_minutes > 0 ? `${who} נתן עוד ${durText(patch.pass_minutes)}` : `${who} סיים את הזמן הנוסף`);
  }
  if (patch.free_minutes !== undefined) {
    row.free_until = patch.free_minutes > 0 ? iso(now + msOf(patch.free_minutes)) : null;
    if (!retry) await log(familyId, id, "pass", patch.free_minutes > 0 ? `${who} השהה את הסינון למשך ${durText(patch.free_minutes)}` : `${who} החזיר את הסינון`);
  }
  if (patch.cancel_pending) {
    row.pending = null;
    row.pending_at = null;
  }
  if (patch.settings) {
    const next = SettingsSchema.parse(patch.settings);
    // Settings save themselves on every change: the same settings again change nothing.
    const cur = SettingsSchema.safeParse(c.settings);
    const same = cur.success && JSON.stringify(cur.data) === JSON.stringify(next);
    if (same && !c.pending) {
      // nothing to do
    } else if (c.kind === "self" && isLooser(c.settings, next)) {
      row.pending = next;
      row.pending_at = iso(now + SELF_COOLDOWN_MS);
      note = "pending";
      if (!retry) await log(familyId, id, "settings", "הקלה בהגנה נשמרה ותיכנס לתוקף בעוד שעה");
    } else {
      row.settings = next;
      row.version = c.version + 1;
      row.pending = null;
      row.pending_at = null;
      // One line in the activity list per editing session, not one per touch.
      if (!(await recentlyLogged(familyId, id, "settings", 10 * 60_000))) await log(familyId, id, "settings", `${who} עדכן את ההגדרות`);
    }
  }
  let updated = c;
  if (Object.keys(row).length) {
    // A settings change only lands on the version it was based on: if the other parent saved in
    // the meantime, take theirs as the base and save again, so every device sees each change.
    const [u] = await db.update<Child>("children", `id=${eq(id)}` + (row.version !== undefined ? `&version=eq.${c.version}` : ""), row);
    if (!u) {
      if (retry >= 5) throw new HttpError(409, "ההגדרות השתנו במקביל. נסו שוב.");
      return updateChild(familyId, id, patch, who, retry + 1);
    }
    updated = u;
  }
  const devices = await db.select<DeviceRow>("devices", `child_id=${eq(id)}`);
  return { child: publicChild(updated, devices), note };
}

export async function deleteChild(familyId: string, id: string) {
  const c = await ownedChild(familyId, id);
  await db.remove("children", `id=${eq(c.id)}`);
  await log(familyId, null, "child", `הפרופיל ${c.name} נמחק`);
}

/* ------------------------------------------------------------------ codes */

export async function deviceCode(familyId: string, childId: string) {
  await ownedChild(familyId, childId);
  await db.remove("codes", `expires_at=lt.${encodeURIComponent(iso(Date.now()))}`);
  // Several codes may be open for one child (two parents, two phones): each works until used or
  // expired. At most 4 open at once (this one and the 3 before it).
  const open = await db.select<{ code: string }>("codes", `kind=eq.device&child_id=${eq(childId)}&order=created_at.desc&select=code`);
  for (const old of open.slice(3)) await db.remove("codes", `code=${eq(old.code)}`);
  const code = newCode();
  await db.insert("codes", { code, kind: "device", family_id: familyId, child_id: childId, expires_at: iso(Date.now() + DEVICE_CODE_TTL) });
  return { code, expires_at: Date.now() + DEVICE_CODE_TTL };
}

export async function parentInvite(familyId: string) {
  // A new invite replaces the previous one.
  await db.remove("codes", `kind=eq.parent&family_id=${eq(familyId)}`);
  const code = newCode();
  await db.insert("codes", { code, kind: "parent", family_id: familyId, expires_at: iso(Date.now() + PARENT_CODE_TTL) });
  return { code, expires_at: Date.now() + PARENT_CODE_TTL };
}

const normCode = (c: string) => c.toUpperCase().replace(/[^A-Z0-9]/g, "");

async function takeCode(raw: string, kind: "device" | "parent") {
  const code = normCode(raw);
  const row = await db.one<{ code: string; family_id: string; child_id: string | null; expires_at: string }>(
    "codes",
    `code=${eq(code)}&kind=${eq(kind)}`,
  );
  if (!row || ms(row.expires_at) < Date.now()) return null;
  return row;
}

/** Another parent joins the family with an invite code. Their own empty family (if any) is dropped. */
export async function joinFamily(s: Session, raw: string) {
  const row = await takeCode(raw, "parent");
  if (!row) throw new HttpError(404, "הקוד לא נמצא או שפג תוקפו");
  const old = s.profile?.family_id;
  if (old === row.family_id) return;
  if (old) {
    const kids = await db.select<{ id: string }>("children", `family_id=${eq(old)}&select=id`);
    const members = await db.select<{ user_id: string }>("family_members", `family_id=${eq(old)}`);
    if (kids.length && members.length <= 1) throw new HttpError(409, "יש לך כבר פרופילים בחשבון. מחק אותם לפני שמצטרפים למשפחה אחרת.");
    await db.remove("family_members", `family_id=${eq(old)}&user_id=${eq(s.user.id)}`);
    await removeSub(old, (x) => x.user_id === s.user.id);
    if (members.length <= 1) await db.remove("families", `id=${eq(old)}`);
  }
  // The name typed at sign-up comes along, so the other parent sees who joined.
  await db.upsert("profiles", { user_id: s.user.id, family_id: row.family_id, account_type: "parent", name: s.profile?.name || s.user.name || "" });
  await db.upsert("family_members", { family_id: row.family_id, user_id: s.user.id, role: "parent" });
  await db.remove("codes", `code=${eq(row.code)}`);
  await log(row.family_id, null, "member", `${s.profile?.name || s.user.name || s.user.email} הצטרף כהורה`);
}

export async function removeMember(familyId: string, actor: string, userId: string) {
  const members = await db.select<{ user_id: string; role: string }>("family_members", `family_id=${eq(familyId)}`);
  const me = members.find((m) => m.user_id === actor);
  if (actor !== userId && me?.role !== "owner") throw new HttpError(403, "רק בעל החשבון יכול להסיר הורה");
  if (members.find((m) => m.user_id === userId)?.role === "owner") throw new HttpError(400, "אי אפשר להסיר את בעל החשבון");
  await db.remove("family_members", `family_id=${eq(familyId)}&user_id=${eq(userId)}`);
  await removeSub(familyId, (x) => x.user_id === userId);
  await db.update("profiles", `user_id=${eq(userId)}`, { family_id: null });
}

/**
 * Deletes the signed-in parent's account so they can start over. If they are the family's only
 * parent, the whole family goes with it: children, settings, codes, history, and the children's
 * phones are released (on their next check they leave parent control). If other parents remain,
 * only this parent leaves and the family stays with them.
 */
export async function deleteAccount(s: Session) {
  const familyId = s.profile?.family_id;
  if (familyId) {
    const members = await db.select<{ user_id: string; role: string }>("family_members", `family_id=${eq(familyId)}`);
    const others = members.filter((m) => m.user_id !== s.user.id);
    if (others.length === 0) {
      // Children first: their devices, requests and history go with them (also without database cascades).
      for (const t of ["push_subs", "requests", "activity", "codes", "devices", "children", "family_members"]) {
        await db.remove(t, `family_id=${eq(familyId)}`).catch((e) => { if (t !== "requests" && t !== "push_subs") throw e; });
      }
      await db.remove("families", `id=${eq(familyId)}`);
    } else {
      await db.remove("family_members", `family_id=${eq(familyId)}&user_id=${eq(s.user.id)}`);
      if (members.find((m) => m.user_id === s.user.id)?.role === "owner") {
        await db.update("family_members", `family_id=${eq(familyId)}&user_id=${eq(others[0].user_id)}`, { role: "owner" });
      }
      await log(familyId, null, "member", `${s.profile?.name || "הורה"} מחק את החשבון שלו`);
    }
  }
  if (familyId) await removeSub(familyId, (x) => x.user_id === s.user.id);
  await db.remove("profiles", `user_id=${eq(s.user.id)}`);
  await deleteAuthUser(s.user.id);
}

/* ------------------------------------------------------------------ devices */

export async function pairDevice(raw: string, name: string, platform: "android" | "browser") {
  const row = await takeCode(raw, "device");
  if (!row?.child_id) return null;
  const secret = randomBytes(24).toString("base64url");
  const [d] = await db.insert<DeviceRow>("devices", {
    child_id: row.child_id,
    family_id: row.family_id,
    token_hash: sha(secret),
    name: name || (platform === "browser" ? "מחשב" : "טלפון"),
    platform,
  });
  await db.remove("codes", `code=${eq(row.code)}`);
  const child = await db.one<Child>("children", `id=${eq(row.child_id)}`);
  await log(row.family_id, row.child_id, "device", `${d.name} חובר ל${child?.name ?? "פרופיל"}`);
  return { token: `${d.id}.${secret}`, child_name: child?.name ?? "", kind: child?.kind ?? "child" };
}

export async function authDevice(req: Request): Promise<DeviceRow | null> {
  const [id, secret] = bearer(req).split(".");
  if (!id || !secret || !/^[0-9a-f-]{36}$/.test(id)) return null;
  const d = await db.one<DeviceRow>("devices", `id=${eq(id)}`);
  return d && d.token_hash === sha(secret) ? d : null;
}

/** A device reports in and gets back its child's settings (when they changed), lock and extra time. */
export async function syncDevice(d: DeviceRow, raw: unknown) {
  // The history list is read on its own: a bad one must not lose the rest of the report.
  const { sessions: rawSessions, ...rest } = (raw && typeof raw === "object" ? raw : {}) as Record<string, unknown>;
  const parsed = ReportSchema.safeParse(rest);
  const report: Report = parsed.success ? parsed.data : {};
  const ss = ReportSchema.shape.sessions.safeParse(rawSessions);
  const sessions = ss.success ? ss.data : undefined;
  let c = await db.one<Child>("children", `id=${eq(d.child_id)}`);
  if (!c) return null;
  c = await applyDuePending(c);
  await db.update("devices", `id=${eq(d.id)}`, { report: { ...d.report, ...report }, last_seen: iso(Date.now()) });
  const now = Date.now();
  // Just ended (within the 30 s a phone may take to hear of it) still counts: a phone that
  // hears late starts the time from when it heard (see the app's Timing.adjusted).
  const LATE = 30_000;
  const lockOn = ms(c.lock_until) > now - LATE, passOn = ms(c.pass_until) > now - LATE;
  const [fam, reqs, grants] = await Promise.all([
    db.one<Family>("families", `id=${eq(d.family_id)}`),
    db.select<RequestRow>("requests", `device_id=${eq(d.id)}&created_at=gt.${encodeURIComponent(iso(now - 864e5))}&order=created_at.desc&limit=10`)
      .catch(() => [] as RequestRow[]),
    // When the lock or the extra time was given, so the device can start it from that moment
    // even if it heard about it a moment later.
    lockOn || passOn
      ? db.select<{ kind: string; detail: string; created_at: string }>(
          "activity",
          `child_id=${eq(c.id)}&kind=in.(lock,pass)&created_at=gt.${encodeURIComponent(iso(now - 864e5))}&order=created_at.desc&limit=6`,
        ).catch(() => [])
      : Promise.resolve([] as { kind: string; detail: string; created_at: string }[]),
    saveSessions(d, c, sessions),
  ]);
  const grantAt = (kind: string, text: string) => ms(grants.find((g) => g.kind === kind && g.detail.includes(text))?.created_at ?? null);
  return {
    server_now: now,
    lock_from: lockOn ? grantAt("lock", "נעל את המכשיר") : 0,
    pass_from: passOn ? grantAt("pass", "נתן עוד") : 0,
    history: c.settings.history === true,
    version: c.version,
    lock_until: lockOn ? ms(c.lock_until) : 0,
    pass_until: passOn ? ms(c.pass_until) : 0,
    free_until: ms(c.free_until ?? null) > now ? ms(c.free_until ?? null) : 0,
    // Lets the device check the parent code without a connection.
    pin: fam?.pin_hash ? { hash: fam.pin_hash, salt: fam.pin_salt ?? "" } : null,
    requests: reqs.map((r) => publicRequest(r)),
    settings: report.version !== c.version ? c.settings : undefined,
    name: d.name,
    child_id: c.id,
    child_name: c.name,
    kind: c.kind,
  };
}

/**
 * Called about once a second while the child's screen is on: only what changes at a parent's
 * tap (settings version, lock, extra time, filter pause), so the device knows at once to sync.
 */
export async function pingDevice(d: DeviceRow) {
  const c = await db.one<Pick<Child, "version" | "lock_until" | "pass_until" | "free_until">>(
    "children", `id=${eq(d.child_id)}&select=version,lock_until,pass_until,free_until`,
  );
  if (!c) return null;
  const now = Date.now();
  const at = (v: string | null | undefined, late = 0) => (ms(v ?? null) > now - late ? ms(v ?? null) : 0);
  return { v: c.version, l: at(c.lock_until, 30_000), p: at(c.pass_until, 30_000), f: at(c.free_until), n: now };
}

/** Usage history, kept only while the parent has it switched on: one row per stretch in an app. */
const HISTORY_DAYS = 30;
async function saveSessions(d: DeviceRow, c: Child, sessions: Report["sessions"]) {
  if (!sessions?.length || c.settings.history !== true) return;
  const rows = sessions.filter((x) => x.e > x.s).slice(0, 300).map((x) => ({
    family_id: d.family_id, child_id: c.id, kind: "usage",
    detail: JSON.stringify({ a: x.a, s: x.s, e: x.e, d: d.name }),
  }));
  try {
    if (rows.length) await db.insert("activity", rows);
    if (Math.random() < 0.02) {
      await db.remove("activity", `child_id=${eq(c.id)}&kind=eq.usage&created_at=lt.${encodeURIComponent(iso(Date.now() - HISTORY_DAYS * 864e5))}`);
    }
  } catch (e) {
    console.error("history", e);
  }
}

export type UsageSession = { app: string; start: number; end: number; device: string };

/** A child's usage history between [from] and [to] (ms), newest first. */
export async function usageHistory(familyId: string, childId: string, from: number, to: number): Promise<UsageSession[]> {
  await ownedChild(familyId, childId);
  // A row is written when the device syncs, a little after the stretch ended.
  const rows = await db.select<{ detail: string }>(
    "activity",
    `child_id=${eq(childId)}&kind=eq.usage&created_at=gte.${encodeURIComponent(iso(from))}&created_at=lt.${encodeURIComponent(iso(to + 3 * 3600_000))}&order=created_at.desc&limit=3000`,
  );
  const out: UsageSession[] = [];
  for (const r of rows) {
    try {
      const x = JSON.parse(r.detail);
      if (typeof x.s === "number" && typeof x.e === "number" && x.e > from && x.s < to) {
        out.push({ app: String(x.a ?? ""), start: x.s, end: x.e, device: String(x.d ?? "") });
      }
    } catch { /* skip */ }
  }
  return out.sort((a, b) => b.start - a.start);
}

/** A parent signs in on the child's device (e.g. from the block screen): may they manage this device? */
export async function parentForDevice(d: DeviceRow, parentToken: string) {
  const s = await requireUser(new Request("http://x"), parentToken);
  if (s.profile?.family_id !== d.family_id) throw new HttpError(403, "החשבון הזה לא מנהל את המכשיר");
  return s;
}

export async function removeDevice(familyId: string, id: string) {
  const d = await db.one<DeviceRow>("devices", `id=${eq(id)}&family_id=${eq(familyId)}`);
  if (!d) throw new HttpError(404, "המכשיר לא נמצא");
  await db.remove("devices", `id=${eq(id)}`);
  await log(familyId, d.child_id, "device", `${d.name} נותק`);
}

export async function renameDevice(familyId: string, id: string, name: string) {
  const [d] = await db.update<DeviceRow>("devices", `id=${eq(id)}&family_id=${eq(familyId)}`, { name });
  if (!d) throw new HttpError(404, "המכשיר לא נמצא");
}

/* ------------------------------------------------------------------ requests from a child */

const KIND_TEXT = { time: "עוד זמן", site: "גישה לאתר", app: "גישה לאפליקציה", content: "גישה לתוכן חסום" } as const;

/** A child may ask for more time once an hour; other requests up to this many an hour. */
export const TIME_REQUEST_EVERY_MS = 60 * 60_000;
const OTHER_REQUESTS_PER_HOUR = 6;

/** From the block screen: the child asks the parent to allow something. The parents hear at once. */
export async function createRequest(d: DeviceRow, kind: RequestRow["kind"], target: string) {
  const now = Date.now();
  const recent = await db.select<RequestRow>("requests", `child_id=${eq(d.child_id)}&created_at=gt.${encodeURIComponent(iso(now - TIME_REQUEST_EVERY_MS))}&order=created_at.desc`);
  const same = recent.find((r) => r.status === "pending" && r.kind === kind && r.target === target);
  if (same) return publicRequest(same);
  if (kind === "time") {
    const last = recent.find((r) => r.kind === "time");
    if (last) {
      const min = Math.max(1, Math.ceil((ms(last.created_at) + TIME_REQUEST_EVERY_MS - now) / 60_000));
      throw new HttpError(429, `אפשר לבקש עוד זמן פעם בשעה. אפשר לבקש שוב בעוד ${min} דק׳`);
    }
  } else if (recent.filter((r) => r.kind !== "time").length >= OTHER_REQUESTS_PER_HOUR) {
    throw new HttpError(429, "נשלחו הרבה בקשות בשעה האחרונה. נסו שוב מאוחר יותר.");
  }
  const [r] = await db.insert<RequestRow>("requests", { family_id: d.family_id, child_id: d.child_id, device_id: d.id, kind, target });
  const child = await db.one<Child>("children", `id=${eq(d.child_id)}`);
  const who = child?.name ?? "הילד";
  await Promise.all([
    log(d.family_id, d.child_id, "request", `${who} מבקש ${KIND_TEXT[kind]}${target ? `: ${target}` : ""}`),
    notifyFamily(d.family_id, `🙋 ${who} מבקש ${KIND_TEXT[kind]}`, target ? `${target} · לחצו כדי לאשר או לדחות` : "לחצו כדי לאשר או לדחות", `req-${r.id}`),
  ]);
  return publicRequest(r);
}

/**
 * The parent answers a request. Approving gives extra time, allows the site, unblocks the app,
 * or pauses the content filter, for the minutes chosen.
 */
export async function decideRequest(familyId: string, id: string, approve: boolean, minutes: number, who: string) {
  const r = await db.one<RequestRow>("requests", `id=${eq(id)}&family_id=${eq(familyId)}`);
  if (!r) throw new HttpError(404, "הבקשה לא נמצאה");
  if (r.status !== "pending") return publicRequest(r);
  // Claim the request first, so two parents answering at the same moment grant it once.
  const [claimed] = await db.update<RequestRow>("requests", `id=${eq(id)}&status=eq.pending`, {
    status: approve ? "approved" : "denied",
    answer: approve ? "" : "ההורה לא אישר",
    decided_at: iso(Date.now()),
  });
  if (!claimed) return publicRequest((await db.one<RequestRow>("requests", `id=${eq(id)}`)) ?? r);
  let answer = "";
  if (approve) {
    const c = await ownedChild(familyId, r.child_id);
    const m = Math.max(0.5, Math.min(minutes || 30, 24 * 60));
    if (r.kind === "time") {
      await updateChild(familyId, c.id, { pass_minutes: m }, who);
      answer = `קיבלת עוד ${durText(m)}`;
    } else if (r.kind === "content") {
      await updateChild(familyId, c.id, { free_minutes: m }, who);
      answer = `הסינון הושהה למשך ${durText(m)}`;
    } else for (let tries = 0; ; tries++) {
      const c = await ownedChild(familyId, r.child_id);
      const p = c.settings.policy;
      const t = r.target.toLowerCase();
      const settings = structuredClone(c.settings);
      if (r.kind === "site") {
        settings.policy.blocked_domains = p.blocked_domains.filter((x) => x.toLowerCase() !== t);
        if (t && !p.allowed_domains.map((x) => x.toLowerCase()).includes(t)) settings.policy.allowed_domains = [...p.allowed_domains, r.target];
        answer = `האתר ${r.target} מותר עכשיו`;
      } else {
        settings.policy.blocked_apps = p.blocked_apps.filter((x) => x.toLowerCase() !== t);
        answer = `${r.target} פתוחה עכשיו`;
      }
      // A parent's approval applies at once, also in self mode.
      const [done] = await db.update<Child>("children", `id=${eq(c.id)}&version=eq.${c.version}`, { settings, version: c.version + 1 });
      if (done || tries >= 5) break;
    }
  }
  const [u] = approve ? await db.update<RequestRow>("requests", `id=${eq(id)}`, { answer }) : [claimed];
  await log(familyId, r.child_id, "request", `${who} ${approve ? "אישר" : "דחה"} בקשה: ${KIND_TEXT[r.kind]}${r.target ? ` (${r.target})` : ""}`);
  return publicRequest(u ?? r);
}
