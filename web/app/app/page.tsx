"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { api, AuthError, signOut } from "@/lib/client/auth";
import { disablePush, enablePush, pushState, type PushState } from "@/lib/client/push";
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
  free_until: number;
  pending: Settings | null;
  pending_at: number;
  devices: Device[];
};
type Member = { user_id: string; role: string; name: string; email: string; me: boolean };
type Me = {
  user: { id: string; email: string };
  profile: { name: string; account_type: "parent" | "self"; plan: string; trial_ends_at: string } | null;
  family: { id: string; name: string; members: Member[]; has_pin?: boolean } | null;
  children?: Child[];
  requests?: Req[];
  activity?: { id: number; child_id: string | null; kind: string; detail: string; created_at: string }[];
};
type Req = {
  id: string; child_id: string; child_name: string; kind: "time" | "site" | "app" | "content";
  target: string; status: "pending" | "approved" | "denied"; answer: string; created_at: number;
};
type Tab = "home" | "activity" | "profile";
const PIN_OK = /^\d{4,8}$/;

const online = (d: Device, now: number) => now - d.last_seen < 8 * 60_000;
const usageOf = (c: Child) => c.devices.reduce((s, d) => s + Object.values(d.report.usage_min ?? {}).reduce((a, b) => a + b, 0), 0);
/** A time of day; within the next hour, or not on a whole minute, with seconds (a lock set to the second ends on the second). */
const clock = (t: number) => new Date(t).toLocaleTimeString("he-IL", {
  hour: "2-digit", minute: "2-digit",
  ...(t - Date.now() < 3600_000 && Math.round(t / 1000) % 60 !== 0 ? { second: "2-digit" } : {}),
});

/* ------------------------------------------------------------------ page */

