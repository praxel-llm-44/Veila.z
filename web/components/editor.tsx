"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { CATEGORY_IDS, CATEGORY_LABELS, type CategoryId } from "@/lib/policy";

/* ------------------------------------------------------------------ types */

export type Act = "block" | "blur" | "allow";
export type DevicePolicy = {
  mode: "parent" | "self";
  sensitivity: "strict" | "balanced" | "relaxed";
  categories: Record<CategoryId, Act>;
  blocked_domains: string[];
  allowed_domains: string[];
  blocked_apps: string[];
  allowed_apps: string[];
  blocked_keywords: string[];
  block_message_he: string;
  summary_he?: string;
  text_everywhere: boolean;
  bedtime: { enabled: boolean; start: string; end: string; days: number[] };
  daily_limit_min: number;
  app_limits: Record<string, number>;
  always_allowed_apps: string[];
};
export type Settings = { policy: DevicePolicy; blur: number; speed: number; pin: string; block_color?: "black" | "gray" | "white"; history?: boolean; word_style?: "hide" | "blur" };
export type Report = {
  app_version?: string;
  model?: string;
  service_on?: boolean;
  admin_on?: boolean;
  blocked_count?: number;
  usage_min?: Record<string, number>;
  apps?: string[];
  platform?: "android" | "browser";
};

const IMAGE_CATS = new Set(["nudity", "sexual_suggestive", "immodest_ads", "weapons", "drugs_alcohol", "gambling"]);
const DAYS = ["א", "ב", "ג", "ד", "ה", "ו", "ש"];

export const PRESETS: { id: string; label: string; apply: (p: DevicePolicy) => DevicePolicy }[] = [
  {
    id: "kids",
    label: "ילדים",
    apply: (p) => ({
      ...p,
      sensitivity: "strict",
      text_everywhere: true,
      categories: Object.fromEntries(CATEGORY_IDS.map((c) => [c, "block"])) as DevicePolicy["categories"],
    }),
  },
  {
    id: "teens",
    label: "נוער",
    apply: (p) => ({
      ...p,
      sensitivity: "balanced",
      text_everywhere: false,
      categories: Object.fromEntries(
        CATEGORY_IDS.map((c) => [c, ["violence", "weapons", "horror", "profanity"].includes(c) ? "blur" : "block"]),
      ) as DevicePolicy["categories"],
    }),
  },
  {
    id: "basic",
    label: "בסיסי",
    apply: (p) => ({
      ...p,
      sensitivity: "balanced",
      text_everywhere: false,
      categories: Object.fromEntries(
        CATEGORY_IDS.map((c) => [
          c,
          c === "nudity" || c === "gambling" || c === "self_harm" ? "block" : ["sexual_suggestive", "immodest_ads", "gore"].includes(c) ? "blur" : "allow",
        ]),
      ) as DevicePolicy["categories"],
    }),
  },
];

/* ------------------------------------------------------------------ helpers */

export function minutes(m: number) {
  if (m < 60) return `${m} דק׳`;
  const h = Math.floor(m / 60), r = m % 60;
  return r ? `${h}:${String(r).padStart(2, "0")} שע׳` : h === 1 ? "שעה" : h === 2 ? "שעתיים" : `${h} שעות`;
}

export function ago(ts: number, now: number) {
  const m = Math.round((now - ts) / 60000);
  if (m < 1) return "עכשיו";
  if (m < 60) return `לפני ${m} דק׳`;
  if (m < 60 * 24) return `לפני ${Math.round(m / 60)} שע׳`;
  return `לפני ${Math.round(m / 1440)} ימים`;
}

function sameRules(a: DevicePolicy, b: DevicePolicy) {
  return a.sensitivity === b.sensitivity && a.text_everywhere === b.text_everywhere &&
    CATEGORY_IDS.every((c) => a.categories[c] === b.categories[c]);
}

/* ------------------------------------------------------------------ editor */

