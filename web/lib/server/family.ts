import { createHash, randomBytes, timingSafeEqual } from "node:crypto";
import { z } from "zod";
import { del, getJson, setJson, take } from "./db";
import { CATEGORY_IDS, DEFAULT_POLICY } from "../policy";

/**
 * Families and devices for remote parent control.
 *
 *  fam:<id>   { hash, devices: [deviceId], created }       parent token = "<id>.<secret>"
 *  dev:<id>   { familyId, hash, name, settings, version, lockUntil, report, lastSeen }
 *  pair:<code> familyId (15 minutes, works once)
 *
 * Only token hashes are stored. Devices send settings-related data and screen time only.
 */

const PAIR_TTL = 15 * 60;
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

const rand = (n: number) => randomBytes(n).toString("base64url");
const sha = (s: string) => createHash("sha256").update(s).digest("hex");
function same(a: string, b: string) {
  const x = Buffer.from(a), y = Buffer.from(b);
  return x.length === y.length && timingSafeEqual(x, y);
}

// ------------------------------------------------------------------ settings schema

const str = z.string().trim().max(200);
const list = z.array(str).max(500);
const time = z.string().regex(/^\d{2}:\d{2}$/);

export const DevicePolicySchema = z.object({
  mode: z.enum(["parent", "self"]),
  sensitivity: z.enum(["strict", "balanced", "relaxed"]),
  categories: z.object(Object.fromEntries(CATEGORY_IDS.map((c) => [c, z.enum(["block", "blur", "allow"])]))),
  blocked_domains: list,
  allowed_domains: list,
  blocked_apps: list,
  allowed_apps: list,
  blocked_keywords: list,
  block_message_he: z.string().trim().max(300),
  summary_he: z.string().max(500).optional().default(""),
  text_everywhere: z.boolean(),
  bedtime: z.object({
    enabled: z.boolean(),
    start: time,
    end: time,
    days: z.array(z.number().int().min(1).max(7)).max(7),
  }),
  daily_limit_min: z.number().int().min(0).max(1440),
  app_limits: z.record(str, z.number().int().min(1).max(1440)),
  always_allowed_apps: list,
});
export type DevicePolicy = z.infer<typeof DevicePolicySchema>;

export const SettingsSchema = z.object({
  policy: DevicePolicySchema,
  blur: z.number().int().min(0).max(100),
  speed: z.number().int().min(0).max(3),
  pin: z.string().regex(/^\d{0,12}$/),
});
export type Settings = z.infer<typeof SettingsSchema>;

export function defaultSettings(): Settings {
  const { block_message_en: _en, ...base } = DEFAULT_POLICY;
  void _en;
  return {
    policy: {
      ...base,
      mode: "parent",
      block_message_he: "התוכן הוסתר כי הוריך הגבילו תוכן זה",
      text_everywhere: false,
      bedtime: { enabled: false, start: "21:00", end: "07:00", days: [1, 2, 3, 4, 5, 6, 7] },
      daily_limit_min: 0,
      app_limits: {},
      always_allowed_apps: [],
    },
    blur: 70,
    speed: 1,
    pin: "",
  };
}

// ------------------------------------------------------------------ records

export const ReportSchema = z.object({
  version: z.number().int().optional(),
  app_version: z.string().max(40).optional(),
  model: z.string().max(80).optional(),
  service_on: z.boolean().optional(),
  blocked_count: z.number().int().min(0).optional(),
  usage_min: z.record(z.string().max(120), z.number().int().min(0).max(1440)).optional(),
  apps: z.array(z.string().max(120)).max(600).optional(),
  platform: z.enum(["android", "browser"]).optional(),
});
export type Report = z.infer<typeof ReportSchema>;

type Family = { hash: string; devices: string[]; created: number };
export type Device = {
  familyId: string;
  hash: string;
  name: string;
  settings: Settings;
  version: number;
  lockUntil: number;
  report: Report | null;
  lastSeen: number;
  created: number;
};

export async function createFamily() {
  const id = rand(12);
  const secret = rand(24);
  await setJson(`fam:${id}`, { hash: sha(secret), devices: [], created: Date.now() } satisfies Family);
  return { token: `${id}.${secret}` };
}

function bearer(req: Request) {
  const h = req.headers.get("authorization") ?? "";
  return h.startsWith("Bearer ") ? h.slice(7).trim() : "";
}

export async function authParent(req: Request): Promise<{ id: string; fam: Family } | null> {
  const [id, secret] = bearer(req).split(".");
  if (!id || !secret) return null;
  const fam = await getJson<Family>(`fam:${id}`);
  return fam && same(fam.hash, sha(secret)) ? { id, fam } : null;
}

export async function authDevice(req: Request): Promise<{ id: string; dev: Device } | null> {
  const [id, secret] = bearer(req).split(".");
  if (!id || !secret) return null;
  const dev = await getJson<Device>(`dev:${id}`);
  return dev && same(dev.hash, sha(secret)) ? { id, dev } : null;
}

export async function newPairCode(familyId: string) {
  let code = "";
  const bytes = randomBytes(8);
  for (const b of bytes) code += CODE_ALPHABET[b % CODE_ALPHABET.length];
  await setJson(`pair:${code}`, familyId, PAIR_TTL);
  return { code, expiresIn: PAIR_TTL };
}

export async function pairDevice(code: string, name: string, platform: "android" | "browser") {
  const raw = await take(`pair:${code.toUpperCase().replace(/[^A-Z0-9]/g, "")}`);
  if (!raw) return null;
  const familyId = JSON.parse(raw) as string;
  const fam = await getJson<Family>(`fam:${familyId}`);
  if (!fam) return null;
  const id = rand(12);
  const secret = rand(24);
  const dev: Device = {
    familyId,
    hash: sha(secret),
    name: name.trim().slice(0, 60) || (platform === "browser" ? "מחשב" : "טלפון"),
    settings: defaultSettings(),
    version: 1,
    lockUntil: 0,
    report: { platform },
    lastSeen: Date.now(),
    created: Date.now(),
  };
  await setJson(`dev:${id}`, dev);
  fam.devices = [...fam.devices.filter((d) => d !== id), id];
  await setJson(`fam:${familyId}`, fam);
  return { token: `${id}.${secret}`, dev };
}

export async function saveDevice(id: string, dev: Device) {
  await setJson(`dev:${id}`, dev);
}

export async function familyDevices(fam: Family) {
  const out: { id: string; dev: Device }[] = [];
  for (const id of fam.devices) {
    const dev = await getJson<Device>(`dev:${id}`);
    if (dev) out.push({ id, dev });
  }
  return out;
}

export async function ownedDevice(familyId: string, fam: Family, id: string) {
  if (!fam.devices.includes(id)) return null;
  const dev = await getJson<Device>(`dev:${id}`);
  return dev && dev.familyId === familyId ? dev : null;
}

export async function removeDevice(familyId: string, fam: Family, id: string) {
  await del(`dev:${id}`);
  fam.devices = fam.devices.filter((d) => d !== id);
  await setJson(`fam:${familyId}`, fam);
}

/** What the parent dashboard sees about a device (never the token hash). */
export function publicDevice(id: string, d: Device) {
  return {
    id,
    name: d.name,
    settings: d.settings,
    version: d.version,
    lockUntil: d.lockUntil,
    report: d.report,
    lastSeen: d.lastSeen,
    created: d.created,
  };
}
