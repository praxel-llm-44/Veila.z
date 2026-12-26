// Sign-up needs no confirmation mail; accounts opened before (never confirmed) can sign in.
// Runs against the local server (API) and the mock database (SB).
const API = process.env.API || "http://localhost:3100";
const SB = process.env.SB || "http://127.0.0.1:54321";
const KEY = "sb_publishable_ZGQbWvQRiJDdWSDsiKRXLA_uGrCGpNW";
let pass = 0, fail = 0;
const ok = (c, m) => { if (c) pass++; else { fail++; console.log("FAIL", m); } };
const post = async (url, body, h = {}) => { const r = await fetch(url, { method: "POST", headers: { "content-type": "application/json", apikey: KEY, ...h }, body: JSON.stringify(body) }); return { s: r.status, b: await r.json().catch(() => ({})) }; };
const grant = (email, password) => post(`${SB}/auth/v1/token?grant_type=password`, { email, password });
(async () => {
  const N = +(process.env.N || 120);
  for (let i = 0; i < N; i++) {
    const email = `nomail${Date.now()}_${i}@example.com`, pw = "Abcdef12!";
    // New account through the server: created confirmed, sign-in works at once.
    const r = await post(`${API}/api/auth/signup`, { email, password: pw, name: "הורה " + i }, { "x-forwarded-for": `10.1.${i >> 8}.${i & 255}` });
    ok(r.s === 200 && r.b.created === true, `signup ${i} ${r.s} ${JSON.stringify(r.b)}`);
    const g = await grant(email, pw);
    ok(g.s === 200 && g.b.access_token, `direct grant ${i} ${g.s}`);
    // Signing up again: "already exists", never a second account.
    const again = await post(`${API}/api/auth/signup`, { email, password: pw }, { "x-forwarded-for": `10.2.${i >> 8}.${i & 255}` });
    ok(again.s === 422 && again.b.error_code === "user_already_exists", `again ${i} ${again.s}`);
    // The app's /api/me works with the token.
    const me = await fetch(`${API}/api/me`, { headers: { authorization: `Bearer ${g.b.access_token}` } });
    ok(me.status === 200, `me ${i} ${me.status}`);
    // Old account, never confirmed (made the old way): direct sign-in says "not confirmed"...
    const old = `old${Date.now()}_${i}@example.com`;
    const made = await post(`${SB}/auth/v1/signup?unconfirmed=1`, { email: old, password: pw, data: { name: "x" } });
    ok(made.s === 200 && !made.b.access_token, `old made ${i}`);
    const d = await grant(old, pw);
    ok(d.s === 400 && d.b.error_code === "email_not_confirmed", `old direct ${i} ${d.s} ${d.b.error_code}`);
    // ...a wrong password through the server stays wrong and confirms nothing...
    const wrong = await post(`${API}/api/auth/login`, { email: old, password: "wrong-pass" }, { "x-forwarded-for": `10.3.${i >> 8}.${i & 255}` });
    ok(wrong.s === 400 && wrong.b.error_code === "invalid_credentials", `old wrong ${i} ${wrong.s}`);
    ok((await grant(old, pw)).b.error_code === "email_not_confirmed", `wrong password confirmed the account ${i}`);
    // ...the right password through the server signs in, and from then on directly too.
    const right = await post(`${API}/api/auth/login`, { email: old, password: pw }, { "x-forwarded-for": `10.4.${i >> 8}.${i & 255}` });
    ok(right.s === 200 && right.b.access_token, `old right ${i} ${right.s} ${JSON.stringify(right.b)}`);
    ok((await grant(old, pw)).s === 200, `old direct after ${i}`);
    // Unknown e-mail through the server: plain "wrong details".
    const none = await post(`${API}/api/auth/login`, { email: `none${i}@example.com`, password: pw }, { "x-forwarded-for": `10.5.${i >> 8}.${i & 255}` });
    ok(none.s === 400 && none.b.error_code === "invalid_credentials", `none ${i}`);
  }
  // Bad input.
  const bad = [[{ email: "not-an-email", password: "Abcdef12!" }, "email_address_invalid"], [{ email: "a@b.co", password: "123" }, "weak_password"], [{ email: "", password: "" }, null], [{}, null]];
  for (const [b, code] of bad) {
    const r = await post(`${API}/api/auth/signup`, b, { "x-forwarded-for": "10.9.9.9" });
    ok(r.s === 422 && (!code || r.b.error_code === code), `bad ${JSON.stringify(b)} ${r.s} ${r.b.error_code}`);
  }
  const broken = await fetch(`${API}/api/auth/signup`, { method: "POST", headers: { "content-type": "application/json", "x-forwarded-for": "10.9.9.8" }, body: "{oops" });
  ok(broken.status === 400, `broken body ${broken.status}`);
  // Too many sign-ups from one address are refused.
  let limited = false;
  for (let i = 0; i < 12; i++) { const r = await post(`${API}/api/auth/signup`, { email: `lim${Date.now()}${i}@example.com`, password: "Abcdef12!" }, { "x-forwarded-for": "10.8.8.8" }); if (r.s === 429) limited = true; }
  ok(limited, "signup rate limit");
  // CORS for the apps and the extension.
  const pre = await fetch(`${API}/api/auth/login`, { method: "OPTIONS" });
  ok(pre.status === 204 && pre.headers.get("access-control-allow-origin") === "*", "preflight");
  const st = await (await fetch(`${SB}/__auth`)).json();
  console.log(`auth-noemail: ${pass} passed, ${fail} failed (admin-created ${st.adminCreated})`);
  process.exit(fail ? 1 : 0);
})();
