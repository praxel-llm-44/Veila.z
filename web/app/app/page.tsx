"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { api, AuthError, signOut } from "@/lib/client/auth";
import { ago, Editor, minutes, type Report, type Settings } from "@/components/editor";

/* ------------------------------------------------------------------ types */

type Device = { id: string; name: string; platform: "android" | "browser"; report: Report & { version?: number }; last_seen: number };
type Child = {
  id: string;
  name: string;
  kind: "child" | "self";
  color: string;
  settings: Settings;
  version: number;
  lock_until: number;
  pass_until: number;
  pending: Settings | null;
  pending_at: number;
  devices: Device[];
};
type Member = { user_id: string; role: string; name: string; email: string; me: boolean };
type Me = {
  user: { id: string; email: string };
  profile: { name: string; account_type: "parent" | "self"; plan: string; trial_ends_at: string } | null;
  family: { id: string; name: string; members: Member[] } | null;
  children?: Child[];
  activity?: { id: number; child_id: string | null; kind: string; detail: string; created_at: string }[];
};
type Tab = "home" | "activity" | "profile";

const online = (d: Device, now: number) => now - d.last_seen < 8 * 60_000;
const usageOf = (c: Child) => c.devices.reduce((s, d) => s + Object.values(d.report.usage_min ?? {}).reduce((a, b) => a + b, 0), 0);
const clock = (t: number) => new Date(t).toLocaleTimeString("he-IL", { hour: "2-digit", minute: "2-digit" });

/* ------------------------------------------------------------------ page */

export default function AppPage() {
  const router = useRouter();
  const [me, setMe] = useState<Me | null>(null);
  const [error, setError] = useState("");
  const [tab, setTab] = useState<Tab>("home");
  const [open, setOpen] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());

  const fail = useCallback(
    (e: unknown) => {
      if (e instanceof AuthError) router.replace("/login?mode=login");
      else setError((e as Error).message);
    },
    [router],
  );

  const load = useCallback(async () => {
    try {
      const m = await api<Me>("/api/me");
      const invite = sessionStorage.getItem("veila.invite");
      if (invite) {
        sessionStorage.removeItem("veila.invite");
        if (!m.children?.length || m.profile?.account_type !== "parent") {
          setMe(await api<Me>("/api/family/join", { method: "POST", body: { code: invite } }));
          return;
        }
      }
      setMe(m);
      setNow(Date.now());
      setError("");
    } catch (e) {
      fail(e);
    }
  }, [fail]);

  useEffect(() => {
    load();
    const t = setInterval(load, 20_000);
    return () => clearInterval(t);
  }, [load]);

  const patchChild = async (id: string, body: object) => {
    const r = await api<{ child: Child; note: string }>(`/api/children/${id}`, { method: "PUT", body });
    setMe((m) => m && { ...m, children: m.children?.map((c) => (c.id === id ? r.child : c)) });
    return r.note;
  };

  if (!me) return <main className="container page"><div className="loading"><span className="spin" /></div>{error && <p className="err">{error}</p>}</main>;
  if (!me.family) return <Setup email={me.user.email} onDone={setMe} onError={fail} />;

  const self = me.profile?.account_type === "self";
  const children = me.children ?? [];
  const current = children.find((c) => c.id === open) ?? (self ? children[0] : undefined);

  return (
    <main className="container page dash">
      <header className="dash-top rise">
        <div>
          <span className="tag">{self ? "ההגנה שלי" : me.family.name || "המשפחה שלי"}</span>
          <h1>שלום{me.profile?.name ? `, ${me.profile.name}` : ""} 👋</h1>
        </div>
        <nav className="tabs">
          <button className={tab === "home" ? "on" : ""} onClick={() => { setTab("home"); setOpen(null); }}>{self ? "הגדרות" : "ילדים"}</button>
          <button className={tab === "activity" ? "on" : ""} onClick={() => setTab("activity")}>פעילות</button>
          <button className={tab === "profile" ? "on" : ""} onClick={() => setTab("profile")}>פרופיל</button>
        </nav>
      </header>
      {error && <p className="err">{error}</p>}

      {tab === "home" && !current && <ChildrenGrid list={children} now={now} onOpen={setOpen} onAdded={load} onPatch={patchChild} onError={fail} />}
      {tab === "home" && current && (
        <ChildView key={current.id} c={current} now={now} self={self} onBack={self ? undefined : () => setOpen(null)}
          onPatch={(b) => patchChild(current.id, b)} onReload={load} onError={fail} />
      )}
      {tab === "activity" && <Activity me={me} />}
      {tab === "profile" && <Profile me={me} onChange={setMe} onError={fail} />}
    </main>
  );
}