export default function AppPage() {
  const router = useRouter();
  const [me, setMe] = useState<Me | null>(null);
  const [error, setError] = useState("");
  // ?tab=profile (the app's "instant notifications" button opens the site there).
  const [tab, setTab] = useState<Tab>("home");
  useEffect(() => { if (new URLSearchParams(location.search).get("tab") === "profile") setTab("profile"); }, []);
  const [open, setOpen] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const [dbOld, setDbOld] = useState(false);
  useEffect(() => {
    fetch("/api/health").then((r) => r.json()).then((h) => setDbOld(h?.db?.up_to_date === false)).catch(() => {});
  }, []);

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

  // Fresh every few seconds while the page is in front; nothing while it's hidden; at once on return.
  useEffect(() => {
    load();
    const t = setInterval(() => { if (document.visibilityState === "visible") load(); }, 6_000);
    const back = () => { if (document.visibilityState === "visible") load(); };
    document.addEventListener("visibilitychange", back);
    window.addEventListener("focus", back);
    return () => { clearInterval(t); document.removeEventListener("visibilitychange", back); window.removeEventListener("focus", back); };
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
      {dbOld && <p className="err" role="alert">⚠ מסד הנתונים עוד לא עודכן לגרסה הזו, ולכן קוד הורה ובקשות מהילד לא יישמרו. צריך להריץ את קובץ העדכון (SQL) ב-Supabase.</p>}

      {tab === "home" && !self && <Requests list={me.requests ?? []} onDone={load} onError={fail} />}
      {tab === "home" && !self && me.family && !me.family.has_pin && (
        <div className="notice glass">🔑 עוד לא הגדרתם קוד הורה. בעזרתו פותחים את הטלפון של הילד כשהוא נחסם.
          <button className="btn small-btn btn-primary" onClick={() => setTab("profile")}>הגדרת קוד הורה</button>
        </div>
      )}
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
  const [pin, setPin] = useState("");
  const [pin2, setPin2] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");
  const pinReady = type !== "parent" || (PIN_OK.test(pin) && pin === pin2);
  async function go() {
    setBusy(true); setErr("");
    try {
      onDone(await api<Me>("/api/me", { method: "POST", body: { name, account_type: type, ...(type === "parent" ? { pin } : {}) } }));
    } catch (e) {
      setErr(e instanceof Error ? e.message : "משהו השתבש, נסו שוב");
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
        {type === "parent" && (
          <div className="pin-setup">
            <p className="label">🔑 קוד הורה</p>
            <p className="muted small">4–8 ספרות. כשהטלפון של הילד נחסם, מקלידים את הקוד הזה בטלפון שלו כדי לתת עוד זמן או לשנות הגדרות. לא לגלות לילדים!</p>
            <div className="row nowrap">
              <input className="input" type="password" inputMode="numeric" autoComplete="new-password" maxLength={8} value={pin}
                onChange={(e) => setPin(e.target.value.replace(/\D/g, ""))} placeholder="קוד הורה" aria-label="קוד הורה" />
              <input className="input" type="password" inputMode="numeric" autoComplete="new-password" maxLength={8} value={pin2}
                onChange={(e) => setPin2(e.target.value.replace(/\D/g, ""))} placeholder="שוב, לאימות" aria-label="אימות קוד הורה" />
            </div>
            {pin2.length >= 4 && pin !== pin2 && <p className="err small">הקודים לא זהים</p>}
          </div>
        )}
        {err && <p className="err" role="alert">{err}</p>}
        <button className="btn btn-primary wide" disabled={!type || !pinReady || busy} onClick={go}>{busy ? <span className="spin" /> : "המשך"}</button>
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
                    {c.devices.length === 0 ? <span className="warn-text">⚠ לא מחובר: עוד לא חוסם כלום</span> : <><span className={`dot ${on ? "on" : ""}`} /> {on ? `${on} מחוברים` : `${c.devices.length} מכשירים`}</>}
                  </div>
                </div>
              </div>
              <div className="kid-stats">
                <div><b>{minutes(usageOf(c))}</b><span>היום</span></div>
                <div><b>{c.devices.reduce((s, d) => s + (d.report.blocked_count ?? 0), 0)}</b><span>הוסתרו</span></div>
              </div>
              {c.devices.some((d) => d.platform === "android" && d.report.service_on === false)
                ? <div className="pill warn" data-testid="kid-filter-off">⚠ הסינון כבוי בטלפון</div>
                : c.devices.some((d) => d.platform === "android" && d.report.admin_on === false) && <div className="pill warn" data-testid="kid-admin-off">⚠ ההגנה מפני הסרה כבויה</div>}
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
  const [round, setRound] = useState(0);
  useEffect(() => {
    setCode(null);
    api<{ code: string; link: string; expires_at: number }>(`/api/children/${child.id}/code`, { method: "POST" }).then(setCode).catch(onError);
  }, [child.id, onError, round]);
  const expired = code ? code.expires_at < Date.now() : false;
  const copy = (what: string, text: string) => {
    navigator.clipboard?.writeText(text).catch(() => {});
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
          <p className="muted small center">
            {expired ? "⚠ פג התוקף של הקוד. צרו קוד חדש." : `בתוקף עד ${new Date(code.expires_at).toLocaleString("he-IL", { weekday: "short", hour: "2-digit", minute: "2-digit" })} · לשימוש אחד`}
          </p>
          <div className="row center">
            <button className="btn btn-primary" onClick={() => copy("code", `${code.code.slice(0, 4)}-${code.code.slice(4)}`)}>{copied === "code" ? "✔ הקוד הועתק" : "📋 העתק קוד"}</button>
            <button className="btn ghost" onClick={() => setRound((r) => r + 1)}>🔄 צור קוד חדש</button>
          </div>
          <div className="row center">
            <a className="btn" href={`mailto:?subject=${encodeURIComponent("התקנת Veila")}&body=${encodeURIComponent(msg)}`}>✉️ שלח במייל</a>
            <a className="btn" href={`https://wa.me/?text=${encodeURIComponent(msg)}`} target="_blank" rel="noreferrer">💬 וואטסאפ</a>
            <button className="btn" onClick={() => copy("link", code.link)}>{copied === "link" ? "✔ הועתק" : "🔗 העתק קישור"}</button>
          </div>
          <div className="pair-steps">
            <div><b>📱 אנדרואיד</b><p className="muted small">מורידים מ<a href="/download">דף ההורדה</a>, פותחים ובוחרים &quot;הגדרת מכשיר ילד&quot;.</p></div>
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

      {!self && c.devices.length === 0 && (
        <div className="notice glass warn-box" role="status">
          <div>
            <b>⚠ הטלפון של {c.name} עוד לא מחובר</b>
            <p className="small">ההגדרות שקבעתם לא חוסמות כלום עד שמחברים את הטלפון של {c.name}: מתקינים שם את Veila ומקלידים את הקוד.</p>
          </div>
          <button className="btn btn-primary small-btn" onClick={() => setConnect(true)}>📱 חבר את הטלפון</button>
        </div>
      )}
      {c.devices.some((d) => d.platform === "android" && d.report.service_on === false) && (
        <div className="notice glass warn-box" role="alert">
          <div>
            <b>⚠ Veila כבויה בטלפון של {c.name}</b>
            <p className="small">בלי ההפעלה בהגדרות הנגישות אין חסימה. בטלפון: הגדרות ← נגישות ← אפליקציות מותקנות ← Veila ← הפעלה.</p>
          </div>
        </div>
      )}
      {c.devices.some((d) => d.platform === "android" && d.report.service_on !== false && d.report.admin_on === false) && (
        <div className="notice glass warn-box" role="alert" data-testid="admin-off">
          <div>
            <b>⚠ ההגנה מפני הסרה כבויה בטלפון של {c.name}</b>
            <p className="small">בלי ההגנה הילד יכול להסיר את Veila. בטלפון של {c.name}: פותחים את Veila ← &quot;בקשה מההורה / כניסת הורה&quot; ← קוד הורה ← &quot;הפעלת הגנה מפני הסרה&quot;.</p>
          </div>
        </div>
      )}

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
            <p className="muted small">מגיע למכשירים של {c.name} תוך כשנייה כשהמסך שלהם דולק. שיחות טלפון תמיד זמינות.</p>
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
            {[5, 15, 30, 60].map((m) => <button key={m} className="btn" onClick={() => act({ pass_minutes: m })}>+{m} דק׳</button>)}
            {c.pass_until > now && <button className="btn ghost" onClick={() => act({ pass_minutes: 0 })}>בטל זמן נוסף</button>}
          </div>
          <CustomTime locked={locked} onGive={(m) => act({ pass_minutes: m })} onLock={(m) => act({ lock_minutes: m })} />
          <div className="row">
            {c.free_until > now
              ? <><span className="pill warn">⏸ הסינון מושהה עד {clock(c.free_until)}</span><button className="btn ghost small-btn" onClick={() => act({ free_minutes: 0 })}>החזר את הסינון עכשיו</button></>
              : <select className="btn select small-btn" value="" onChange={(e) => e.target.value && act({ free_minutes: Number(e.target.value) })}>
                  <option value="">⏸ השהה סינון תוכן…</option>
                  <option value="10">ל-10 דקות</option>
                  <option value="30">לחצי שעה</option>
                  <option value="60">לשעה</option>
                </select>}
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
                {d.report.service_on !== false && d.report.admin_on === false && d.platform === "android" && <div className="alert">⚠ ההגנה מפני הסרה כבויה במכשיר הזה</div>}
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

      {!self && <History c={c} />}

      <Editor
        key={c.id}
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
  const icon: Record<string, string> = { lock: "🔒", pass: "⏱", settings: "⚙", device: "📱", child: "🧒", member: "👥", account: "✨", request: "🙋", guard: "🛡" };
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

      {me.profile?.account_type === "parent" && <NotifyPanel />}

      {me.profile?.account_type === "parent" && <PinPanel hasPin={!!me.family?.has_pin} onChange={onChange} onError={onError} />}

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
                <button className="btn ghost" onClick={() => api<{ code: string; link: string }>("/api/family/invite", { method: "POST" }).then(setInvite).catch(onError)}>🔄 הזמנה חדשה</button>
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

      <DeleteAccount me={me} />
    </div>
  );
}

/** Deletes this parent's account to start over (types "מחק" to confirm). */
function DeleteAccount({ me }: { me: Me }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [word, setWord] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");
  const alone = (me.family?.members.length ?? 1) <= 1;
  const kids = me.children?.length ?? 0;
  async function remove() {
    setBusy(true); setErr("");
    try {
      await api("/api/me", { method: "DELETE", body: { confirm: word } });
      await signOut().catch(() => {});
      router.replace("/login?mode=signup&deleted=1");
    } catch (e) {
      setErr(e instanceof Error ? e.message : "המחיקה נכשלה");
      setBusy(false);
    }
  }
  return (
    <div className="glass panel danger-zone" data-testid="delete-account">
      <h3>מחיקת החשבון</h3>
      <p className="muted small">מוחק את החשבון שלך לגמרי, כדי שאפשר יהיה לפתוח חשבון חדש (גם עם אותו אימייל).</p>
      <button className="btn danger" onClick={() => setOpen(true)}>מחק את החשבון שלי</button>
      {open && (
        <div className="modal-bg" onClick={() => !busy && setOpen(false)}>
          <div className="modal glass" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="מחיקת החשבון">
            <h3>למחוק את החשבון?</h3>
            {alone ? (
              <p>זה ימחק את החשבון{kids ? `, ${kids === 1 ? "את הפרופיל של הילד" : `את ${kids} הפרופילים של הילדים`}, את כל ההגדרות וההיסטוריה` : " ואת כל ההגדרות"}. הטלפונים של הילדים ישתחררו מהשליטה בבדיקה הבאה שלהם. אי אפשר לבטל את זה.</p>
            ) : (
              <p>רק את/ה תצא/י מהמשפחה והחשבון שלך יימחק. ההורים האחרים והילדים נשארים כמו שהם.</p>
            )}
            <label className="field">כדי לאשר, הקלידו: <b>מחק</b>
              <input className="input" aria-label="הקלידו מחק לאישור" value={word} onChange={(e) => setWord(e.target.value)} autoFocus />
            </label>
            {err && <p className="err" role="alert">{err}</p>}
            <div className="row">
              <button className="btn" disabled={busy} onClick={() => setOpen(false)}>ביטול</button>
              <button className="btn danger" disabled={word.trim() !== "מחק" || busy} onClick={remove} data-testid="delete-confirm">
                {busy ? <span className="spin" /> : "מחק לצמיתות"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/** Instant notifications on this phone or computer when a child asks for something. */
function NotifyPanel() {
  const [st, setSt] = useState<PushState | "busy">("busy");
  const [err, setErr] = useState("");
  useEffect(() => { pushState().then(setSt, () => setSt("unsupported")); }, []);
  const run = (f: () => Promise<PushState>) => { setSt("busy"); setErr(""); f().then(setSt, (e) => { setErr(e instanceof Error ? e.message : "לא הצליח"); setSt("off"); }); };
  const text: Record<string, string> = {
    on: "✔ פעיל במכשיר הזה. כשילד מבקש משהו, מגיעה התראה מיד, גם כשהאתר סגור.",
    off: "כשילד מבקש עוד זמן או גישה, תקבלו התראה מיד בטלפון הזה.",
    blocked: "ההתראות חסומות בדפדפן. פותחים את הגדרות האתר (🔒 ליד הכתובת) ← התראות ← אפשר.",
    unsupported: "הדפדפן הזה לא תומך בהתראות. בטלפון: פותחים את האתר בכרום או בסמסונג אינטרנט.",
    unavailable: "התראות מיידיות עוד לא הופעלו בשרת.",
    busy: "…",
  };
  return (
    <div className="glass panel" data-testid="notify-panel">
      <h3>🔔 התראות מיידיות</h3>
      <p className="muted small" role="status">{text[st]}</p>
      {err && <p className="err" role="alert">{err}</p>}
      {st === "off" && <button className="btn btn-primary" onClick={() => run(enablePush)}>הפעל התראות במכשיר הזה</button>}
      {st === "on" && <button className="btn ghost" onClick={() => run(disablePush)}>כבה במכשיר הזה</button>}
    </div>
  );
}

function PinPanel({ hasPin, onChange }: { hasPin: boolean; onChange: (m: Me) => void; onError: (e: unknown) => void }) {
  const [pin, setPin] = useState("");
  const [pin2, setPin2] = useState("");
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");
  const ok = PIN_OK.test(pin) && pin === pin2;
  async function save() {
    setBusy(true); setErr(""); setDone(false);
    try {
      const m = await api<Me>("/api/me", { method: "POST", body: { pin } });
      if (!m.family?.has_pin) throw new Error("הקוד לא נשמר בשרת. נסו שוב בעוד רגע.");
      onChange(m);
      setPin(""); setPin2(""); setDone(true);
    } catch (e) {
      setErr(e instanceof Error ? e.message : "השמירה נכשלה");
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="glass panel" id="pin">
      <h3>🔑 קוד הורה</h3>
      <p className={`small ${hasPin ? "ok" : "warn-text"}`}>{hasPin ? "✔ קוד הורה מוגדר" : "⚠ עוד לא הוגדר קוד הורה"}</p>
      <p className="muted small">
        כשהטלפון של הילד נחסם, לוחצים שם &quot;קבלת רשות מההורה&quot; ומקלידים את הקוד: אפשר לתת עוד זמן, לשחרר חסימה או לשנות הגדרות ישר מהטלפון של הילד.
      </p>
      <div className="row nowrap">
        <input className="input" type="password" inputMode="numeric" autoComplete="new-password" maxLength={8} value={pin}
          onChange={(e) => { setPin(e.target.value.replace(/\D/g, "")); setDone(false); setErr(""); }} placeholder={hasPin ? "קוד חדש" : "קוד הורה (4–8 ספרות)"} aria-label="קוד הורה חדש" />
        <input className="input" type="password" inputMode="numeric" autoComplete="new-password" maxLength={8} value={pin2}
          onChange={(e) => { setPin2(e.target.value.replace(/\D/g, "")); setErr(""); }} placeholder="שוב, לאימות" aria-label="אימות קוד הורה"
          onKeyDown={(e) => e.key === "Enter" && ok && !busy && save()} />
        <button className="btn btn-primary" disabled={!ok || busy} onClick={save}>{busy ? <span className="spin" /> : hasPin ? "החלף" : "שמור"}</button>
      </div>
      {pin.length > 0 && pin.length < 4 && <p className="muted small">לפחות 4 ספרות</p>}
      {pin2.length >= 4 && pin !== pin2 && <p className="err small">הקודים לא זהים</p>}
      {err && <p className="err small" role="alert">{err}</p>}
      {done && <p className="ok small" role="status">✔ הקוד נשמר. הוא יגיע לטלפונים של הילדים בסנכרון הבא (עד כמה דקות).</p>}
    </div>
  );
}

/** Minutes and seconds the parent types, as minutes (4 min 30 s = 4.5). Null when not a usable time. */
function typedMinutes(min: string, sec: string, max = 24 * 60): number | null {
  const m = min.trim().replace(",", "."), s = sec.trim().replace(",", ".");
  if (!m && !s) return null;
  const mv = m ? Number(m) : 0, sv = s ? Number(s) : 0;
  if (!Number.isFinite(mv) || !Number.isFinite(sv) || mv < 0 || sv < 0) return null;
  const secs = Math.round(mv * 60 + sv);
  if (secs < 1 || secs > max * 60) return null;
  return secs / 60;
}

/** "5 דקות", "4 דקות ו-30 שניות", "45 שניות", "שעה ו-10 דקות". */
function durationText(min: number): string {
  const secs = Math.round(min * 60);
  const h = Math.floor(secs / 3600), m = Math.floor((secs % 3600) / 60), s = secs % 60;
  const parts: string[] = [];
  if (h) parts.push(h === 1 ? "שעה" : h === 2 ? "שעתיים" : `${h} שעות`);
  if (m) parts.push(m === 1 ? "דקה" : `${m} דקות`);
  if (s) parts.push(`${s} שניות`);
  if (!parts.length) return "0 שניות";
  return parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(", ")} ו-${parts[parts.length - 1]}`;
}

/** Any time, to the second: give extra time or lock for exactly that long. */
function CustomTime({ locked, onGive, onLock, onlyGive = false, giveLabel = "⏱ תן" }: {
  locked?: boolean; onGive: (m: number) => void; onLock?: (m: number) => void; onlyGive?: boolean; giveLabel?: string;
}) {
  const [min, setMin] = useState("");
  const [sec, setSec] = useState("");
  const [err, setErr] = useState("");
  function run(f: (m: number) => void, max: number) {
    const v = typedMinutes(min, sec, max);
    if (v == null) { setErr(`כתבו כמה דקות ו/או שניות (עד ${durationText(max)})`); return; }
    setErr(""); setMin(""); setSec("");
    f(v);
  }
  return (
    <div className="custom-time" data-testid="custom-time">
      <span className="muted small">זמן אחר:</span>
      <input className="input num" inputMode="decimal" placeholder="דקות" aria-label="דקות" value={min} onChange={(e) => setMin(e.target.value)} />
      <input className="input num" inputMode="numeric" placeholder="שניות" aria-label="שניות" value={sec} onChange={(e) => setSec(e.target.value)} />
      <button className="btn small-btn btn-primary" onClick={() => run(onGive, 24 * 60)}>{giveLabel}</button>
      {!onlyGive && !locked && onLock && <button className="btn small-btn" onClick={() => run(onLock, 7 * 24 * 60)}>🔒 נעל</button>}
      {err && <span className="err small" role="alert">{err}</span>}
    </div>
  );
}

type Session = { app: string; start: number; end: number; device: string };

/** The child's usage history: which apps, from when to when. Only while the parent has it on. */
function History({ c }: { c: Child }) {
  const on = (c.pending ?? c.settings).history === true;
  const [day, setDay] = useState(0);
  const [list, setList] = useState<Session[] | null>(null);
  const [err, setErr] = useState("");
  useEffect(() => {
    if (!on) return;
    let live = true;
    const load = () => {
      const start = new Date(); start.setHours(0, 0, 0, 0); start.setDate(start.getDate() - day);
      const end = new Date(start); end.setDate(end.getDate() + 1);
      api<{ sessions: Session[] }>(`/api/children/${c.id}/history?from=${start.getTime()}&to=${end.getTime()}`)
        .then((r) => live && (setList(r.sessions), setErr("")))
        .catch((e) => live && setErr(e instanceof Error ? e.message : "שגיאה"));
    };
    load();
    const t = setInterval(() => document.visibilityState === "visible" && load(), 30_000);
    return () => { live = false; clearInterval(t); };
  }, [on, day, c.id]);
  if (!on) return null;
  const hm = (t: number) => new Date(t).toLocaleTimeString("he-IL", { hour: "2-digit", minute: "2-digit" });
  const days = ["היום", "אתמול", ...[2, 3, 4, 5, 6].map((n) => { const d = new Date(); d.setDate(d.getDate() - n); return d.toLocaleDateString("he-IL", { weekday: "short", day: "numeric" }); })];
  const sessions = list ?? [];
  const first = sessions.length ? Math.min(...sessions.map((x) => x.start)) : 0;
  const last = sessions.length ? Math.max(...sessions.map((x) => x.end)) : 0;
  const total = sessions.reduce((a, x) => a + (x.end - x.start), 0);
  return (
    <div className="glass panel history" data-testid="history">
      <div className="panel-head"><h3>📊 היסטוריית שימוש</h3></div>
      <div className="days hist-days">
        {days.map((d, i) => <button key={i} className={`day ${i === day ? "on" : ""}`} onClick={() => { setDay(i); setList(null); }}>{d}</button>)}
      </div>
      {err && <p className="err small">{err}</p>}
      {list == null && !err && <div className="loading"><span className="spin" /></div>}
      {list != null && sessions.length === 0 && <p className="muted small">אין שימוש שנשמר ביום הזה. ההיסטוריה נשמרת מהרגע שהפעלתם אותה.</p>}
      {sessions.length > 0 && (
        <p className="small hist-sum">התחיל ב-<b>{hm(first)}</b> · סיים ב-<b>{hm(last)}</b> · סה״כ <b>{minutes(Math.round(total / 60000))}</b></p>
      )}
      <ul className="hist-list">
        {sessions.slice(0, 300).map((x, i) => (
          <li key={i}>
            <span className="hist-time" dir="ltr">{hm(x.start)}–{hm(x.end)}</span>
            <span className="grow" dir="auto">{x.app}</span>
            <span className="muted small">{durationText(Math.max(1, Math.round((x.end - x.start) / 1000)) / 60)}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

const REQ_TEXT: Record<Req["kind"], string> = { time: "מבקש עוד זמן", site: "מבקש לפתוח אתר", app: "מבקש לפתוח אפליקציה", content: "מבקש לראות תוכן שנחסם" };

function Requests({ list, onDone, onError }: { list: Req[]; onDone: () => void; onError: (e: unknown) => void }) {
  const pending = list.filter((r) => r.status === "pending");
  const [busy, setBusy] = useState("");
  if (!pending.length) return null;
  async function answer(r: Req, approve: boolean, minutes?: number) {
    setBusy(r.id);
    try {
      await api(`/api/requests/${r.id}`, { method: "POST", body: { approve, minutes } });
      onDone();
    } catch (e) {
      onError(e);
    } finally {
      setBusy("");
    }
  }
  return (
    <div className="requests glass rise">
      <h3>🙋 בקשות ממתינות ({pending.length})</h3>
      {pending.map((r) => (
        <div key={r.id} className="req">
          <div className="grow">
            <b>{r.child_name || "הילד"} {REQ_TEXT[r.kind]}</b>
            {r.target && <div className="muted small" dir="auto">{r.target}</div>}
            <div className="muted small">{ago(r.created_at, Date.now())}</div>
          </div>
          <div className="row">
            {r.kind === "site" || r.kind === "app"
              ? <button className="btn btn-primary small-btn" disabled={busy === r.id} onClick={() => answer(r, true)}>✔ אשר</button>
              : [15, 30, 60].map((m) => (
                  <button key={m} className="btn btn-primary small-btn" disabled={busy === r.id} onClick={() => answer(r, true, m)}>✔ {m} דק׳</button>
                ))}
            <button className="btn ghost small-btn" disabled={busy === r.id} onClick={() => answer(r, false)}>✕ דחה</button>
          </div>
          {(r.kind === "time" || r.kind === "content") && (
            <CustomTime onlyGive giveLabel="✔ אשר" onGive={(m) => answer(r, true, m)} />
          )}
        </div>
      ))}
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
