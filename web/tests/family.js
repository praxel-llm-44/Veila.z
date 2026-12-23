// Whole-family simulation: two parents, 2–4 children, 1–3 devices each (phones and browsers),
// all acting at the same time, the way a real family's first evening would go.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100";
const FAMILIES = +(process.argv[2] || 50), PAR = +(process.argv[3] || 6);
let fails = 0, n = 0; const seen = new Map();
const ok = (c, m) => { n++; if (!c) { fails++; const k = m.replace(/f\d+[: ]/g, "").replace(/\d+/g, "#"); seen.set(k, (seen.get(k) || 0) + 1); if (seen.get(k) <= 2) console.log("✘ " + m); } };
async function j(url, opt = {}) {
  for (let t = 0; ; t++) {
    try {
      const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? JSON.stringify(opt.body) : undefined });
      const x = await r.text(); let d = {}; try { d = JSON.parse(x); } catch {} return { s: r.status, d };
    } catch (e) { if (t > 3) throw e; await new Promise((r) => setTimeout(r, 200)); }
  }
}
const as = (t, extra = {}) => ({ authorization: `Bearer ${t}`, ...extra });
let seed = +(process.argv[4] || 777); const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff);
const pick = (a) => a[Math.floor(rnd() * a.length)];
const CATS = ["nudity","sexual_suggestive","violence","gore","weapons","drugs_alcohol","gambling","profanity","hate","self_harm","dating","horror"];
let mail = 0;
async function user(name, pin) {
  const t = (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `fam${++mail}.${Date.now()}@t.com`, password: "password123" } })).d.access_token;
  return t;
}
const me = async (t) => (await j(`${API}/api/me`, { headers: as(t) })).d;
const sync = (dev, version, report = {}) => j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version, ...report } });