/* ------------------------------------------------------------------ first run */

function Setup({ email, onDone, onError }: { email: string; onDone: (m: Me) => void; onError: (e: unknown) => void }) {
  const [name, setName] = useState("");
  const [type, setType] = useState<"parent" | "self" | null>(null);
  const [busy, setBusy] = useState(false);
  async function go() {
    setBusy(true);
    try {
      onDone(await api<Me>("/api/me", { method: "POST", body: { name, account_type: type } }));
    } catch (e) {
      onError(e);
      setBusy(false);
    }
  }
  return (
    <main className="auth-page">
      <div className="auth-card glass rise wide-card">
        <h1>בואו נכיר</h1>
        <p className="muted">מחוברים בתור <span dir="ltr">{email}</span></p>
        <label className="auth-form">איך לקרוא לך?<input className="input" value={name} onChange={(e) => setName(e.target.value)} placeholder="השם שלך" /></label>
        <p className="label">למי Veila?</p>
        <div className="choice">
          <button className={`choice-card ${type === "parent" ? "on" : ""}`} onClick={() => setType("parent")}>
            <span className="choice-icon">👨‍👩‍👧</span>
            <b>להגנה על הילדים</b>
            <span>מנהלים את הטלפונים והמחשבים של הילדים: סינון, זמן מסך ונעילה מרחוק.</span>
          </button>
          <button className={`choice-card ${type === "self" ? "on" : ""}`} onClick={() => setType("self")}>
            <span className="choice-icon">🧘</span>
            <b>לעצמי</b>
            <span>מסך נקי לעצמך. הקלות בהגנה נכנסות לתוקף רק אחרי שעה, כדי שיהיה קל לעמוד בהחלטה.</span>
          </button>
        </div>
        <button className="btn btn-primary wide" disabled={!type || busy} onClick={go}>{busy ? <span className="spin" /> : "המשך"}</button>
      </div>
    </main>
  );
}

/* ------------------------------------------------------------------ children */

function ChildrenGrid({ list, now, onOpen, onAdded, onPatch, onError }: {
  list: Child[]; now: number; onOpen: (id: string) => void; onAdded: () => void;
  onPatch: (id: string, b: object) => Promise<string>; onError: (e: unknown) => void;
}) {
  const [adding, setAdding] = useState(false);
  return (
    <>
      <div className="kids">
        {list.map((c, i) => {
          const on = c.devices.filter((d) => online(d, now)).length;
          const locked = c.lock_until > now;
          return (
            <div key={c.id} className="kid glass rise" style={{ animationDelay: `${i * 60}ms` }} onClick={() => onOpen(c.id)}>
              <div className="kid-head">
                <Avatar c={c} />
                <div>
                  <h3>{c.name}</h3>
                  <div className="muted small">
                    {c.devices.length === 0 ? "עוד לא חובר מכשיר" : <><span className={`dot ${on ? "on" : ""}`} /> {on ? `${on} מחוברים` : `${c.devices.length} מכשירים`}</>}
                  </div>
                </div>
              </div>
              <div className="kid-stats">
                <div><b>{minutes(usageOf(c))}</b><span>היום</span></div>
                <div><b>{c.devices.reduce((s, d) => s + (d.report.blocked_count ?? 0), 0)}</b><span>הוסתרו</span></div>
              </div>
              {locked && <div className="pill warn">🔒 נעול עד {clock(c.lock_until)}</div>}
              {c.pass_until > now && <div className="pill">⏱ זמן נוסף עד {clock(c.pass_until)}</div>}
              <div className="row" onClick={(e) => e.stopPropagation()}>
                {locked
                  ? <button className="btn small-btn" onClick={() => onPatch(c.id, { lock_minutes: 0 }).catch(onError)}>🔓 שחרר</button>
                  : <button className="btn small-btn" onClick={() => onPatch(c.id, { lock_minutes: 60 }).catch(onError)}>🔒 נעל לשעה</button>}
                <button className="btn small-btn" onClick={() => onPatch(c.id, { pass_minutes: 30 }).catch(onError)}>+30 דק׳</button>
              </div>
            </div>
          );
        })}
        <button className="kid add glass" onClick={() => setAdding(true)}>
          <span className="plus">＋</span>
          <b>הוסף ילד</b>
          <span className="muted small">ומקבלים קוד לחיבור המכשיר שלו</span>
        </button>
      </div>
      {list.length === 0 && (
        <div className="steps glass rise">
          <h3>איך מתחילים?</h3>
          <ol>
            <li>מוסיפים ילד ובוחרים רמת הגנה.</li>
            <li>מקבלים קוד (או שולחים קישור במייל).</li>
            <li>בטלפון של הילד: מתקינים את Veila, לוחצים &quot;הגדרת מכשיר ילד&quot; ומקלידים את הקוד.</li>
          </ol>
        </div>
      )}
      {adding && <AddChild onClose={() => setAdding(false)} onAdded={onAdded} onError={onError} />}
    </>
  );
}

