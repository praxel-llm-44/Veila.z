// Round 3: the reported bugs (parent code not saving on an old database, repeated saves),
// plus matrices over every request kind, answer, route and stranger.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100";
let fails = 0, n = 0;
const ok = (c, m) => { n++; if (!c) { fails++; console.log("✘ " + m); } else if (process.env.V) console.log("✔ " + m); };
async function j(url, opt = {}) {
  const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? JSON.stringify(opt.body) : undefined });
  const t = await r.text(); let d = {}; try { d = JSON.parse(t); } catch {} return { s: r.status, d };
}
let mail = 0;
const signup = async () => (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `r3u${++mail}.${Date.now()}@t.com`, password: "password123" } })).d.access_token;
const as = (t) => ({ authorization: `Bearer ${t}` });
const pinH = (dev, pin) => ({ ...as(dev), "x-parent-pin": pin });
const crypto = require("crypto");
const legacy = (on) => j(`${SB}/__mode`, { method: "POST", body: { legacy: on } });
async function family(pin = "2468") {
  const A = await signup();
  const r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "הורה", account_type: "parent", pin } });
  return { A, r };
}
async function kid(A, name = "נועה", preset = "kids") {
  const c = (await j(`${API}/api/children`, { method: "POST", headers: as(A), body: { name, preset } })).d.child;
  const code = (await j(`${API}/api/children/${c.id}/code`, { method: "POST", headers: as(A) })).d.code;
  const dev = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy", platform: "android" } })).d.device_token;
  return { c, dev };
}
const me = async (A) => (await j(`${API}/api/me`, { headers: as(A) })).d;
const sync = async (dev, v = 0) => (await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: v } })).d;

