// v0.11 site: languages (picker with search and flags), light/dark, opening page with prices, download page.
const APP_V = require("fs").readFileSync(require("path").join(__dirname, "../lib/version.ts"), "utf8").match(/APP_VERSION = "([^"]+)"/)[1];
const { chromium } = require("playwright");
const API = process.env.API || "http://localhost:3100";
let n = 0, fails = 0;
const ok = (c, m) => { n++; if (!c) { fails++; if (fails < 80) console.log("✘ " + m); } };
const LANGS = require("fs").readFileSync((process.env.LANGS_TS || __dirname + "/../lib/i18n/langs.ts"), "utf8");
const codes = [...LANGS.matchAll(/code: "([a-z]+)"/g)].map((m) => m[1]);
const full = [...LANGS.matchAll(/code: "([a-z]+)".*full: true/g)].map((m) => m[1]);
const rtl = [...LANGS.matchAll(/code: "([a-z]+)".*dir: "rtl"/g)].map((m) => m[1]);

async function audit(p, tag) {
  const vw = p.viewportSize().width;
  const r = await p.evaluate(() => {
    const out = { overflow: document.scrollingElement.scrollWidth - innerWidth, small: [], covered: [] };
    const scope = document.querySelector(".lang-pop") || document;
    for (const el of scope.querySelectorAll("button, a[href], input:not([type=hidden]), summary")) {
      const b = el.getBoundingClientRect(); const cs = getComputedStyle(el);
      if (!b.width || cs.visibility === "hidden" || el.closest("[aria-hidden=true]")) continue;
      if (el.closest("footer") || el.closest("details:not([open])") && el.tagName !== "SUMMARY") continue;
      if (b.height < 30 && !el.closest(".lang-list") && el.tagName !== "SUMMARY") out.small.push((el.textContent || el.getAttribute("aria-label") || "").trim().slice(0, 30) + " " + Math.round(b.height));
      if (b.right > innerWidth + 1 || b.left < -1) out.small.push("off-screen: " + (el.textContent || "").trim().slice(0, 30));
    }
    return out;
  });
  ok(r.overflow <= 1, `${tag}: no sideways scroll (${r.overflow}px)`);
  ok(r.small.length === 0, `${tag}: controls big enough and on screen ${JSON.stringify(r.small.slice(0, 4))}`);
}

