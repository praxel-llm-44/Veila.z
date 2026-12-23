// Family on the site: two parents in two browsers at once, children, phones, requests.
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
const token = (p) => p.evaluate(() => { for (const k of Object.keys(localStorage)) { try { const v = JSON.parse(localStorage.getItem(k)); if (v && v.access_token) return v.access_token; } catch {} } return ""; });
const api = async (t, path, opt = {}) => { const r = await fetch(API + path, { ...opt, headers: { "content-type": "application/json", authorization: `Bearer ${t}`, ...(opt.headers || {}) }, body: opt.body ? JSON.stringify(opt.body) : undefined }); return { s: r.status, d: await r.json().catch(() => ({})) }; };
async function signupUI(p, name, url = "/login") {
  await p.goto(API + url);
  await p.fill("input[autocomplete=name]", name);
  await p.fill("input[type=email]", `fam${name.length}${Date.now()}${Math.random().toString(36).slice(2, 6)}@x.com`);
  await p.fill("input[type=password]", "password123");
  await p.click("button.btn-primary.wide");
  await p.waitForURL("**/app");
}
const until = async (f, ms = 8000) => { const t = Date.now(); while (Date.now() - t < ms) { if (await f()) return true; await new Promise((r) => setTimeout(r, 250)); } return false; };

