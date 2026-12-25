import Link from "next/link";
import { pageTexts } from "@/lib/i18n/server";

export default async function Home() {
  const { shown, m } = await pageTexts();
  const h = m.home;
  return (
    <main className="container" lang={shown.code} dir={shown.dir}>
      <section className="hero">
        <div className="rise">
          <span className="eyebrow">{h.eyebrow}</span>
          <h1>
            {h.title1} <em>{h.title2}</em>
          </h1>
          <p>{h.text}</p>
          <div className="row">
            <Link href="/login" className="btn btn-primary big" data-testid="home-start">{h.start}</Link>
            <Link href="/download" className="btn big" data-testid="home-download">📱 {h.download}</Link>
          </div>
          <div className="trust">{h.trust.map((t) => <span key={t}>✓ {t}</span>)}</div>
        </div>
        <div className="hero-visual" aria-hidden>
          <div className="mock two">
            <div className="mock-screen">
              <div className="mock-row" style={{ width: "60%" }} />
              <div className="mock-img" />
              <div className="mock-row" />
              <div className="mock-row" style={{ width: "80%" }} />
              <div className="mock-img veiled"><span>{h.mock.hidden}</span></div>
              <div className="mock-row" style={{ width: "50%" }} />
            </div>
          </div>
          <div className="mock one">
            <div className="mock-screen">
              <b style={{ fontSize: 14 }}>{h.mock.family}</b>
              <div className="mock-kid"><span className="avatar" style={{ background: "#ddf3ea", color: "#1f6b55" }}>{h.mock.i1}</span>{h.mock.kid1}</div>
              <div className="ring mock-ring" style={{ ["--p" as string]: 70 }}><b>{h.mock.hours}</b><span>{h.mock.of}</span></div>
              <div className="mock-kid"><span className="avatar" style={{ background: "#dcebff", color: "#1d4f91" }}>{h.mock.i2}</span>{h.mock.kid2}</div>
              <div className="mock-btn">{h.mock.more}</div>
            </div>
          </div>
        </div>
      </section>

      <section className="impact" data-testid="impact">
        <h2>{h.impactTitle}</h2>
        <p className="muted">{h.impactSub}</p>
        <div className="impact-grid">
          {h.impact.map((x) => (
            <div className="card impact-card" key={x.label}>
              <b dir="auto">{x.value}</b>
              <span>{x.label}</span>
            </div>
          ))}
        </div>
      </section>

      <section className="features">
        {h.features.map((f, i) => (
          <div className="card rise" key={f.title} style={{ animationDelay: `${i * 70}ms` }}>
            <div className="f-icon">{f.icon}</div>
            <h3>{f.title}</h3>
            <p>{f.text}</p>
          </div>
        ))}
      </section>

      <section className="how">
        <h2>{h.howTitle}</h2>
        <div className="how-steps">
          {h.how.map((s) => <div className="card" key={s.title}><h3>{s.title}</h3><p>{s.text}</p></div>)}
        </div>
      </section>

      <section className="pricing" id="pricing" data-testid="pricing">
        <h2>{h.priceTitle}</h2>
        <p className="muted">{h.priceSub}</p>
        <div className="price-grid">
          <div className="card price-card">
            <h3>{h.trialName}</h3>
            <div className="price"><b>{h.trialPrice}</b><span>{h.trialPer}</span></div>
            <ul>{h.trialItems.map((t) => <li key={t}>✓ {t}</li>)}</ul>
            <Link href="/login" className="btn wide">{h.start}</Link>
          </div>
          <div className="card price-card best">
            <span className="price-badge">{h.planBadge}</span>
            <h3>{h.planName}</h3>
            <div className="price"><b dir="auto">{h.planPrice}</b><span>{h.planPer}</span></div>
            <ul>{h.planItems.map((t) => <li key={t}>✓ {t}</li>)}</ul>
            <Link href="/login" className="btn btn-primary wide">{h.start}</Link>
            <p className="muted small">{h.planNote}</p>
          </div>
        </div>
      </section>

      <section className="cta glass">
        <h2>{h.ctaTitle}</h2>
        <p>{h.ctaText}</p>
        <div className="row center">
          <Link href="/login" className="btn btn-primary big">{h.ctaSignup}</Link>
          <Link href="/download" className="btn big">📱 {h.download}</Link>
        </div>
      </section>
    </main>
  );
}
