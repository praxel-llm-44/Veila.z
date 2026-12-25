const { chromium } = require("playwright");
(async () => { const b = await chromium.launch(); let bad = 0, n = 0;
 for (const w of [320, 340, 360, 375, 390, 412, 430, 480, 600, 820]) for (const lang of ["ru","fr","de","uk","pt","es","it","tr","he","ar","en","zh","ja"]) for (const signed of [false, true]) {
  const ctx = await b.newContext({ viewport: { width: w, height: 700 } });
  await ctx.addCookies([{ name: "veila_lang", value: lang, url: (process.env.API || "http://localhost:3100") }]); const p = await ctx.newPage();
  if (signed) await p.addInitScript(() => localStorage.setItem("veila.session", JSON.stringify({ access_token: "x", refresh_token: "y", expires_at: Date.now() + 1e9, email: "a@b.c" })));
  await p.goto((process.env.API || "http://localhost:3100") + "/download");
  const r = await p.evaluate(() => { const els = [...document.querySelectorAll(".nav .brand img, .nav-links a, .lang-btn, .icon-toggle")].filter(e => e.getBoundingClientRect().width);
    const bx = els.map(e => e.getBoundingClientRect()); const out = [];
    for (let i = 0; i < bx.length; i++) { if (bx[i].left < 0 || bx[i].right > innerWidth) out.push("off " + els[i].textContent.trim());
      for (let j = i + 1; j < bx.length; j++) if (bx[i].left < bx[j].right - 1 && bx[j].left < bx[i].right - 1 && bx[i].top < bx[j].bottom && bx[j].top < bx[i].bottom) out.push("overlap " + els[i].textContent.trim() + " / " + els[j].textContent.trim()); }
    for (const a of document.querySelectorAll(".nav-links a")) if (a.scrollWidth > a.clientWidth + 1) out.push("cut " + a.textContent);
    return out.concat(document.scrollingElement.scrollWidth > innerWidth + 1 ? ["page wider"] : []); });
  n++; if (r.length) { bad++; console.log(w, lang, signed, r.join("; ")); } await ctx.close(); }
 console.log(`header: ${n} cases, ${bad} bad`); await b.close(); })();