function Avatar({ c, big }: { c: Pick<Child, "name" | "color">; big?: boolean }) {
  return <span className={`avatar ${big ? "big" : ""}`} style={{ background: c.color || "#c6f432" }}>{c.name.trim().slice(0, 1) || "?"}</span>;
}

function AddChild({ onClose, onAdded, onError }: { onClose: () => void; onAdded: () => void; onError: (e: unknown) => void }) {
  const [name, setName] = useState("");
  const [preset, setPreset] = useState("kids");
  const [child, setChild] = useState<Child | null>(null);
  const [busy, setBusy] = useState(false);
  async function create() {
    setBusy(true);
    try {
      const r = await api<{ child: Child }>("/api/children", { method: "POST", body: { name, preset } });
      setChild(r.child);
      onAdded();
    } catch (e) {
      onError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal onClose={onClose}>
      {child ? (
        <ConnectDevice child={child} onError={onError} />
      ) : (
        <>
          <h2>ילד חדש</h2>
          <label className="auth-form">שם<input className="input" autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder="למשל: נועה" /></label>
          <p className="label">רמת הגנה התחלתית</p>
          <div className="choice three">
            {[
              ["kids", "🧒", "ילדים", "הכול חסום, שעות מנוחה 20:30–07:00, שעתיים ביום"],
              ["teens", "🧑", "נוער", "תוכן מיני וסמים חסומים, אלימות מטושטשת, מנוחה מ-23:00"],
              ["basic", "🙂", "בסיסי", "רק עירום, הימורים ופגיעה עצמית"],
            ].map(([id, icon, label, desc]) => (
              <button key={id} className={`choice-card ${preset === id ? "on" : ""}`} onClick={() => setPreset(id)}>
                <span className="choice-icon">{icon}</span><b>{label}</b><span>{desc}</span>
              </button>
            ))}
          </div>
          <p className="muted small">אפשר לשנות כל פרט אחר כך.</p>
          <button className="btn btn-primary wide" disabled={!name.trim() || busy} onClick={create}>{busy ? <span className="spin" /> : "המשך לחיבור מכשיר"}</button>
        </>
      )}
    </Modal>
  );
}

function ConnectDevice({ child, onError }: { child: Pick<Child, "id" | "name">; onError: (e: unknown) => void }) {
  const [code, setCode] = useState<{ code: string; link: string; expires_at: number } | null>(null);
  const [copied, setCopied] = useState("");
  useEffect(() => {
    api<{ code: string; link: string; expires_at: number }>(`/api/children/${child.id}/code`, { method: "POST" }).then(setCode).catch(onError);
  }, [child.id, onError]);
  const copy = (what: string, text: string) => {
    navigator.clipboard.writeText(text);
    setCopied(what);
    setTimeout(() => setCopied(""), 2000);
  };
  const msg = code ? `היי! כדי לחבר את המכשיר ל-Veila: פותחים את הקישור ${code.link} ומתקינים את האפליקציה. אחר כך לוחצים "הגדרת מכשיר ילד" ומקלידים את הקוד ${code.code}` : "";
  return (
    <>
      <h2>חיבור מכשיר של {child.name}</h2>
      <p className="muted">במכשיר של {child.name}: מתקינים את Veila, לוחצים <b>&quot;הגדרת מכשיר ילד&quot;</b> ומקלידים את הקוד.</p>
      {code ? (
        <>
          <button className="code" dir="ltr" onClick={() => copy("code", code.code)} title="העתק">
            {code.code.slice(0, 4)}-{code.code.slice(4)}
          </button>
          <p className="muted small center">{copied === "code" ? "✔ הקוד הועתק" : "הקוד בתוקף 24 שעות ולשימוש אחד"}</p>
          <div className="row center">
            <a className="btn" href={`mailto:?subject=${encodeURIComponent("התקנת Veila")}&body=${encodeURIComponent(msg)}`}>✉️ שלח במייל</a>
            <a className="btn" href={`https://wa.me/?text=${encodeURIComponent(msg)}`} target="_blank" rel="noreferrer">💬 וואטסאפ</a>
            <button className="btn" onClick={() => copy("link", code.link)}>{copied === "link" ? "✔ הועתק" : "🔗 העתק קישור"}</button>
          </div>
          <div className="pair-steps">
            <div><b>📱 אנדרואיד</b><p className="muted small">מורידים מ-<a href="/veila.apk">veila.apk</a>, פותחים ובוחרים &quot;הגדרת מכשיר ילד&quot;.</p></div>
            <div><b>💻 מחשב</b><p className="muted small">מתקינים את <a href="/computer">התוסף ל-Chrome/Edge</a>, לוחצים על הסמל ומקלידים את הקוד.</p></div>
          </div>
        </>
      ) : (
        <div className="loading"><span className="spin" /></div>
      )}
    </>
  );
}

function ChildView({ c, now, self, onBack, onPatch, onReload, onError }: {
  c: Child; now: number; self: boolean; onBack?: () => void;
  onPatch: (b: object) => Promise<string>; onReload: () => void; onError: (e: unknown) => void;
}) {
  const [connect, setConnect] = useState(false);
  const apps = useMemo(() => [...new Set(c.devices.flatMap((d) => [...(d.report.apps ?? []), ...Object.keys(d.report.usage_min ?? {})]))].sort(), [c.devices]);
  const usage = useMemo(() => {
    const m: Record<string, number> = {};
    c.devices.forEach((d) => Object.entries(d.report.usage_min ?? {}).forEach(([a, v]) => (m[a] = (m[a] ?? 0) + v)));
    return Object.entries(m).sort((a, b) => b[1] - a[1]);
  }, [c.devices]);
  const total = usage.reduce((s, [, v]) => s + v, 0);
  const limit = c.settings.policy.daily_limit_min;
  const locked = c.lock_until > now;
  const act = (b: object) => onPatch(b).catch(onError);

  async function removeDevice(d: Device) {
    if (!confirm(`לנתק את ${d.name}? הוא יפסיק לקבל הגדרות.`)) return;
    await api(`/api/devices/${d.id}`, { method: "DELETE" }).catch(onError);
    onReload();
  }
  async function renameDevice(d: Device) {
    const name = prompt("שם למכשיר", d.name);
    if (name) await api(`/api/devices/${d.id}`, { method: "PUT", body: { name } }).catch(onError);
    onReload();
  }
  async function removeChild() {
    if (!confirm(`למחוק את הפרופיל של ${c.name}? המכשירים שלו ינותקו.`)) return;
    await api(`/api/children/${c.id}`, { method: "DELETE" }).catch(onError);
    onBack?.();
    onReload();
  }

  return (
    <div className="child-view rise">
      <div className="child-head glass">
        {onBack && <button className="btn ghost small-btn" onClick={onBack}>→ חזרה</button>}
        <Avatar c={c} big />
        <div className="grow">
          <h2>{self ? "ההגנה שלי" : c.name}</h2>
          <div className="muted small">{c.devices.length ? `${c.devices.length} מכשירים` : "עוד לא חובר מכשיר"}</div>
        </div>
        <div className="ring" style={{ ["--p" as string]: limit ? Math.min(100, (total / limit) * 100) : 0 }}>
          <b>{minutes(total)}</b>
          <span>{limit ? `מתוך ${minutes(limit)}` : "היום"}</span>
        </div>
      </div>

      {c.pending && (
        <div className="notice glass">
          ⏳ יש הקלה בהגנה שתיכנס לתוקף ב-{clock(c.pending_at)}.
          <button className="btn small-btn" onClick={() => act({ cancel_pending: true })}>בטל את השינוי</button>
        </div>
      )}

      {!self && (
        <div className="quick glass">
          <div>
            <b>{locked ? `🔒 נעול עד ${clock(c.lock_until)}` : c.pass_until > now ? `⏱ זמן נוסף עד ${clock(c.pass_until)}` : "פעולות מהירות"}</b>
            <p className="muted small">משפיע על כל המכשירים של {c.name} תוך כ-3 דקות. שיחות טלפון תמיד זמינות.</p>
          </div>
          <div className="row">
            {locked ? <button className="btn btn-primary" onClick={() => act({ lock_minutes: 0 })}>🔓 שחרר נעילה</button> : (
              <select className="btn select" value="" onChange={(e) => e.target.value && act({ lock_minutes: Number(e.target.value) })}>
                <option value="">🔒 נעל עכשיו…</option>
                <option value="15">ל-15 דקות</option>
                <option value="30">לחצי שעה</option>
                <option value="60">לשעה</option>
                <option value="120">לשעתיים</option>
                <option value="720">עד הבוקר (12 שע׳)</option>
              </select>
            )}
            {[15, 30, 60].map((m) => <button key={m} className="btn" onClick={() => act({ pass_minutes: m })}>+{m} דק׳</button>)}
            {c.pass_until > now && <button className="btn ghost" onClick={() => act({ pass_minutes: 0 })}>בטל זמן נוסף</button>}
          </div>
        </div>
      )}

      <div className="two">
        <div className="glass panel">
          <div className="panel-head"><h3>מכשירים</h3><button className="btn small-btn btn-primary" onClick={() => setConnect(true)}>＋ חבר מכשיר</button></div>
          {c.devices.length === 0 && <p className="muted small">לחצו &quot;חבר מכשיר&quot; לקבלת קוד.</p>}
          {c.devices.map((d) => (
            <div key={d.id} className="dev">
              <span className="dev-icon">{d.platform === "browser" ? "💻" : "📱"}</span>
              <div className="grow">
                <b>{d.name}</b>
                <div className="muted small"><span className={`dot ${online(d, now) ? "on" : ""}`} /> {online(d, now) ? "מחובר" : `נראה ${ago(d.last_seen, now)}`}{d.report.model ? ` · ${d.report.model}` : ""}</div>
                {d.report.service_on === false && d.platform === "android" && <div className="alert">⚠ הסינון כבוי במכשיר הזה</div>}
              </div>
              <button className="icon-btn" title="שנה שם" onClick={() => renameDevice(d)}>✎</button>
              <button className="icon-btn" title="נתק" onClick={() => removeDevice(d)}>✕</button>
            </div>
          ))}
        </div>
        <div className="glass panel">
          <h3>זמן מסך היום</h3>
          {usage.length === 0 && <p className="muted small">עוד אין נתונים להיום.</p>}
          {usage.slice(0, 6).map(([app, m]) => (
            <div key={app} className="usage-row">
              <span>{app}</span>
              <div className="bar"><i style={{ width: `${(m / usage[0][1]) * 100}%` }} /></div>
              <span className="muted">{minutes(m)}</span>
            </div>
          ))}
        </div>
      </div>

      <Editor
        key={c.version + ":" + (c.pending ? 1 : 0)}
        title="הגדרות"
        settings={c.pending ?? c.settings}
        apps={apps}
        browser={c.devices.length > 0 && c.devices.every((d) => d.platform === "browser")}
        onSave={(settings) => onPatch({ settings })}
        extra={!self && <div className="danger-zone"><button className="btn danger" onClick={removeChild}>מחק את הפרופיל של {c.name}</button></div>}
      />
      {connect && <Modal onClose={() => setConnect(false)}><ConnectDevice child={c} onError={onError} /></Modal>}
    </div>
  );
}

/* ------------------------------------------------------------------ activity & profile */

function Activity({ me }: { me: Me }) {
  const names = Object.fromEntries((me.children ?? []).map((c) => [c.id, c.name]));
  const icon: Record<string, string> = { lock: "🔒", pass: "⏱", settings: "⚙", device: "📱", child: "🧒", member: "👥", account: "✨" };
  return (
    <div className="glass panel rise">
      <h3>פעילות אחרונה</h3>
      {(me.activity ?? []).length === 0 && <p className="muted small">עוד אין פעילות.</p>}
      <ul className="feed">
        {(me.activity ?? []).map((a) => (
          <li key={a.id}>
            <span className="feed-icon">{icon[a.kind] ?? "•"}</span>
            <div className="grow">{a.detail}{a.child_id && names[a.child_id] && !a.detail.includes(names[a.child_id]) ? ` · ${names[a.child_id]}` : ""}</div>
            <span className="muted small">{ago(Date.parse(a.created_at), Date.now())}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

function Profile({ me, onChange, onError }: { me: Me; onChange: (m: Me) => void; onError: (e: unknown) => void }) {
  const router = useRouter();
  const [name, setName] = useState(me.profile?.name ?? "");
  const [invite, setInvite] = useState<{ code: string; link: string } | null>(null);
  const [join, setJoin] = useState("");
  const daysLeft = Math.max(0, Math.ceil((Date.parse(me.profile?.trial_ends_at ?? "") - Date.now()) / 86_400_000));
  const owner = me.family?.members.find((m) => m.me)?.role === "owner";

  return (
    <div className="profile rise">
      <div className="glass panel">
        <h3>הפרופיל שלי</h3>
        <div className="row nowrap">
          <input className="input" value={name} onChange={(e) => setName(e.target.value)} placeholder="השם שלך" />
          <button className="btn btn-primary" disabled={name === (me.profile?.name ?? "")}
            onClick={() => api<Me>("/api/me", { method: "POST", body: { name } }).then(onChange).catch(onError)}>שמור</button>
        </div>
        <p className="muted small" dir="ltr" style={{ textAlign: "right" }}>{me.user.email}</p>
        <div className="plan">
          <div><b>ניסיון חינם</b><span className="muted small"> · עוד {daysLeft} ימים</span></div>
          <span className="pill">כל התכונות פתוחות</span>
        </div>
        <button className="btn ghost" onClick={async () => { await signOut(); router.replace("/login?mode=login"); }}>התנתק</button>
      </div>

      {me.profile?.account_type === "parent" && (
        <div className="glass panel">
          <h3>הורים במשפחה</h3>
          {me.family?.members.map((m) => (
            <div key={m.user_id} className="dev">
              <span className="avatar" style={{ background: "#7cc8ff" }}>{(m.name || m.email).slice(0, 1).toUpperCase()}</span>
              <div className="grow"><b>{m.name || "הורה"}{m.me ? " (את/ה)" : ""}</b><div className="muted small" dir="ltr" style={{ textAlign: "right" }}>{m.email}</div></div>
              <span className="muted small">{m.role === "owner" ? "בעלים" : "הורה"}</span>
              {!m.me && owner && (
                <button className="icon-btn" title="הסר" onClick={() => confirm(`להסיר את ${m.name || m.email}?`) &&
                  api(`/api/family/members/${m.user_id}`, { method: "DELETE" }).then(() => api<Me>("/api/me")).then(onChange).catch(onError)}>✕</button>
              )}
            </div>
          ))}
          {invite ? (
            <div className="invite">
              <p className="muted small">שלחו את הקישור להורה השני. הוא יירשם או יתחבר ויצטרף למשפחה. בתוקף 7 ימים.</p>
              <div className="code small-code" dir="ltr">{invite.code}</div>
              <div className="row">
                <a className="btn" href={`mailto:?subject=${encodeURIComponent("הצטרפות ל-Veila")}&body=${encodeURIComponent(`הצטרפו לניהול המשפחה ב-Veila: ${invite.link}`)}`}>✉️ שלח במייל</a>
                <a className="btn" target="_blank" rel="noreferrer" href={`https://wa.me/?text=${encodeURIComponent(`הצטרפו לניהול המשפחה ב-Veila: ${invite.link}`)}`}>💬 וואטסאפ</a>
                <button className="btn" onClick={() => navigator.clipboard.writeText(invite.link)}>🔗 העתק</button>
              </div>
            </div>
          ) : (
            <button className="btn btn-primary" onClick={() => api<{ code: string; link: string }>("/api/family/invite", { method: "POST" }).then(setInvite).catch(onError)}>＋ הזמן הורה נוסף</button>
          )}
          <div className="row nowrap join">
            <input className="input" dir="ltr" value={join} onChange={(e) => setJoin(e.target.value.toUpperCase())} placeholder="יש לך קוד הזמנה?" />
            <button className="btn" disabled={join.length < 4} onClick={() => api<Me>("/api/family/join", { method: "POST", body: { code: join } }).then(onChange).catch(onError)}>הצטרף</button>
          </div>
        </div>
      )}
    </div>
  );
}

function Modal({ children, onClose }: { children: React.ReactNode; onClose: () => void }) {
  useEffect(() => {
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", k);
    return () => window.removeEventListener("keydown", k);
  }, [onClose]);
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal glass" onClick={(e) => e.stopPropagation()}>
        <button className="icon-btn close" onClick={onClose}>✕</button>
        {children}
      </div>
    </div>
  );
}
