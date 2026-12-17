import type { Metadata } from "next";
import Link from "next/link";
import "./globals.css";

export const metadata: Metadata = {
  title: "Veila: a clean screen, powered by AI",
  description: "Veila blurs content you chose not to see, the moment it appears.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="he" dir="rtl">
      <body>
        <div className="container">
          <nav className="nav">
            <Link href="/" className="brand">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src="/logo.png" alt="" />
              Veila
            </Link>
            <div className="nav-links">
              <a href="/parent">לוח הורים</a>
              <a href="/veila.apk" download>הורדה לאנדרואיד</a>
              <Link href="/demo">הדגמת חסימה</Link>
            </div>
          </nav>
        </div>
        {children}
        <div className="container">
          <footer>Veila · מסך נקי, בלי לוותר על העולם</footer>
        </div>
      </body>
    </html>
  );
}