(async () => {
  /* ---------- A. reported bug: database without the v0.6 update ---------- */
  await legacy(true);
  let h = (await j(`${API}/api/health`)).d;
  ok(h.db && h.db.up_to_date === false, "health reports the database is not updated");
  ok(h.db.parent_code === false && h.db.requests === false && h.db.pause === false, "health names each missing part");
  {
    const A = await signup();
    const r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "דנה", account_type: "parent", pin: "2468" } });
    ok(r.s === 503, `sign-up with code on old database fails clearly (${r.s})`);
    ok((r.d.error || "").includes("SQL"), "error tells to run the SQL update");
    const m = await me(A);
    ok(m.family === null, "no half-made account is left behind");
    await legacy(false);
    const r2 = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "דנה", account_type: "parent", pin: "2468" } });
    ok(r2.s === 200 && r2.d.family.has_pin, "after the update the same sign-up works");
    await legacy(true);
    const r3 = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin: "1357" } });
    ok(r3.s === 503 && r3.d.error.includes("SQL"), "changing code on old database explains why");
    ok((await j(`${API}/api/me`, { headers: as(A) })).s === 200, "overview still works on old database");
    const kidR = await j(`${API}/api/children`, { method: "POST", headers: as(A), body: { name: "נועה", preset: "kids" } });
    ok(kidR.s === 200, "adding a child still works on old database");
    const code = (await j(`${API}/api/children/${kidR.d.child.id}/code`, { method: "POST", headers: as(A) })).d.code;
    const pr = await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "G" } });
    ok(pr.s === 200, "pairing still works on old database");
    const s = await j(`${API}/api/device/sync`, { method: "POST", headers: as(pr.d.device_token), body: { version: 0 } });
    ok(s.s === 200 && s.d.settings && Array.isArray(s.d.requests) && s.d.requests.length === 0, "child device sync still works on old database");
    const rq = await j(`${API}/api/device/request`, { method: "POST", headers: as(pr.d.device_token), body: { kind: "time" } });
    ok(rq.s === 503 && rq.d.error.includes("SQL"), "request on old database explains why");
    await legacy(false);
  }
  {
    const A = await signup();
    await legacy(true);
    const r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "יוסי", account_type: "self" } });
    ok(r.s === 200 && r.d.children.length === 1, "self account works on old database (no code needed)");
    await legacy(false);
  }
  h = (await j(`${API}/api/health`)).d;
  ok(h.db.up_to_date === true, "health reports up to date after update");

  /* ---------- B. reported bug: saving the code many times ---------- */
  {
    const { A } = await family("1111");
    const { dev } = await kid(A);
    let last = "1111";
    for (let i = 0; i < 20; i++) {
      const pin = String(2000 + i * 37);
      const r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin } });
      ok(r.s === 200 && r.d.family.has_pin, `save #${i + 1}: code ${pin} saved`);
      const st = await sync(dev, 99);
      ok(crypto.createHash("sha256").update(st.pin.salt + ":" + pin).digest("hex") === st.pin.hash, `save #${i + 1}: device gets it`);
      if (i % 5 === 4) {
        ok((await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, pin) })).s === 200, `save #${i + 1}: new code opens parent mode`);
        ok((await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, last) })).s === 403, `save #${i + 1}: previous code refused`);
      }
      last = pin;
    }
    const same = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin: last } });
    ok(same.s === 200, "saving the same code again is fine");
    const st = await sync(dev, 99);
    ok(crypto.createHash("sha256").update(st.pin.salt + ":" + last).digest("hex") === st.pin.hash, "same code still valid after re-save");
    const both = await Promise.all(["5555", "6666"].map((pin) => j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin } })));
    ok(both.every((r) => r.s === 200), "two quick saves both answer");
    const fin = await sync(dev, 99);
    const winner = ["5555", "6666"].find((p) => crypto.createHash("sha256").update(fin.pin.salt + ":" + p).digest("hex") === fin.pin.hash);
    ok(!!winner, `one of two quick saves wins (${winner})`);
    ok((await me(A)).activity.filter((a) => a.detail === "קוד ההורה עודכן").length >= 20, "each change is logged");
  }

  /* ---------- C. request matrix: kind × answer × minutes ---------- */
  const { A: P } = await family("4321");
  for (const kind of ["time", "content", "site", "app"]) {
    for (const approve of [true, false]) {
      for (const minutes of kind === "site" || kind === "app" ? [undefined] : [5, 15, 60, 240]) {
        const { A: F } = await family("4321");
        const { c, dev } = await kid(F, `ילד-${kind}`);
        const target = { time: "YouTube", content: "נשק", site: "games.example", app: "Roblox" }[kind];
        if (kind === "site" || kind === "app") {
          const s = (await me(F)).children.find((x) => x.id === c.id).settings;
          if (kind === "site") s.policy.blocked_domains = [...s.policy.blocked_domains, target];
          else s.policy.blocked_apps = [...s.policy.blocked_apps, target];
          await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(F), body: { settings: s } });
        }
        const tag = `${kind}/${approve ? "ok" : "no"}/${minutes ?? "-"}`;
        const r = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind, target } });
        ok(r.s === 200 && r.d.request.status === "pending", `${tag}: sent`);
        const a = await j(`${API}/api/requests/${r.d.request.id}`, { method: "POST", headers: as(F), body: { approve, ...(minutes ? { minutes } : {}) } });
        ok(a.s === 200 && a.d.request.status === (approve ? "approved" : "denied"), `${tag}: answered`);
        const st = await sync(dev, 0);
        ok(st.requests.find((x) => x.id === r.d.request.id)?.status === (approve ? "approved" : "denied"), `${tag}: device sees answer`);
        const t = Date.now();
        if (kind === "time") ok(approve ? Math.abs(st.pass_until - (t + minutes * 60000)) < 5000 : st.pass_until === 0, `${tag}: extra time ${approve ? "given" : "not given"}`);
        if (kind === "content") ok(approve ? Math.abs(st.free_until - (t + minutes * 60000)) < 5000 : st.free_until === 0, `${tag}: filter ${approve ? "paused" : "on"}`);
        if (kind === "site") ok(approve === st.settings.policy.allowed_domains.includes(target) && approve !== st.settings.policy.blocked_domains.includes(target), `${tag}: site lists right`);
        if (kind === "app") ok(approve !== st.settings.policy.blocked_apps.includes(target), `${tag}: app list right`);
        const again = await j(`${API}/api/requests/${r.d.request.id}`, { method: "POST", headers: as(F), body: { approve: !approve } });
        ok(again.d.request.status === (approve ? "approved" : "denied"), `${tag}: second answer ignored`);
      }
    }
  }

  /* ---------- D. strangers on every route ---------- */
  const { A: S } = await family("9999");
  const { c: sc, dev: sdev } = await kid(S, "זר");
  const { c: pc, dev: pdev } = await kid(P, "שלנו");
  const preq = (await j(`${API}/api/device/request`, { method: "POST", headers: as(pdev), body: { kind: "time" } })).d.request.id;
  const pDevId = (await me(P)).children.find((x) => x.id === pc.id).devices[0].id;
  const routes = [
    ["PUT", `/api/children/${pc.id}`, { lock_minutes: 5 }],
    ["PUT", `/api/children/${pc.id}`, { free_minutes: 5 }],
    ["PUT", `/api/children/${pc.id}`, { pass_minutes: 5 }],
    ["DELETE", `/api/children/${pc.id}`],
    ["POST", `/api/children/${pc.id}/code`],
    ["POST", `/api/requests/${preq}`, { approve: true }],
    ["DELETE", `/api/devices/${pDevId}`],
  ];
  for (const [method, path, body] of routes) {
    const r = await j(API + path, { method, headers: as(S), body });
    ok(r.s === 404 || r.s === 403, `stranger ${method} ${path.replace(/[0-9a-f-]{36}/g, ":id")} ${JSON.stringify(body ?? {})} → ${r.s}`);
    const anon = await j(API + path, { method, body });
    ok(anon.s === 401, `anonymous ${method} ${path.replace(/[0-9a-f-]{36}/g, ":id")} → ${anon.s}`);
  }
  ok((await sync(pdev, 0)).lock_until === 0, "our child was not locked by the stranger");
  ok((await me(P)).children.some((x) => x.id === pc.id), "our child still exists");
  // stranger's code on our device, our code on stranger's device
  ok((await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(pdev, "9999"), body: { lock_minutes: 5 } })).s === 403, "stranger's code refused on our device");
  ok((await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(sdev, "4321"), body: { lock_minutes: 5 } })).s === 403, "our code refused on stranger's device");
  // device token of one family cannot answer requests
  ok((await j(`${API}/api/requests/${preq}`, { method: "POST", headers: as(pdev), body: { approve: true } })).s === 401, "a child device cannot approve its own request");
  ok((await j(`${API}/api/children/${pc.id}`, { method: "PUT", headers: as(pdev), body: { pass_minutes: 60 } })).s === 401, "a child device cannot give itself time");
  ok((await j(`${API}/api/me`, { method: "POST", headers: as(pdev), body: { pin: "0000" } })).s === 401, "a child device cannot change the code");

  /* ---------- E. settings validation ---------- */
  const base = (await me(P)).children.find((x) => x.id === pc.id).settings;
  const mutations = [
    ["speed -1", (s) => (s.speed = -1)], ["speed 4", (s) => (s.speed = 4)], ["speed 1.5", (s) => (s.speed = 1.5)], ["speed text", (s) => (s.speed = "fast")],
    ["blur 101", (s) => (s.blur = 101)], ["blur -1", (s) => (s.blur = -1)],
    ["color red", (s) => (s.block_color = "red")], ["color number", (s) => (s.block_color = 1)],
    ["no policy", (s) => delete s.policy], ["policy string", (s) => (s.policy = "x")],
    ["message too long", (s) => (s.policy.block_message_he = "א".repeat(301))],
    ["category bad value", (s) => (s.policy.categories.nudity = "maybe")],
    ["daily limit negative", (s) => (s.policy.daily_limit_min = -5)],
    ["keywords not list", (s) => (s.policy.blocked_keywords = "סקס")],
  ];
  for (const [name, fn] of mutations) {
    const s = structuredClone(base); fn(s);
    const r = await j(`${API}/api/children/${pc.id}`, { method: "PUT", headers: as(P), body: { settings: s } });
    ok(r.s === 400, `settings rejected: ${name} (${r.s})`);
  }
  for (const speed of [0, 1, 2, 3]) for (const color of ["black", "gray", "white"]) {
    const s = structuredClone(base); s.speed = speed; s.block_color = color;
    const r = await j(`${API}/api/children/${pc.id}`, { method: "PUT", headers: as(P), body: { settings: s } });
    ok(r.s === 200 && r.d.child.settings.speed === speed && r.d.child.settings.block_color === color, `settings saved: speed ${speed} + ${color}`);
  }
  const st = await sync(pdev, 0);
  ok(st.settings.speed === 3 && st.settings.block_color === "white", "device gets the last saved speed and color");

  /* ---------- F. codes: new code many times ---------- */
  const fresh = (await j(`${API}/api/children`, { method: "POST", headers: as(P), body: { name: "חדש", preset: "kids" } })).d.child;
  const seen = new Set();
  let prev = null; const all = [];
  for (let i = 0; i < 10; i++) {
    const r = await j(`${API}/api/children/${fresh.id}/code`, { method: "POST", headers: as(P) });
    ok(r.s === 200 && /^[A-Z0-9]{8}$/.test(r.d.code) && !seen.has(r.d.code), `new code #${i + 1} is fresh`);
    seen.add(r.d.code);
    all.push(r.d.code);
    // Up to 4 codes stay open (two parents, two phones); the oldest beyond that closes.
    if (i >= 4) ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: all[i - 4] } })).s === 404, `code #${i - 3} closed after #${i + 1}`);
    prev = r.d.code;
  }
  for (const c of all.slice(-4, -1)) ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: c, name: "P" } })).s === 200, "the open older codes still pair");
  ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: prev, name: "A" } })).s === 200, "latest code pairs");
  ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: prev, name: "B" } })).s === 404, "latest code is single use");
  for (const bad of ["", "12", "ZZZZZZZZ", "' or 1=1 --", "x".repeat(200)]) {
    const r = await j(`${API}/api/device/pair`, { method: "POST", body: { code: bad } });
    ok(r.s === 404 || r.s === 400, `pair with "${bad.slice(0, 12)}" refused (${r.s})`);
  }

  console.log(`\napi round 3: ${n} checks, ${fails} failed`);
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(2); });
