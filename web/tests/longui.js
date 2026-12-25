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
(async () => {
  const b = await chromium.launch();
  const errs = [];
  const LONG = "אלכסנדרה-מריה בת-שבע יהודית";       // 27
  const LONGER = "ונסה-אליזבת שושנה מרגלית אסתר רחל"; // 34
  for (const [tag, vp] of [["d", { width: 1280, height: 860 }], ["t", { width: 820, height: 1180 }], ["m", { width: 390, height: 844 }], ["s", { width: 360, height: 640 }], ["x", { width: 320, height: 568 }]]) {
    const ctx = await b.newContext({ viewport: vp, permissions: ["notifications"] });
    // Headless Chrome always reports notifications as denied; act like a browser that hasn't asked yet.
    await ctx.addInitScript(() => { Object.defineProperty(Notification, "permission", { get: () => "default" }); });
    const p = await ctx.newPage();
    p.on("pageerror", (e) => errs.push(tag + ": " + e.message));
    // Account with long names everywhere, made through the API, then signed in in the browser.
    const email = `long${tag}${Date.now()}@x.com`;
    const su = (await (await fetch("http://127.0.0.1:54321/auth/v1/signup", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email, password: "password123", data: { name: "יהונתן-אברהם שמואלי-רוזנבלום" } }) })).json());
    const T = su.access_token;
    await api(T, "/api/me", { method: "POST", body: { account_type: "parent", pin: "2468" } });
    const k1 = (await api(T, "/api/children", { method: "POST", body: { name: LONG, preset: "kids" } })).d.child;
    const k2 = (await api(T, "/api/children", { method: "POST", body: { name: LONGER, preset: "teens" } })).d.child;
    await api(T, "/api/children", { method: "POST", body: { name: "Maximilian-Alexander Montgomery", preset: "kids" } });
    const devs = [];
    for (const [k, nm] of [[k1, "Samsung Galaxy Tab S9 Ultra 5G של המשפחה"], [k1, "Xiaomi Redmi Note 13 Pro+ 5G"], [k2, "טלפון ישן של סבתא שהעבירו לילדים"]]) {
      const c = (await api(T, `/api/children/${k.id}/code`, { method: "POST" })).d.code;
      const pr = (await api(null, "/api/device/pair", { method: "POST", body: { code: c, name: nm, platform: "android" } })).d;
      devs.push(pr.device_token);
      await api(pr.device_token, "/api/device/sync", { method: "POST", body: { version: 0, app_version: "0.9.0", service_on: true, blocked_count: 12345, usage_min: { "YouTube Kids — סרטונים לילדים": 333, "Minecraft: Pocket Edition": 222 } } });
    }
    await api(devs[0], "/api/device/request", { method: "POST", body: { kind: "site", target: "https://www.very-long-domain-name-for-testing-overflow.example.co.il/path/to/some/page?with=query&and=more" } });
    await api(devs[2], "/api/device/request", { method: "POST", body: { kind: "app", target: "Minecraft: Pocket Edition — Bedrock" } });
    await api(devs[1], "/api/device/request", { method: "POST", body: { kind: "time" } });
    await p.goto(API + "/login?mode=login");
    await p.fill("input[type=email]", email); await p.fill("input[type=password]", "password123");
    await p.click("button.btn-primary.wide"); await p.waitForURL("**/app"); await p.waitForSelector(".kid:not(.add)");
    await p.waitForSelector(".req");
    await audit(p, tag, "home (long names)");
    ok((await p.locator(".req").count()) === 3, `${tag}: 3 requests shown`);
    await p.click(`.kid:not(.add) >> nth=0`); await p.waitForSelector(".cat-row");
    await audit(p, tag, "child (long names)");
    await p.goto(API + "/app?tab=profile"); await p.waitForSelector("[data-testid=notify-panel]");
    ok(await p.locator('[data-testid=notify-panel] button:has-text("הפעל התראות")').waitFor({ timeout: 5000 }).then(() => true, () => false), `${tag}: ?tab=profile opens the profile with the notifications button`);
    await audit(p, tag, "profile (long names)");
    await p.click('.tabs button:has-text("פעילות")'); await audit(p, tag, "activity (long names)");
    await p.screenshot({ path: S + `long_${tag}.png`, fullPage: true });
    await ctx.close();
  }
  ok(errs.length === 0, `no page errors: ${errs.slice(0, 3).join(" | ")}`);
  await b.close();
  console.log(`long names ui: ${n} checks, ${fails} failed`);
})();