(async () => {
  const b = await chromium.launch();
  const errs = [];
  for (const [tag, vp] of [["d", { width: 1280, height: 860 }], ["t", { width: 820, height: 1180 }], ["m", { width: 390, height: 844 }], ["s", { width: 360, height: 640 }]]) {
    for (let fam = 0; fam < 3; fam++) {
      const T = `${tag}${fam}`;
      const cd = await b.newContext({ viewport: vp }), cm = await b.newContext({ viewport: vp });
      const dad = await cd.newPage(), mom = await cm.newPage();
      for (const pg of [dad, mom]) pg.on("pageerror", (e) => errs.push(T + ": " + e.message));
      // Dad signs up and sets up the family with a parent code.
      await signupUI(dad, "אבא");
      await dad.waitForSelector(".choice-card");
      await dad.fill(".auth-form input", "אבא");
      await dad.click(".choice-card >> nth=0");
      await dad.fill('[aria-label="קוד הורה"]', "2580");
      await dad.fill('[aria-label="אימות קוד הורה"]', "2580");
      await dad.click('button:has-text("המשך")');
      await dad.waitForSelector(".kid.add");
      const D = await token(dad);
      // Invite link → mom signs up from it and lands in the same family.
      const inv = (await api(D, "/api/family/invite", { method: "POST" })).d;
      ok(inv.link && inv.link.includes("invite="), `${T}: invite link`);
      await signupUI(mom, "אמא", "/login?invite=" + inv.code);
      const M = await token(mom);
      ok(await until(async () => (await api(M, "/api/me")).d.family?.members?.length === 2), `${T}: mom joined from the link`);
      await mom.goto(API + "/app"); await mom.waitForSelector(".kid.add");
      await audit(mom, T, "mom home (empty)");
      // Dad adds two children in his browser; mom sees them without doing anything.
      const codes = [];
      for (const name of ["נועה", "איתי"]) {
        await dad.click(".kid.add");
        await dad.fill(".modal input", name);
        await dad.click('.modal button:has-text("המשך לחיבור")');
        await dad.waitForSelector(".modal .code");
        codes.push((await dad.textContent(".modal .code")).replace("-", "").trim());
        await dad.keyboard.press("Escape");
        await dad.waitForSelector(".modal", { state: "detached" });
      }
      ok(await until(async () => (await mom.locator(".kid:not(.add)").count()) === 2, 25000), `${T}: mom's screen shows both children by itself`);
      // Three phones: Noa's phone and tablet (second code from mom), Itay's phone.
      const extra = (await api(M, `/api/children/${(await api(M, "/api/me")).d.children.find((c) => c.name === "נועה").id}/code`, { method: "POST" })).d.code;
      const devs = [];
      for (const [code, name, count] of [[codes[0], "Galaxy נועה", 3], [extra, "Tab נועה", 4], [codes[1], "Pixel איתי", 5]]) {
        const pr = await post("/api/device/pair", { code, name, platform: "android" });
        ok(pr.s === 200, `${T}: ${name} connected`);
        devs.push(pr.d.device_token);
        await post("/api/device/sync", { version: 0, app_version: "0.8.1", service_on: true, blocked_count: count }, { authorization: `Bearer ${pr.d.device_token}` });
      }
      for (const pg of [dad, mom]) {
        await pg.reload(); await pg.waitForSelector(".kid:not(.add)");
        const noa = await pg.locator('.kid:not(.add):has-text("נועה")').textContent();
        ok(noa.includes("7"), `${T}: Noa's hidden count adds both her devices (3+4=7): "${noa.slice(0, 80)}"`);
        const itay = await pg.locator('.kid:not(.add):has-text("איתי")').textContent();
        ok(itay.includes("5"), `${T}: Itay's hidden count is his own (5)`);
        await audit(pg, T, pg === dad ? "dad home (2 kids, 3 phones)" : "mom home (2 kids, 3 phones)");
      }
      // Both open Noa's page at once. Mom blocks weapons; dad's open page shows it (nothing unsaved on his side).
      for (const pg of [dad, mom]) { await pg.click('.kid:not(.add):has-text("נועה")'); await pg.waitForSelector(".cat-row"); }
      const row = (pg) => pg.locator('.cat-row:has-text("נשק")').first();
      await row(mom).locator('.seg button:has-text("מותר")').click();
      await row(mom).locator('.seg button:has-text("חסום")').click();
      ok(await until(async () => (await api(D, "/api/me")).d.children.find((c) => c.name === "נועה").settings.policy.categories.weapons === "block"), `${T}: mom's change saved by itself`);
      ok(await until(async () => (await row(dad).locator('.seg button.on:has-text("חסום")').count()) === 1, 25000), `${T}: dad's open page shows mom's change`);
      await audit(dad, T, "dad child page");
      // Noa's phone gets it.
      const s0 = await post("/api/device/sync", { version: 0 }, { authorization: `Bearer ${devs[0]}` });
      ok(s0.d.settings?.policy?.categories?.weapons === "block", `${T}: Noa's phone got "weapons blocked"`);
      const s2 = await post("/api/device/sync", { version: 0 }, { authorization: `Bearer ${devs[2]}` });
      ok(s2.d.child_name === "איתי" && s2.d.settings?.policy?.categories?.weapons !== undefined, `${T}: Itay's phone keeps its own settings`);
      // Itay asks for more time; both parents see it; mom answers in the browser; dad's list clears.
      for (const pg of [dad, mom]) { await pg.goto(API + "/app"); await pg.waitForSelector(".kid:not(.add)"); }
      await post("/api/device/request", { kind: "time", target: "" }, { authorization: `Bearer ${devs[2]}` });
      for (const pg of [dad, mom]) ok(await until(async () => (await pg.locator(".req").count()) === 1, 25000), `${T}: ${pg === dad ? "dad" : "mom"} sees Itay's request`);
      await audit(mom, T, "mom with a request");
      await mom.locator('.req button:has-text("30")').click();
      ok(await until(async () => (await mom.locator(".req").count()) === 0), `${T}: request gone after mom approved`);
      ok(await until(async () => (await dad.locator(".req").count()) === 0, 25000), `${T}: dad's list clears too`);
      const st = await post("/api/device/sync", { version: 0 }, { authorization: `Bearer ${devs[2]}` });
      ok(st.d.pass_until > Date.now() + 25 * 60_000, `${T}: Itay's phone got 30 minutes`);
      // Profile: both parents listed on both screens.
      for (const pg of [dad, mom]) {
        await pg.click('.tabs button:has-text("פרופיל")');
        await pg.waitForSelector("[data-testid=delete-account]");
        const txt = await pg.locator(".profile").textContent();
        ok(txt.includes("אבא") && txt.includes("אמא"), `${T}: profile lists both parents`);
        await audit(pg, T, "profile (2 parents)");
      }
      // Dad deletes his account: the dialog says the family stays with mom; it does.
      await dad.click('[data-testid=delete-account] button:has-text("מחק את החשבון שלי")');
      ok((await dad.locator(".modal").textContent()).includes("ההורים האחרים והילדים נשארים"), `${T}: says the family stays with the other parent`);
      await audit(dad, T, "delete (2 parents)");
      await dad.fill('[aria-label="הקלידו מחק לאישור"]', "מחק");
      await dad.click("[data-testid=delete-confirm]");
      await dad.waitForURL("**/login**");
      await mom.click('.tabs button:has-text("ילדים")');
      await mom.reload(); await mom.waitForSelector(".kid:not(.add)");
      ok((await mom.locator(".kid:not(.add)").count()) === 2, `${T}: mom still has both children`);
      ok((await post("/api/device/sync", { version: 1 }, { authorization: `Bearer ${devs[0]}` })).s === 200, `${T}: phones keep working`);
      await cd.close(); await cm.close();
    }
  }
  ok(errs.length === 0, `no page errors: ${errs.slice(0, 3).join(" | ")}`);
  await b.close();
  console.log(`family ui: ${n} checks, ${fails} failed`);
})();
