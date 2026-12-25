// v0.9 server: requests once an hour, instant notifications to both parents, cleanup.
const SB = "http://127.0.0.1:54321", API = "http://localhost:3100", SINK = SB + "/__push/";
let fails = 0, n = 0; const seen = new Map(); const lat = [];
const ok = (c, m) => { n++; if (!c) { fails++; const k = m.replace(/f\d+/g, "f#"); seen.set(k, (seen.get(k) || 0) + 1); if (seen.get(k) <= 2) console.log("✘ " + m); } };
async function j(url, opt = {}) { const r = await fetch(url, { ...opt, headers: { "content-type": "application/json", ...(opt.headers || {}) }, body: opt.body !== undefined ? (typeof opt.body === "string" ? opt.body : JSON.stringify(opt.body)) : undefined }); const t = await r.text(); let d = {}; try { d = JSON.parse(t); } catch {} return { s: r.status, d }; }
const as = (t) => ({ authorization: `Bearer ${t}` });
let mail = 0;
const user = async (name) => (await j(`${SB}/auth/v1/signup`, { method: "POST", body: { email: `v9_${++mail}.${Date.now()}@t.com`, password: "password123", data: { name } } })).d.access_token;
const pushes = async (id) => (await j(`${SB}/__pushlog?to=${encodeURIComponent("/__push/" + RUN + id)}`)).d;
const RUN = Date.now().toString(36); const sub = (id) => ({ endpoint: SINK + RUN + id, keys: { p256dh: "B".repeat(87), auth: "a".repeat(22) } });

