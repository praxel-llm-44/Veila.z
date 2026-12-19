export const metadata = { title: "Veila למחשב" };

export default function ComputerPage() {
  return (
    <main className="container page" style={{ maxWidth: 820 }}>
      <span className="tag">Windows · Mac · Chromebook</span>
      <h1>Veila למחשב</h1>
      <p className="lead">
        תוסף ל-Chrome ול-Edge עם אותו סינון כמו בטלפון: עירום, תוכן חושפני, נשק, אלכוהול והימורים מוסתרים בתמונות
        ובסרטונים. גם חסימת אתרים ומילים, שעות מנוחה, זמן מסך ונעילה מרחוק מלוח ההורים. התמונות נבדקות במחשב עצמו ולא נשלחות לשום מקום.
      </p>

      <div className="card section">
        <h3>1. הורדה</h3>
        <p className="muted">מורידים את הקובץ ומחלצים אותו לתיקייה קבועה (למשל: מסמכים ← Veila). לא למחוק את התיקייה אחר כך.</p>
        <div className="row" style={{ marginTop: 12 }}><a className="btn btn-primary" href="/veila-extension.zip" download>הורד את התוסף (ZIP)</a></div>
      </div>

      <div className="card section">
        <h3>2. התקנה</h3>
        <ol className="muted steps">
          <li>ב-Chrome פותחים את הכתובת <b dir="ltr">chrome://extensions</b> (ב-Edge: <b dir="ltr">edge://extensions</b>).</li>
          <li>מדליקים את <b>מצב מפתח</b> (Developer mode) בפינה.</li>
          <li>לוחצים <b>טען פריט לא ארוז</b> (Load unpacked) ובוחרים את התיקייה שחילצתם.</li>
          <li>ב&quot;פרטים&quot; של Veila מדליקים <b>אפשר במצב גלישה בסתר</b>, כדי שגם שם יהיה סינון.</li>
          <li>מצמידים את סמל Veila לסרגל (סמל הפאזל ← נעץ).</li>
        </ol>
      </div>

      <div className="card section">
        <h3>3. חיבור ללוח ההורים</h3>
        <ol className="muted steps">
          <li>בחשבון ההורה (<a href="/app">החשבון שלי</a>) בוחרים ילד, לוחצים בלוח ההורים לוחצים <a href="/parent">הוסף מכשיר</a> ומקבלים קוד.quot;חבר מכשירבלוח ההורים לוחצים <a href="/parent">הוסף מכשיר</a> ומקבלים קוד.quot; ומקבלים קוד.</li>
          <li>במחשב של הילד לוחצים על סמל Veila בדפדפן, מקלידים את הקוד ושם למחשב.</li>
          <li>המחשב מופיע בלוח ההורים. משם קובעים הכל, כולל קוד הורים שנדרש כדי לנתק.</li>
        </ol>
      </div>

      <div className="card section">
        <h3>חשוב לדעת</h3>
        <ul className="muted steps">
          <li>התוסף מגן בתוך Chrome/Edge. אם בדפדפן אחר אין תוסף, אין בו סינון. מומלץ לתת לילד חשבון משתמש רגיל (לא מנהל) במחשב ולהשאיר בו רק את Chrome.</li>
          <li>אם התוסף יוסר או ינותק, לוח ההורים יראה שהמחשב &quot;לא התחבר&quot; ותדעו על זה.</li>
          <li>גרסה ל-Chrome Web Store, שמתקינה בלחיצה ונשארת מוגנת מהסרה, בדרך.</li>
        </ul>
      </div>
    </main>
  );
}
