"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { CATEGORY_LABELS, type CategoryId, type Policy } from "@/lib/policy";
import { loadPolicy } from "@/lib/storage";

/**
 * A simulation of what the phone does, with the real timings of the design:
 * layer 2 (on-device) decides clear cases in ~80ms; borderline cases are
 * blurred immediately and sent to layer 3 (~200ms), then kept or released.
 * The "images" are abstract gradients: no real content is shown.
 */

type Post = {
  id: number;
  author: string;
  text: string;
  art: string;
  ad?: boolean;
  // What the classifier "sees" in this simulation.
  category: CategoryId | null;
  confidence: number; // 0..1 from the on-device model
};

const POSTS: Post[] = [
  { id: 1, author: "חדשות היום", text: "סיכום אירועי הבוקר בשלוש דקות", art: "linear-gradient(135deg,#60a5fa,#1e3a8a)", category: null, confidence: 0.02 },
  { id: 2, author: "פרסומת · אופנת קיץ", text: "קולקציית בגדי ים חדשה, 50% הנחה", art: "linear-gradient(135deg,#fb7185,#f59e0b)", ad: true, category: "immodest_ads", confidence: 0.94 },
  { id: 3, author: "מתכונים קלים", text: "עוגת שוקולד בעשר דקות", art: "linear-gradient(135deg,#a16207,#451a03)", category: null, confidence: 0.03 },
  { id: 4, author: "חשבון לא מוכר", text: "תמונה שהועלתה עכשיו", art: "linear-gradient(135deg,#f472b6,#7c3aed)", category: "sexual_suggestive", confidence: 0.58 },
  { id: 5, author: "פרסומת · קזינו", text: "הירשם עכשיו וקבל 200 ₪ בונוס", art: "linear-gradient(135deg,#22c55e,#14532d)", ad: true, category: "gambling", confidence: 0.97 },
  { id: 6, author: "טבע ונופים", text: "זריחה מעל הכנרת", art: "linear-gradient(135deg,#fde68a,#f97316)", category: null, confidence: 0.47 },
  { id: 7, author: "סרט חדש בקולנוע", text: "הטריילר הרשמי", art: "linear-gradient(135deg,#7f1d1d,#111827)", category: "gore", confidence: 0.88 },
];

type Verdict = "scanning" | "pending" | "veiled" | "clear" | "dismissed";
type LogLine = { t: number; text: string };

const DEVICE_MS = 80;
const SERVER_MS = 200;
const CLEAR_THRESHOLD = 0.85; // on-device confidence needed to decide alone
const BORDERLINE_FLOOR = 0.35; // below this the on-device model calls it safe

