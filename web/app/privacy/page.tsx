import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = { title: "מדיניות פרטיות · Veila" };

/** The privacy policy (also the link Google Play asks for). */
export default function Privacy() {
  return (
    <main className="doc glass" dir="rtl">
      <h1>מדיניות פרטיות</h1>
      <p className="muted small">עודכן: דצמבר 2026</p>

      <h2>מה Veila עושה</h2>
      <p>Veila היא אפליקציה להגנה על ילדים ולמסך נקי. היא מסתירה תוכן לא מתאים בטלפון, חוסמת אתרים ואפליקציות שההורים בחרו, ומגבילה זמן מסך.</p>

      <h2>שימוש בשירות הנגישות (Accessibility)</h2>
      <p>כדי לראות מה מוצג במסך ולהסתיר אותו, Veila משתמשת בשירות הנגישות של אנדרואיד. האפליקציה מבקשת את ההרשאה רק אחרי הסבר מלא ובהסכמה מפורשת.</p>
      <ul>
        <li><b>הכול נבדק בתוך הטלפון.</b> הטקסט והתמונות שעל המסך לא נשלחים לשום שרת, גם לא אלינו.</li>
        <li>Veila לא קוראת סיסמאות, לא מקליטה הקלדות ולא שולחת תוכן הודעות או שיחות.</li>
        <li>הדבר היחיד ש-Veila משנה במה שמקלידים: אם הקלידו מילה שההורים חסמו, היא נמחקת.</li>
      </ul>

      <h2>הגנה מפני הסרה (מנהל מכשיר)</h2>
      <p>בטלפון של ילד, ההורה יכול להפעיל את Veila כ&quot;אפליקציית מנהל מכשיר&quot;, כדי שהילד לא יוכל להסיר אותה או לכבות אותה. Veila לא מבקשת דרך זה שום הרשאה נוספת: היא לא יכולה לנעול, למחוק או לשנות את הטלפון. ההורה מכבה את ההגנה בכל רגע ממצב הורה בטלפון, וניתוק המכשיר מהחשבון מכבה אותה לבד.</p>

      <h2>מה נשמר בשרת</h2>
      <ul>
        <li>חשבון ההורה: אימייל, שם, ומשפחה (שמות הילדים שההורים הוסיפו).</li>
        <li>ההגדרות של כל ילד: מה חסום, זמני מסך, מילים, אתרים ואפליקציות.</li>
        <li>לכל מכשיר מחובר: שם המכשיר, הדגם, גרסת האפליקציה, כמה דקות שימוש היום בכל אפליקציה, מספר הדברים שהוסתרו ורשימת האפליקציות המותקנות (כדי שההורה יוכל לבחור אותן).</li>
        <li>בקשות של הילד (למשל &quot;עוד זמן&quot;) ותשובות ההורים.</li>
        <li><b>היסטוריית שימוש</b>, רק אם ההורה הפעיל אותה: באיזו אפליקציה השתמשו, ומתי התחילו וסיימו. נמחקת אחרי 30 יום.</li>
        <li>התראות לדפדפן: כתובת ההתראה של הדפדפן שההורה אישר.</li>
      </ul>

      <h2>מי רואה את המידע</h2>
      <p>רק ההורים במשפחה. המידע לא נמכר, לא משמש לפרסום ולא מועבר לאף אחד. הוא שמור אצל ספקי תשתית (Supabase לאחסון, Vercel לאתר) ומועבר בחיבור מוצפן.</p>
      <p>אם ההורה כותב כללים בשפה חופשית, הטקסט שכתב (בלי שום מידע מהטלפון של הילד) נשלח לשירות בינה מלאכותית (Anthropic) כדי להפוך אותו להגדרות.</p>

      <h2>מחיקה</h2>
      <p>אפשר למחוק את החשבון בכל רגע: באתר (<Link href="/app?tab=profile">פרופיל ← מחיקת החשבון</Link>) או באפליקציה (פרופיל ← מחיקת החשבון). המחיקה מוחקת את החשבון, את הילדים, המכשירים, הבקשות וההיסטוריה. ניתוק מכשיר מוחק את הנתונים שלו מהטלפון.</p>

      <h2>ילדים</h2>
      <p>החשבון נפתח ומנוהל על ידי הורה. הילד לא נרשם ולא מוסר פרטים אישיים.</p>

      <h2>שאלות</h2>
      <p>אפשר לפנות אלינו דרך האתר.</p>

      <h2 dir="ltr" style={{ textAlign: "left" }}>English summary</h2>
      <p dir="ltr" style={{ textAlign: "left" }}>
        Veila is a parental-control and content filter. It uses the Android Accessibility Service, with prominent disclosure and consent, to detect
        and cover unsuitable content on the screen. Screen content is analysed on the device only and never uploaded. The server stores the parent
        account (email, name), each child&apos;s settings, per-device status (model, app version, daily minutes per app, installed app names, blocked count),
        requests, and, only if a parent turns it on, an app usage history kept for 30 days. Data is never sold or shared for advertising. Accounts and
        all their data can be deleted at any time from the website or the app.
      </p>
    </main>
  );
}
