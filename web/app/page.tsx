import Link from "next/link";

const LAYERS = [
  {
    tag: "AI בתוך המכשיר",
    title: "תמונות וסרטונים",
    text: "עירום, תוכן חושפני, נשק, אלכוהול ומכונות מזל מזוהים ומטושטשים בזמן אמת, בלי לשלוח כלום החוצה.",
  },
  {
    tag: "מילים ואתרים",
    title: "רק מה שבחרתם",
    text: "מילים שתגדירו מוסתרות בכל מקום. מילים כלליות (כמו הימורים) רק בפרסומות, כך שמיילים וחיפושים לא נפגעים.",
  },
  {
    tag: "זמן מסך",
    title: "שעות ומגבלות",
    text: "שעות מנוחה, מגבלה יומית ומגבלה לכל אפליקציה. שיחות טלפון זמינות תמיד.",
  },
  {
    tag: "שליטת הורים",
    title: "מכל מקום",
    text: "מנהלים את הטלפון והמחשב של הילדים מהטלפון שלכם: הגדרות, דוח שימוש ונעילה בלחיצה.",
  },
];

export default function Home() {
  return (
    <main className="container">
      <section className="hero">
        <h1>
          מה שלא רצית לראות, <em>פשוט לא מופיע.</em>
        </h1>
        <p>
          Veila מטשטשת בזמן אמת תמונות, פרסומות ותכנים שאתה או ההורים שלך בחרו לחסום,
          ומסבירה למה. כל השאר נשאר בדיוק כמו שהוא.
        </p>
        <div className="row">
          <a href="/veila.apk" className="btn btn-primary" download>הורד את Veila לאנדרואיד</a>
          <Link href="/parent" className="btn">לוח הורים</Link>
          <Link href="/computer" className="btn">Veila למחשב</Link>
        </div>
      </section>

      <section className="grid-3">
        {LAYERS.map((layer) => (
          <div className="card" key={layer.title}>
            <span className="tag">{layer.tag}</span>
            <h3>{layer.title}</h3>
            <p>{layer.text}</p>
          </div>
        ))}
      </section>
    </main>
  );
}
