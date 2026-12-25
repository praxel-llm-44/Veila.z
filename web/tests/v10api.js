// v0.10 server: exact times (fractions of minutes), ping, server clock, usage history, word style.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100";
let fails = 0, n = 0; const seen = new Map();
const ok = (c, m) => { n++; if (!c) { fails++; const k = m.replace(/f\d+/g, "f#"); seen.set(k, (seen.get(k) || 0) + 1); if (seen.get(k) <= 2) console.log("✘ " + m); } };
async function j(url, opt = {}) { const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? JSON.stringify(opt.body) : undefined }); const t = await r.text(); let d = {}; try { d = JSON.parse(t); } catch {} return { s: r.status, d }; }
const as = (t) => ({ authorization: `Bearer ${t}` });
let mail = 0; const RUN = Date.now().toString(36);
const user = async (name) => (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `v10_${RUN}_${++mail}@t.com`, password: "password123", data: { name } } })).d.access_token;
const near = (a, b, tol) => Math.abs(a - b) <= tol;

async function family(f) {
  const T = `f${f}`;
  const dad = await user("אבא"), other = await user("זר");
  await j(`${API}/api/me`, { method: "POST", headers: as(dad), body: { account_type: "parent", pin: "2468" } });
  await j(`${API}/api/me`, { method: "POST", headers: as(other), body: { account_type: "parent" } });
  const kid = (await j(`${API}/api/children`, { method: "POST", headers: as(dad), body: { name: "יואב", preset: "kids" } })).d.child;
  const code = (await j(`${API}/api/children/${kid.id}/code`, { method: "POST", headers: as(dad) })).d.code;
  const dev = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy A55", platform: "android" } })).d.device_token;
  const put = (b) => j(`${API}/api/children/${kid.id}`, { method: "PUT", headers: as(dad), body: b });
  const sync = (b = {}) => j(`${API}/api/device/sync`, { method: "POST", headers: as(dev), body: { version: 0, ...b } });
  const ping = () => j(`${API}/api/device/ping`, { headers: as(dev) });

  // Ping: answers fast with what changes at a parent's tap.
  let p0 = await ping();
  ok(p0.s === 200 && typeof p0.d.v === "number" && p0.d.l === 0 && p0.d.p === 0 && p0.d.f === 0 && near(p0.d.n, Date.now(), 3000), `${T}: ping shape (${JSON.stringify(p0.d)})`);
  ok((await j(`${API}/api/device/ping`, { headers: as("x.y") })).s === 401, `${T}: ping needs the device token`);
  ok((await j(`${API}/api/device/ping`)).s === 401, `${T}: ping without a token`);

  // Exact extra time: 4.5 minutes = 4:30, to the second.
  const minutesCases = [[4.5, 270], [1, 60], [0.25, 15], [9, 540], [1 / 60, 1], [2 + 7 / 60, 127], [90, 5400]];
  for (const [m, secs] of minutesCases) {
    await put({ pass_minutes: 0 });
    const t0 = Date.now();
    const r = await put({ pass_minutes: m });
    ok(r.s === 200, `${T}: pass ${m} accepted (${r.s} ${r.d.error || ""})`);
    const got = r.d.child?.pass_until - t0;
    ok(near(got, secs * 1000, 1500), `${T}: pass ${m} min = ${secs}s (got ${got}ms)`);
    const pg = await ping();
    ok(pg.d.p === r.d.child.pass_until, `${T}: ping sees the new extra time at once`);
    const s = await sync();
    ok(s.d.pass_until === r.d.child.pass_until && s.d.pass_from > 0 && near(s.d.pass_from, t0, 2500), `${T}: sync tells when the time was given (${s.d.pass_from - t0})`);
    ok(near(s.d.server_now, Date.now(), 3000), `${T}: sync gives the server's clock`);
  }
  const me = (await j(`${API}/api/me`, { headers: as(dad) })).d;
  ok((me.activity || []).some((a) => a.detail.includes("4 דקות ו-30 שניות")), `${T}: activity says 4 דקות ו-30 שניות`);
  ok((me.activity || []).some((a) => a.detail.includes("15 שניות")), `${T}: activity says 15 שניות`);
  ok((me.activity || []).some((a) => a.detail.includes("שעה ו-30 דקות")), `${T}: activity for 90 minutes`);
  for (const bad of [-1, 0.001, 24 * 60 + 1, "5", null])
    ok((await put({ pass_minutes: bad })).s === 400, `${T}: pass ${bad} refused`);
  // Lock for an exact time; lock_from comes back.
  const tl = Date.now();
  const lk = await put({ lock_minutes: 2.5 });
  ok(lk.s === 200 && near(lk.d.child.lock_until - tl, 150_000, 1500) && lk.d.child.pass_until === 0, `${T}: lock 2.5 min ends extra time (${lk.d.child.lock_until - tl})`);
  const sl = await sync();
  ok(sl.d.lock_from > 0 && near(sl.d.lock_from, tl, 2500) && sl.d.pass_from === 0, `${T}: sync tells when the lock started`);
  ok((await ping()).d.l === lk.d.child.lock_until, `${T}: ping sees the lock`);
  ok((await put({ lock_minutes: 7 * 24 * 60 + 1 })).s === 400, `${T}: lock over a week refused`);
  await put({ lock_minutes: 0 });
  ok((await ping()).d.l === 0, `${T}: ping sees the unlock`);
  // Filter pause, exact.
  const tf = Date.now();
  const fr = await put({ free_minutes: 0.75 });
  ok(fr.s === 200 && near(fr.d.child.free_until - tf, 45_000, 1500), `${T}: pause 45 s`);
  ok((await ping()).d.f === fr.d.child.free_until, `${T}: ping sees the pause`);
  await put({ free_minutes: 0 });
  // Settings change → ping version changes.
  const v0 = (await ping()).d.v;
  const cur = (await j(`${API}/api/me`, { headers: as(dad) })).d.children[0].settings;
  await put({ settings: { ...cur, policy: { ...cur.policy, blocked_keywords: [...cur.policy.blocked_keywords, "שלום" + f] } } });
  ok((await ping()).d.v === v0 + 1, `${T}: ping sees new settings`);
  // Requests: approve with a custom time.
  const rq = (await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "time" } })).d.request;
  await put({ pass_minutes: 0 });
  const ta = Date.now();
  const ap = await j(`${API}/api/requests/${rq.id}`, { method: "POST", headers: as(dad), body: { approve: true, minutes: 9 } });
  ok(ap.s === 200 && ap.d.request.answer.includes("9 דקות"), `${T}: approve 9 minutes (${ap.d.request?.answer})`);
  const s9 = await sync();
  ok(near(s9.d.pass_until - ta, 540_000, 2000), `${T}: 9 minutes given (${s9.d.pass_until - ta})`);
  const rq2 = (await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "content" } })).d.request;
  const ap2 = await j(`${API}/api/requests/${rq2.id}`, { method: "POST", headers: as(dad), body: { approve: true, minutes: 4.5 } });
  ok(ap2.s === 200 && ap2.d.request.answer.includes("4 דקות ו-30 שניות"), `${T}: approve pause 4.5 (${ap2.d.request?.answer})`);
  const rq3 = (await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "app", target: "Game" + f } })).d.request;
  ok((await j(`${API}/api/requests/${rq3.id}`, { method: "POST", headers: as(dad), body: { approve: true, minutes: 0.1 } })).s === 400, `${T}: approve with 6 s refused`);

  // Usage history: off by default, nothing kept.
  const now = Date.now();
  const sess = (k) => Array.from({ length: k }, (_, i) => ({ a: ["YouTube", "WhatsApp", "מצלמה", "Chrome"][i % 4], s: now - (k - i) * 60_000, e: now - (k - i) * 60_000 + 40_000 }));
  ok((await sync({ sessions: sess(5) })).s === 200, `${T}: sync with sessions (history off)`);
  let h = await j(`${API}/api/children/${kid.id}/history?from=${now - 864e5}&to=${now + 1000}`, { headers: as(dad) });
  ok(h.s === 200 && h.d.sessions.length === 0, `${T}: nothing kept while history is off (${h.d.sessions?.length})`);
  // Turn it on.
  const cur2 = (await j(`${API}/api/me`, { headers: as(dad) })).d.children[0].settings;
  ok(cur2.history === false && cur2.word_style === "hide", `${T}: defaults history off, words hidden`);
  const on = await put({ settings: { ...cur2, history: true, word_style: "blur" } });
  ok(on.s === 200 && on.d.child.settings.history === true && on.d.child.settings.word_style === "blur", `${T}: history on, words blurred`);
  const sy = await sync();
  ok(sy.d.history === true && sy.d.settings?.history === true && sy.d.settings?.word_style === "blur", `${T}: device learns history on + word style`);
  ok((await sync({ sessions: sess(12) })).s === 200, `${T}: sync with 12 sessions`);
  h = await j(`${API}/api/children/${kid.id}/history?from=${now - 864e5}&to=${now + 1000}`, { headers: as(dad) });
  ok(h.s === 200 && h.d.sessions.length === 12, `${T}: 12 stretches in the history (${h.d.sessions?.length})`);
  ok(h.d.sessions[0].start >= h.d.sessions[11].start && h.d.sessions.every((x) => x.device === "Galaxy A55" && x.end > x.start), `${T}: newest first, with the device`);
  ok(h.d.sessions.some((x) => x.app === "מצלמה"), `${T}: Hebrew app names kept`);
  // Bad sessions: ignored, the rest of the report still saved.
  const bad = await sync({ sessions: [{ a: "x", s: "y", e: 1 }], blocked_count: 7 });
  ok(bad.s === 200, `${T}: a bad session list does not break sync`);
  const kids = (await j(`${API}/api/me`, { headers: as(dad) })).d.children[0];
  ok(kids.devices[0].report.blocked_count === 7, `${T}: the rest of that report was still saved (${kids.devices[0].report.blocked_count})`);
  ok((await sync({ sessions: [{ a: "Back", s: now, e: now - 5 }] })).s === 200, `${T}: backwards stretch ignored`);
  h = await j(`${API}/api/children/${kid.id}/history?from=${now - 864e5}&to=${now + 1000}`, { headers: as(dad) });
  ok(h.d.sessions.length === 12, `${T}: still 12 (${h.d.sessions.length})`);
  // A day with nothing.
  const y = await j(`${API}/api/children/${kid.id}/history?from=${now - 3 * 864e5}&to=${now - 2 * 864e5}`, { headers: as(dad) });
  ok(y.s === 200 && y.d.sessions.length === 0, `${T}: other day empty`);
  // Not in the activity feed.
  const me2 = (await j(`${API}/api/me`, { headers: as(dad) })).d;
  ok(!(me2.activity || []).some((a) => a.kind === "usage" || a.detail.startsWith("{")), `${T}: history not in the activity feed`);
  // Only the family sees it.
  ok((await j(`${API}/api/children/${kid.id}/history`, { headers: as(other) })).s === 404, `${T}: another family can't read the history`);
  ok((await j(`${API}/api/children/${kid.id}/history`)).s === 401, `${T}: no sign-in, no history`);
  // Off again: new stretches not kept.
  await put({ settings: { ...on.d.child.settings, history: false } });
  await sync({ sessions: [{ a: "Late", s: now + 100, e: now + 50_000 }] });
  h = await j(`${API}/api/children/${kid.id}/history?from=${now - 864e5}&to=${now + 864e5}`, { headers: as(dad) });
  ok(!h.d.sessions.some((x) => x.app === "Late"), `${T}: off again, nothing new kept`);
}

(async () => {
  const N = +(process.argv[2] || 40), P = 8, t = Date.now();
  for (let i = 0; i < N; i += P) await Promise.all(Array.from({ length: Math.min(P, N - i) }, (_, k) => family(i + k).catch((e) => ok(false, `f${i + k}: crashed ${e.stack}`))));
  console.log(`v0.10 api: ${N} families, ${n} checks, ${fails} failed, ${((Date.now() - t) / 1000).toFixed(0)}s`);
})();
