import { z } from "zod";

/**
 * The Veila filtering policy.
 *
 * This is the single contract shared by every layer:
 *  - the parent/user dashboard produces it (from free-text rules, via the LLM),
 *  - the phone app downloads it and enforces it with the fast on-device layers.
 *
 * Keep it flat and explicit: the on-device code must be able to read it
 * without any AI.
 */

export const ACTIONS = ["block", "blur", "allow"] as const;
export type Action = (typeof ACTIONS)[number];

export const CATEGORY_IDS = [
  "nudity",
  "sexual_suggestive",
  "immodest_ads",
  "violence",
  "gore",
  "weapons",
  "drugs_alcohol",
  "gambling",
  "profanity",
  "hate",
  "self_harm",
  "dating",
  "horror",
] as const;
export type CategoryId = (typeof CATEGORY_IDS)[number];

export const CATEGORY_LABELS: Record<CategoryId, { he: string; en: string }> = {
  nudity: { he: "עירום", en: "Nudity" },
  sexual_suggestive: { he: "תוכן מיני או חושפני", en: "Sexual / suggestive" },
  immodest_ads: { he: "פרסומות לא צנועות", en: "Immodest ads" },
  violence: { he: "אלימות", en: "Violence" },
  gore: { he: "דם ומראות קשים", en: "Gore" },
  weapons: { he: "נשק", en: "Weapons" },
  drugs_alcohol: { he: "סמים ואלכוהול", en: "Drugs & alcohol" },
  gambling: { he: "הימורים", en: "Gambling" },
  profanity: { he: "קללות וגסויות", en: "Profanity" },
  hate: { he: "שנאה והסתה", en: "Hate" },
  self_harm: { he: "פגיעה עצמית", en: "Self-harm" },
  dating: { he: "היכרויות", en: "Dating" },
  horror: { he: "אימה", en: "Horror" },
};

const actionSchema = z.enum(ACTIONS);

// One explicit field per category (no records) so the schema stays simple for
// structured outputs and for the phone-side parser.
const categoriesShape = Object.fromEntries(
  CATEGORY_IDS.map((id) => [id, actionSchema]),
) as { [K in CategoryId]: typeof actionSchema };

export const PolicySchema = z.object({
  mode: z.enum(["parent", "self"]),
  sensitivity: z.enum(["strict", "balanced", "relaxed"]),
  categories: z.object(categoriesShape),
  blocked_domains: z.array(z.string()),
  allowed_domains: z.array(z.string()),
  blocked_apps: z.array(z.string()),
  allowed_apps: z.array(z.string()),
  blocked_keywords: z.array(z.string()),
  block_message_he: z.string(),
  block_message_en: z.string(),
  summary_he: z.string(),
});

export type Policy = z.infer<typeof PolicySchema>;

export const DEFAULT_POLICY: Policy = {
  mode: "self",
  sensitivity: "balanced",
  categories: {
    nudity: "block",
    sexual_suggestive: "blur",
    immodest_ads: "blur",
    violence: "allow",
    gore: "blur",
    weapons: "allow",
    drugs_alcohol: "allow",
    gambling: "block",
    profanity: "allow",
    hate: "allow",
    self_harm: "block",
    dating: "allow",
    horror: "allow",
  },
  blocked_domains: [],
  allowed_domains: [],
  blocked_apps: [],
  allowed_apps: [],
  blocked_keywords: [],
  block_message_he: "התוכן הוסתר כי הגדרת לחסום אותו",
  block_message_en: "This content was hidden because you chose to block it",
  summary_he: "הגדרות ברירת מחדל: חסימת עירום, הימורים ופגיעה עצמית, וטשטוש תוכן חושפני ופרסומות לא צנועות.",
};
