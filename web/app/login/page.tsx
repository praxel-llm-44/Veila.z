"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { resendConfirm, sendReset, sessionFromHash, setPassword, signIn, signUp, storedSession } from "@/lib/client/auth";

type Mode = "signup" | "login" | "check" | "forgot" | "reset";

export default function LoginPage() {
  return (
    <Suspense>
      <Login />
    </Suspense>
  );
}

function Login() {
  const router = useRouter();
  const q = useSearchParams();
  const [mode, setMode] = useState<Mode>(q.get("mode") === "login" ? "login" : "signup");
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPw] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [info, setInfo] = useState("");

  useEffect(() => {
    const invite = q.get("invite");
    if (invite) sessionStorage.setItem("veila.invite", invite);
    const fromLink = sessionFromHash();
    if (fromLink && q.get("reset")) return setMode("reset");
    if (fromLink || storedSession()) router.replace("/app");
  }, [q, router]);

  async function run(fn: () => Promise<void>) {
    setBusy(true);
    setError("");
    setInfo("");
    try {
      await fn();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const submit = (e: React.FormEvent) => {
    e.preventDefault();
    if (mode === "signup")
      run(async () => {
        if (password.length < 8) throw new Error("סיסמה של 8 תווים לפחות");
        const s = await signUp(email, password, name);
        if (s) router.replace("/app");
        else setMode("check");
      });
    else if (mode === "login") run(async () => { await signIn(email, password); router.replace("/app"); });
    else if (mode === "forgot") run(async () => { await sendReset(email); setInfo("שלחנו קישור לאיפוס הסיסמה. בדקו את המייל."); });
    else if (mode === "reset")
      run(async () => {
        if (password.length < 8) throw new Error("סיסמה של 8 תווים לפחות");
        await setPassword(password);
        router.replace("/app");
      });
  };

  return (
    <main className="auth-page">
      <div className="auth-card glass rise">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/logo.png" alt="" className="auth-logo" />
        {mode === "check" ? (
          <>
            <h1>בדקו את המייל ✉️</h1>
            <p className="muted">
              שלחנו קישור אישור ל-<b dir="ltr">{email}</b>. לוחצים עליו וחוזרים לכאן. לא הגיע? בדקו בספאם.
            </p>
            <button className="btn btn-primary wide" disabled={busy} onClick={() => run(async () => { await signIn(email, password); router.replace("/app"); })}>
              אישרתי, המשך
            </button>
            <button className="btn ghost wide" disabled={busy} onClick={() => run(async () => { await resendConfirm(email); setInfo("נשלח שוב ✔"); })}>
              שלחו לי שוב
            </button>
          </>
        ) : (
          <>
            {q.get("deleted") && mode === "signup" && <p className="ok-box" role="status" data-testid="deleted-note">✔ החשבון נמחק. אפשר לפתוח חשבון חדש.</p>}
            <h1>
              {mode === "signup" ? "מתחילים בחינם" : mode === "login" ? "ברוכים השבים" : mode === "forgot" ? "שכחתי סיסמה" : "סיסמה חדשה"}
            </h1>
            <p className="muted">
              {mode === "signup"
                ? "30 ימי ניסיון חינם, בלי כרטיס אשראי."
                : mode === "login"
                  ? "התחברו כדי לנהל את המכשירים במשפחה."
                  : mode === "forgot"
                    ? "נשלח לכם קישור לבחירת סיסמה חדשה."
                    : "בחרו סיסמה חדשה לחשבון."}
            </p>
            {(mode === "signup" || mode === "login") && (
              <div className="tabs">
                <button className={mode === "signup" ? "on" : ""} onClick={() => setMode("signup")}>הרשמה</button>
                <button className={mode === "login" ? "on" : ""} onClick={() => setMode("login")}>התחברות</button>
              </div>
            )}
            <form onSubmit={submit} className="auth-form">
              {mode === "signup" && (
                <label>שם<input className="input" value={name} onChange={(e) => setName(e.target.value)} placeholder="איך לקרוא לך?" autoComplete="name" /></label>
              )}
              {mode !== "reset" && (
                <label>אימייל<input className="input" type="email" aria-label="אימייל" dir="ltr" required value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" /></label>
              )}
              {mode !== "forgot" && (
                <label>
                  סיסמה
                  <input className="input" type="password" aria-label="סיסמה" dir="ltr" required minLength={mode === "login" ? 1 : 8} value={password}
                    onChange={(e) => setPw(e.target.value)} autoComplete={mode === "login" ? "current-password" : "new-password"} />
                </label>
              )}
              <button className="btn btn-primary wide" disabled={busy}>
                {busy ? <span className="spin" /> : mode === "signup" ? "צור חשבון" : mode === "login" ? "התחבר" : mode === "forgot" ? "שלח קישור" : "שמור סיסמה"}
              </button>
            </form>
            {mode === "login" && <button className="link" onClick={() => setMode("forgot")}>שכחתי סיסמה</button>}
            {mode === "forgot" && <button className="link" onClick={() => setMode("login")}>חזרה להתחברות</button>}
          </>
        )}
        {error && <p className="err">{error}</p>}
        {info && <p className="ok">{info}</p>}
      </div>
    </main>
  );
}
