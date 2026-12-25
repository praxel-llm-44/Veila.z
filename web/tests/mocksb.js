// Minimal Supabase stand-in: auth (signup/token/user/admin) + PostgREST subset, in memory.
const http = require("http");
const crypto = require("crypto");
const db = { families: [], profiles: [], family_members: [], children: [], devices: [], codes: [], activity: [], requests: [], push_subs: [] };
if (process.env.MOCK_NO_PUSH) delete db.push_subs; // a database without the v0.9 table
const pushes = []; // notifications "delivered" to test endpoints
const users = []; const tokens = {};
let seq = 1;
let legacy = false;
// Random delay per request (ms), to bring out races between two parents and several devices.
const LAG = +(process.env.MOCK_LAG || 0);
const defaults = {
  families: () => ({ id: crypto.randomUUID(), name: "", pin_hash: "", pin_salt: "", created_at: new Date().toISOString() }),
  profiles: () => ({ name: "", account_type: "parent", family_id: null, plan: "trial", trial_ends_at: new Date(Date.now() + 30 * 864e5).toISOString(), created_at: new Date().toISOString() }),
  family_members: () => ({ role: "parent", created_at: new Date().toISOString() }),
  children: () => ({ id: crypto.randomUUID(), kind: "child", color: "", version: 1, lock_until: null, pass_until: null, pending: null, pending_at: null, free_until: null, created_at: new Date().toISOString() }),
  devices: () => ({ id: crypto.randomUUID(), pin_fails: 0, pin_block_until: null, name: "", platform: "android", report: {}, last_seen: new Date().toISOString(), created_at: new Date().toISOString() }),
  codes: () => ({ created_at: new Date().toISOString() }),
  requests: () => ({ id: crypto.randomUUID(), target: "", status: "pending", answer: "", decided_at: null, created_at: new Date().toISOString() }),
  activity: () => ({ id: seq++, detail: "", created_at: new Date().toISOString() }),
  push_subs: () => ({ created_at: new Date().toISOString() }),
};
const pk = { profiles: ["user_id"], family_members: ["family_id", "user_id"], codes: ["code"], push_subs: ["endpoint"] };
function filt(rows, q) {
  for (const [k, v] of q) {
    if (["order", "limit", "select"].includes(k)) continue;
    const [op, ...rest] = v.split("."); const val = rest.join(".");
    rows = rows.filter((r) => {
      const x = r[k];
      if (op === "eq") return String(x) === val;
      if (op === "lt") return x != null && x < val;
      if (op === "gt") return x != null && x > val;
      if (op === "gte") return x != null && x >= val;
      if (op === "neq") return String(x) !== val;
      if (op === "in") return val.replace(/^\(|\)$/g, "").split(",").includes(String(x));
      return true;
    });
  }
  const order = q.get("order");
  if (order) { const [col, dir] = order.split("."); rows = [...rows].sort((a, b) => (a[col] < b[col] ? -1 : a[col] > b[col] ? 1 : 0) * (dir === "desc" ? -1 : 1)); }
  if (q.get("limit")) rows = rows.slice(0, +q.get("limit"));
  return rows;
}
http.createServer((req, res) => {
  let body = ""; req.on("data", (c) => (body += c)); req.on("end", () => setTimeout(() => {
    const u = new URL(req.url, "http://x"); const send = (s, o) => { res.writeHead(s, { "content-type": "application/json", "access-control-allow-origin": "*", "access-control-allow-headers": "*", "access-control-allow-methods": "*" }); res.end(o === undefined ? "" : JSON.stringify(o)); };
    if (req.method === "OPTIONS") return send(204);
    const b = body ? JSON.parse(body) : {};
    const p = u.pathname;
    if (p === "/auth/v1/signup") {
      if (users.find((x) => x.email === b.email)) return send(422, { error_code: "user_already_exists", msg: "exists" });
      const user = { id: crypto.randomUUID(), email: b.email, password: b.password, name: (b.data && b.data.name) || "", confirmed: !process.env.CONFIRM };
      users.push(user);
      if (!user.confirmed) return send(200, { id: user.id, email: user.email });
      const t = crypto.randomUUID(); tokens[t] = user.id;
      return send(200, { access_token: t, refresh_token: "r" + t, expires_in: 3600, user: { id: user.id, email: user.email } });
    }
    if (p === "/auth/v1/token") {
      const user = u.searchParams.get("grant_type") === "password" ? users.find((x) => x.email === b.email && x.password === b.password) : users.find((x) => x.id === tokens[(b.refresh_token || "").slice(1)]);
      if (!user) return send(400, { error_code: "invalid_credentials" });
      const t = crypto.randomUUID(); tokens[t] = user.id;
      return send(200, { access_token: t, refresh_token: "r" + t, expires_in: 3600, user: { id: user.id, email: user.email } });
    }
    if (p === "/auth/v1/user") { const id = tokens[(req.headers.authorization || "").slice(7)]; const user = users.find((x) => x.id === id); return user ? send(200, { id: user.id, email: user.email, user_metadata: { name: user.name } }) : send(401, { msg: "bad" }); }
    if (p.startsWith("/auth/v1/admin/users/") && req.method === "DELETE") {
      if (req.headers.apikey !== "sb_secret_test") return send(401, { msg: "no key" });
      const i = users.findIndex((x) => x.id === p.split("/").pop()); if (i < 0) return send(404, { msg: "not found" });
      const id = users[i].id; users.splice(i, 1); for (const t of Object.keys(tokens)) if (tokens[t] === id) delete tokens[t];
      return send(200, {});
    }
    if (p.startsWith("/auth/v1/admin/users/")) { const user = users.find((x) => x.id === p.split("/").pop()); return send(200, { email: user?.email }); }
    if (p === "/auth/v1/logout" || p === "/auth/v1/resend" || p === "/auth/v1/recover") return send(204);
    if (p.startsWith("/__push/")) { if (p.endsWith("/gone")) return send(410, {}); pushes.push({ to: p, at: Date.now(), ...b }); return send(201, {}); }
    if (p === "/__pushlog") return send(200, pushes.filter((x) => !u.searchParams.get("to") || x.to === u.searchParams.get("to")));
    if (p === "/__mode") { legacy = !!b.legacy; return send(200, { legacy }); }
    if (p.startsWith("/rest/v1/")) {
      if (req.headers.apikey !== "sb_secret_test") return send(401, { message: "no key" });
      const table = p.slice(9);
      if (legacy) {
        // A database where the v0.6 migration was not run yet.
        const NEW = { families: ["pin_hash", "pin_salt"], devices: ["pin_fails", "pin_block_until"], children: ["free_until"] };
        if (table === "requests") return send(404, { code: "PGRST205", message: "Could not find the table 'public.requests' in the schema cache" });
        const cols = NEW[table] || [];
        const sel = (u.searchParams.get("select") || "").split(",");
        const bad = cols.find((c) => sel.includes(c) || [].concat(b).some((r) => r && typeof r === "object" && c in r));
        if (bad) return send(400, { code: "PGRST204", message: `Could not find the '${bad}' column of '${table}' in the schema cache` });
      } const q = u.searchParams; const rows = db[table];
      if (!rows) return send(404, { message: "no table" });
      if (req.method === "GET") return send(200, filt(rows, q));
      if (req.method === "POST") {
        const out = [];
        for (const r of [].concat(b)) {
          const keys = pk[table];
          const ex = keys && (req.headers.prefer || "").includes("merge-duplicates") ? rows.find((x) => keys.every((k) => x[k] === r[k])) : null;
          if (ex) { Object.assign(ex, r); out.push(ex); continue; }
          if (keys && rows.find((x) => keys.every((k) => x[k] === r[k]))) return send(409, { message: "dup" });
          const row = { ...defaults[table](), ...r }; rows.push(row); out.push(row);
        }
        return send(201, out);
      }
      if (req.method === "PATCH") { const m = filt(rows, q); m.forEach((r) => Object.assign(r, b)); return send(200, m); }
      if (req.method === "DELETE") {
        const m = new Set(filt(rows, q)); db[table] = rows.filter((r) => !m.has(r));
        // cascade
        if (table === "children") { const ids = [...m].map((c) => c.id); db.devices = db.devices.filter((d) => !ids.includes(d.child_id)); db.requests = db.requests.filter((d) => !ids.includes(d.child_id)); db.codes = db.codes.filter((d) => !ids.includes(d.child_id)); }
        if (table === "devices") { const ids = [...m].map((c) => c.id); db.requests = db.requests.filter((d) => !ids.includes(d.device_id)); }
        if (table === "families") { const ids = [...m].map((c) => c.id); for (const t of ["children", "devices", "codes", "family_members", "requests", "push_subs"]) if (db[t]) db[t] = db[t].filter((d) => !ids.includes(d.family_id)); }
        return send(204);
      }
    }
    send(404, { message: "not found " + p });
  }, LAG ? Math.random() * LAG : 0));
}).listen(54321, () => console.log("mock supabase on 54321"));
