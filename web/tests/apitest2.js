// v0.6 API suite: parent code, requests, on-device management, new codes, security, validation.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100";
let fails = 0, n = 0;
const ok = (c, m) => { n++; if (!c) { fails++; console.log("✘ " + m); } else if (process.env.V) console.log("✔ " + m); };
async function j(url, opt = {}) {
  const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? (typeof opt.body === "string" ? opt.body : JSON.stringify(opt.body)) : undefined });
  const t = await r.text(); let d = {}; try { d = JSON.parse(t); } catch {} return { s: r.status, d, h: r.headers };
}
let mail = 0;
const signup = async () => (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `u${++mail}.${Date.now()}@t.com`, password: "password123" } })).d.access_token;
const as = (t) => ({ authorization: `Bearer ${t}` });
const pinH = (dev, pin) => ({ ...as(dev), "x-parent-pin": pin });
async function family(pin) {
  const A = await signup();
  const body = { name: "הורה", account_type: "parent" }; if (pin !== undefined) body.pin = pin;
  const r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body });
  return { A, r };
}
async function childWithDevice(A, name = "נועה", preset = "kids") {
  const c = (await j(`${API}/api/children`, { method: "POST", headers: as(A), body: { name, preset } })).d.child;
  const code = (await j(`${API}/api/children/${c.id}/code`, { method: "POST", headers: as(A) })).d.code;
  const p = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy", platform: "android" } })).d;
  return { child: c, dev: p.device_token };
}
const me = async (A) => (await j(`${API}/api/me`, { headers: as(A) })).d;
const sync = async (dev, version = 0) => (await j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version } })).d;

