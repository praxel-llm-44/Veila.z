// Round 4 (server, 5000+ checks): settings that save themselves (many quick saves), every
// field valid and invalid, devices getting each change, who may call what, reports and counts.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100";
let fails = 0, n = 0;
const ok = (c, m) => { n++; if (!c) { fails++; if (fails < 60) console.log("✘ " + m); } };
async function j(url, opt = {}) {
  const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? (typeof opt.body === "string" ? opt.body : JSON.stringify(opt.body)) : undefined });
  const t = await r.text(); let d = {}; try { d = JSON.parse(t); } catch {} return { s: r.status, d };
}
let mail = 0;
const signup = async () => (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `r4u${++mail}.${Date.now()}@t.com`, password: "password123" } })).d.access_token;
const as = (t) => ({ authorization: `Bearer ${t}` });
let seed = 12345; const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff);
const pick = (a) => a[Math.floor(rnd() * a.length)];
const CATS = ["nudity","sexual_suggestive","immodest_ads","violence","gore","weapons","drugs_alcohol","gambling","profanity","hate","self_harm","dating","horror"];
async function family(type = "parent") {
  const A = await signup();
  await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "הורה", account_type: type, pin: "2468" } });
  return A;
}
async function kid(A, preset = "kids") {
  const c = (await j(`${API}/api/children`, { method: "POST", headers: as(A), body: { name: "ילד" + Math.floor(rnd() * 1000), preset } })).d.child;
  const code = (await j(`${API}/api/children/${c.id}/code`, { method: "POST", headers: as(A) })).d.code;
  const dev = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy", platform: "android" } })).d.device_token;
  return { c, dev };
}
const clone = (o) => JSON.parse(JSON.stringify(o));
function mutate(s) {
  const x = clone(s); const p = x.policy;
  switch (Math.floor(rnd() * 12)) {
    case 0: p.categories[pick(CATS)] = pick(["block", "blur", "allow"]); break;
    case 1: p.sensitivity = pick(["strict", "balanced", "relaxed"]); break;
    case 2: p.blocked_domains = [...new Set([...p.blocked_domains, pick(["tiktok.com", "casino.com", "a.co.il", "x.net"])])].slice(0, 20); break;
    case 3: p.blocked_apps = [...new Set([...p.blocked_apps, pick(["TikTok", "טיקטוק", "Roblox", "YouTube"])])]; break;
    case 4: p.blocked_keywords = [...new Set([...p.blocked_keywords, pick(["נשק", "קללה", "word", "מילה"])])]; break;
    case 5: p.daily_limit_min = pick([0, 30, 60, 120, 240]); break;
    case 6: p.bedtime = { ...p.bedtime, enabled: rnd() > 0.5, start: pick(["20:00", "21:30", "22:00"]), end: pick(["06:30", "07:00"]) }; break;
    case 7: x.blur = Math.floor(rnd() * 101); break;
    case 8: x.speed = Math.floor(rnd() * 4); break;
    case 9: x.block_color = pick(["black", "gray", "white"]); break;
    case 10: p.text_everywhere = !p.text_everywhere; break;
    case 11: p.app_limits = rnd() > 0.5 ? { TikTok: pick([15, 30, 60]) } : {}; break;
  }
  return x;
}
const INVALID = [
  ["category value", (s) => { s.policy.categories.weapons = "maybe"; }],
  ["missing category", (s) => { delete s.policy.categories.nudity; }],
  ["sensitivity", (s) => { s.policy.sensitivity = "extreme"; }],
  ["blur > 100", (s) => { s.blur = 101; }],
  ["blur < 0", (s) => { s.blur = -1; }],
  ["blur not a number", (s) => { s.blur = "70"; }],
  ["speed 4", (s) => { s.speed = 4; }],
  ["speed fraction", (s) => { s.speed = 1.5; }],
  ["block colour", (s) => { s.block_color = "pink"; }],
  ["daily limit too big", (s) => { s.policy.daily_limit_min = 2000; }],
  ["daily limit negative", (s) => { s.policy.daily_limit_min = -5; }],
  ["bedtime time", (s) => { s.policy.bedtime.start = "25:00x"; }],
  ["bedtime day 8", (s) => { s.policy.bedtime.days = [8]; }],
  ["domain list not a list", (s) => { s.policy.blocked_domains = "tiktok.com"; }],
  ["too many domains", (s) => { s.policy.blocked_domains = Array.from({ length: 501 }, (_, i) => `d${i}.com`); }],
  ["word too long", (s) => { s.policy.blocked_keywords = ["x".repeat(201)]; }],
  ["app limit 0", (s) => { s.policy.app_limits = { TikTok: 0 }; }],
  ["mode", (s) => { s.policy.mode = "admin"; }],
  ["pin letters", (s) => { s.pin = "12ab"; }],
  ["message too long", (s) => { s.policy.block_message_he = "א".repeat(301); }],
];

