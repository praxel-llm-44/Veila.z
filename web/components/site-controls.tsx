"use client";

import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import { LANGS, LANG_COOKIE, THEME_COOKIE } from "@/lib/i18n/langs";

const YEAR = 60 * 60 * 24 * 365;
const setCookie = (name: string, value: string) => {
  document.cookie = `${name}=${value}; path=/; max-age=${YEAR}; samesite=lax`;
};

/** Light / dark: switches at once on this page, and remembers the choice. */
export function ThemeToggle({ initial, labels }: { initial: "light" | "dark"; labels: { light: string; dark: string } }) {
  const [mode, setMode] = useState(initial);
  const next = mode === "dark" ? "light" : "dark";
  return (
    <button
      type="button"
      className="icon-toggle"
      data-testid="theme-toggle"
      aria-label={next === "light" ? labels.light : labels.dark}
      title={next === "light" ? labels.light : labels.dark}
      onClick={() => {
        document.documentElement.dataset.theme = next;
        setCookie(THEME_COOKIE, next);
        setMode(next);
      }}
    >
      {mode === "dark" ? "☀️" : "🌙"}
    </button>
  );
}

type PickerLabels = { button: string; title: string; search: string; none: string; partial: string; close: string };

/** The language button: opens a small window on the same page with every language, a search box and flags. */
export function LangPicker({ current, labels }: { current: string; labels: PickerLabels }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  const search = useRef<HTMLInputElement>(null);
  const cur = LANGS.find((l) => l.code === current) ?? LANGS[0];

  const list = useMemo(() => {
    const s = q.trim().toLowerCase();
    if (!s) return LANGS;
    return LANGS.filter((l) => l.name.toLowerCase().includes(s) || l.en.toLowerCase().includes(s) || l.code === s);
  }, [q]);

  useEffect(() => {
    if (!open) return;
    search.current?.focus();
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") setOpen(false); };
    window.addEventListener("keydown", onKey);
    document.body.style.overflow = "hidden";
    return () => { window.removeEventListener("keydown", onKey); document.body.style.overflow = ""; };
  }, [open]);

  const choose = (code: string) => {
    setCookie(LANG_COOKIE, code);
    setOpen(false);
    setQ("");
    router.refresh();
  };

  return (
    <>
      <button type="button" className="lang-btn" data-testid="lang-button" aria-label={labels.button} onClick={() => setOpen(true)}>
        <span aria-hidden>{cur.flag}</span>
        <span className="lang-code">{cur.code.toUpperCase()}</span>
      </button>
      {open && (
        <div className="modal-bg lang-bg" onClick={() => setOpen(false)}>
          <div className="lang-pop" role="dialog" aria-modal="true" aria-label={labels.title} data-testid="lang-dialog" onClick={(e) => e.stopPropagation()}>
            <div className="lang-head">
              <b>{labels.title}</b>
              <button type="button" className="icon-btn" aria-label={labels.close} onClick={() => setOpen(false)}>✕</button>
            </div>
            <input
              ref={search}
              className="input"
              type="search"
              placeholder={labels.search}
              aria-label={labels.search}
              value={q}
              onChange={(e) => setQ(e.target.value)}
              onKeyDown={(e) => { if (e.key === "Enter" && list.length === 1) choose(list[0].code); }}
            />
            <ul className="lang-list" data-testid="lang-list">
              {list.map((l) => (
                <li key={l.code}>
                  <button type="button" className={l.code === cur.code ? "on" : ""} onClick={() => choose(l.code)} data-code={l.code}>
                    <span className="flag" aria-hidden>{l.flag}</span>
                    <span className="grow">
                      <span className="lang-name" lang={l.code} dir={l.dir}>{l.name}</span>
                      {l.name !== l.en && <span className="lang-en" lang="en">{l.en}</span>}
                    </span>
                    {!l.full && <span className="lang-partial" title={labels.partial}>EN</span>}
                    {l.code === cur.code && <span aria-hidden>✓</span>}
                  </button>
                </li>
              ))}
              {list.length === 0 && <li className="muted lang-none">{labels.none}</li>}
            </ul>
            <p className="muted small lang-note"><span className="lang-partial">EN</span> {labels.partial}</p>
          </div>
        </div>
      )}
    </>
  );
}