async function family(f) {
  const tag = `f${f}`;
  const A = await user(), B = await user();
  const pin = String(1000 + Math.floor(rnd() * 8999));
  let r = await j(`${API}/api/me`, { method: "POST", headers: as(A), body: { name: "אבא", account_type: "parent", pin } });
  ok(r.s === 200 && r.d.family?.has_pin, `${tag}: parent A set up (${r.s})`);
  // Second parent joins with the invite, while A is already adding children.
  const inv = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(A) })).d;
  ok(!!inv.code, `${tag}: invite code`);
  await j(`${API}/api/me`, { method: "POST", headers: as(B), body: { name: "אמא", account_type: "parent" } });
  const nk = 2 + Math.floor(rnd() * 3);
  const names = ["נועה", "איתי", "מיכל", "יונתן"].slice(0, nk);
  const [joined, ...made] = await Promise.all([
    j(`${API}/api/family/join`, { method: "POST", headers: as(B), body: { code: inv.code } }),
    ...names.map((nm, i) => j(`${API}/api/children`, { method: "POST", headers: as(A), body: { name: nm, preset: pick(["kids", "teens", "kids"]) } })),
  ]);
  ok(joined.s === 200, `${tag}: parent B joined (${joined.s} ${joined.d.error || ""})`);
  const kids = made.map((m) => m.d.child);
  ok(kids.every(Boolean) && new Set(kids.map((k) => k.id)).size === nk, `${tag}: ${nk} children created`);
  // Both parents see the same family.
  const [ma, mb] = await Promise.all([me(A), me(B)]);
  ok(ma.family?.id && ma.family.id === mb.family?.id, `${tag}: same family for both parents`);
  ok(ma.family.members.length === 2 && mb.family.members.length === 2, `${tag}: two parents listed`);
  ok(mb.family.has_pin, `${tag}: B sees the parent code is set`);
  ok(ma.children.length === nk && mb.children.length === nk, `${tag}: both see ${nk} children (${ma.children.length}/${mb.children.length})`);
  ok(ma.family.members.filter((m) => m.role === "owner").length === 1, `${tag}: exactly one owner`);

  // Pair devices: some codes made by A, some by B, all paired at once.
  const devs = [];
  await Promise.all(kids.map(async (k, i) => {
    const nd = 1 + Math.floor(rnd() * 3);
    for (let d = 0; d < nd; d++) {
      const who = (i + d) % 2 ? B : A;
      const code = (await j(`${API}/api/children/${k.id}/code`, { method: "POST", headers: as(who) })).d.code;
      ok(!!code, `${tag}: pairing code for ${k.name}`);
      const platform = d === 2 ? "browser" : "android";
      const p = await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: `${k.name}-${d}`, platform } });
      ok(p.s === 200 && p.d.device_token, `${tag}: ${k.name} device ${d} paired (${p.s} ${p.d.error || ""})`);
      if (p.d.device_token) devs.push({ kid: k, token: p.d.device_token, id: p.d.device?.id ?? p.d.device_id, name: `${k.name}-${d}`, version: 0, settings: null });
      // The same code can't pair a second device.
      const again = await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "x", platform } });
      ok(again.s >= 400, `${tag}: used code refused (${again.s})`);
    }
  }));
  // First sync of every device at once: each gets its own child, never a sibling's.
  const poll = async (label) => {
    const res = await Promise.all(devs.map((d) => sync(d.token, d.version, { blocked_count: Math.floor(rnd() * 5) })));
    res.forEach((x, i) => {
      const d = devs[i];
      ok(x.s === 200, `${tag}: ${label}: ${d.name} sync (${x.s})`);
      ok(x.d.child_id === d.kid.id && x.d.child_name, `${tag}: ${label}: ${d.name} gets its own child`);
      if (x.d.settings) { d.settings = x.d.settings; }
      if (typeof x.d.version === "number") { ok(x.d.version >= d.version, `${tag}: ${label}: version never goes back`); d.version = x.d.version; }
      ok(x.d.pin && x.d.pin.hash, `${tag}: ${label}: device can check the parent code offline`);
    });
  };
  await poll("first sync");
  const m2 = await me(B);
  for (const k of m2.children) ok(k.devices.length === devs.filter((d) => d.kid.id === k.id).length, `${tag}: B sees ${k.name}'s devices`);

  // Evening: both parents edit at the same time — different kids and the same kid.
  for (let round = 0; round < 4; round++) {
    const cur = await me(A);
    const edits = cur.children.map((k) => {
      const s = JSON.parse(JSON.stringify(k.settings));
      const c = pick(CATS); s.policy.categories[c] = pick(["block", "blur", "allow"]);
      if (rnd() < 0.4) s.policy.blocked_apps = [...new Set([...s.policy.blocked_apps, pick(["TikTok", "Roblox", "YouTube", "Instagram"])])];
      if (rnd() < 0.3) s.policy.daily_limit_min = pick([0, 60, 90, 120]);
      return { k, s, who: rnd() < 0.5 ? A : B };
    });
    // Same child from both parents at the same moment.
    const k0 = cur.children[round % nk];
    const sA = JSON.parse(JSON.stringify(k0.settings)); sA.policy.categories.weapons = "block"; sA.policy.blocked_keywords = [...sA.policy.blocked_keywords, "A" + round];
    const sB = JSON.parse(JSON.stringify(k0.settings)); sB.policy.categories.gambling = "block"; sB.policy.blocked_keywords = [...sB.policy.blocked_keywords, "B" + round];
    const results = await Promise.all([
      ...edits.filter((e) => e.k.id !== k0.id).map((e) => j(`${API}/api/children/${e.k.id}`, { method: "PUT", headers: as(e.who), body: { settings: e.s } })),
      j(`${API}/api/children/${k0.id}`, { method: "PUT", headers: as(A), body: { settings: sA } }),
      j(`${API}/api/children/${k0.id}`, { method: "PUT", headers: as(B), body: { settings: sB } }),
      ...devs.map((d) => sync(d.token, d.version)),
    ]);
    results.forEach((x) => ok(x.s === 200, `${tag}: round ${round}: request during edits (${x.s} ${x.d.error || ""})`));
    // Devices catch up: two polls are always enough, and every device ends with exactly the server's settings.
    await poll(`round ${round} poll 1`); await poll(`round ${round} poll 2`);
    const after = await me(B);
    for (const d of devs) {
      const k = after.children.find((c) => c.id === d.kid.id);
      ok(d.version === k.version, `${tag}: round ${round}: ${d.name} has the latest version (${d.version}/${k.version})`);
      ok(JSON.stringify(d.settings) === JSON.stringify(k.settings), `${tag}: round ${round}: ${d.name} has exactly the settings the parents see`);
    }
    const k0a = after.children.find((c) => c.id === k0.id);
    const kw = k0a.settings.policy.blocked_keywords;
    ok(kw.includes("A" + round) || kw.includes("B" + round), `${tag}: round ${round}: one of the two simultaneous edits is kept`);
    const mA = await me(A);
    ok(JSON.stringify(mA.children.map((c) => [c.id, c.version])) === JSON.stringify(after.children.map((c) => [c.id, c.version])), `${tag}: round ${round}: both parents see the same versions`);
  }

  // A child asks for more time; both parents answer at once — granted once, seen on the device.
  const d0 = devs[Math.floor(rnd() * devs.length)];
  const rq = await j(`${API}/api/device/request`, { method: "POST", headers: as(d0.token), body: { kind: "time", target: "" } });
  ok(rq.s === 200 && rq.d.request?.id, `${tag}: child asked for time (${rq.s})`);
  const [ra, rb] = await Promise.all([me(A), me(B)]);
  ok(ra.requests?.some((x) => x.id === rq.d.request?.id) && rb.requests?.some((x) => x.id === rq.d.request?.id), `${tag}: both parents see the request`);
  const t0 = Date.now();
  const [da, db] = await Promise.all([
    j(`${API}/api/requests/${rq.d.request.id}`, { method: "POST", headers: as(A), body: { approve: true, minutes: 30 } }),
    j(`${API}/api/requests/${rq.d.request.id}`, { method: "POST", headers: as(B), body: { approve: true, minutes: 30 } }),
  ]);
  ok(da.s === 200 && db.s === 200, `${tag}: both answers accepted (${da.s}/${db.s})`);
  const st = await sync(d0.token, d0.version);
  ok(st.d.pass_until > t0 && st.d.pass_until <= t0 + 31 * 60_000 + 5000, `${tag}: 30 minutes given once, not twice (${Math.round((st.d.pass_until - t0) / 60000)} min)`);
  ok(st.d.requests?.some((x) => x.id === rq.d.request.id && x.status === "approved"), `${tag}: the child's device sees "approved"`);
  // A sibling's device is not affected.
  const sib = devs.find((d) => d.kid.id !== d0.kid.id);
  if (sib) { const ss = await sync(sib.token, sib.version); ok(!ss.d.pass_until, `${tag}: sibling did not get the extra time`); }
  // Decline from the other parent afterwards changes nothing.
  const late = await j(`${API}/api/requests/${rq.d.request.id}`, { method: "POST", headers: as(B), body: { approve: false } });
  ok(late.d.request?.status === "approved", `${tag}: a late "no" doesn't undo the "yes"`);

  // Parent code on the child's phone: right code works, wrong one counts down.
  const okPin = await j(`${API}/api/device/parent-check`, { method: "POST", headers: as(d0.token, { "x-parent-pin": pin }) });
  ok(okPin.s === 200, `${tag}: parent code works on the child's phone (${okPin.s})`);
  const bad = await j(`${API}/api/device/parent-check`, { method: "POST", headers: as(d0.token, { "x-parent-pin": pin === "0000" ? "1111" : "0000" }) });
  ok(bad.s === 403, `${tag}: wrong code refused (${bad.s})`);
  const signedB = await j(`${API}/api/device/parent-check`, { method: "POST", headers: as(d0.token, { "x-parent-token": B }) });
  ok(signedB.s === 200, `${tag}: second parent can sign in on the child's phone (${signedB.s})`);
  // B changes the code; A's devices get the new one.
  const pin2 = String(1000 + Math.floor(rnd() * 8999));
  await j(`${API}/api/me`, { method: "POST", headers: as(B), body: { pin: pin2 } });
  ok((await j(`${API}/api/device/parent-check`, { method: "POST", headers: as(d0.token, { "x-parent-pin": pin2 }) })).s === 200, `${tag}: new code from parent B works`);
  if (pin2 !== pin) ok((await j(`${API}/api/device/parent-check`, { method: "POST", headers: as(sib?.token ?? d0.token, { "x-parent-pin": pin }) })).s === 403, `${tag}: old code stops working`);

  // Lock one child; only that child's devices are locked.
  const kl = kids[0];
  await j(`${API}/api/children/${kl.id}`, { method: "PUT", headers: as(B), body: { lock_minutes: 20 } });
  const ls = await Promise.all(devs.map((d) => sync(d.token, d.version)));
  ls.forEach((x, i) => ok(devs[i].kid.id === kl.id ? x.d.lock_until > Date.now() : !x.d.lock_until, `${tag}: lock only on ${kl.name}'s devices`));

  // Remove one device: it leaves, its sibling devices keep working.
  const gone = devs[devs.length - 1];
  const fam = await me(A);
  const gid = fam.children.flatMap((c) => c.devices).find((x) => x.name === gone.name)?.id;
  ok(!!gid, `${tag}: device listed by name`);
  if (gid) ok((await j(`${API}/api/devices/${gid}`, { method: "DELETE", headers: as(B) })).s === 200, `${tag}: B removed a device`);
  ok((await sync(gone.token, 0)).s === 401, `${tag}: removed device is released`);
  for (const d of devs.slice(0, -1)) ok((await sync(d.token, d.version)).s === 200, `${tag}: other devices keep working`);

  // Activity shows who did what.
  const act = (await me(A)).activity || [];
  ok(act.some((a) => a.detail?.includes("אמא")) && act.some((a) => a.detail?.includes("אבא") || a.detail?.includes("הורה")), `${tag}: history names both parents`);

  // Parent B leaves the family (every third family): A keeps everything.
  if (f % 3 === 0) {
    const mbm = await me(B);
    const meRow = mbm.family.members.find((m) => m.me);
    const lv = await j(`${API}/api/family/members/${meRow.user_id}`, { method: "DELETE", headers: as(B) });
    ok(lv.s === 200, `${tag}: B left (${lv.s} ${lv.d.error || ""})`);
    const ma2 = await me(A);
    ok(ma2.family.members.length === 1 && ma2.children.length === nk, `${tag}: A still has all ${nk} children`);
    ok((await j(`${API}/api/children/${kids[0].id}`, { method: "PUT", headers: as(B), body: { name: "x" } })).s >= 400, `${tag}: B can no longer edit`);
  }
}

(async () => {
  const t = Date.now();
  let next = 0;
  await Promise.all(Array.from({ length: PAR }, async () => {
    while (next < FAMILIES) { const f = next++; try { await family(f); } catch (e) { ok(false, `f${f}: crashed: ${e.message}`); } }
  }));
  console.log(`family: ${FAMILIES} families, ${n} checks, ${fails} failed, ${Math.round((Date.now() - t) / 1000)}s`);
  for (const [k, v] of [...seen].sort((a, b) => b[1] - a[1]).slice(0, 15)) console.log(`  ${v}× ${k}`);
})();