(async () => {
  const t0 = Date.now();
  /* ---------- A. autosave: many quick saves, each one lands, devices follow ---------- */
  for (let f = 0; f < 8; f++) {
    const A = await family();
    const { c, dev } = await kid(A, pick(["kids", "teens", "basic"]));
    let cur = (await j(`${API}/api/me`, { headers: as(A) })).d.children[0].settings;
    let version = (await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: 0 } })).d.version;
    for (let i = 0; i < 60; i++) {
      const next = mutate(cur);
      const changed = JSON.stringify(next) !== JSON.stringify(cur);
      const r = await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { settings: next } });
      ok(r.s === 200, `save #${i} (${r.s} ${r.d.error || ""})`);
      ok(JSON.stringify(r.d.child.settings) === JSON.stringify(next), `save #${i} returns what was saved`);
      ok(r.d.child.version === version + (changed ? 1 : 0), `save #${i}: version moves only on a real change (${r.d.child.version} vs ${version}, changed=${changed})`);
      version = r.d.child.version;
      const s = await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: changed ? version - 1 : version } });
      ok(s.s === 200 && s.d.version === version, `device sees version ${version}`);
      if (changed) ok(JSON.stringify(s.d.settings) === JSON.stringify(next), `device gets save #${i}`);
      else ok(s.d.settings === undefined, `device is not sent unchanged settings again`);
      cur = next;
    }
    // Saving the same settings again and again changes nothing.
    for (let i = 0; i < 10; i++) {
      const r = await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { settings: cur } });
      ok(r.s === 200 && r.d.child.version === version, `unchanged save #${i} keeps version`);
    }
    // The activity list gets one line per editing session, not one per touch.
    const act = (await j(`${API}/api/me`, { headers: as(A) })).d.activity.filter((a) => a.kind === "settings" && a.child_id === c.id);
    ok(act.length <= 1, `one activity line for 60 quick saves (got ${act.length})`);
  }

  /* ---------- B. every invalid field is refused and changes nothing ---------- */
  {
    const A = await family();
    const { c, dev } = await kid(A);
    const good = (await j(`${API}/api/me`, { headers: as(A) })).d.children[0].settings;
    for (let round = 0; round < 25; round++) {
      for (const [name, f] of INVALID) {
        const bad = clone(good); f(bad);
        const r = await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { settings: bad } });
        ok(r.s === 400, `invalid ${name} refused (${r.s})`);
        ok(typeof r.d.error === "string" && r.d.error.length > 0, `invalid ${name} explains`);
      }
      const after = (await j(`${API}/api/me`, { headers: as(A) })).d.children[0];
      ok(JSON.stringify(after.settings) === JSON.stringify(good), `round ${round}: settings untouched`);
      // Also through the child's phone with the parent code.
      const [name, f] = pick(INVALID); const bad = clone(good); f(bad);
      const r = await j(`${API}/api/device/manage`, { method: "POST", headers: { ...as(dev), "x-parent-pin": "2468" }, body: { settings: bad } });
      ok(r.s === 400, `invalid ${name} via the child's phone refused (${r.s})`);
    }
    // Broken bodies.
    for (const body of ["{", "null", "[]", "\"x\"", "{\"settings\":5}", "{\"lock_minutes\":-1}", "{\"lock_minutes\":99999999}", "{\"pass_minutes\":0.001}", "{\"name\":\"\"}", "{\"color\":\"red\"}"]) {
      for (let k = 0; k < 5; k++) {
        const r = await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body });
        ok(r.s === 400, `bad body ${body} refused (${r.s})`);
      }
    }
  }

  /* ---------- C. who may call what ---------- */
  {
    const A = await family(); const B = await family();
    const a = await kid(A); const b = await kid(B);
    const bad = "Bearer nope";
    const routes = [
      ["GET", `/api/me`], ["POST", `/api/children`], ["PUT", `/api/children/${a.c.id}`], ["DELETE", `/api/children/${a.c.id}`],
      ["POST", `/api/children/${a.c.id}/code`], ["PUT", `/api/devices/x`], ["DELETE", `/api/devices/x`], ["POST", `/api/family/invite`],
    ];
    for (let round = 0; round < 15; round++) {
      for (const [m, path] of routes) {
        const none = await j(`${API}${path}`, { method: m, body: m === "GET" ? undefined : { name: "x" } });
        ok(none.s === 401, `${m} ${path} without sign-in → 401 (${none.s})`);
        const wrong = await j(`${API}${path}`, { method: m, headers: { authorization: bad }, body: m === "GET" ? undefined : { name: "x" } });
        ok(wrong.s === 401, `${m} ${path} with a bad token → 401 (${wrong.s})`);
        const dev = await j(`${API}${path}`, { method: m, headers: as(a.dev), body: m === "GET" ? undefined : { name: "x" } });
        ok(dev.s === 401 || dev.s === 403, `${m} ${path} with a device token is refused (${dev.s})`);
      }
      // Another family can't touch this child.
      for (const [m, path, body] of [["PUT", `/api/children/${a.c.id}`, { name: "גנב" }], ["PUT", `/api/children/${a.c.id}`, { lock_minutes: 10 }], ["DELETE", `/api/children/${a.c.id}`], ["POST", `/api/children/${a.c.id}/code`]]) {
        const r = await j(`${API}${path}`, { method: m, headers: as(B), body });
        ok(r.s === 404 || r.s === 403, `other family ${m} ${path} refused (${r.s})`);
      }
      // A device can't manage with a wrong code, or another family's code.
      for (const pin of ["", "0000", "1111", "24680", "abcd"]) {
        const r = await j(`${API}/api/device/manage`, { method: "POST", headers: { ...as(a.dev), "x-parent-pin": pin }, body: { lock_minutes: 5 } });
        ok(r.s === 403 || r.s === 400 || r.s === 429, `wrong parent code "${pin}" refused (${r.s})`);
      }
      const still = (await j(`${API}/api/me`, { headers: as(A) })).d.children.find((x) => x.id === a.c.id);
      ok(still && still.name !== "גנב" && !still.lock_until, `round ${round}: the child is untouched`);
    }
  }

  /* ---------- D. lock / extra time / pause, through the parent and the child's phone ---------- */
  {
    const A = await family();
    const { c, dev } = await kid(A);
    for (let i = 0; i < 160; i++) {
      const kind = pick(["lock_minutes", "pass_minutes", "free_minutes"]);
      const min = pick([0, 1, 5, 15, 30, 60, 120]);
      const viaPhone = rnd() > 0.5;
      const r = viaPhone
        ? await j(`${API}/api/device/manage`, { method: "POST", headers: { ...as(dev), "x-parent-pin": "2468" }, body: { [kind]: min } })
        : await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { [kind]: min } });
      ok(r.s === 200, `${kind}=${min} ${viaPhone ? "on the phone" : "from the parent"} (${r.s} ${r.d.error || ""})`);
      const s = (await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: 9999 } })).d;
      const field = { lock_minutes: "lock_until", pass_minutes: "pass_until", free_minutes: "free_until" }[kind];
      const now = Date.now();
      if (min === 0) ok(!s[field], `${kind}=0 clears ${field}`);
      else {
        ok(s[field] > now + (min - 1) * 60_000 && s[field] <= now + (kind === "pass_minutes" ? 1e9 : min * 60_000 + 5000), `${field} about ${min} min ahead`);
        if (kind === "lock_minutes") ok(!s.pass_until, "a lock ends extra time");
        if (kind === "pass_minutes") ok(!s.lock_until, "extra time ends a lock");
      }
    }
  }

  /* ---------- E. reports and the hidden count ---------- */
  {
    const A = await family();
    const { c, dev } = await kid(A);
    let last = 0;
    for (let i = 0; i < 150; i++) {
      const valid = rnd() > 0.2;
      const count = valid ? last + Math.floor(rnd() * 5) : -3;
      const body = valid
        ? { version: 0, app_version: "0.8.0", service_on: rnd() > 0.1, blocked_count: count, usage_min: { TikTok: Math.floor(rnd() * 200) }, apps: ["TikTok", "YouTube"] }
        : pick([{ blocked_count: -3 }, { usage_min: { x: -1 } }, { platform: "ios" }, { apps: "x" }]);
      const s = await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body });
      ok(s.s === 200, `report #${i} accepted or ignored, never an error (${s.s})`);
      const d = (await j(`${API}/api/me`, { headers: as(A) })).d.children.find((x) => x.id === c.id).devices[0];
      if (valid) { ok(d.report.blocked_count === count, `parent sees hidden count ${count}`); last = count; }
      else ok((d.report.blocked_count ?? 0) === last, `a bad report doesn't change the count`);
    }
    const r = await j(`${API}/api/device/sync`, { method: "POST", headers: { authorization: "Bearer nope" }, body: {} });
    ok(r.s === 401, "unknown device → 401");
  }

  /* ---------- F. self mode: loosening waits an hour, tightening is instant ---------- */
  {
    const A = await family("self");
    const meR = (await j(`${API}/api/me`, { headers: as(A) })).d;
    const c = meR.children && meR.children[0];
    if (!c) { ok(false, "self account has its own profile"); }
    else {
      let cur = c.settings;
      for (let i = 0; i < 80; i++) {
        const tighten = rnd() > 0.5;
        const next = clone(cur); const cat = pick(CATS);
        next.policy.categories[cat] = tighten ? "block" : "allow";
        const looser = cur.policy.categories[cat] !== "allow" && !tighten;
        const r = await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { settings: next } });
        ok(r.s === 200, `self save #${i}`);
        if (looser) { ok(r.d.note === "pending", `loosening ${cat} waits an hour`); await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { cancel_pending: true } }); }
        else { ok(r.d.note !== "pending", `tightening/same ${cat} is instant`); cur = r.d.child.settings; }
      }
    }
  }

  /* ---------- G. (bug found: broken JSON was taken as an empty request) every route refuses broken JSON ---------- */
  {
    const A = await family();
    const { c, dev } = await kid(A);
    const before = JSON.stringify((await j(`${API}/api/me`, { headers: as(A) })).d.children[0]);
    const broken = ["{", "{\"settings\":", "}{", "{'a':1}", "nul", "[1,2", "{\"lock_minutes\":5,}", "\u0000", "{{}}", "<xml/>", "tru", "{\"a\" 1}"];
    const routes = [
      ["PUT", `/api/children/${c.id}`, as(A)], ["POST", `/api/children`, as(A)], ["POST", `/api/me`, as(A)],
      ["POST", `/api/device/manage`, { ...as(dev), "x-parent-pin": "2468" }], ["POST", `/api/device/sync`, as(dev)],
      ["POST", `/api/device/request`, as(dev)], ["POST", `/api/device/pair`, {}], ["POST", `/api/family/join`, as(A)],
      ["PUT", `/api/devices/x`, as(A)],
    ];
    for (const [m, path, h] of routes) for (const b of broken) {
      const r = await j(`${API}${path}`, { method: m, headers: h, body: b });
      ok(r.s === 400 || r.s === 401, `${m} ${path} broken body ${JSON.stringify(b)} → 400 (${r.s})`);
      ok(typeof r.d.error === "string", `${m} ${path} broken body explains`);
    }
    // An empty body still means "nothing" where that is allowed.
    const e1 = await j(`${API}/api/device/manage`, { method: "POST", headers: { ...as(dev), "x-parent-pin": "2468" } });
    ok(e1.s === 200 && e1.d.child, "empty body on manage = check the code");
    const e2 = await j(`${API}/api/children/${c.id}/code`, { method: "POST", headers: as(A) });
    ok(e2.s === 200 && e2.d.code, "empty body on new code works");
    const after = JSON.stringify((await j(`${API}/api/me`, { headers: as(A) })).d.children[0]);
    ok(before.replace(/"code[^,]*,/g, "") .length > 0 && JSON.parse(after).settings && JSON.stringify(JSON.parse(after).settings) === JSON.stringify(JSON.parse(before).settings), "broken requests changed nothing");
  }

  /* ---------- H. delete the parent account and start over ---------- */
  for (let round = 0; round < 12; round++) {
    const email = `del${round}.${Date.now()}@t.com`;
    const su = await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email, password: "password123" } });
    const A = su.d.access_token;
    await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "דנה", account_type: "parent", pin: "2468" } });
    const { c, dev } = await kid(A);
    // A second parent (every other round): the family must stay for them.
    let B = null;
    if (round % 2 === 1) {
      const inv = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(A) })).d;
      B = await signup();
      const jr = await j(`${API}/api/family/join`, { method: "POST", headers: as(B), body: { code: inv.code } });
      ok(jr.s === 200, `round ${round}: second parent joined (${jr.s})`);
    }
    for (const [desc, opt] of [["no confirmation", { body: {} }], ["wrong word", { body: { confirm: "delete" } }], ["empty word", { body: { confirm: "" } }], ["broken body", { body: "{" }]]) {
      const r = await j(`${API}/api/me`, { method: "DELETE", headers: as(A), ...opt });
      ok(r.s === 400, `round ${round}: ${desc} refused (${r.s})`);
      ok((await j(`${API}/api/me`, { headers: as(A) })).s === 200, `round ${round}: ${desc}: account still there`);
    }
    const none = await j(`${API}/api/me`, { method: "DELETE", body: { confirm: "מחק" } });
    ok(none.s === 401, `round ${round}: without sign-in → 401 (${none.s})`);
    const del = round % 3 === 0
      ? await j(`${API}/api/me?confirm=${encodeURIComponent("מחק")}`, { method: "DELETE", headers: as(A) })
      : await j(`${API}/api/me`, { method: "DELETE", headers: as(A), body: { confirm: " מחק " } });
    ok(del.s === 200 && del.d.ok, `round ${round}: account deleted (${del.s} ${del.d.error || ""})`);
    ok((await j(`${API}/api/me`, { headers: as(A) })).s === 401, `round ${round}: old sign-in no longer works`);
    const sy = await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: 0 } });
    if (!B) {
      ok(sy.s === 401, `round ${round}: the child's phone is released (${sy.s})`);
      ok((await j(`${API}/api/children/${c.id}`, { method: "PUT", headers: as(A), body: { name: "x" } })).s === 401, `round ${round}: children can't be reached`);
    } else {
      ok(sy.s === 200, `round ${round}: with another parent, the child's phone stays (${sy.s})`);
      const mb = (await j(`${API}/api/me`, { headers: as(B) })).d;
      ok(mb.children && mb.children.some((x) => x.id === c.id), `round ${round}: the other parent still has the child`);
      ok(mb.family.members.length === 1 && mb.family.members[0].role === "owner", `round ${round}: the other parent is now the owner`);
    }
    // Start over with the same email.
    const again = await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email, password: "password123" } });
    ok(again.s === 200 && again.d.access_token, `round ${round}: same email signs up again (${again.s})`);
    const fresh = (await j(`${API}/api/me`, { headers: as(again.d.access_token) })).d;
    ok(fresh.family === null && !(fresh.children || []).length, `round ${round}: the new account starts empty`);
    const setup = await j(`${API}/api/me`, { method: "POST", headers: as(again.d.access_token), body: { name: "דנה", account_type: "parent", pin: "1357" } });
    ok(setup.s === 200 && setup.d.family && setup.d.family.has_pin, `round ${round}: new account set up`);
  }

  console.log(`server round 4: ${n} checks, ${fails} failed, ${Math.round((Date.now() - t0) / 1000)}s`);
})();