async function family(f) {
  const T = `f${f}`;
  const dad = await user("אבא"), mom = await user("אמא");
  await j(`${API}/api/me`, { method: "POST", headers: as(dad), body: { account_type: "parent", pin: "2468" } });
  const me0 = (await j(`${API}/api/me`, { headers: as(dad) })).d;
  ok(me0.profile.name === "אבא", `${T}: name from sign-up kept at setup (${me0.profile.name})`);
  const inv = (await j(`${API}/api/family/invite`, { method: "POST", headers: as(dad) })).d.code;
  await j(`${API}/api/family/join`, { method: "POST", headers: as(mom), body: { code: inv } });
  const kid = (await j(`${API}/api/children`, { method: "POST", headers: as(dad), body: { name: "נועה", preset: "kids" } })).d.child;
  const code = (await j(`${API}/api/children/${kid.id}/code`, { method: "POST", headers: as(mom) })).d.code;
  const dev = (await j(`${API}/api/device/pair`, { method: "POST", body: { code, name: "Galaxy", platform: "android" } })).d.device_token;
  // Notifications: config, subscribe, validation, who may.
  const cfg = await j(`${API}/api/push`);
  ok(cfg.s === 200 && cfg.d.enabled === true, `${T}: push config available`);
  ok((await j(`${API}/api/push`, { method: "POST", body: sub(`x${f}`) })).s === 401, `${T}: subscribe needs sign-in`);
  for (const bad of [{}, { endpoint: "not a url", keys: { p256dh: "B".repeat(87), auth: "a".repeat(22) } }, { endpoint: SINK + "z", keys: {} }, "{"])
    ok((await j(`${API}/api/push`, { method: "POST", headers: as(dad), body: bad })).s === 400, `${T}: bad subscription refused`);
  ok((await j(`${API}/api/push`, { method: "POST", headers: as(dad), body: sub(`d${f}`) })).s === 200, `${T}: dad subscribed`);
  ok((await j(`${API}/api/push`, { method: "POST", headers: as(dad), body: sub(`d${f}`) })).s === 200, `${T}: subscribing twice is fine`);
  ok((await j(`${API}/api/push`, { method: "POST", headers: as(mom), body: sub(`m${f}`) })).s === 200, `${T}: mom subscribed`);
  ok((await j(`${API}/api/push`, { method: "POST", headers: as(mom), body: sub(`gone${f}/gone`) })).s === 200, `${T}: a dead subscription too`);
  // The child asks for time: both parents get it at once.
  const t0 = Date.now();
  const r1 = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "time" } });
  const took = Date.now() - t0; lat.push(took);
  ok(r1.s === 200 && r1.d.request?.id, `${T}: time request sent (${r1.s})`);
  const [pd, pm] = [await pushes(`d${f}`), await pushes(`m${f}`)];
  ok(pd.length === 1 && pm.length === 1, `${T}: both parents notified once (${pd.length}/${pm.length})`);
  ok(pd[0] && pd[0].title.includes("נועה") && pd[0].title.includes("עוד זמן") && pd[0].url === "/app", `${T}: notification says who and what`);
  ok(pd[0] && pd[0].at - t0 < 3000, `${T}: notification within 3s (${pd[0] && pd[0].at - t0}ms)`);
  const subsLeft = (await j(`${API}/api/push`, { method: "POST", headers: as(mom), body: sub(`m${f}`) })).s;
  ok(subsLeft === 200, `${T}: resubscribe ok`);
  // Same request again while pending: same one back, no second notification.
  const r1b = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "time" } });
  ok(r1b.s === 200 && r1b.d.request?.id === r1.d.request.id, `${T}: asking again while waiting returns the same request`);
  ok((await pushes(`d${f}`)).length === 1, `${T}: no duplicate notification`);
  // Answered → asking for time again within the hour is refused, with minutes left.
  await j(`${API}/api/requests/${r1.d.request.id}`, { method: "POST", headers: as(mom), body: { approve: false } });
  const r2 = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "time" } });
  ok(r2.s === 429 && /פעם בשעה/.test(r2.d.error || "") && /בעוד (5[89]|60) דק׳/.test(r2.d.error || ""), `${T}: second time request within the hour refused (${r2.s} ${r2.d.error})`);
  ok((await pushes(`m${f}`)).length === 1, `${T}: refused request sends nothing`);
  // Other requests: allowed, up to 6 an hour.
  for (let i = 0; i < 6; i++) {
    const r = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: i % 2 ? "site" : "app", target: `t${i}.com` } });
    ok(r.s === 200, `${T}: other request #${i + 1} ok (${r.s} ${r.d.error || ""})`);
  }
  const r7 = await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "site", target: "seven.com" } });
  ok(r7.s === 429, `${T}: 7th other request in an hour refused (${r7.s})`);
  ok((await pushes(`d${f}`)).length === 7, `${T}: dad got every accepted request (${(await pushes(`d${f}`)).length})`);
  const act = (await j(`${API}/api/me`, { headers: as(dad) })).d.activity || [];
  ok(act.length > 0 && !act.some((a) => a.kind === "push_sub" || /endpoint|p256dh/.test(a.detail || "")), `${T}: notification settings never show in the activity list`);
  // Mom leaves: she gets nothing anymore; dad still does.
  const mid = (await j(`${API}/api/me`, { headers: as(mom) })).d.family.members.find((m) => m.me).user_id;
  ok((await j(`${API}/api/family/members/${mid}`, { method: "DELETE", headers: as(mom) })).s === 200, `${T}: mom left`);
  const before = (await pushes(`m${f}`)).length;
  const kid2 = (await j(`${API}/api/children`, { method: "POST", headers: as(dad), body: { name: "איתי", preset: "teens" } })).d.child;
  const c2 = (await j(`${API}/api/children/${kid2.id}/code`, { method: "POST", headers: as(dad) })).d.code;
  const dev2 = (await j(`${API}/api/device/pair`, { method: "POST", body: { code: c2, name: "Pixel", platform: "android" } })).d.device_token;
  ok((await j(`${API}/api/device/request`, { method: "POST", headers: as(dev2), body: { kind: "time" } })).s === 200, `${T}: another child's own hourly limit is separate`);
  ok((await pushes(`m${f}`)).length === before, `${T}: a parent who left gets no notifications`);
  ok((await pushes(`d${f}`)).length === 8, `${T}: dad notified about the second child`);
  // Unsubscribe.
  ok((await j(`${API}/api/push`, { method: "DELETE", headers: as(dad), body: { endpoint: SINK + RUN + `d${f}` } })).s === 200, `${T}: dad turned notifications off`);
  await j(`${API}/api/device/request`, { method: "POST", headers: as(dev2), body: { kind: "app", target: "Roblox" } });
  ok((await pushes(`d${f}`)).length === 8, `${T}: nothing after turning off`);
  // Dad deletes the account: requests keep working on nothing; device released.
  ok((await j(`${API}/api/me?confirm=${encodeURIComponent("מחק")}`, { method: "DELETE", headers: as(dad) })).s === 200, `${T}: dad deleted the account`);
  ok((await j(`${API}/api/device/request`, { method: "POST", headers: as(dev), body: { kind: "time" } })).s === 401, `${T}: released phone can't send requests`);
}
(async () => {
  const N = +(process.argv[2] || 40); let next = 0; const t = Date.now();
  await Promise.all(Array.from({ length: 8 }, async () => { while (next < N) { const f = next++; try { await family(f); } catch (e) { ok(false, `f${f}: crashed ${e.message}`); } } }));
  lat.sort((a, b) => a - b);
  console.log(`v0.9 api: ${N} families, ${n} checks, ${fails} failed, request→sent median ${lat[lat.length >> 1]}ms, ${Math.round((Date.now() - t) / 1000)}s`);
  for (const [k, v] of [...seen].sort((a, b) => b[1] - a[1]).slice(0, 12)) console.log(`  ${v}× ${k}`);
})();