export default function DemoPage() {
  const [policy, setPolicy] = useState<Policy | null>(null);
  const [verdicts, setVerdicts] = useState<Record<number, Verdict>>({});
  const [why, setWhy] = useState<number | null>(null);
  const [log, setLog] = useState<LogLine[]>([]);
  const started = useRef<Set<number>>(new Set());
  const t0 = useRef(0);

  useEffect(() => {
    setPolicy(loadPolicy());
    t0.current = performance.now();
  }, []);

  const addLog = useCallback((text: string) => {
    setLog((l) => [{ t: Math.round(performance.now() - t0.current), text }, ...l].slice(0, 12));
  }, []);

  const scan = useCallback(
    (post: Post) => {
      if (!policy || started.current.has(post.id)) return;
      started.current.add(post.id);
      const set = (v: Verdict) => setVerdicts((s) => ({ ...s, [post.id]: v }));
      const action = post.category ? policy.categories[post.category] : "allow";
      const shouldHide = action !== "allow";

      set("scanning");
      setTimeout(() => {
        // Layer 2: on-device decision.
        if (post.confidence >= CLEAR_THRESHOLD || post.confidence < BORDERLINE_FLOOR) {
          const hide = post.confidence >= CLEAR_THRESHOLD && shouldHide;
          set(hide ? "veiled" : "clear");
          addLog(`פוסט ${post.id}: שכבה 2 החליטה תוך ${DEVICE_MS} מ״ש · ${hide ? "הוסתר" : "תקין"}`);
          return;
        }
        // Borderline: blur first, ask layer 3.
        set("pending");
        addLog(`פוסט ${post.id}: גבולי (${Math.round(post.confidence * 100)}%) · טושטש מיד ונשלח לשכבה 3`);
        setTimeout(() => {
          set(shouldHide ? "veiled" : "clear");
          addLog(`פוסט ${post.id}: שכבה 3 הכריעה תוך ${SERVER_MS} מ״ש · ${shouldHide ? "נשאר מוסתר" : "הטשטוש הוסר"}`);
        }, SERVER_MS);
      }, DEVICE_MS);
    },
    [policy, addLog],
  );

  if (!policy) return null;
  const message = policy.block_message_he;

  return (
    <main className="container page">
      <h1>ככה זה נראה בטלפון</h1>
      <p className="lead">
        גלול בפיד. כל תמונה נבדקת ברגע שהיא נכנסת למסך, לפי{" "}
        <Link href="/rules">הכללים שהגדרת</Link>. התמונות כאן הן צבעים מופשטים, רק להדגמה.
      </p>

      <div className="demo-layout">
        <div className="phone">
          <div className="screen">
            <div className="app-bar">הפיד שלי</div>
            {POSTS.map((post) => (
              <FeedPost
                key={post.id}
                post={post}
                verdict={verdicts[post.id]}
                message={message}
                showWhy={why === post.id}
                mode={policy.mode}
                onVisible={() => scan(post)}
                onBack={() => setVerdicts((s) => ({ ...s, [post.id]: "dismissed" }))}
                onWhy={() => setWhy(why === post.id ? null : post.id)}
              />
            ))}
          </div>
        </div>

        <div className="card">
          <h3>מה קורה מאחורי הקלעים</h3>
          <p style={{ marginBottom: 12 }}>
            מצב: <b>{policy.mode === "parent" ? "הורים" : "שמירה עצמית"}</b>
          </p>
          <ul className="log">
            {log.length === 0 && <li>גלול בפיד כדי לראות את השכבות פועלות…</li>}
            {log.map((line, i) => (
              <li key={i}>
                <b>{line.t} מ״ש</b> · {line.text}
              </li>
            ))}
          </ul>
        </div>
      </div>
    </main>
  );
}

function FeedPost(props: {
  post: Post;
  verdict: Verdict | undefined;
  message: string;
  showWhy: boolean;
  mode: Policy["mode"];
  onVisible: () => void;
  onBack: () => void;
  onWhy: () => void;
}) {
  const { post, verdict, onVisible } = props;
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const io = new IntersectionObserver(
      (entries) => entries.forEach((e) => e.isIntersecting && onVisible()),
      { threshold: 0.2 },
    );
    io.observe(el);
    return () => io.disconnect();
  }, [onVisible]);

  // Until the on-device check has run, media stays blurred ("veil first").
  const hidden = verdict === undefined || verdict === "scanning" || verdict === "pending" || verdict === "veiled";

  if (verdict === "dismissed") {
    return (
      <div className="post">
        <p>התוכן הוסתר · Veila</p>
      </div>
    );
  }

  return (
    <div className="post">
      <h5>{post.author}</h5>
      <p>{post.text}</p>
      <div ref={ref} className={`media ${hidden ? "veiled" : ""}`}>
        {post.ad && <span className="ad-label">ממומן</span>}
        <div className="art" style={{ background: post.art }} />
        {verdict === "pending" && <span className="scan-chip">Veila בודקת…</span>}
        {verdict === "veiled" && post.category && (
          <div className="veil">
            <div className="veil-card">
              <div className="shield">🛡 VEILA</div>
              <p>{props.message}</p>
              <div className="row">
                <button className="primary" onClick={props.onBack}>חזור</button>
                <button onClick={props.onWhy}>למה נחסם?</button>
                {props.mode === "self" && <button onClick={props.onWhy}>זו טעות</button>}
              </div>
              {props.showWhy && (
                <div className="veil-why">קטגוריה: {CATEGORY_LABELS[post.category].he}</div>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