(async () => {
  const b = await chromium.launch();
  const errs = [];
  const sizes = [["d", 1280, 860], ["t", 820, 1180], ["m", 390, 844], ["s", 360, 640], ["x", 320, 568]];
  for (const [tag, w, h] of sizes) {
    for (const theme of ["dark", "light"]) {
      const ctx = await b.newContext({ viewport: { width: w, height: h } });
      if (theme === "light") await ctx.addCookies([{ name: "veila_theme", value: "light", url: API }]);
      const p = await ctx.newPage();
      p.on("pageerror", (e) => errs.push(`${tag}/${theme}: ${e.message}`));
      const T = `${tag}/${theme}`;
      await p.goto(API + "/");
      ok(await p.evaluate(() => document.documentElement.dataset.theme) === theme, `${T}: page in ${theme}`);
      const bg = await p.evaluate(() => getComputedStyle(document.body).backgroundColor);
      ok(theme === "light" ? bg === "rgb(245, 244, 250)" : bg === "rgb(5, 7, 10)", `${T}: background ${bg}`);
      // The opening page: prices, numbers, and a download button that goes to the download page (no direct file).
      ok(await p.locator('[data-testid=pricing]').isVisible(), `${T}: prices shown`);
      ok((await p.locator('[data-testid=pricing]').textContent()).includes("19 ₪"), `${T}: family price 19 ₪`);
      ok(await p.locator('[data-testid=impact] .impact-card').count() === 4, `${T}: four impact numbers`);
      ok(await p.locator('a[href="/veila.apk"]').count() === 0, `${T}: no direct download on the opening page`);
      ok(await p.locator('[data-testid=home-download]').getAttribute("href") === "/download", `${T}: download button opens the download page`);
      ok(await p.evaluate(() => { const i = document.querySelector(".brand img"); return parseFloat(getComputedStyle(i).borderTopLeftRadius) >= 7; }), `${T}: logo corners rounded`);
      await audit(p, `${T} home`);
      // Theme button flips and is remembered.
      await p.click("[data-testid=theme-toggle]");
      const other = theme === "dark" ? "light" : "dark";
      ok(await p.evaluate(() => document.documentElement.dataset.theme) === other, `${T}: toggle switches to ${other}`);
      await p.reload();
      ok(await p.evaluate(() => document.documentElement.dataset.theme) === other, `${T}: ${other} kept after reload`);
      await p.click("[data-testid=theme-toggle]");
      ok(await p.evaluate(() => document.documentElement.dataset.theme) === theme, `${T}: toggles back`);
      // Download page.
      await p.click("[data-testid=home-download]"); await p.waitForURL("**/download");
      const dl = p.locator("[data-testid=dl-button]");
      ok(await dl.getAttribute("href") === "/veila.apk" && (await dl.getAttribute("download")) !== null, `${T}: download page has the file button`);
      ok((await p.textContent("main")).includes(APP_V), `${T}: version shown (${APP_V})`);
      ok(/\d+(\.\d)? MB/.test(await p.textContent(".dl-facts")), `${T}: size shown`);
      ok(await p.locator(".dl-grid ol li").count() === 7, `${T}: install and update steps`);
      await audit(p, `${T} download`);
      await p.goto(API + "/download?code=abcd1234");
      ok((await p.textContent("[data-testid=dl-code]")).includes("ABCD-1234"), `${T}: pairing code on the download page`);
      await p.goto(API + "/download?code=<script>");
      ok(await p.locator("[data-testid=dl-code]").count() === 0, `${T}: bad code not shown`);
      // Language picker: opens on the page, searches, flags, picks.
      await p.goto(API + "/");
      await p.click("[data-testid=lang-button]");
      ok(await p.locator("[data-testid=lang-dialog]").isVisible(), `${T}: language window opens`);
      ok(await p.locator("[data-testid=lang-list] button").count() === codes.length, `${T}: all ${codes.length} languages listed`);
      ok(await p.evaluate(() => [...document.querySelectorAll(".lang-list .flag")].every((f) => f.textContent.trim().length >= 2)), `${T}: every language has a flag`);
      ok(await p.evaluate(() => document.activeElement && document.activeElement.type === "search"), `${T}: search box focused`);
      await audit(p, `${T} picker`);
      const lp = await p.evaluate(() => { const r = document.querySelector(".lang-pop").getBoundingClientRect(); return [r.left, r.right, r.bottom, innerWidth, innerHeight]; });
      ok(lp[0] >= 0 && lp[1] <= lp[3] && lp[2] <= lp[4] + 1, `${T}: language window fits the screen ${lp}`);
      for (const [q, want] of [["rus", "ru"], ["Русский", "ru"], ["japan", "ja"], ["עבר", "he"], ["ARAB", "ar"], ["de", "de"]]) {
        await p.fill("[data-testid=lang-dialog] input", q);
        const got = await p.$$eval("[data-testid=lang-list] button", (bs) => bs.map((x) => x.dataset.code));
        ok(got.includes(want), `${T}: search "${q}" finds ${want} (${got})`);
      }
      await p.fill("[data-testid=lang-dialog] input", "zzzz");
      ok(await p.locator(".lang-none").isVisible(), `${T}: search with no match says so`);
      await p.keyboard.press("Escape");
      ok(await p.locator("[data-testid=lang-dialog]").count() === 0, `${T}: Escape closes`);
      await p.click("[data-testid=lang-button]");
      await p.mouse.click(5, h - 5);
      ok(await p.locator("[data-testid=lang-dialog]").count() === 0, `${T}: tap outside closes`);
      // Every language: chosen from the window, the page follows (direction, texts), and comes back.
      const pick = tag === "d" || tag === "x" ? codes : codes.filter((c, i) => full.includes(c) || i % 6 === 0);
      for (const code of pick) {
        await p.click("[data-testid=lang-button]");
        await p.fill("[data-testid=lang-dialog] input", "");
        await p.click(`[data-testid=lang-list] button[data-code="${code}"]`);
        await p.waitForFunction((c) => document.querySelector(".lang-code")?.textContent === c.toUpperCase(), code, { timeout: 8000 }).catch(() => {});
        const st = await p.evaluate(() => ({ dir: document.querySelector("main").dir, lang: document.querySelector("main").lang, h1: document.querySelector("h1").textContent, code: document.querySelector(".lang-code").textContent, price: document.querySelector("[data-testid=pricing]").textContent }));
        const shown = full.includes(code) ? code : "en";
        ok(st.code === code.toUpperCase(), `${T}: ${code} chosen (${st.code})`);
        ok(st.lang === shown, `${T}: ${code} page in ${shown} (${st.lang})`);
        ok(st.dir === (rtl.includes(shown) ? "rtl" : "ltr"), `${T}: ${code} direction ${st.dir}`);
        ok(st.h1.length > 5 && (shown === "he" || !/[\u0590-\u05FF]/.test(st.h1)), `${T}: ${code} heading translated`);
        ok(/19/.test(st.price), `${T}: ${code} price shown`);
        if (code === pick[0] || full.includes(code) && (tag === "x" || tag === "d")) await audit(p, `${T} home ${code}`);
      }
      // Download page in another language, then back to Hebrew.
      await p.goto(API + "/download");
      ok(!/[\u0590-\u05FF]{3}/.test(await p.textContent("main")), `${T}: download page has no Hebrew in ${pick[pick.length - 1]}`);
      await p.click("[data-testid=lang-button]");
      await p.click('[data-testid=lang-list] button[data-code="he"]');
      await p.waitForFunction(() => document.querySelector("main").dir === "rtl", null, { timeout: 8000 }).catch(() => {});
      ok((await p.textContent("h1")).includes("הורדה"), `${T}: back to Hebrew`);
      // Parent pages still work with another language chosen (they stay in Hebrew).
      await ctx.addCookies([{ name: "veila_lang", value: "fr", url: API }]);
      await p.goto(API + "/login?mode=login");
      ok(await p.locator("input[type=email]").isVisible(), `${T}: sign-in page works with French chosen`);
      ok(await p.evaluate(() => document.documentElement.dir) === "rtl", `${T}: Hebrew pages keep right-to-left`);
      await p.goto(API + "/join?code=abcd1234");
      ok(await p.locator('a[href="/download?code=ABCD1234"]').count() >= 1, `${T}: join page sends to the download page`);
      ok(await p.locator('a[href="/veila.apk"]').count() === 0, `${T}: join page has no direct file link`);
      await ctx.close();
    }
  }
  // Cookies with nonsense values fall back safely.
  for (const [lang, theme] of [["xx", "blue"], ["", ""], ["he;", "light;"], ["../../", "dark"]]) {
    const ctx = await b.newContext();
    await ctx.addCookies([{ name: "veila_lang", value: encodeURIComponent(lang) || "x", url: API }, { name: "veila_theme", value: encodeURIComponent(theme) || "x", url: API }]);
    const p = await ctx.newPage(); const r = await p.goto(API + "/");
    ok(r.status() === 200, `bad cookies (${lang},${theme}) → page loads`);
    ok(await p.evaluate(() => ["light", "dark"].includes(document.documentElement.dataset.theme)), `bad cookies → a real theme`);
    await ctx.close();
  }
  ok(errs.length === 0, `no page errors ${errs.slice(0, 3)}`);
  await b.close();
  console.log(`v0.11 ui: ${n} checks, ${fails} failed`);
})();
