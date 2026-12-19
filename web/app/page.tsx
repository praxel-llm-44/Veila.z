import Link from "next/link";

const FEATURES = [
  { icon: "🧠", title: "AI בתוך המכשיר", text: "עירום, תוכן חושפני, נשק, אלכוהול והימורים מזוהים בתמונות ובסרטונים ומוסתרים בזמן אמת. שום תמונה לא יוצאת מהמכשיר." },
  { icon: "🔤", title: "מילים ואתרים", text: "מילים שבחרתם מוסתרות בכל מקום. מילים כלליות רק בפרסומות, כך שחיפושים ומיילים לא נפגעים." },
  { icon: "⏰", title: "זמן מסך", text: "שעות מנוחה, מגבלה יומית ומגבלה לכל אפליקציה. שיחות טלפון זמינות תמיד." },
  { icon: "📲", title: "שליטה מרחוק", text: "נועלים, נותנים עוד חצי שעה או משנים הגדרות מהטלפון שלכם. ההורה השני מצטרף בקישור." },
  { icon: "🔐", title: "מוגן מפני עקיפה", text: "במכשיר של הילד האפליקציה נעולה. רק כניסה עם חשבון ההורה פותחת אותה." },
  { icon: "🧘", title: "גם לעצמך", text: "מצב עצמי: מסך נקי בשבילך, והקלות בהגנה נכנסות לתוקף רק אחרי שעה." },
];

export default function Home() {
  return (
    <main className="container">
      <section className="hero">
        <div className="rise">
          <span className="eyebrow">✨ 30 ימי ניסיון חינם · בלי כרטיס אשראי</span>
          <h1>
            מה שלא צריך לראות, <em>פשוט לא מופיע.</em>
          </h1>
          <p>
            Veila מסתירה בזמן אמת תכנים שבחרתם, ונותנת לכם שליטה רגועה בזמן המסך של הילדים, מכל מקום.
          </p>
          <div className="row">
            <Link href="/login" className="btn btn-primary big">מתחילים בחינם</Link>
            <a href="/veila.apk" className="btn big" download>הורדה לאנדרואיד</a>
          </div>
          <div className="trust"><span>✓ עובד בכל האפליקציות</span><span>✓ הזיהוי בתוך המכשיר</span><span>✓ טלפון ומחשב</span></div>
        </div>
        <div className="hero-visual" aria-hidden>
          <div className="mock two">
            <div className="mock-screen">
              <div className="mock-row" style={{ width: "60%" }} />
              <div className="mock-img" />
              <div className="mock-row" />
              <div className="mock-row" style={{ width: "80%" }} />
              <div className="mock-img veiled" />
              <div className="mock-row" style={{ width: "50%" }} />
            </div>
          </div>
          <div className="mock one">
            <div className="mock-screen">
              <b style={{ fontSize: 14 }}>המשפחה שלי</b>
              <div className="mock-kid"><span className="avatar" style={{ background: "#c6f432" }}>נ</span>נועה · מחוברת</div>
              <div className="ring mock-ring"><b>1:24 שע׳</b><span>מתוך שעתיים</span></div>
              <div className="mock-kid"><span className="avatar" style={{ background: "#7cc8ff" }}>א</span>איתי · נעול 🔒</div>
              <div className="mock-btn">+30 דקות לנועה</div>
            </div>
          </div>
        </div>
      </section>

      <section className="features">
        {FEATURES.map((f, i) => (
          <div className="card rise" key={f.title} style={{ animationDelay: `${i * 70}ms` }}>
            <div className="f-icon">{f.icon}</div>
            <h3>{f.title}</h3>
            <p>{f.text}</p>
          </div>
        ))}
      </section>

      <section className="how">
        <h2>מוכנים בשלוש דקות</h2>
        <div className="how-steps">
          <div className="card"><h3>נרשמים</h3><p>יוצרים חשבון הורה ומוסיפים ילד. בוחרים רמת הגנה: ילדים, נוער או בסיסי.</p></div>
          <div className="card"><h3>מחברים מכשיר</h3><p>בטלפון של הילד מתקינים את Veila, לוחצים &quot;הגדרת מכשיר ילד&quot; ומקלידים את הקוד.</p></div>
          <div className="card"><h3>רגועים</h3><p>רואים זמן מסך, נועלים ונותנים עוד זמן מהטלפון שלכם. כל שינוי מגיע תוך דקות.</p></div>
        </div>
      </section>

      <section className="cta glass">
        <h2>מסך נקי מתחיל היום</h2>
        <p>חינם לגמרי בתקופת הניסיון. אפשר לבטל בכל רגע.</p>
        <Link href="/login" className="btn btn-primary big">יצירת חשבון</Link>
      </section>
    </main>
  );
}
