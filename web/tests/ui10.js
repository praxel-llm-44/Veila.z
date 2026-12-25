// UI round 4 (3000+ checks) on 4 screen sizes: every button, field and link on every screen
// is inside the screen, big enough to tap, named, not cut off and not covered; no sideways
// scrolling; and settings save themselves (change → "saved" → really on the server).
const { chromium } = require("playwright");
const S = "/tmp/claude-0/s/214586828787/scratchpad/";
const API = "http://localhost:3100";
let n = 0, fails = 0;
const ok = (c, m) => { n++; if (!c) { fails++; if (fails < 80) console.log("✘ " + m); } };
const post = async (path, body, headers = {}) => {
  const r = await fetch(API + path, { method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify(body) });
  return { s: r.status, d: await r.json().catch(() => ({})) };
};

/** Checks every visible control on the page. */
async function audit(p, tag, screen) {
  const vw = p.viewportSize().width;
  const res = await p.evaluate((vw) => {
    const out = { overflow: document.scrollingElement.scrollWidth - vw, items: [] };
    // With a window open, only the window counts (the page behind it is meant to be covered).
    const scope = document.querySelector(".modal") || document;
    const els = [...scope.querySelectorAll("button, a[href], input:not([type=hidden]), select, textarea, [role=button]")];
    for (const el of els) {
      const r = el.getBoundingClientRect();
      const cs = getComputedStyle(el);
      if (r.width === 0 || r.height === 0 || cs.visibility === "hidden" || cs.display === "none" || +cs.opacity === 0) continue;
      if (el.closest("[aria-hidden=true]")) continue;
      // Is it covered? Look at its centre once it is scrolled into view.
      el.scrollIntoView({ block: "center", inline: "nearest" });
      const r2 = el.getBoundingClientRect();
      const top = document.elementFromPoint(r2.left + r2.width / 2, r2.top + r2.height / 2);
      const covered = top && !(el === top || el.contains(top) || top.contains(el) || (el.tagName === "INPUT" && el.labels && [...el.labels].some((l) => l.contains(top))));
      const name = (el.getAttribute("aria-label") || (el.labels && el.labels[0] && el.labels[0].textContent) || el.textContent || el.getAttribute("placeholder") || el.getAttribute("title") || el.value || "").trim();
      const clipped = (el.tagName === "BUTTON" || el.tagName === "A") && cs.overflow !== "visible" && el.scrollWidth > el.clientWidth + 2 && cs.textOverflow !== "ellipsis";
      out.items.push({ tag: el.tagName, type: el.type || "", name: name.slice(0, 30), left: r2.left, right: r2.right, h: r2.height, w: r2.width, covered: !!covered, coveredBy: covered ? (top.className || top.tagName).toString().slice(0, 40) : "", clipped, inChip: !!el.closest(".chip"), inline: el.tagName === "A" && !!el.parentElement && ["P", "SPAN", "LI", "SMALL"].includes(el.parentElement.tagName) && el.parentElement.textContent.trim().length > el.textContent.trim().length + 3, fixed: cs.position === "fixed" });
    }
    window.scrollTo(0, 0);
    return out;
  }, vw);
  ok(res.overflow <= 1, `${tag} ${screen}: no sideways scrolling (${res.overflow}px)`);
  const minH = vw < 700 ? 30 : 24;
  for (const it of res.items) {
    const what = `${tag} ${screen}: ${it.tag.toLowerCase()} "${it.name}"`;
    ok(it.left >= -1 && it.right <= vw + 1, `${what} inside the screen (${Math.round(it.left)}..${Math.round(it.right)} of ${vw})`);
    ok(it.inChip || it.inline || it.type === "checkbox" || it.type === "range" || it.h >= minH, `${what} tall enough to tap (${Math.round(it.h)}px)`);
    ok(it.name.length > 0 || it.type === "range" || it.type === "checkbox", `${what} has a name`);
    ok(!it.clipped, `${what} text not cut off`);
    ok(!it.covered, `${what} not covered (by ${it.coveredBy})`);
  }
  return res.items.length;
}
const api = async (t, path, opt = {}) => { const r = await fetch(API + path, { ...opt, headers: { "content-type": "application/json", ...(t ? { authorization: `Bearer ${t}` } : {}) }, body: opt.body ? JSON.stringify(opt.body) : undefined }); return { s: r.status, d: await r.json().catch(() => ({})) }; };
const kidOf = async (T, id) => (await api(T, "/api/me")).d.children.find((c) => c.id === id);
(async () => {
  const b = await chromium.launch();
  const errs = [];
  const ROUNDS = +(process.argv[2] || 1);
  for (let round = 0; round < ROUNDS; round++)
  for (const [tag, vp] of [["d", { width: 1280, height: 860 }], ["t", { width: 820, height: 1180 }], ["m", { width: 390, height: 844 }], ["s", { width: 360, height: 640 }], ["x", { width: 320, height: 568 }]]) {
    const ctx = await b.newContext({ viewport: vp });
    const p = await ctx.newPage();
    p.on("pageerror", (e) => errs.push(tag + ": " + e.message));
    const email = `v10${tag}${round}${Date.now()}@x.com`;
    const su = (await (await fetch("http://127.0.0.1:54321/auth/v1/signup", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email, password: "password123", data: { name: "אבא" } }) })).json());
    const T = su.access_token;
    await api(T, "/api/me", { method: "POST", body: { account_type: "parent", pin: "2468" } });
    const kid = (await api(T, "/api/children", { method: "POST", body: { name: "תמר", preset: "kids" } })).d.child;
    const c = (await api(T, `/api/children/${kid.id}/code`, { method: "POST" })).d.code;
    const dev = (await api(null, "/api/device/pair", { method: "POST", body: { code: c, name: "Galaxy A55", platform: "android" } })).d.device_token;
    await api(dev, "/api/device/sync", { method: "POST", body: { version: 0, service_on: true } });
    const req = (await api(dev, "/api/device/request", { method: "POST", body: { kind: "time" } })).d.request;
    await p.goto(API + "/login?mode=login");
    await p.fill("input[type=email]", email); await p.fill("input[type=password]", "password123");
    await p.click("button.btn-primary.wide"); await p.waitForURL("**/app"); await p.waitForSelector(".req");
    // Approve the request with a custom 4.5 minutes.
    const reqBox = p.locator(".req").first();
    ok(await reqBox.locator("[data-testid=custom-time]").count() === 1, `${tag}: request has a custom time`);
    await reqBox.locator('input[aria-label="דקות"]').fill("4.5");
    const t0 = Date.now();
    await reqBox.locator('button:has-text("✔ אשר")').last().click();
    await p.waitForFunction(() => !document.querySelector(".req"), null, { timeout: 8000 }).catch(() => {});
    let k = await kidOf(T, kid.id);
    ok(Math.abs(k.pass_until - t0 - 270_000) < 3000, `${tag}: request approved with 4:30 (${k.pass_until - t0})`);
    // Child page: custom time.
    await p.click(`.kid:not(.add) >> nth=0`); await p.waitForSelector(".cat-row");
    const box = p.locator(".quick [data-testid=custom-time]");
    ok(await box.count() === 1, `${tag}: child page has a custom time`);
    await audit(p, tag, "child with custom time");
    // Bad input → message, nothing sent.
    await box.locator('input[aria-label="דקות"]').fill("abc");
    await box.locator('button:has-text("⏱ תן")').click();
    ok(await box.locator(".err").isVisible(), `${tag}: bad time shows a message`);
    await box.locator('input[aria-label="דקות"]').fill("0");
    await box.locator('input[aria-label="שניות"]').fill("0");
    await box.locator('button:has-text("⏱ תן")').click();
    ok(await box.locator(".err").isVisible(), `${tag}: zero time shows a message`);
    // 9 minutes and 15 seconds of extra time.
    await api(T, `/api/children/${kid.id}`, { method: "PUT", body: { pass_minutes: 0 } });
    await box.locator('input[aria-label="דקות"]').fill("9");
    await box.locator('input[aria-label="שניות"]').fill("15");
    const t1 = Date.now();
    await box.locator('button:has-text("⏱ תן")').click();
    await p.waitForTimeout(800);
    k = await kidOf(T, kid.id);
    ok(Math.abs(k.pass_until - t1 - 555_000) < 3000, `${tag}: 9:15 given (${k.pass_until - t1})`);
    ok(await box.locator('input[aria-label="דקות"]').inputValue() === "", `${tag}: fields cleared after giving`);
    // Lock for 30 seconds.
    await box.locator('input[aria-label="שניות"]').fill("30");
    const t2 = Date.now();
    await box.locator('button:has-text("🔒 נעל")').click();
    await p.waitForTimeout(800);
    k = await kidOf(T, kid.id);
    ok(Math.abs(k.lock_until - t2 - 30_000) < 3000 && k.pass_until === 0, `${tag}: locked for 30 s (${k.lock_until - t2})`);
    ok(await p.locator(".quick b", { hasText: "נעול עד" }).count() === 1, `${tag}: page shows the lock`);
    ok(await box.locator('button:has-text("🔒 נעל")').count() === 0, `${tag}: no second lock button while locked`);
    // History: off → no panel; switch on in settings → panel.
    ok(await p.locator("[data-testid=history]").count() === 0, `${tag}: no history panel while off`);
    const toggle = p.locator("[data-testid=history-toggle]");
    await toggle.scrollIntoViewIfNeeded();
    await toggle.check();
    await p.waitForFunction(async () => true, null, { timeout: 100 });
    await p.waitForTimeout(1600);
    k = await kidOf(T, kid.id);
    ok(k.settings.history === true, `${tag}: history switched on, saved`);
    // Word style.
    await p.locator('.seg button:has-text("🌫 טשטוש")').click();
    await p.waitForTimeout(1600);
    k = await kidOf(T, kid.id);
    ok(k.settings.word_style === "blur", `${tag}: word style blur saved (${k.settings.word_style})`);
    // The phone sends stretches; the panel shows them.
    const now = Date.now();
    const midnight = new Date(); midnight.setHours(0, 0, 0, 0);
    const base = Math.max(midnight.getTime() + 60_000, now - 3 * 3600_000);
    const sessions = [["YouTube", 0, 600], ["WhatsApp", 700, 760], ["Minecraft: Pocket Edition — Bedrock Edition ארוך מאוד", 800, 2000]].map(([a, s, e]) => ({ a, s: base + s * 1000, e: base + e * 1000 }));
    await api(dev, "/api/device/sync", { method: "POST", body: { version: 0, sessions } });
    await p.reload(); await p.click(`.kid:not(.add) >> nth=0`).catch(() => {});
    await p.waitForSelector("[data-testid=history] .hist-list li", { timeout: 8000 }).catch(() => {});
    const items = await p.locator("[data-testid=history] .hist-list li").count();
    ok(items === 3, `${tag}: history shows 3 stretches (${items})`);
    const sum = await p.locator("[data-testid=history] .hist-sum").textContent().catch(() => "");
    ok(/התחיל ב-/.test(sum) && /סה״כ/.test(sum), `${tag}: history summary (${sum})`);
    const firstTime = await p.locator("[data-testid=history] .hist-time").last().textContent();
    const hm = (t) => new Date(t).toLocaleTimeString("he-IL", { hour: "2-digit", minute: "2-digit" });
    ok(firstTime.includes(hm(sessions[0].s)), `${tag}: start time shown (${firstTime} vs ${hm(sessions[0].s)})`);
    await audit(p, tag, "child with history");
    // Yesterday: empty.
    await p.locator('[data-testid=history] .day:has-text("אתמול")').click();
    await p.waitForSelector("[data-testid=history] p.muted", { timeout: 5000 }).catch(() => {});
    ok(await p.locator("[data-testid=history] .hist-list li").count() === 0, `${tag}: yesterday is empty`);
    await audit(p, tag, "history yesterday");
    await p.screenshot({ path: S + `v10_${tag}.png`, fullPage: true });
    // The privacy page (Google Play links to it).
    await p.goto(API + "/privacy"); await p.waitForSelector("main.doc h1");
    ok((await p.locator("main.doc h2").count()) >= 6, `${tag}: privacy page has its sections`);
    ok(await p.locator('main.doc a[href="/app?tab=profile"]').count() === 1, `${tag}: privacy page links to account deletion`);
    await audit(p, tag, "privacy");
    if (tag === "x") await p.screenshot({ path: S + `privacy_x.png`, fullPage: true });
    await ctx.close();
  }
  ok(errs.length === 0, `no page errors: ${errs.slice(0, 3).join(" | ")}`);
  await b.close();
  console.log(`v0.10 ui: ${n} checks, ${fails} failed`);
})();
