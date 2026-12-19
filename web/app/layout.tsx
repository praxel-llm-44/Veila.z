import type { Metadata, Viewport } from "next";
import Link from "next/link";
import "./globals.css";

export const metadata: Metadata = {
  title: "Veila · מסך נקי, משפחה רגועה",
  description: "Veila מסתירה בזמן אמת תוכן שבחרתם לא לראות, ונותנת להורים שליטה בזמן מסך מכל מקום.",
};

export const viewport: Viewport = { themeColor: "#05070a" };

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="he" dir="rtl">
      <head>
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="" />
        {/* eslint-disable-next-line @next/next/no-page-custom-font */}
        <link href="https://fonts.googleapis.com/css2?family=Rubik:wght@400;500;600;700;800&display=swap" rel="stylesheet" />
      </head>
      <body>
        <div className="aurora" aria-hidden><i /><i /><i /></div>
        <div className="container">
          <nav className="nav">
            <Link href="/" className="brand">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src="/logo.png" alt="" />
              Veila
            </Link>
            <div className="nav-links">
              <Link href="/computer" className="hide-sm">למחשב</Link>
              <Link href="/demo" className="hide-sm">הדגמה</Link>
              <Link href="/login?mode=login">כניסה</Link>
              <Link href="/app" className="nav-cta">החשבון שלי</Link>
            </div>
          </nav>
        </div>
        {children}
        <div className="container">
          <footer>Veila · מסך נקי, משפחה רגועה</footer>
        </div>
      </body>
    </html>
  );
}
