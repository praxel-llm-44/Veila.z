import Link from "next/link";
import info from "@/lib/apk-info.json";
import { pageTexts } from "@/lib/i18n/server";
import { APP_VERSION } from "@/lib/version";

export const metadata = { title: "Veila · Android" };

/** The page before the download: what the file is, how to install or update, then the button. */
export default async function Download({ searchParams }: { searchParams: Promise<{ code?: string }> }) {
  const { shown, m } = await pageTexts();
  const d = m.dl;
  const { code } = await searchParams;
  // Connection codes are 8 letters and digits (shown as ABCD-1234); anything else is not shown.
  const raw = (code ?? "").toUpperCase().replace(/-/g, "");
  const pairCode = /^[A-Z0-9]{8}$/.test(raw) ? `${raw.slice(0, 4)}-${raw.slice(4)}` : "";
  const mb = info.bytes ? (info.bytes / 1_048_576).toLocaleString(shown.code, { maximumFractionDigits: 1 }) + " MB" : "";
  const date = info.built ? new Date(info.built).toLocaleDateString(shown.code, { day: "numeric", month: "long", year: "numeric" }) : "";
  return (
    <main className="container download" lang={shown.code} dir={shown.dir}>
      <section className="dl-hero card rise">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/logo.png" alt="" className="dl-logo" />
        <h1>{d.title}</h1>
        <p className="muted">{d.sub}</p>
        <dl className="dl-facts">
          <div><dt>{d.version}</dt><dd dir="ltr">{APP_VERSION}</dd></div>
          {mb && <div><dt>{d.size}</dt><dd dir="ltr">{mb}</dd></div>}
          {date && <div><dt>{d.updated}</dt><dd>{date}</dd></div>}
          <div><dt>{d.requires}</dt><dd>{d.android}</dd></div>
        </dl>
        {pairCode && <p className="dl-code" data-testid="dl-code">{d.yourCode} <b dir="ltr">{pairCode}</b></p>}
        <a href="/veila.apk" download className="btn btn-primary big dl-btn" data-testid="dl-button">{d.button}</a>
      </section>

      <section className="dl-grid">
        <div className="card">
          <h2>{d.newTitle}</h2>
          <ol>{d.newSteps.map((s) => <li key={s}>{s}</li>)}</ol>
        </div>
        <div className="card">
          <h2>{d.updTitle}</h2>
          <ol>{d.updSteps.map((s) => <li key={s}>{s}</li>)}</ol>
        </div>
      </section>

      <section className="card dl-news">
        <h2>{d.newsTitle} <span className="pill" dir="ltr">{APP_VERSION}</span></h2>
        <ul>{d.news.map((s) => <li key={s}>✨ {s}</li>)}</ul>
      </section>

      <section className="dl-foot">
        {info.sha256 && (
          <details>
            <summary className="muted small">{d.check}</summary>
            <code className="sha" dir="ltr">{info.sha256}</code>
          </details>
        )}
        <p className="muted">{d.computer} <Link href="/computer">{d.computerLink}</Link></p>
      </section>
    </main>
  );
}