export function Editor({ settings, apps, browser, title, onSave, saveNote, extra }: {
  settings: Settings;
  apps: string[];
  browser: boolean;
  title: string;
  onSave: (s: Settings) => Promise<string | void>;
  saveNote?: string;
  extra?: React.ReactNode;
}) {
  const [s, setS] = useState<Settings>(settings);
  // Saved automatically: every change goes out a moment after the last touch. No save button.
  const [status, setStatus] = useState<"idle" | "waiting" | "saving" | "saved" | "pending" | "error">("idle");
  const [err, setErr] = useState("");
  const p = s.policy;
  const sent = useRef(JSON.stringify(settings));
  const latest = useRef(s);
  const busy = useRef(false);
  const again = useRef(false);
  const retry = useRef<ReturnType<typeof setTimeout> | null>(null);
  latest.current = s;

  const setP = (patch: Partial<DevicePolicy>) => setS((cur) => ({ ...cur, policy: { ...cur.policy, ...patch } }));
  const preset = PRESETS.find((x) => sameRules(x.apply(p), p))?.id ?? "custom";

  async function flush() {
    if (retry.current) { clearTimeout(retry.current); retry.current = null; }
    if (busy.current) { again.current = true; return; }
    const cur = latest.current;
    const j = JSON.stringify(cur);
    if (j === sent.current) return;
    busy.current = true;
    setStatus("saving");
    try {
      const note = await onSave(cur);
      sent.current = j;
      setErr("");
      setStatus(JSON.stringify(latest.current) !== j ? "waiting" : note === "pending" ? "pending" : "saved");
    } catch (e) {
      setErr((e as Error).message || "אין חיבור");
      setStatus("error");
      retry.current = setTimeout(flush, 4000);
    } finally {
      busy.current = false;
      if (again.current) { again.current = false; void flush(); }
    }
  }
  const flushRef = useRef(flush);
  flushRef.current = flush;

  useEffect(() => {
    if (JSON.stringify(s) === sent.current) return;
    setStatus("waiting");
    const t = setTimeout(() => void flushRef.current(), 600);
    return () => clearTimeout(t);
  }, [s]);

  // Changes from elsewhere (another parent, the phone) show up when nothing here is unsaved.
  useEffect(() => {
    const j = JSON.stringify(settings);
    if (!busy.current && JSON.stringify(latest.current) === sent.current && j !== sent.current) {
      sent.current = j;
      setS(settings);
    }
  }, [settings]);

  // Leaving the page: send what is left.
  useEffect(() => () => { void flushRef.current(); }, []);

  // "Saved" shows for a moment, then gets out of the way.
  const [faded, setFaded] = useState(false);
  useEffect(() => {
    setFaded(false);
    if (status !== "saved") return;
    const t = setTimeout(() => setFaded(true), 2500);
    return () => clearTimeout(t);
  }, [status]);

  const statusText = {
    idle: "✔ כל שינוי נשמר אוטומטית",
    waiting: "⟳ שומר…",
    saving: "⟳ שומר…",
    saved: `✔ נשמר. ${saveNote ?? "יגיע למכשירים תוך כ-3 דקות."}`,
    pending: "⏳ נשמר. שינוי שמקל על ההגנה ייכנס לתוקף בעוד שעה.",
    error: `⚠ לא נשמר (${err}). מנסה שוב…`,
  }[status];

  return (
    <section className="editor">
      <div className="editor-head"><h2>{title}</h2>
        <span className="autosave-note">✔ כל שינוי נשמר אוטומטית</span>
      </div>
      <div className={`autosave ${status} ${status === "idle" || faded ? "" : "show"}`} role="status" aria-live="polite" data-testid="autosave">{statusText}</div>

      <Section title="הגדרה מהירה" hint="נקודת התחלה. אפשר לשנות כל פרט למטה. הרשימות לא נמחקות.">
        <Seg value={preset} options={[...PRESETS.map((x) => [x.id, x.label] as [string, string]), ["custom", "מותאם אישית"]]}
          onChange={(id) => { const x = PRESETS.find((y) => y.id === id); if (x) setS((cur) => ({ ...cur, policy: x.apply(cur.policy) })); }} />
      </Section>

      <Section title="מה לחסום" hint="חסום = מוסתר לגמרי (מסך חסימה, או ריבוע אטום בצבע מסך החסימה), לא רואים ממנו כלום. טשטש = רק מטושטש, בעוצמה שבוחרים למטה. 🖼 = מזוהה גם בתמונות ובסרטונים.">
        <div className="cats">
          {CATEGORY_IDS.map((c) => (
            <div key={c} className="cat-row">
              <span>{CATEGORY_LABELS[c].he}{IMAGE_CATS.has(c) ? " 🖼" : ""}</span>
              <Seg value={p.categories[c]} options={[["block", "חסום"], ["blur", "טשטש"], ["allow", "מותר"]]}
                onChange={(v) => setP({ categories: { ...p.categories, [c]: v as Act } })} />
            </div>
          ))}
        </div>
        <label className="switch">
          <input type="checkbox" checked={p.text_everywhere} onChange={(e) => setP({ text_everywhere: e.target.checked })} />
          <span>חסום מילים גם מחוץ לפרסומות (מומלץ לילדים)</span>
        </label>
        <div className="field">
          <span>רגישות זיהוי התמונות</span>
          <Seg value={p.sensitivity} options={[["strict", "מחמירה"], ["balanced", "מאוזנת"], ["relaxed", "מקלה"]]}
            onChange={(v) => setP({ sensitivity: v as DevicePolicy["sensitivity"] })} />
        </div>
      </Section>

      <Section title="⏰ זמן מסך ושעות" hint="שיחות טלפון ומסך הבית זמינים תמיד.">
        <label className="switch">
          <input type="checkbox" checked={p.bedtime.enabled} onChange={(e) => setP({ bedtime: { ...p.bedtime, enabled: e.target.checked } })} />
          <span>🌙 זמן מנוחה: המכשיר נעול בשעות האלה</span>
        </label>
        <div className={`row ${p.bedtime.enabled ? "" : "faded"}`}>
          <label className="time">מ-<input type="time" value={p.bedtime.start} onChange={(e) => setP({ bedtime: { ...p.bedtime, start: e.target.value } })} /></label>
          <label className="time">עד <input type="time" value={p.bedtime.end} onChange={(e) => setP({ bedtime: { ...p.bedtime, end: e.target.value } })} /></label>
          <div className="days">
            {DAYS.map((n, i) => {
              const day = i + 1, on = p.bedtime.days.includes(day);
              return <button key={n} className={`day ${on ? "on" : ""}`} onClick={() => setP({ bedtime: { ...p.bedtime, days: on ? p.bedtime.days.filter((x) => x !== day) : [...p.bedtime.days, day].sort() } })}>{n}</button>;
            })}
          </div>
        </div>
        <div className="field">
          <span>מגבלה יומית לכל המכשיר</span>
          <Seg value={String(p.daily_limit_min)} options={[["0", "ללא"], ["30", "30 דק׳"], ["60", "שעה"], ["90", "1.5 שע׳"], ["120", "שעתיים"], ["180", "3 שע׳"], ["240", "4 שע׳"]]}
            onChange={(v) => setP({ daily_limit_min: Number(v) })} />
        </div>
        <div className="field">
          <span>מגבלה לאפליקציה {browser ? "או לאתר" : ""}</span>
          <AppLimits limits={p.app_limits} apps={apps} onChange={(app_limits) => setP({ app_limits })} />
        </div>
        <div className="field">
          <span>תמיד מותרות (גם בזמן מנוחה ואחרי שנגמר הזמן)</span>
          <Chips items={p.always_allowed_apps} suggestions={apps} placeholder="למשל: WhatsApp" onChange={(always_allowed_apps) => setP({ always_allowed_apps })} />
        </div>
      </Section>

      <Section title="מילים חסומות" hint="המילה מוסתרת בכל מקום שהיא מופיעה על המסך, גם בצורה ארוכה יותר (ובטשטוש, אם בחרתם טשטוש למילים). אם מקלידים אותה, היא נמחקת מיד, גם באמצע משפט.">
        <Chips items={p.blocked_keywords} placeholder="הקלד מילה ולחץ Enter" onChange={(blocked_keywords) => setP({ blocked_keywords })} />
        <div className="field">
          <span>איך להסתיר את המילים</span>
          <Seg value={s.word_style ?? "hide"} options={[["hide", "⬛ הסתרה מלאה"], ["blur", "🌫 טשטוש"]]}
            onChange={(v) => setS({ ...s, word_style: v as "hide" | "blur" })} />
        </div>
      </Section>

      <Section title="אתרים חסומים" hint="האתר וכל תתי-האתרים שלו נחסמים במסך מלא.">
        <Chips items={p.blocked_domains} placeholder="למשל: tiktok.com" normalize={cleanDomain} onChange={(blocked_domains) => setP({ blocked_domains })} />
      </Section>

      {!browser && (
        <Section title="אפליקציות חסומות" hint="האפליקציה נחסמת במסך מלא כשהיא נפתחת.">
          <Chips items={p.blocked_apps} suggestions={apps} placeholder="בחר או הקלד שם אפליקציה" onChange={(blocked_apps) => setP({ blocked_apps })} />
        </Section>
      )}

      <Section title="מהירות החסימה" hint="כמה מהר Veila מזהה ומסתירה תוכן חדש על המסך. מהיר יותר = קצת יותר סוללה.">
        <Seg value={String(s.speed)} options={[["0", "חיסכון (כשנייה)"], ["1", "רגיל (חצי שנייה)"], ["2", "מהיר (מומלץ)"], ["3", "מיידי"]]} onChange={(v) => setS({ ...s, speed: Number(v) })} />
      </Section>

      <Section title="מסך החסימה וטשטוש">
        <div className="field">
          <span>צבע מסך החסימה</span>
          <Seg value={s.block_color ?? "black"} options={[["black", "⬛ שחור"], ["gray", "◼ אפור"], ["white", "⬜ לבן"]]}
            onChange={(v) => setS({ ...s, block_color: v as "black" | "gray" | "white" })} />
        </div>
        <div className={`block-preview ${s.block_color ?? "black"}`}>
          <b>{p.block_message_he || "ההורים הגדירו שתוכן זה אסור"}</b>
          <span className="bp-btn">חזרה למסך הבית</span>
          <span className="bp-link">🙋 להסרת המגבלה: קבלת רשות מההורה</span>
        </div>
        <div className="field">
          <span>ההודעה במסך החסימה</span>
          <input className="input" value={p.block_message_he} maxLength={300} onChange={(e) => setP({ block_message_he: e.target.value })} />
        </div>
        <div className="field">
          <span>עוצמת הטשטוש (לתוכן שמוגדר &quot;טשטש&quot;): {s.blur >= 100 ? "מקסימום" : `${s.blur}%`}</span>
          <input type="range" min={0} max={100} value={s.blur} onChange={(e) => setS({ ...s, blur: Number(e.target.value) })} />
        </div>
      </Section>

      <Section title="📊 היסטוריית שימוש" hint="כשזה פועל, נשמר באילו אפליקציות השתמשו, מתי התחילו ומתי סיימו. ההיסטוריה נשמרת 30 יום ומופיעה בדף הזה, מעל ההגדרות.">
        <label className="switch">
          <input type="checkbox" data-testid="history-toggle" checked={s.history === true} onChange={(e) => setS({ ...s, history: e.target.checked })} />
          <span>שמור היסטוריית שימוש</span>
        </label>
      </Section>

      {extra}

    </section>
  );
}

