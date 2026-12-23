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

(async () => {
  const b = await chromium.launch();
  const errs = [];
  for (const [tag, vp] of [["d", { width: 1280, height: 860 }], ["t", { width: 820, height: 1180 }], ["m", { width: 390, height: 844 }], ["s", { width: 360, height: 640 }]]) {
    const ctx = await b.newContext({ viewport: vp, deviceScaleFactor: 1, permissions: ["clipboard-read", "clipboard-write"] });
    const p = await ctx.newPage();
    p.on("pageerror", (e) => errs.push(tag + ": " + e.message));
    for (const path of ["/", "/login", "/join", "/rules", "/computer", "/demo"]) {
      await p.goto(API + path); await p.waitForLoadState("networkidle");
      await audit(p, tag, path);
    }
    // Sign up as a parent.
    await p.goto(API + "/login");
    await p.fill("input[autocomplete=name]", "דנה");
    const myEmail = `ui8${tag}${Date.now()}@x.com`;
    await p.fill("input[type=email]", myEmail);
    await p.fill("input[type=password]", "password123");
    await p.click("button.btn-primary.wide");
    await p.waitForURL("**/app"); await p.waitForSelector(".choice-card");
    await audit(p, tag, "setup");
    await p.fill(".auth-form input", "דנה");
    await p.click(".choice-card >> nth=0");
    await p.fill('[aria-label="קוד הורה"]', "2580");
    await p.fill('[aria-label="אימות קוד הורה"]', "2580");
    await p.click('button:has-text("המשך")');
    await p.waitForSelector(".kid.add");
    await audit(p, tag, "home (empty)");
    // Two children; one phone connected.
    let code = "";
    for (const name of ["נועה", "איתי"]) {
      await p.click(".kid.add");
      await p.fill(".modal input", name);
      await audit(p, tag, "add child");
      await p.click('.modal button:has-text("המשך לחיבור")');
      await p.waitForSelector(".modal .code");
      if (!code) code = (await p.textContent(".modal .code")).replace("-", "").trim();
      await audit(p, tag, "connect phone");
      await p.keyboard.press("Escape");
      await p.waitForSelector(".modal", { state: "detached" });
    }
    const pr = await post("/api/device/pair", { code, name: "Galaxy A54", platform: "android" });
    ok(pr.s === 200, `${tag}: phone connected`);
    await post("/api/device/sync", { version: 0, app_version: "0.8.0", service_on: true, blocked_count: 7 }, { authorization: `Bearer ${pr.d.device_token}` });
    await p.reload(); await p.waitForSelector(".kid:not(.add)");
    await audit(p, tag, "home (2 kids)");
    ok(await p.locator(".kid:not(.add) >> nth=0").textContent().then((t) => t.includes("7")), `${tag}: hidden count shows the real number`);
    await p.click('.tabs button:has-text("פעילות")'); await audit(p, tag, "activity");
    await p.click('.tabs button:has-text("פרופיל")'); await audit(p, tag, "profile");
    await p.click('.tabs button:has-text("ילדים")');
    await p.click(".kid:not(.add) >> nth=0");
    await p.waitForSelector(".cat-row");
    await audit(p, tag, "child page");
    ok(!(await p.locator(".savebar").count()), `${tag}: no save bar`);
    ok(await p.locator(".autosave-note").isVisible(), `${tag}: says changes save themselves`);

    // Every category, every choice: saves by itself and lands on the server.
    const token = await p.evaluate(() => { for (const k of Object.keys(localStorage)) { try { const v = JSON.parse(localStorage.getItem(k)); if (v && v.access_token) return v.access_token; } catch {} } return ""; });
    const server = async () => (await (await fetch(API + "/api/me", { headers: { authorization: `Bearer ${token}` } })).json()).children.find((c) => c.name === "נועה").settings;
    const rows = p.locator(".cat-row");
    const count = await rows.count();
    for (let i = 0; i < count; i++) {
      const label = (await rows.nth(i).locator("span").first().textContent()).trim();
      for (const [val, he] of [["allow", "מותר"], ["block", "חסום"], ["blur", "טשטש"]]) {
        await rows.nth(i).locator(`.seg button:has-text("${he}")`).click();
        ok(await rows.nth(i).locator(`.seg button.on:has-text("${he}")`).count() === 1, `${tag}: ${label} → ${he} shown`);
        // Saves by itself: wait for the server to have it (at most 6 seconds).
        let s, key;
        for (let k = 0; k < 30; k++) { s = await server(); key = Object.keys(s.policy.categories)[i]; if (s.policy.categories[key] === val) break; await p.waitForTimeout(200); }
        await p.waitForTimeout(250);
        const st = await p.locator("[data-testid=autosave]").textContent();
        ok(st.includes("נשמר"), `${tag}: ${label} → ${he}: "${st}"`);
        ok(s.policy.categories[key] === val, `${tag}: ${label} → ${he} is on the server (${s.policy.categories[key]})`);
      }
    }
    // Lists: a word, a site, an app — typed, saved, on the server; then removed.
    for (const [ph, val, field] of [["הקלד מילה", "מילהחסומה", "blocked_keywords"], ["tiktok.com", "badsite.com", "blocked_domains"], ["בחר או הקלד שם אפליקציה", "Roblox", "blocked_apps"]]) {
      const inp = p.locator(`input[placeholder*="${ph}"]`).first();
      await inp.fill(val); await inp.press("Enter");
      const until = async (f) => { for (let k = 0; k < 30; k++) { if (f(await server())) return true; await p.waitForTimeout(200); } return false; };
      ok(await until((x) => x.policy[field].includes(val)), `${tag}: ${field} "${val}" saved by itself`);
      await p.click(`button[aria-label="מחק ${val}"]`);
      ok(await until((x) => !x.policy[field].includes(val)), `${tag}: ${field} "${val}" removed by itself`);
    }
    // Quick changes in a row: only the last one counts, nothing lost.
    const first = rows.nth(0);
    for (const he of ["חסום", "מותר", "טשטש", "חסום", "מותר"]) await first.locator(`.seg button:has-text("${he}")`).click();
    await p.waitForTimeout(2000);
    ok(Object.values((await server()).policy.categories)[0] === "allow", `${tag}: 5 quick changes → the last one is saved`);
    // Reload: what's shown is what was saved.
    await p.reload(); await p.waitForSelector(".kid:not(.add)");
    await p.click(".kid:not(.add) >> nth=0"); await p.waitForSelector(".cat-row");
    const shown = await p.locator(".cat-row >> nth=0 >> .seg button.on").textContent();
    ok(shown.includes("מותר"), `${tag}: after reload the page shows the saved choice`);
    await p.screenshot({ path: S + `v8_${tag}_child.png`, fullPage: false });
    await audit(p, tag, "child page (after edits)");
    await p.click('button:has-text("חבר")').catch(() => {});
    if (await p.locator(".modal").count()) { await audit(p, tag, "connect from child page"); await p.keyboard.press("Escape"); }
    // Delete the parent account and start over.
    await p.click('.tabs button:has-text("פרופיל")');
    await p.waitForSelector("[data-testid=delete-account]");
    ok(await p.locator('[data-testid=delete-account] button:has-text("מחק את החשבון שלי")').isVisible(), `${tag}: delete-account button in profile`);
    await p.click('[data-testid=delete-account] button:has-text("מחק את החשבון שלי")');
    await p.waitForSelector('[role=dialog][aria-label="מחיקת החשבון"]');
    await audit(p, tag, "delete account");
    ok(await p.locator("[data-testid=delete-confirm]").isDisabled(), `${tag}: delete disabled before typing`);
    ok(await p.locator(".modal").textContent().then((t) => t.includes("2") && t.includes("אי אפשר לבטל")), `${tag}: explains that 2 children and settings go`);
    await p.fill('[aria-label="הקלידו מחק לאישור"]', "מחקק");
    ok(await p.locator("[data-testid=delete-confirm]").isDisabled(), `${tag}: wrong word keeps it disabled`);
    await p.click('.modal button:has-text("ביטול")');
    ok(!(await p.locator(".modal").count()), `${tag}: cancel closes without deleting`);
    ok((await fetch(API + "/api/me", { headers: { authorization: `Bearer ${token}` } })).status === 200, `${tag}: still there after cancel`);
    await p.click('[data-testid=delete-account] button:has-text("מחק את החשבון שלי")');
    await p.fill('[aria-label="הקלידו מחק לאישור"]', "מחק");
    ok(await p.locator("[data-testid=delete-confirm]").isEnabled(), `${tag}: typing מחק enables delete`);
    await p.click("[data-testid=delete-confirm]");
    await p.waitForURL("**/login**");
    ok(await p.locator("[data-testid=deleted-note]").isVisible(), `${tag}: says the account was deleted`);
    ok(await p.waitForSelector('[data-testid="nav-login"]', { timeout: 5000 }).then(() => true, () => false), `${tag}: signed out after deleting`);
    ok((await fetch(API + "/api/me", { headers: { authorization: `Bearer ${token}` } })).status === 401, `${tag}: old account is gone`);
    ok((await post("/api/device/sync", { version: 0 }, { authorization: `Bearer ${pr.d.device_token}` })).s === 401, `${tag}: child's phone released`);
    await audit(p, tag, "after delete");
    // Start over with the same email.
    await p.fill("input[autocomplete=name]", "דנה");
    await p.fill("input[type=email]", myEmail);
    await p.fill("input[type=password]", "password123");
    await p.click("button.btn-primary.wide");
    await p.waitForURL("**/app");
    ok(await p.waitForSelector(".choice-card", { timeout: 8000 }).then(() => true, () => false), `${tag}: same email starts a fresh account`);
    await ctx.close();
  }
  // Bugs found: small "כניסה" link and "→ חזרה" button on phones, unnamed sign-in fields.
  // 100+ extra checks each, over 26 screen widths.
  {
    const ctx = await b.newContext({ viewport: { width: 360, height: 740 } });
    const p = await ctx.newPage();
    for (let w = 320; w <= 1440; w += 45) {
      await p.setViewportSize({ width: w, height: 800 });
      for (const path of ["/", "/login", "/rules", "/demo"]) {
        await p.goto(API + path);
        const h = await p.locator('[data-testid="nav-login"]').boundingBox();
        ok(h && (w >= 700 || h.height >= 40), `w${w} ${path}: "כניסה" tall enough (${h && Math.round(h.height)})`);
      }
      await p.goto(API + "/login");
      for (const [sel, nm] of [["input[type=email]", "אימייל"], ["input[type=password]", "סיסמה"]]) {
        ok((await p.getAttribute(sel, "aria-label")) === nm, `w${w}: ${nm} field named`);
        const bb = await p.locator(sel).boundingBox();
        ok(bb && bb.height >= 36 && bb.x >= 0 && bb.x + bb.width <= w + 1, `w${w}: ${nm} field fits and is tall`);
      }
    }
    await ctx.close();
  }
  await b.close();
  ok(errs.length === 0, `no page errors (${errs.slice(0, 3).join(" | ")})`);
  console.log(`ui round 4: ${n} checks, ${fails} failed`);
})();
