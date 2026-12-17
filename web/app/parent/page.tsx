"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { CATEGORY_IDS, CATEGORY_LABELS, type CategoryId } from "@/lib/policy";

/* ------------------------------------------------------------------ types */

type Act = "block" | "blur" | "allow";
type DevicePolicy = {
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
type Settings = { policy: DevicePolicy; blur: number; speed: number; pin: string };
type Report = {
  app_version?: string;
  model?: string;
  service_on?: boolean;
  blocked_count?: number;
  usage_min?: Record<string, number>;
  apps?: string[];
  platform?: "android" | "browser";
};
type Device = {
  id: string;
  name: string;
  settings: Settings;
  version: number;
  lockUntil: number;
  report: Report | null;
  lastSeen: number;
};

const TOKEN_KEY = "veila.parent.token";
const IMAGE_CATS = new Set(["nudity", "sexual_suggestive", "immodest_ads", "weapons", "drugs_alcohol", "gambling"]);
const DAYS = ["א", "ב", "ג", "ד", "ה", "ו", "ש"];

const PRESETS: { id: string; label: string; apply: (p: DevicePolicy) => DevicePolicy }[] = [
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

async function api<T>(path: string, token: string | null, init?: RequestInit): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    cache: "no-store",
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error((data as { error?: string }).error ?? `שגיאה ${res.status}`);
  return data as T;
}

function minutes(m: number) {
  if (m < 60) return `${m} דק׳`;
  const h = Math.floor(m / 60), r = m % 60;
  return r ? `${h}:${String(r).padStart(2, "0")} שע׳` : h === 1 ? "שעה" : h === 2 ? "שעתיים" : `${h} שעות`;
}

function ago(ts: number, now: number) {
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

/* ------------------------------------------------------------------ page */

export default function ParentPage() {
  const [token, setToken] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  const [devices, setDevices] = useState<Device[]>([]);
  const [now, setNow] = useState(() => Date.now());
  const [error, setError] = useState("");
  const [pair, setPair] = useState<{ code: string; until: number; known: number } | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    const fromHash = new URLSearchParams(window.location.hash.slice(1)).get("t");
    if (fromHash) {
      localStorage.setItem(TOKEN_KEY, fromHash);
      history.replaceState(null, "", window.location.pathname);
    }
    setToken(localStorage.getItem(TOKEN_KEY));
    setReady(true);
  }, []);

  const load = useCallback(async () => {
    if (!token) return;
    try {
      const r = await api<{ devices: Device[]; now: number }>("/api/family", token);
      setDevices(r.devices);
      setNow(r.now);
      setError("");
    } catch (e) {
      setError((e as Error).message);
    }
  }, [token]);

  useEffect(() => {
    if (!token) return;
    load();
    const t = setInterval(load, pair ? 4000 : 20000);
    return () => clearInterval(t);
  }, [token, load, pair]);

  // Close the pairing window once the new device shows up.
  useEffect(() => {
    if (pair && devices.length > pair.known) {
      setPair(null);
      setEditing(devices[devices.length - 1].id);
    }
  }, [devices, pair]);

  async function createFamily() {
    try {
      const r = await api<{ token: string }>("/api/family", null, { method: "POST" });
      localStorage.setItem(TOKEN_KEY, r.token);
      setToken(r.token);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function addDevice() {
    try {
      const r = await api<{ code: string; expiresIn: number }>("/api/family/code", token, { method: "POST" });
      setPair({ code: r.code, until: Date.now() + r.expiresIn * 1000, known: devices.length });
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function update(id: string, body: object) {
    const r = await api<{ device: Device }>(`/api/family/devices/${id}`, token, { method: "PUT", body: JSON.stringify(body) });
    setDevices((ds) => ds.map((d) => (d.id === id ? r.device : d)));
  }

  async function remove(id: string) {
    if (!confirm("להסיר את המכשיר מלוח ההורים? הוא יפסיק לקבל הגדרות ממך.")) return;
    await api(`/api/family/devices/${id}`, token, { method: "DELETE" });
    setEditing(null);
    load();
  }

  function copyLink() {
    navigator.clipboard.writeText(`${window.location.origin}/parent#t=${token}`);
    setCopied(true);
    setTimeout(() => setCopied(false), 2500);
  }

  if (!ready) return <main className="container page" />;

  if (!token) {
    return (
      <main className="container page">
        <div className="parent-hero">
          <span className="tag">לוח ההורים</span>
          <h1>שליטה מלאה, מכל מקום.</h1>
          <p className="lead">
            מנהלים את הטלפון והמחשב של הילדים מהטלפון או מהמחשב שלכם: מה לחסום, אילו אתרים ואפליקציות,
            שעות מנוחה, מגבלת זמן מסך ונעילה מיידית. בלי הרשמה ובלי סיסמה.
          </p>
          <div className="grid-3 compact">
            <div className="card"><h3>🛡 סינון חכם</h3><p>עירום, תוכן חושפני, נשק, אלכוהול והימורים מזוהים בתמונות ובסרטונים, בתוך המכשיר של הילד.</p></div>
            <div className="card"><h3>⏰ זמן מסך</h3><p>שעות מנוחה, מגבלה יומית ומגבלה לכל אפליקציה. רואים כמה זמן השתמשו היום.</p></div>
            <div className="card"><h3>🔒 נעילה מרחוק</h3><p>לחיצה אחת נועלת את המכשיר לזמן שתבחרו. שיחות טלפון נשארות זמינות.</p></div>
          </div>
          <button className="btn btn-primary big" onClick={createFamily}>צור לוח הורים</button>
          {error && <p className="err">{error}</p>}
        </div>
      </main>
    );
  }

  const editingDevice = devices.find((d) => d.id === editing) ?? null;

  return (
    <main className="container page">
      <div className="parent-top">
        <div>
          <h1>לוח ההורים</h1>
          <p className="lead">שינויים מגיעים למכשיר תוך כ-3 דקות, או מיד כשהילד פותח את Veila.</p>
        </div>
        <div className="row">
          <button className="btn btn-primary" onClick={addDevice}>➕ הוסף מכשיר</button>
          <button className="btn" onClick={copyLink}>{copied ? "✔ הועתק" : "🔗 קישור לניהול ממכשיר אחר"}</button>
        </div>
      </div>
      <p className="hint">שמרו את קישור הניהול במקום בטוח (למשל בהודעה לעצמכם). מי שיש לו את הקישור יכול לנהל את המכשירים.</p>
      {error && <p className="err">{error}</p>}

      {pair && <PairDialog pair={pair} onClose={() => setPair(null)} />}

      {devices.length === 0 && !pair && (
        <div className="card empty">
          <h3>עוד אין מכשירים</h3>
          <p>לחצו &quot;הוסף מכשיר&quot; וקבלו קוד. בטלפון של הילד: מתקינים את Veila, פותחים אותה ולוחצים &quot;חבר את המכשיר הזה להורה&quot;.</p>
        </div>
      )}

      <div className="devices">
        {devices.map((d) => (
          <DeviceCard
            key={d.id}
            d={d}
            now={now}
            active={editing === d.id}
            onEdit={() => setEditing(editing === d.id ? null : d.id)}
            onLock={(m) => update(d.id, { lock_minutes: m }).catch((e) => setError(e.message))}
          />
        ))}
      </div>

      {editingDevice && (
        <Editor
          key={editingDevice.id + ":" + editingDevice.version}
          device={editingDevice}
          onSave={(settings) => update(editingDevice.id, { settings })}
          onRename={(name) => update(editingDevice.id, { name })}
          onRemove={() => remove(editingDevice.id)}
        />
      )}
    </main>
  );
}

/* ------------------------------------------------------------------ pairing */

function PairDialog({ pair, onClose }: { pair: { code: string; until: number }; onClose: () => void }) {
  const [left, setLeft] = useState(Math.max(0, pair.until - Date.now()));
  useEffect(() => {
    const t = setInterval(() => setLeft(Math.max(0, pair.until - Date.now())), 1000);
    return () => clearInterval(t);
  }, [pair.until]);
  const mm = Math.floor(left / 60000), ss = Math.floor((left % 60000) / 1000);
  return (
    <div className="card pair">
      <div className="pair-code" dir="ltr">{pair.code.slice(0, 4)}-{pair.code.slice(4)}</div>
      <p className="muted">{left > 0 ? `הקוד בתוקף עוד ${mm}:${String(ss).padStart(2, "0")}` : "פג התוקף. בקשו קוד חדש."}</p>
      <div className="pair-steps">
        <div><b>📱 טלפון אנדרואיד</b>
          <ol>
            <li>מתקינים את Veila מ-<a href="/veila.apk">{typeof window !== "undefined" ? window.location.host : ""}/veila.apk</a> ומפעילים אותה בנגישות.</li>
            <li>פותחים את Veila ולוחצים &quot;חבר את המכשיר הזה להורה&quot;.</li>
            <li>מקלידים את הקוד. המכשיר יופיע כאן מיד.</li>
          </ol>
        </div>
        <div><b>💻 מחשב (Chrome / Edge)</b>
          <ol>
            <li>מתקינים את התוסף של Veila (<a href="/computer">הוראות</a>).</li>
            <li>לוחצים על סמל Veila בדפדפן ומקלידים את הקוד.</li>
          </ol>
        </div>
      </div>
      <button className="btn" onClick={onClose}>סגור</button>
    </div>
  );
}

/* ------------------------------------------------------------------ device card */

function DeviceCard({ d, now, active, onEdit, onLock }: {
  d: Device; now: number; active: boolean; onEdit: () => void; onLock: (minutes: number) => void;
}) {
  const r = d.report ?? {};
  const online = now - d.lastSeen < 8 * 60_000;
  const usage = Object.entries(r.usage_min ?? {}).sort((a, b) => b[1] - a[1]);
  const total = usage.reduce((s, [, m]) => s + m, 0);
  const locked = d.lockUntil > now;
  const browser = r.platform === "browser";
  return (
    <div className={`card device ${active ? "active" : ""}`}>
      <div className="device-head">
        <div className="device-icon">{browser ? "💻" : "📱"}</div>
        <div style={{ flex: 1 }}>
          <h3>{d.name}</h3>
          <div className="muted small">
            <span className={`dot ${online ? "on" : ""}`} /> {online ? "מחובר" : `נראה ${ago(d.lastSeen, now)}`}
            {r.model ? ` · ${r.model}` : ""}
          </div>
        </div>
      </div>
      {r.service_on === false && !browser && (
        <div className="alert">⚠ הסינון כבוי במכשיר הזה. צריך להפעיל את Veila בהגדרות הנגישות.</div>
      )}
      {!online && now - d.lastSeen > 60 * 60_000 && (
        <div className="alert soft">המכשיר לא התחבר מעל שעה. ייתכן שהוא כבוי, בלי אינטרנט, או ש-Veila הוסרה.</div>
      )}
      <div className="stats">
        <div><b>{minutes(total)}</b><span>זמן מסך היום</span></div>
        <div><b>{r.blocked_count ?? 0}</b><span>תכנים הוסתרו</span></div>
        <div><b>{d.settings.policy.daily_limit_min ? minutes(d.settings.policy.daily_limit_min) : "—"}</b><span>מגבלה יומית</span></div>
      </div>
      {usage.length > 0 && (
        <div className="usage">
          {usage.slice(0, 4).map(([app, m]) => (
            <div key={app} className="usage-row">
              <span>{app}</span>
              <div className="bar"><i style={{ width: `${Math.min(100, (m / Math.max(...usage.map((u) => u[1]))) * 100)}%` }} /></div>
              <span className="muted">{minutes(m)}</span>
            </div>
          ))}
        </div>
      )}
      <div className="row">
        {locked ? (
          <button className="btn" onClick={() => onLock(0)}>🔓 בטל נעילה ({new Date(d.lockUntil).toLocaleTimeString("he-IL", { hour: "2-digit", minute: "2-digit" })})</button>
        ) : (
          <select className="btn select" value="" onChange={(e) => e.target.value && onLock(Number(e.target.value))}>
            <option value="">🔒 נעל עכשיו…</option>
            <option value="15">ל-15 דקות</option>
            <option value="30">לחצי שעה</option>
            <option value="60">לשעה</option>
            <option value="120">לשעתיים</option>
            <option value="480">ל-8 שעות</option>
          </select>
        )}
        <button className="btn btn-primary" onClick={onEdit}>{active ? "סגור הגדרות" : "⚙ הגדרות"}</button>
      </div>
    </div>
  );
}

/* ------------------------------------------------------------------ editor */

function Editor({ device, onSave, onRename, onRemove }: {
  device: Device;
  onSave: (s: Settings) => Promise<void>;
  onRename: (name: string) => Promise<void>;
  onRemove: () => void;
}) {
  const [s, setS] = useState<Settings>(device.settings);
  const [status, setStatus] = useState<"" | "saving" | "saved" | string>("");
  const p = s.policy;
  const dirty = JSON.stringify(s) !== JSON.stringify(device.settings);
  const apps = useMemo(() => [...new Set([...(device.report?.apps ?? []), ...Object.keys(device.report?.usage_min ?? {})])].sort(), [device.report]);
  const browser = device.report?.platform === "browser";

  const setP = (patch: Partial<DevicePolicy>) => setS((cur) => ({ ...cur, policy: { ...cur.policy, ...patch } }));
  const preset = PRESETS.find((x) => sameRules(x.apply(p), p))?.id ?? "custom";

  async function save() {
    setStatus("saving");
    try {
      await onSave(s);
      setStatus("saved");
    } catch (e) {
      setStatus((e as Error).message);
    }
  }

  return (
    <section className="editor">
      <div className="editor-head">
        <h2>ההגדרות של {device.name}</h2>
        <button className="btn small-btn" onClick={() => { const n = prompt("שם חדש למכשיר", device.name); if (n) onRename(n); }}>✎ שנה שם</button>
      </div>

      <Section title="הגדרה מהירה" hint="נקודת התחלה. אפשר לשנות כל פרט למטה. הרשימות לא נמחקות.">
        <Seg value={preset} options={[...PRESETS.map((x) => [x.id, x.label] as [string, string]), ["custom", "מותאם אישית"]]}
          onChange={(id) => { const x = PRESETS.find((y) => y.id === id); if (x) setS((cur) => ({ ...cur, policy: x.apply(cur.policy) })); }} />
      </Section>

      <Section title="מה לחסום" hint="🖼 = מזוהה גם בתמונות ובסרטונים. השאר לפי מילים.">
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

      <Section title="מילים חסומות" hint="מילה תוסתר בכל מקום שהיא מופיעה, גם בצורה ארוכה יותר. מה שהילד מקליד לא מוסתר.">
        <Chips items={p.blocked_keywords} placeholder="הקלד מילה ולחץ Enter" onChange={(blocked_keywords) => setP({ blocked_keywords })} />
      </Section>

      <Section title="אתרים חסומים" hint="האתר וכל תתי-האתרים שלו נחסמים במסך מלא.">
        <Chips items={p.blocked_domains} placeholder="למשל: tiktok.com" normalize={cleanDomain} onChange={(blocked_domains) => setP({ blocked_domains })} />
      </Section>

      {!browser && (
        <Section title="אפליקציות חסומות" hint="האפליקציה נחסמת במסך מלא כשהיא נפתחת.">
          <Chips items={p.blocked_apps} suggestions={apps} placeholder="בחר או הקלד שם אפליקציה" onChange={(blocked_apps) => setP({ blocked_apps })} />
        </Section>
      )}

      <Section title="תצוגה וביצועים">
        <div className="field">
          <span>עוצמת הטשטוש: {s.blur >= 100 ? "מקסימום" : `${s.blur}%`}</span>
          <input type="range" min={0} max={100} value={s.blur} onChange={(e) => setS({ ...s, blur: Number(e.target.value) })} />
        </div>
        <div className="field">
          <span>מהירות תגובה</span>
          <Seg value={String(s.speed)} options={[["0", "חיסכון"], ["1", "רגיל"], ["2", "מהיר"], ["3", "מקסימלי"]]} onChange={(v) => setS({ ...s, speed: Number(v) })} />
        </div>
        <div className="field">
          <span>הודעת החסימה</span>
          <input className="input" value={p.block_message_he} maxLength={300} onChange={(e) => setP({ block_message_he: e.target.value })} />
        </div>
        <div className="field">
          <span>קוד הורים לניתוק המכשיר (ספרות בלבד, מומלץ)</span>
          <input className="input narrow" inputMode="numeric" value={s.pin} maxLength={12}
            onChange={(e) => setS({ ...s, pin: e.target.value.replace(/\D/g, "") })} placeholder="למשל 4826" />
        </div>
      </Section>

      <div className="danger-zone">
        <button className="btn danger" onClick={onRemove}>הסר מכשיר</button>
      </div>

      <div className={`savebar ${dirty || status ? "show" : ""}`}>
        <span>
          {status === "saving" ? "שומר…" : status === "saved" && !dirty ? "✔ נשמר. יגיע למכשיר תוך כ-3 דקות." : status && status !== "saved" ? `שגיאה: ${status}` : "יש שינויים שלא נשמרו"}
        </span>
        <div className="row">
          {dirty && <button className="btn" onClick={() => { setS(device.settings); setStatus(""); }}>בטל</button>}
          <button className="btn btn-primary" disabled={!dirty || status === "saving"} onClick={save}>שמור ושלח למכשיר</button>
        </div>
      </div>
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

function Seg({ value, options, onChange }: { value: string; options: [string, string][]; onChange: (v: string) => void }) {
  return (
    <div className="seg">
      {options.map(([v, label]) => (
        <button key={v} className={v === value ? "on" : ""} onClick={() => onChange(v)} type="button">{label}</button>
      ))}
    </div>
  );
}

function Chips({ items, onChange, placeholder, suggestions, normalize = (x) => x.trim() }: {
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