function cleanDomain(s: string) {
  return s.toLowerCase().trim().replace(/^https?:\/\//, "").replace(/^www\./, "").split("/")[0];
}

/* ------------------------------------------------------------------ small widgets */

function Section({ title, hint, children }: { title: string; hint?: string; children: React.ReactNode }) {
  return (
    <div className="card section">
      <h3>{title}</h3>
      {hint && <p className="muted small">{hint}</p>}
      <div className="section-body">{children}</div>
    </div>
  );
}

export function Seg({ value, options, onChange }: { value: string; options: [string, string][]; onChange: (v: string) => void }) {
  return (
    <div className="seg">
      {options.map(([v, label]) => (
        <button key={v} className={v === value ? "on" : ""} onClick={() => onChange(v)} type="button">{label}</button>
      ))}
    </div>
  );
}

export function Chips({ items, onChange, placeholder, suggestions, normalize = (x) => x.trim() }: {
  items: string[]; onChange: (v: string[]) => void; placeholder: string; suggestions?: string[]; normalize?: (s: string) => string;
}) {
  const [text, setText] = useState("");
  const listId = useMemo(() => `s${Math.random().toString(36).slice(2)}`, []);
  function add() {
    const fresh = text.split(/[,\n]/).map(normalize).filter(Boolean)
      .filter((w) => !items.some((i) => i.toLowerCase() === w.toLowerCase()));
    if (fresh.length) onChange([...items, ...new Set(fresh)]);
    setText("");
  }
  return (
    <div>
      <div className="row nowrap">
        <input className="input" value={text} placeholder={placeholder} list={suggestions?.length ? listId : undefined}
          onChange={(e) => setText(e.target.value)} onKeyDown={(e) => e.key === "Enter" && (e.preventDefault(), add())} />
        <button className="btn btn-primary" type="button" onClick={add}>הוסף</button>
      </div>
      {suggestions?.length ? <datalist id={listId}>{suggestions.map((a) => <option key={a} value={a} />)}</datalist> : null}
      <div className="chips">
        {items.length === 0 && <span className="muted small">הרשימה ריקה</span>}
        {items.map((i) => (
          <span key={i} className="chip">{i}<button aria-label={`מחק ${i}`} onClick={() => onChange(items.filter((x) => x !== i))}>✕</button></span>
        ))}
      </div>
    </div>
  );
}

function AppLimits({ limits, apps, onChange }: { limits: Record<string, number>; apps: string[]; onChange: (v: Record<string, number>) => void }) {
  const [app, setApp] = useState("");
  const [min, setMin] = useState(60);
  const listId = useMemo(() => `l${Math.random().toString(36).slice(2)}`, []);
  return (
    <div>
      <div className="row nowrap">
        <input className="input" value={app} list={listId} placeholder="אפליקציה, למשל YouTube" onChange={(e) => setApp(e.target.value)} />
        <select className="input narrow" value={min} onChange={(e) => setMin(Number(e.target.value))}>
          {[15, 30, 45, 60, 90, 120, 180].map((m) => <option key={m} value={m}>{minutes(m)}</option>)}
        </select>
        <button className="btn btn-primary" type="button" onClick={() => { if (app.trim()) { onChange({ ...limits, [app.trim()]: min }); setApp(""); } }}>הוסף</button>
      </div>
      <datalist id={listId}>{apps.map((a) => <option key={a} value={a} />)}</datalist>
      <div className="chips">
        {Object.keys(limits).length === 0 && <span className="muted small">אין מגבלות</span>}
        {Object.entries(limits).map(([a, m]) => (
          <span key={a} className="chip">{a} · {minutes(m)} ביום<button aria-label={`מחק ${a}`} onClick={() => { const n = { ...limits }; delete n[a]; onChange(n); }}>✕</button></span>
        ))}
      </div>
    </div>
  );
}