(async () => {
  /* ---------- 1. parent code at sign-up ---------- */
  for (const bad of ["", "1", "12", "123", "abcd", "12a4", "123456789", "12 34", "١٢٣٤", "-1234", "12.34"]) {
    const { r } = await family(bad);
    ok(r.s === 400, `setup rejects parent code "${bad}" (${r.s})`);
  }
  for (const good of ["1234", "0000", "12345", "123456", "1234567", "12345678"]) {
    const { A, r } = await family(good);
    ok(r.s === 200 && r.d.family.has_pin === true, `setup accepts parent code ${good}`);
    ok(!JSON.stringify(r.d).includes(good) || good === "0000" ? !JSON.stringify(r.d.family).includes("pin_hash") : false, `overview does not leak code ${good}`);
    ok((await me(A)).family.has_pin, `has_pin persists (${good})`);
  }
  {
    const { r } = await family();
    ok(r.s === 400 || (r.s === 200 && r.d.family.has_pin === false), `parent without code: ${r.s}`);
  }
  {
    const S = await signup();
    const r = await j(`${API}/api/me`, { method: "POST", headers: as(S), body: { name: "יוסי", account_type: "self" } });
    ok(r.s === 200 && r.d.children[0].kind === "self", "self account needs no parent code");
    const r2 = await j(`${API}/api/me`, { method: "POST", headers: as(S), body: { pin: "1234" } });
    ok(r2.s >= 400, `self account cannot set a parent code (${r2.s})`);
  }

  /* ---------- 2. code on the child's device ---------- */
  const { A } = await family("2468");
  const { child, dev } = await childWithDevice(A);
  let st = await sync(dev);
  ok(st.pin && st.pin.hash && st.pin.salt && st.pin.hash.length === 64, "device gets hashed code for offline check");
  ok(!JSON.stringify(st).includes("2468"), "device never gets the code itself");
  ok(st.free_until === 0, "filter not paused by default");
  ok(Array.isArray(st.requests) && st.requests.length === 0, "no requests yet");
  ok(st.settings.block_color === "black", "default block color black");
  ok(st.settings.speed === 2, "default speed 2");
  // device verifies like the app does: sha256(salt:pin)
  const crypto = require("crypto");
  ok(crypto.createHash("sha256").update(st.pin.salt + ":2468").digest("hex") === st.pin.hash, "offline hash matches the app's formula");
  ok(crypto.createHash("sha256").update(st.pin.salt + ":2469").digest("hex") !== st.pin.hash, "wrong code hash differs");

  let r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, "2468") });
  ok(r.s === 200 && r.d.child_id === child.id && r.d.state, "right code opens parent mode");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, " 2468 ") });
  ok(r.s === 200, "code with spaces is trimmed");
  for (let i = 1; i <= 4; i++) {
    r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, "1111") });
    ok(r.s === 403 && r.d.error.includes(`נשארו ${5 - i}`), `wrong code #${i} → 403, ${5 - i} left`);
  }
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, "2468") });
  ok(r.s === 200, "right code resets the counter");
  for (let i = 1; i <= 5; i++) r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, "9999") });
  ok(r.s === 403 && r.d.error.includes("נחסמה"), "5th wrong code blocks");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, "2468") });
  ok(r.s === 429, "even the right code waits while blocked");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(dev, "2468"), body: { lock_minutes: 10 } });
  ok(r.s === 429, "manage is blocked too");
  for (const bad of ["", "abc", "12345678901", "<script>"]) {
    r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(dev, bad) });
    ok(r.s === 429, `blocked device stays blocked for "${bad}"`);
  }

  // fresh device for the rest
  const { child: c2, dev: d2 } = await childWithDevice(A, "איתי", "teens");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(d2, "2468") });
  ok(r.s === 200, "block is per device: other device still works");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: {} });
  ok(r.s === 200 && r.d.child.id === c2.id && r.d.child.settings, "manage with empty body returns the child");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: as(d2), body: {} });
  ok(r.s === 403, `manage without code refused (${r.s})`);
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH("x.y", "2468"), body: {} });
  ok(r.s === 401, "manage with fake device token refused");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { pass_minutes: 20 } });
  ok(r.s === 200 && r.d.child.pass_until > Date.now() + 19 * 60000, "parent on device gives 20 minutes");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { lock_minutes: 30 } });
  ok(r.s === 200 && r.d.child.lock_until > Date.now(), "parent on device locks");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { lock_minutes: 0 } });
  ok(r.s === 200 && !r.d.child.lock_until, "parent on device unlocks");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { free_minutes: 15 } });
  ok(r.s === 200 && r.d.child.free_until > Date.now() + 14 * 60000, "parent on device pauses the filter");
  st = await sync(d2, 99);
  ok(st.free_until > Date.now(), "device sees the paused filter");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { free_minutes: 0 } });
  ok(r.s === 200 && !r.d.child.free_until, "filter back on");
  ok((await sync(d2, 99)).free_until === 0, "device sees filter back on");
  const s2 = r.d.child.settings; s2.policy.blocked_keywords = ["קזינו", "הימורים"]; s2.block_color = "white";
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { settings: s2 } });
  ok(r.s === 200 && r.d.child.version === 2 && r.d.note === "", "parent on device saves settings");
  st = await sync(d2, 1);
  ok(st.settings && st.settings.policy.blocked_keywords.includes("הימורים") && st.settings.block_color === "white", "device gets the saved settings");
  for (const [k, v] of [["lock_minutes", -1], ["lock_minutes", 99999999], ["pass_minutes", 2000], ["free_minutes", -5], ["free_minutes", "10"], ["pass_minutes", 0.001]]) {
    r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { [k]: v } });
    ok(r.s === 400, `manage rejects ${k}=${JSON.stringify(v)}`);
  }
  for (const color of ["red", "", 5, null]) {
    const bad = structuredClone(s2); bad.block_color = color;
    r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(d2, "2468"), body: { settings: bad } });
    ok(r.s === 400, `manage rejects block color ${JSON.stringify(color)}`);
  }
  for (const color of ["black", "gray", "white"]) {
    const g = structuredClone(s2); g.block_color = color;
    r = await j(`${API}/api/children/${c2.id}`, { method: "PUT", headers: as(A), body: { settings: g } });
    ok(r.s === 200 && r.d.child.settings.block_color === color, `parent saves block color ${color}`);
  }
  {
    const g = structuredClone(s2); delete g.block_color;
    r = await j(`${API}/api/children/${c2.id}`, { method: "PUT", headers: as(A), body: { settings: g } });
    ok(r.s === 200 && r.d.child.settings.block_color === "black", "older clients without block color get black");
  }

  /* ---------- 3. changing the code ---------- */
  r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin: "13579" } });
  ok(r.s === 200 && r.d.family.has_pin, "parent changes the code");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(d2, "2468") });
  ok(r.s === 403, "old code stops working");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(d2, "13579") });
  ok(r.s === 200, "new code works");
  st = await sync(d2, 99);
  ok(crypto.createHash("sha256").update(st.pin.salt + ":13579").digest("hex") === st.pin.hash, "device gets the new hash");
  r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { pin: "12" } });
  ok(r.s === 400, "short new code rejected");
  r = await j(`${API}/api/me`, { headers: as(A) });
  ok(r.d.family.name !== undefined && r.d.profile?.name !== "", "changing code keeps the name");

  /* ---------- 4. second parent and strangers ---------- */
  const inv = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(A) })).d.code;
  const B = await signup();
  r = await j(`${API}/api/family/join`, { method: "POST", headers: as(B), body: { code: inv } });
  ok(r.s === 200 && r.d.family.has_pin, "second parent sees the family has a code");
  r = await j(`${API}/api/me`, { method: "POST", headers: as(B), body: { pin: "8642" } });
  ok(r.s === 200, "second parent may change the code");
  ok((await j(`${API}/api/device/parent-check`, { method: "POST", headers: pinH(d2, "8642") })).s === 200, "code from second parent works");
  const { A: X } = await family("8642");
  const { dev: xdev } = await childWithDevice(X, "זר");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(xdev, "8642"), body: {} });
  ok(r.s === 200 && r.d.child.name === "זר", "same code in another family only opens their own child");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: { ...as(d2), "x-parent-token": X } });
  ok(r.s === 403, "stranger's sign-in refused on our device");
  r = await j(`${API}/api/device/parent-check`, { method: "POST", headers: { ...as(d2), "x-parent-token": B } });
  ok(r.s === 200, "second parent's sign-in works on device");

  /* ---------- 5. requests from the block screen ---------- */
  const { A: P } = await family("4321");
  const { child: k, dev: kd } = await childWithDevice(P, "מיה");
  for (const bad of [{}, { kind: "money" }, { kind: "" }, { kind: "time", target: "x".repeat(121) }, { kind: 5 }]) {
    r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: bad });
    ok(r.s === 400, `bad request body ${JSON.stringify(bad).slice(0, 40)} → 400`);
  }
  r = await j(`${API}/api/device/request`, { method: "POST", body: { kind: "time" } });
  ok(r.s === 401, "request needs a paired device");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "time", target: "YouTube" } });
  ok(r.s === 200 && r.d.request.status === "pending" && r.d.request.kind === "time", "child asks for more time");
  const tId = r.d.request.id;
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "time", target: "YouTube" } });
  ok(r.s === 200 && r.d.request.id === tId, "same request twice is not duplicated");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "content", target: "נשק" } });
  const cId = r.d.request.id; ok(r.s === 200 && cId !== tId, "child asks to see blocked content");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "site", target: "example.com" } });
  const sId = r.d.request.id; ok(r.s === 200, "child asks for a site");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "app", target: "TikTok" } });
  const aId = r.d.request.id; ok(r.s === 200, "child asks for an app");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "app", target: "Roblox" } });
  const dId = r.d.request.id;
  let o = await me(P);
  ok(o.requests.length === 5 && o.requests.every((q) => q.status === "pending"), `parent sees 5 pending requests (${o.requests.length})`);
  ok(o.requests.some((q) => q.child_name === "מיה"), "requests show the child's name");
  ok(o.activity.some((a) => a.kind === "request" && a.detail.includes("מיה")), "request appears in activity");
  ok((await me(X)).requests.length === 0, "other family sees no requests");
  r = await j(`${API}/api/requests/${tId}`, { method: "POST", headers: as(X), body: { approve: true } });
  ok(r.s === 404, "stranger cannot answer our request");
  r = await j(`${API}/api/requests/${tId}`, { method: "POST", body: { approve: true } });
  ok(r.s === 401, "answering needs sign-in");
  for (const bad of [{}, { approve: "yes" }, { approve: true, minutes: 0.1 }, { approve: true, minutes: 5000 }]) {
    r = await j(`${API}/api/requests/${tId}`, { method: "POST", headers: as(P), body: bad });
    ok(r.s === 400, `bad answer ${JSON.stringify(bad)} → 400`);
  }
  r = await j(`${API}/api/requests/00000000-0000-0000-0000-000000000000`, { method: "POST", headers: as(P), body: { approve: true } });
  ok(r.s === 404, "unknown request → 404");

  r = await j(`${API}/api/requests/${tId}`, { method: "POST", headers: as(P), body: { approve: true, minutes: 30 } });
  ok(r.s === 200 && r.d.request.status === "approved" && r.d.request.answer.includes("30"), "approve time 30");
  st = await sync(kd, 99);
  ok(st.pass_until > Date.now() + 29 * 60000, "device gets 30 more minutes");
  ok(st.requests.find((q) => q.id === tId)?.status === "approved", "device sees the answer");
  r = await j(`${API}/api/requests/${tId}`, { method: "POST", headers: as(P), body: { approve: true, minutes: 60 } });
  ok(r.s === 200 && r.d.request.answer.includes("30"), "answering twice changes nothing");
  ok((await sync(kd, 99)).pass_until < Date.now() + 31 * 60000, "no double time");

  r = await j(`${API}/api/requests/${cId}`, { method: "POST", headers: as(P), body: { approve: true, minutes: 15 } });
  ok(r.s === 200 && r.d.request.status === "approved", "approve content 15");
  st = await sync(kd, 99);
  ok(st.free_until > Date.now() + 14 * 60000 && st.free_until < Date.now() + 16 * 60000, "filter paused 15 minutes");
  o = await me(P);
  ok(o.children.find((c) => c.id === k.id).free_until > Date.now(), "parent sees the pause");

  const v0 = (await me(P)).children.find((c) => c.id === k.id).version;
  r = await j(`${API}/api/requests/${sId}`, { method: "POST", headers: as(P), body: { approve: true } });
  ok(r.s === 200 && r.d.request.answer.includes("example.com"), "approve site");
  st = await sync(kd, v0);
  ok(st.settings && st.settings.policy.allowed_domains.includes("example.com"), "site moved to allowed list");
  ok(!st.settings.policy.blocked_domains.includes("example.com"), "site not in blocked list");

  const kids = (await me(P)).children.find((c) => c.id === k.id);
  const ks = kids.settings; ks.policy.blocked_apps = [...ks.policy.blocked_apps, "TikTok", "Roblox"];
  await j(`${API}/api/children/${k.id}`, { method: "PUT", headers: as(P), body: { settings: ks } });
  r = await j(`${API}/api/requests/${aId}`, { method: "POST", headers: as(P), body: { approve: true } });
  ok(r.s === 200, "approve app");
  st = await sync(kd, 0);
  ok(!st.settings.policy.blocked_apps.includes("TikTok") && st.settings.policy.blocked_apps.includes("Roblox"), "only the asked app is unblocked");

  r = await j(`${API}/api/requests/${dId}`, { method: "POST", headers: as(P), body: { approve: false } });
  ok(r.s === 200 && r.d.request.status === "denied" && r.d.request.answer === "ההורה לא אישר", "deny app");
  st = await sync(kd, 0);
  ok(st.settings.policy.blocked_apps.includes("Roblox"), "denied app stays blocked");
  ok(st.requests.find((q) => q.id === dId)?.status === "denied", "device sees the denial");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "app", target: "Roblox" } });
  ok(r.s === 200 && r.d.request.id !== dId && r.d.request.status === "pending", "child can ask again after a denial");
  o = await me(P);
  ok(o.activity.some((a) => a.detail.includes("אישר")) && o.activity.some((a) => a.detail.includes("דחה")), "answers logged");

  // flood limit
  let last;
  for (let i = 0; i < 25; i++) last = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "site", target: `s${i}.com` } });
  ok(last.s === 429, `more than 20 pending requests refused (${last.s})`);

  // self-mode: approval of a site applies at once
  // removed device cannot ask
  const kDev = (await me(P)).children.find((c) => c.id === k.id).devices[0].id;
  await j(`${API}/api/devices/${kDev}`, { method: "DELETE", headers: as(P) });
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(kd), body: { kind: "time" } });
  ok(r.s === 401, "removed device cannot send requests");
  r = await j(`${API}/api/device/manage`, { method: "POST", headers: pinH(kd, "4321"), body: {} });
  ok(r.s === 401, "removed device cannot use parent code");

  /* ---------- 6. new pairing code / invite ---------- */
  const { A: Q } = await family("1357");
  const qc = (await j(`${API}/api/children`, { method: "POST", headers: as(Q), body: { name: "רון", preset: "kids" } })).d.child;
  const c1 = (await j(`${API}/api/children/${qc.id}/code`, { method: "POST", headers: as(Q) })).d;
  ok(c1.code && c1.expires_at > Date.now(), "first code with expiry");
  const c2b = (await j(`${API}/api/children/${qc.id}/code`, { method: "POST", headers: as(Q) })).d;
  ok(c2b.code !== c1.code, "new code is different");
  r = await j(`${API}/api/device/pair`, { method: "POST", body: { code: c1.code } });
  ok(r.s === 200, "the earlier code still works (two parents can each show a code)");
  r = await j(`${API}/api/device/pair`, { method: "POST", body: { code: c2b.code, name: "A" } });
  ok(r.s === 200, "new code pairs");
  r = await j(`${API}/api/children/${qc.id}/code`, { method: "POST", headers: as(X) });
  ok(r.s === 404, "stranger cannot make a code for our child");
  const i1 = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(Q) })).d.code;
  const i2 = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(Q) })).d.code;
  ok(i1 !== i2, "new invite is different");
  const Z = await signup();
  ok((await j(`${API}/api/family/join`, { method: "POST", headers: as(Z), body: { code: i1 } })).s === 404, "old invite stops working");
  ok((await j(`${API}/api/family/join`, { method: "POST", headers: as(Z), body: { code: i2 } })).s === 200, "new invite works");
  // codes for two children don't cancel each other
  const qc2 = (await j(`${API}/api/children`, { method: "POST", headers: as(Q), body: { name: "גל", preset: "kids" } })).d.child;
  const ca = (await j(`${API}/api/children/${qc.id}/code`, { method: "POST", headers: as(Q) })).d.code;
  const cb = (await j(`${API}/api/children/${qc2.id}/code`, { method: "POST", headers: as(Q) })).d.code;
  ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: ca } })).s === 200, "child 1 code still valid after child 2 code");
  ok((await j(`${API}/api/device/pair`, { method: "POST", body: { code: cb } })).d.child_name === "גל", "child 2 code pairs to child 2");

  /* ---------- 7. parent pauses / web routes ---------- */
  r = await j(`${API}/api/children/${qc.id}`, { method: "PUT", headers: as(Q), body: { free_minutes: 30 } });
  ok(r.s === 200 && r.d.child.free_until > Date.now() + 29 * 60000, "parent pauses filter from the app");
  r = await j(`${API}/api/children/${qc.id}`, { method: "PUT", headers: as(Q), body: { free_minutes: 0 } });
  ok(r.s === 200 && !r.d.child.free_until, "parent restores filter");
  r = await j(`${API}/api/children/${qc.id}`, { method: "PUT", headers: as(Q), body: { free_minutes: 99999 } });
  ok(r.s === 400, "pause longer than a day rejected");

  /* ---------- 8. CORS + odd input ---------- */
  const pre = await fetch(`${API}/api/device/manage`, { method: "OPTIONS", headers: { origin: "chrome-extension://abc", "access-control-request-headers": "x-parent-pin" } });
  ok(pre.status === 204 || pre.status === 200, "preflight ok");
  ok((pre.headers.get("access-control-allow-headers") || "").toLowerCase().includes("x-parent-pin"), "CORS allows x-parent-pin");
  for (const route of ["device/request", "device/manage", "device/parent-check", "device/sync"]) {
    r = await j(`${API}/api/${route}`, { method: "POST", headers: { authorization: "Bearer garbage" }, body: {} });
    ok(r.s === 401, `${route} with garbage token → 401`);
  }
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(xdev), body: "{not json" });
  ok(r.s === 400, `broken JSON → 400 (${r.s})`);
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(xdev), body: { kind: "site", target: "  spaced.com  " } });
  ok(r.s === 200 && r.d.request.target === "spaced.com", "target is trimmed");
  r = await j(`${API}/api/device/request`, { method: "POST", headers: as(xdev), body: { kind: "site", target: "<img src=x onerror=alert(1)>" } });
  ok(r.s === 200, "html in target stored as plain text");

  console.log(`\napi v0.6: ${n} checks, ${fails} failed`);
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(2); });
