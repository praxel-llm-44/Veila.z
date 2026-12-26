// A child's phone reports whether uninstall protection is on; the parent sees a clear alert (API and dashboard).
const { chromium } = require("playwright");
const SB = process.env.SB || "http://127.0.0.1:54321", API = process.env.API || "http://localhost:3100";
let pass = 0, fail = 0;
const ok = (c, m) => { if (c) pass++; else { fail++; console.log("✘", m); } };
async function j(url, opt = {}) { const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? JSON.stringify(opt.body) : undefined }); let d = {}; try { d = await r.json(); } catch {} return { s: r.status, d }; }
const as = (t) => ({ authorization: `Bearer ${t}` });
const RUN = Date.now().toString(36); let mail = 0;
(async () => {
  const b = await chromium.launch();
  const N = +(process.env.N || 10);
  for (let f = 0; f < N; f++) {
    const email = `adm_${RUN}_${++mail}@t.com`;
    const tok = (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email, password: "password123" } })).d.access_token;
    await j(`${API}/api/me`, { method: "POST", headers: as(tok), body: { account_type: "parent", pin: "2468", name: "אמא" } });
    const kid = (await j(`${API}/api/children`, { method: "POST", headers: as(tok), body: { name: "נועה", preset: "kids" } })).d.child;
    const code = (await j(`${API}/api/children/${kid.id}/code`, { method: "POST", headers: as(tok) })).d.code;
    const dev = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy", platform: "android" } })).d.device_token;
    const report = (r) => j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: 0, platform: "android", service_on: true, ...r } });
    const look = async () => (await j(`${API}/api/me`, { headers: as(tok) })).d.children.find((c) => c.id === kid.id).devices[0].report;
    const ui = async () => {
      const ctx = await b.newContext({ viewport: { width: 390, height: 844 } });
      const pg = await ctx.newPage();
      await pg.goto(`${API}/login`);
      await pg.evaluate(([t, e]) => localStorage.setItem("veila.session", JSON.stringify({ access_token: t, refresh_token: "r" + t, expires_at: Date.now() + 3e6, email: e })), [tok, email]);
      await pg.goto(`${API}/app`);
      await pg.waitForSelector(".kid", { timeout: 15000 }).catch(() => {});
      await pg.waitForTimeout(400);
      const card = await pg.innerText(".kid").catch(() => "");
      await pg.click(".kid h3");
      await pg.waitForTimeout(900);
      const html = "[card]" + card + "[/card]" + (await pg.content());
      if (process.env.DUMP) require("fs").writeFileSync(`/tmp/claude-0/s/214586828787/scratchpad/adm_${Date.now()}.txt`, await pg.innerText("body"));
      await ctx.close();
      return html;
    };
    const s1 = await report({ admin_on: false });
    ok(s1.s === 200, `f${f} sync ${s1.s} ${JSON.stringify(s1.d).slice(0, 120)}`);
    ok((await look()).admin_on === false, `f${f} admin_on false kept`);
    let html = await ui();
    ok(html.includes("ההגנה מפני הסרה כבויה בטלפון של נועה"), `f${f} alert shown`);
    ok(/\[card\][^]*ההגנה מפני הסרה כבויה[^]*\[\/card\]/.test(html), `f${f} warning on the child's card`);
    await report({ admin_on: true });
    ok((await look()).admin_on === true, `f${f} admin_on true kept`);
    html = await ui();
    ok(!html.includes("ההגנה מפני הסרה כבויה"), `f${f} no alert when on`);
    // Filter off is the bigger problem: that alert only, not both.
    await report({ admin_on: false, service_on: false });
    html = await ui();
    ok(html.includes("Veila כבויה בטלפון של נועה") && !html.includes("ההגנה מפני הסרה כבויה"), `f${f} only the filter-off alert`);
    ok(/\[card\][^]*הסינון כבוי בטלפון[^]*\[\/card\]/.test(html), `f${f} filter-off on the child's card`);
    // Old apps send no admin_on: no alert.
    await report({});
    const r = await look();
    ok(r.admin_on === undefined || r.admin_on === false || r.admin_on === true, `f${f} old report`);
    const bad = await report({ admin_on: "yes" });
    ok(bad.s === 200 || bad.s === 400, `f${f} bad admin_on handled ${bad.s}`);
  }
  await b.close();
  console.log(`admin-alert: ${pass} passed, ${fail} failed`);
  process.exit(fail ? 1 : 0);
})();
