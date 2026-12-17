"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { CATEGORY_IDS, CATEGORY_LABELS, type Action, type Policy } from "@/lib/policy";
import { loadPolicy, savePolicy } from "@/lib/storage";

const EXAMPLES = [
  "זה הטלפון של הבן שלי בן 12. תחסום כל תוכן לא צנוע, אלימות והימורים. טיקטוק חסום לגמרי, יוטיוב מותר רק לשיעורים.",
  "אני רוצה להגן על עצמי מפרסומות לא צנועות ותמונות חושפניות. חדשות וספורט שיישארו רגיל.",
  "Block anything sexual, gore and gambling on my daughter's phone. Allow WhatsApp and school apps.",
];

const ACTION_LABEL: Record<Action, string> = { block: "חסימה", blur: "טשטוש", allow: "מותר" };

export default function RulesPage() {
  const [rules, setRules] = useState("");
  const [policy, setPolicy] = useState<Policy | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    setPolicy(loadPolicy());
  }, []);

  async function compile() {
    setLoading(true);
    setError(null);
    setSaved(false);
    try {
      const res = await fetch("/api/policy/compile", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ rules }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error ?? "Error");
      setPolicy(data.policy);
      savePolicy(data.policy);
      setSaved(true);
    } catch (e) {
      setError(e instanceof Error ? e.message : "משהו השתבש");
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="container page">
      <h1>הכללים שלך</h1>
      <p className="lead">
        כתוב במילים שלך מה לחסום ומה להשאיר. ה-AI יהפוך את זה להגדרות שהטלפון אוכף תוך שבריר שנייה.
      </p>

      <textarea
        value={rules}
        onChange={(e) => setRules(e.target.value)}
        placeholder="לדוגמה: תחסום פרסומות לא צנועות ואלימות, אבל תשאיר סרטוני שיעורים ביוטיוב"
        maxLength={4000}
      />
      <div className="chips">
        {EXAMPLES.map((ex) => (
          <button key={ex} className="chip" onClick={() => setRules(ex)}>
            {ex.length > 48 ? ex.slice(0, 48) + "…" : ex}
          </button>
        ))}
      </div>
      <div className="row">
        <button className="btn btn-primary" onClick={compile} disabled={loading || !rules.trim()}>
          {loading ? "ה-AI מבין את הכללים…" : "צור הגדרות"}
        </button>
        {saved && <Link href="/demo" className="btn">נסה את ההגדרות בהדגמה ←</Link>}
      </div>
      {error && <p className="error">{error}</p>}

      {policy && (
        <section>
          <div className="summary">
            <b>{policy.mode === "parent" ? "מצב הורים" : "שמירה עצמית"}</b>
            {" · "}רגישות: {{ strict: "מחמירה", balanced: "מאוזנת", relaxed: "מקלה" }[policy.sensitivity]}
            <div>{policy.summary_he}</div>
          </div>

          <div className="cat-grid">
            {CATEGORY_IDS.map((id) => {
              const action = policy.categories[id];
              return (
                <div className="cat" key={id}>
                  <span>{CATEGORY_LABELS[id].he}</span>
                  <span className={`badge badge-${action}`}>{ACTION_LABEL[action]}</span>
                </div>
              );
            })}
          </div>

          <div className="lists">
            <ListCard title="אפליקציות חסומות" items={policy.blocked_apps} />
            <ListCard title="אפליקציות מותרות" items={policy.allowed_apps} />
            <ListCard title="אתרים חסומים" items={policy.blocked_domains} />
            <ListCard title="מילים חסומות" items={policy.blocked_keywords} />
          </div>

          <div className="summary">
            <b>ההודעה שתופיע על הטשטוש:</b> {policy.block_message_he}
          </div>

          <details>
            <summary>ההגדרות בפורמט שהטלפון מקבל (JSON)</summary>
            <pre>{JSON.stringify(policy, null, 2)}</pre>
          </details>
        </section>
      )}
    </main>
  );
}

function ListCard({ title, items }: { title: string; items: string[] }) {
  return (
    <div className="card">
      <h4>{title}</h4>
      <div>{items.length ? items.join(" · ") : "—"}</div>
    </div>
  );
}
