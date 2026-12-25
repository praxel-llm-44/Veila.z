import type { Metadata, Viewport } from "next";
import Link from "next/link";
import { NavLinks } from "@/components/nav-links";
import { LangPicker, ThemeToggle } from "@/components/site-controls";
import { pageTexts, theme } from "@/lib/i18n/server";
import "./globals.css";
import "./theme-light.css";

export const metadata: Metadata = {
  title: "Veila · מסך נקי, משפחה רגועה",
  description: "Veila מסתירה בזמן אמת תוכן שבחרתם לא לראות, ונותנת להורים שליטה בזמן מסך מכל מקום.",
};

export const viewport: Viewport = {
  themeColor: [
    { media: "(prefers-color-scheme: dark)", color: "#05070a" },
    { media: "(prefers-color-scheme: light)", color: "#f5f4fa" },
  ],
};

export default async function RootLayout({ children }: { children: React.ReactNode }) {
  const [{ lang, shown, m }, mode] = await Promise.all([pageTexts(), theme()]);
  return (
    <html lang="he" dir="rtl" data-theme={mode}>
      <head>
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="" />
        {/* eslint-disable-next-line @next/next/no-page-custom-font */}
        <link href="https://fonts.googleapis.com/css2?family=Rubik:wght@400;500;600;700;800&display=swap" rel="stylesheet" />
      </head>
      <body>
        <div className="aurora" aria-hidden><i /><i /><i /></div>
        <div className="container" lang={shown.code} dir={shown.dir}>
          <nav className="nav">
            <Link href="/" className="brand">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src="/logo.png" alt="Veila" />
              <span className="brand-name">Veila</span>
            </Link>
            <div className="nav-end">
              <NavLinks t={m.nav} />
              <LangPicker current={lang.code} labels={m.picker} />
              <ThemeToggle initial={mode} labels={m.theme} />
            </div>
          </nav>
        </div>
        {children}
        <div className="container" lang={shown.code} dir={shown.dir}>
          <footer>Veila · {m.footer.tagline} · <a href="/privacy">{m.footer.privacy}</a></footer>
        </div>
      </body>
    </html>
  );
}
