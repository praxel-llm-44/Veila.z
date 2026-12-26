import { z } from "zod";
import { CATEGORY_IDS, DEFAULT_POLICY } from "../policy";

/* The settings a parent (or a self-mode user) sets for a child; every device of that child follows them. */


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
  pin: z.string().regex(/^\d{0,12}$/).optional().default(""),
  /** The colour of the "this content is blocked" screen. */
  block_color: z.enum(["black", "gray", "white"]).optional().default("black"),
  /** Keep a history of which apps the child used and when, for the parents. */
  history: z.boolean().optional().default(false),
  /** The parent's blocked words: covered completely ("hide") or blurred ("blur"). */
  word_style: z.enum(["hide", "blur"]).optional().default("hide"),
});
export type Settings = z.infer<typeof SettingsSchema>;

export function defaultSettings(): Settings {
  const { block_message_en: _en, ...base } = DEFAULT_POLICY;
  void _en;
  return {
    policy: {
      ...base,
      mode: "parent",
      block_message_he: "ההורים הגדירו שתוכן זה אסור",
      text_everywhere: false,
      bedtime: { enabled: false, start: "21:00", end: "07:00", days: [1, 2, 3, 4, 5, 6, 7] },
      daily_limit_min: 0,
      app_limits: {},
      always_allowed_apps: [],
    },
    blur: 70,
    speed: 2,
    pin: "",
    block_color: "black",
    history: false,
    word_style: "hide",
  };
}


export const PRESETS = ["kids", "teens", "basic"] as const;
export type Preset = (typeof PRESETS)[number];

const allCats = (f: (c: (typeof CATEGORY_IDS)[number]) => "block" | "blur" | "allow") =>
  Object.fromEntries(CATEGORY_IDS.map((c) => [c, f(c)])) as DevicePolicy["categories"];

/** Starting settings for a new child or a self-mode user. */
export function settingsFor(preset: Preset | "self"): Settings {
  const s = defaultSettings();
  const p = s.policy;
  if (preset === "kids") {
    Object.assign(p, { sensitivity: "strict", text_everywhere: true, categories: allCats(() => "block") });
    p.bedtime = { ...p.bedtime, enabled: true, start: "20:30", end: "07:00" };
    p.daily_limit_min = 120;
  } else if (preset === "teens") {
    Object.assign(p, {
      sensitivity: "balanced",
      categories: allCats((c) => (["violence", "weapons", "horror", "profanity"].includes(c) ? "blur" : "block")),
    });
    p.bedtime = { ...p.bedtime, enabled: true, start: "23:00", end: "06:30" };
  } else if (preset === "self") {
    Object.assign(p, { mode: "self", block_message_he: "התוכן הוסתר כי בחרת לא לראות אותו" });
  }
  return s;
}

const rank = { block: 2, blur: 1, allow: 0, strict: 2, balanced: 1, relaxed: 0 } as const;

/**
 * True when [next] protects less than [prev]. In self mode such changes wait an hour,
 * so a moment of weakness cannot switch protection off on the spot.
 */
export function isLooser(prev: Settings, next: Settings): boolean {
  const a = prev.policy, b = next.policy;
  if (CATEGORY_IDS.some((c) => rank[b.categories[c]] < rank[a.categories[c]])) return true;
  if (rank[b.sensitivity] < rank[a.sensitivity]) return true;
  if (a.text_everywhere && !b.text_everywhere) return true;
  const removed = (x: string[], y: string[]) => x.some((i) => !y.includes(i));
  if (removed(a.blocked_keywords, b.blocked_keywords) || removed(a.blocked_domains, b.blocked_domains) || removed(a.blocked_apps, b.blocked_apps)) return true;
  if (removed(b.allowed_domains, a.allowed_domains) || removed(b.always_allowed_apps, a.always_allowed_apps)) return true;
  if (a.bedtime.enabled && (!b.bedtime.enabled || a.bedtime.start !== b.bedtime.start || a.bedtime.end !== b.bedtime.end || removed(a.bedtime.days.map(String), b.bedtime.days.map(String)))) return true;
  if (a.daily_limit_min > 0 && (b.daily_limit_min === 0 || b.daily_limit_min > a.daily_limit_min)) return true;
  for (const [app, min] of Object.entries(a.app_limits)) if (!(app in b.app_limits) || b.app_limits[app] > min) return true;
  if (next.blur < prev.blur) return true;
  if (prev.word_style !== "blur" && next.word_style === "blur") return true;
  return false;
}

export const ReportSchema = z.object({
  version: z.number().int().optional(),
  app_version: z.string().max(40).optional(),
  model: z.string().max(80).optional(),
  service_on: z.boolean().optional(),
  /** Uninstall protection (device admin) is on. */
  admin_on: z.boolean().optional(),
  blocked_count: z.number().int().min(0).optional(),
  usage_min: z.record(z.string().max(120), z.number().int().min(0).max(1440)).optional(),
  apps: z.array(z.string().max(120)).max(600).optional(),
  platform: z.enum(["android", "browser"]).optional(),
  /** Stretches of use, for the usage history: app name, start and end (ms). */
  sessions: z.array(z.object({ a: z.string().max(120), s: z.number().int(), e: z.number().int() })).max(500).optional(),
});
export type Report = z.infer<typeof ReportSchema>;
