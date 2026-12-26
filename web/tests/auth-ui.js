// The site's sign-up and sign-in pages: no mail step, straight into the dashboard.
const { chromium } = require("playwright");
const API = process.env.API || "http://localhost:3100";
const SB = process.env.SB || "http://127.0.0.1:54321";
let pass = 0, fail = 0;
const ok = (c, m) => { if (c) pass++; else { fail++; console.log("FAIL", m); } };
(async () => {
  const b = await chromium.launch();
  const N = +(process.env.N || 15);
  for (let i = 0; i < N; i++) {
    for (const vp of [{ width: 390, height: 844 }, { width: 1280, height: 800 }]) {
      const ctx = await b.newContext({ viewport: vp });
      const pg = await ctx.newPage();
      const errors = []; pg.on("pageerror", (e) => errors.push(e.message));
      const email = `ui${Date.now()}_${i}_${vp.width}@example.com`;
      await pg.goto(`${API}/login`);
      await pg.fill('input[autocomplete="name"]', "הורה");
      await pg.fill('input[type="email"]', email);
      await pg.fill('input[type="password"]', "Password123");
      await pg.click('form.auth-form button.btn-primary');
      await pg.waitForURL(/\/app/, { timeout: 15000 }).catch(() => {});
      ok(/\/app/.test(pg.url()), `signup ${email} ended at ${pg.url()} ${await pg.locator(".alert,.err,[role=alert]").first().textContent().catch(() => "")}`);
      ok(!(await pg.content()).includes("בדקו את המייל"), "mail step shown");
      // An old account, never confirmed, signs in from the login tab.
      const old = `uiold${Date.now()}_${i}_${vp.width}@example.com`;
      await fetch(`${SB}/auth/v1/signup?unconfirmed=1`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email: old, password: "Password123" }) });
      const p2 = await (await b.newContext({ viewport: vp })).newPage();
      await p2.goto(`${API}/login`);
      await p2.getByRole("button", { name: "התחברות", exact: true }).click();
      await p2.fill('input[type="email"]', old);
      await p2.fill('input[type="password"]', "Password123");
      await p2.click('form.auth-form button.btn-primary');
      await p2.waitForURL(/\/app/, { timeout: 15000 }).catch(() => {});
      ok(/\/app/.test(p2.url()), `old login ended at ${p2.url()}`);
      // Wrong password: a clear message, stays on the page.
      const p3 = await (await b.newContext({ viewport: vp })).newPage();
      await p3.goto(`${API}/login`);
      await p3.getByRole("button", { name: "התחברות", exact: true }).click();
      await p3.fill('input[type="email"]', old);
      await p3.fill('input[type="password"]', "WrongPass1");
      await p3.click('form.auth-form button.btn-primary');
      await p3.waitForTimeout(1200);
      ok(/\/login/.test(p3.url()), "wrong password left the page");
      ok(/אימייל או סיסמה|שגוי|לא נכונ/.test(await p3.content()), "wrong password message");
      ok(errors.length === 0, `page errors ${errors}`);
      await ctx.close();
    }
  }
  await b.close();
  console.log(`auth-ui: ${pass} passed, ${fail} failed`);
  process.exit(fail ? 1 : 0);
})();
