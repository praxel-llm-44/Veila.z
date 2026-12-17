import Link from "next/link";

const LAYERS = [
  {
    tag: "שכבה 1 · מיידי",
    title: "מסנן רשת",
    text: "אתרים ושרתי פרסומות בעייתיים נחסמים עוד לפני שהם נטענים.",
  },
  {
    tag: "שכבה 2 · ~0.1 שנ׳",
    title: "AI בתוך הטלפון",
    text: "מזהה תוכן חמור וברור ומטשטש אותו מיד, בלי אינטרנט ובלי לשלוח כלום החוצה.",
  },
  {
    tag: "שכבה 3 · ~0.2 שנ׳",
    title: "שרת זיהוי מהיר",
    text: "מכריע במקרים גבוליים כשהם כבר מטושטשים, כך שאין רגע של חשיפה.",
  },
  {
    tag: "שכבה 4 · ברקע",
    title: "המוח",
    text: "מבין כללים שכתבת בשפה חופשית, הופך אותם להגדרות, ומשפר את הסינון לאורך זמן.",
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
          <Link href="/rules" className="btn">כתוב את הכללים שלך</Link>
          <Link href="/demo" className="btn">ראה איך זה נראה</Link>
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
