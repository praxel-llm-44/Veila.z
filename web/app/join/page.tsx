"use client";

import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";

export default function JoinPage() {
  return <Suspense><Join /></Suspense>;
}

/** Where the install link a parent sends lands: install Veila on this device, then enter the code. */
function Join() {
  const code = (useSearchParams().get("code") ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  const [android, setAndroid] = useState<boolean | null>(null);
  useEffect(() => setAndroid(/android/i.test(navigator.userAgent)), []);
  const pretty = code.length === 8 ? `${code.slice(0, 4)}-${code.slice(4)}` : code;
  return (
    <main className="auth-page">
      <div className="auth-card glass rise wide-card">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/logo.png" alt="" className="auth-logo" />
        <h1>מחברים את המכשיר ל-Veila</h1>
        <p className="muted">ההורה שלך שלח את הקישור הזה. זה לוקח פחות מ-3 דקות.</p>
        {code && <div className="code" dir="ltr">{pretty}</div>}
        <div className="pair-steps">
          {android !== false && (
            <div>
              <b>📱 בטלפון אנדרואיד</b>
              <ol>
                <li><a href={`/download${code ? `?code=${code}` : ""}`}>מורידים את Veila</a> ומתקינים (אם מופיעה אזהרה: &quot;התקן בכל זאת&quot;).</li>
                <li>פותחים את Veila ולוחצים <b>&quot;הגדרת מכשיר ילד&quot;</b>.</li>
                <li>מקלידים את הקוד{code ? " שלמעלה" : ""} ומפעילים את Veila בהגדרות הנגישות.</li>
              </ol>
              {code && <a className="btn btn-primary wide" href={`veila://join?code=${code}`}>כבר התקנתי · פתח את Veila</a>}
            </div>
          )}
          {android !== true && (
            <div>
              <b>💻 במחשב (Chrome / Edge)</b>
              <ol>
                <li>מתקינים את התוסף לפי <a href="/computer">ההוראות</a>.</li>
                <li>לוחצים על סמל Veila בדפדפן ומקלידים את הקוד.</li>
              </ol>
            </div>
          )}
        </div>
        <a className="btn wide" href={code ? `/download?code=${code}` : "/"}>{code ? "להורדת האפליקציה" : "לדף הבית"}</a>
      </div>
    </main>
  );
}
