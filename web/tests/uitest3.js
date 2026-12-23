// v0.6 UI suite in a real browser (desktop + phone): parent code at setup, new code, requests panel,
// pause filter, speed + block screen settings, change parent code, new invite.
const { chromium } = require("playwright");
const S = "/tmp/claude-0/s/214586828787/scratchpad/";
const API = "http://localhost:3100";
let n = 0, fails = 0;
const ok = (c, m) => { n++; if (!c) { fails++; console.log("✘ " + m); } };
const post = async (path, body, headers = {}) => {
  const r = await fetch(API + path, { method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify(body) });
  return { s: r.status, d: await r.json().catch(() => ({})) };
};
(async () => {
  const b = await chromium.launch();
  const errs = [];
  for (const [tag, vp] of [["d", { width: 1280, height: 860 }], ["t", { width: 820, height: 1180 }], ["m", { width: 390, height: 844 }], ["s", { width: 360, height: 640 }]]) {
    const ctx = await b.newContext({ viewport: vp, deviceScaleFactor: 2, permissions: ["clipboard-read", "clipboard-write"] });
    const p = await ctx.newPage();
    p.on("pageerror", (e) => errs.push(tag + ": " + e.message));
    const email = `ui6${tag}${Date.now()}@x.com`;
    await p.goto(API + "/");
    ok(await p.waitForSelector('[data-testid="nav-login"]', { timeout: 5000 }).then(() => true, () => false), `${tag}: visitor sees the sign-in link`);
    await p.goto(API + "/login");
    await p.fill("input[autocomplete=name]", "דנה");
    await p.fill("input[type=email]", email);
    await p.fill("input[type=password]", "password123");
    await p.click("button.btn-primary.wide");
    await p.waitForURL("**/app"); await p.waitForSelector(".choice-card");
    ok(!(await p.locator('[data-testid="nav-login"]').count()), `${tag}: no sign-in link once signed in`);
    ok(await p.locator(".nav-cta").textContent().then((t) => t.includes("החשבון שלי")), `${tag}: header shows my account`);
    // the reported bug: database without the update → clear error, no half account
    await post("/__mode", { legacy: true }).catch(() => {});
    await fetch("http://127.0.0.1:54321/__mode", { method: "POST", body: JSON.stringify({ legacy: true }) });
    await p.fill(".auth-form input", "דנה");
    await p.click(".choice-card >> nth=0");
    const cont = p.locator('button:has-text("המשך")');
    ok(await p.locator(".pin-setup").isVisible(), `${tag}: parent setup asks for a parent code`);
    ok(await cont.isDisabled(), `${tag}: continue disabled without a code`);
    await p.fill('[aria-label="קוד הורה"]', "12ab34");
    ok((await p.inputValue('[aria-label="קוד הורה"]')) === "1234", `${tag}: code field keeps digits only`);
    await p.fill('[aria-label="אימות קוד הורה"]', "1235");
    ok(await p.locator("text=הקודים לא זהים").isVisible(), `${tag}: mismatch warning`);
    ok(await cont.isDisabled(), `${tag}: continue disabled on mismatch`);
    await p.fill('[aria-label="קוד הורה"]', "123");
    await p.fill('[aria-label="אימות קוד הורה"]', "123");
    ok(await cont.isDisabled(), `${tag}: 3 digits not enough`);
    await p.fill('[aria-label="קוד הורה"]', "2580");
    await p.fill('[aria-label="אימות קוד הורה"]', "2580");
    ok(await cont.isEnabled(), `${tag}: continue enabled with matching code`);
    await p.screenshot({ path: S + `v7_${tag}1_setup_pin.png` });
    await cont.click();
    await p.waitForSelector(".auth-card [role=alert]");
    ok(await p.locator(".auth-card [role=alert]").textContent().then((t) => t.includes("SQL")), `${tag}: old database: setup shows why it failed`);
    ok(await p.locator(".choice-card").count() === 2, `${tag}: still on setup after the failure`);
    await p.screenshot({ path: S + `v7_${tag}_setup_error.png` });
    await fetch("http://127.0.0.1:54321/__mode", { method: "POST", body: JSON.stringify({ legacy: false }) });
    await cont.click();
    await p.waitForSelector(".kid.add");
    ok(true, `${tag}: after the update setup goes through`);
    ok(!(await p.locator("text=עוד לא הגדרת קוד הורה").count()), `${tag}: no "missing code" notice when set`);

    // add child + new code
    await p.click(".kid.add");
    await p.fill(".modal input", "נועה");
    await p.click('.modal button:has-text("המשך לחיבור")');
    await p.waitForSelector(".modal .code");
    const code1 = (await p.textContent(".modal .code")).replace("-", "").trim();
    ok(/^[A-Z0-9]{8}$/.test(code1), `${tag}: pairing code shown (${code1})`);
    ok(await p.locator("text=בתוקף עד").isVisible(), `${tag}: expiry shown`);
    const copyBtn = p.locator('.modal button:has-text("העתק קוד")');
    ok(await copyBtn.isVisible(), `${tag}: copy-code button right under the code`);
    await copyBtn.click();
    await p.waitForSelector('.modal button:has-text("✔ הקוד הועתק")');
    const clip = await p.evaluate(() => navigator.clipboard.readText());
    ok(clip.replace("-", "") === code1, `${tag}: clipboard has the code (${clip})`);
    await p.click('button:has-text("צור קוד חדש")');
    await p.waitForFunction((c) => { const e = document.querySelector(".modal .code"); return e && e.textContent.replace("-", "").trim() !== c; }, code1);
    const code2 = (await p.textContent(".modal .code")).replace("-", "").trim();
    ok(code2 !== code1, `${tag}: new code differs`);
    await p.screenshot({ path: S + `v7_${tag}2_newcode.png` });
    ok((await post("/api/device/pair", { code: "ZZZZ9999" })).s === 404, `${tag}: a made-up code is refused`);
    const pair = await post("/api/device/pair", { code: code2, name: "Galaxy", platform: "android" });
    ok(pair.s === 200, `${tag}: new code pairs`);
    const dev = { authorization: `Bearer ${pair.d.device_token}` };
    await p.click(".modal .close");

    // requests from the child's block screen
    await post("/api/device/request", { kind: "content", target: "נשק" }, dev);
    await post("/api/device/request", { kind: "site", target: "example.com" }, dev);
    await post("/api/device/request", { kind: "time", target: "YouTube" }, dev);
    await p.reload();
    await p.waitForSelector(".requests");
    ok((await p.locator(".req").count()) === 3, `${tag}: 3 requests shown`);
    ok(await p.locator(".requests h3").textContent().then((t) => t.includes("(3)")), `${tag}: count in title`);
    ok(await p.locator("text=מבקש לראות תוכן שנחסם").isVisible(), `${tag}: content request text`);
    await p.screenshot({ path: S + `v7_${tag}3_requests.png`, fullPage: tag === "d" });
    await p.locator(".req", { hasText: "example.com" }).locator('button:has-text("אשר")').click();
    await p.waitForFunction(() => document.querySelectorAll(".req").length === 2);
    ok(true, `${tag}: approved site disappears`);
    await p.locator(".req", { hasText: "תוכן" }).locator('button:has-text("15 דק")').click();
    await p.waitForFunction(() => document.querySelectorAll(".req").length === 1);
    await p.locator(".req").locator('button:has-text("דחה")').click();
    await p.waitForFunction(() => !document.querySelector(".requests"));
    ok(true, `${tag}: panel gone when all answered`);
    const st = (await post("/api/device/sync", { version: 0 }, dev)).d;
    ok(st.free_until > Date.now(), `${tag}: content approval paused the filter`);
    ok(st.settings.policy.allowed_domains.includes("example.com"), `${tag}: site approval allowed the site`);
    ok(st.requests.some((r) => r.status === "denied"), `${tag}: denial reached the device`);

    // child view: pause filter shown, restore
    await p.click(".kid:not(.add)");
    await p.waitForSelector(".child-head");
    ok(await p.locator("text=הסינון מושהה").isVisible(), `${tag}: child page shows paused filter`);
    await p.click('button:has-text("החזר את הסינון")');
    await p.waitForSelector("select:has(option:text('השהה סינון תוכן…'))");
    ok(true, `${tag}: filter restored from site`);
    ok((await post("/api/device/sync", { version: 0 }, dev)).d.free_until === 0, `${tag}: device sees filter on`);
    await p.selectOption("select:has(option:text('השהה סינון תוכן…'))", "10");
    await p.waitForSelector("text=הסינון מושהה");
    ok(true, `${tag}: pause 10 minutes from site`);

    // editor: speed + block color
    const speed = p.locator(".seg", { has: p.locator('button:has-text("מיידי")') });
    ok(await speed.isVisible(), `${tag}: speed setting visible`);
    ok(await speed.locator("button.on, button[aria-pressed=true], button.active").textContent().then((t) => t.includes("מהיר")).catch(() => false), `${tag}: default speed is fast`);
    await speed.locator('button:has-text("מיידי")').click();
    const colors = p.locator(".seg", { has: p.locator('button:has-text("לבן")') });
    await colors.locator('button:has-text("לבן")').click();
    ok(await p.locator(".block-preview.white").isVisible(), `${tag}: preview turns white`);
    await colors.locator('button:has-text("אפור")').click();
    ok(await p.locator(".block-preview.gray").isVisible(), `${tag}: preview turns gray`);
    await p.locator(".block-preview").scrollIntoViewIfNeeded();
    await p.screenshot({ path: S + `v7_${tag}4_blockscreen.png` });
    // v0.8: settings save themselves (no save bar).
    await p.waitForFunction(() => { const e = document.querySelector("[data-testid=autosave]"); return e && e.classList.contains("saved"); }, null, { timeout: 8000 });
    const st2 = (await post("/api/device/sync", { version: 0 }, dev)).d;
    ok(st2.settings.speed === 3 && st2.settings.block_color === "gray", `${tag}: device gets speed 3 + gray`);

    // profile: change parent code, new invite
    await p.click('.tabs button:has-text("פרופיל")');
    await p.waitForSelector("#pin");
    ok(await p.locator("#pin").textContent().then((t) => t.includes("מוגדר")), `${tag}: profile shows code is set`);
    await fetch("http://127.0.0.1:54321/__mode", { method: "POST", body: JSON.stringify({ legacy: true }) });
    await p.fill('[aria-label="קוד הורה חדש"]', "11223");
    await p.fill("#pin [aria-label=\"אימות קוד הורה\"]", "11223");
    await p.click('#pin button:has-text("החלף")');
    await p.waitForSelector("#pin [role=alert]");
    ok(await p.locator("#pin [role=alert]").textContent().then((t) => t.includes("SQL")), `${tag}: old database: code panel shows the error next to the button`);
    await p.waitForTimeout(21_000); // the page refreshes every 20s: the error must stay
    ok(await p.locator("#pin [role=alert]").isVisible(), `${tag}: error still shown after the auto refresh`);
    await p.screenshot({ path: S + `v7_${tag}_pin_error.png` });
    await fetch("http://127.0.0.1:54321/__mode", { method: "POST", body: JSON.stringify({ legacy: false }) });
    for (const pin of ["24680", "13579", "86420", "97531"]) {
      await p.fill('[aria-label="קוד הורה חדש"]', pin);
      await p.fill("#pin [aria-label=\"אימות קוד הורה\"]", pin);
      await p.click('#pin button:has-text("החלף")');
      await p.waitForSelector("#pin [role=status]");
      ok(await p.locator("#pin").textContent().then((t) => t.includes("✔ קוד הורה מוגדר")), `${tag}: save ${pin} shows saved`);
      ok((await p.inputValue('[aria-label="קוד הורה חדש"]')) === "", `${tag}: fields cleared after save ${pin}`);
    }
    const chk = await fetch(API + "/api/device/parent-check", { method: "POST", headers: { ...dev, "x-parent-pin": "97531" } });
    ok(chk.status === 200, `${tag}: new parent code works on the device`);
    const old = await fetch(API + "/api/device/parent-check", { method: "POST", headers: { ...dev, "x-parent-pin": "2580" } });
    ok(old.status === 403, `${tag}: old parent code refused`);
    await p.click('button:has-text("הזמן הורה נוסף")');
    await p.waitForSelector(".invite .code");
    const inv1 = await p.textContent(".invite .code");
    await p.click('button:has-text("הזמנה חדשה")');
    await p.waitForFunction((c) => document.querySelector(".invite .code")?.textContent !== c, inv1);
    ok(true, `${tag}: new invite code`);
    await p.screenshot({ path: S + `v7_${tag}5_profile.png`, fullPage: true });

    // sign out → sign-in link back
    await p.evaluate(() => { localStorage.removeItem("veila.session"); window.dispatchEvent(new Event("veila-auth")); });
    await p.waitForSelector('[data-testid="nav-login"]');
    ok(true, `${tag}: sign-in link returns after sign-out`);
    await ctx.close();
  }
  ok(errs.length === 0, "no page errors: " + errs.join(" | "));
  console.log(`ui round 3: ${n} checks, ${fails} failed`);
  await b.close();
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(2); });
