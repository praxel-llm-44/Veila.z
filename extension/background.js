/* Veila for Chrome / Edge: settings, parent sync, screen time, page gates, image model host. */
importScripts("defaults.js");

const SYNC_MIN = 3;
const today = () => new Date().toLocaleDateString("sv-SE"); // yyyy-mm-dd

async function state() {
  const s = await chrome.storage.local.get(["token", "name", "settings", "version", "lockUntil", "passUntil", "childName", "usage", "blocked", "lastSync"]);
  return { settings: VEILA_DEFAULT_SETTINGS, version: 0, lockUntil: 0, passUntil: 0, blocked: 0, ...s };
}

chrome.runtime.onInstalled.addListener(setup);
chrome.runtime.onStartup.addListener(setup);
function setup() {
  chrome.alarms.create("sync", { periodInMinutes: SYNC_MIN, delayInMinutes: 0.1 });
  chrome.alarms.create("gate", { periodInMinutes: 1 });
  ensureOffscreen();
}

chrome.alarms.onAlarm.addListener(async (a) => {
  if (a.name === "sync") await sync().catch(() => {});
  await gateAllTabs();
});

/* ------------------------------------------------------------------ parent sync */

async function api(path, token, body) {
  const res = await fetch(VEILA_API + path, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: JSON.stringify(body),
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401) throw Object.assign(new Error("unpaired"), { unpaired: true });
  if (!res.ok) throw new Error(data.error || `שגיאה ${res.status}`);
  return data;
}

async function sync() {
  const s = await state();
  if (!s.token) return;
  const usage = s.usage?.day === today() ? s.usage.sites : {};
  const usage_min = Object.fromEntries(Object.entries(usage).filter(([, sec]) => sec >= 60).map(([d, sec]) => [d, Math.round(sec / 60)]));
  try {
    const r = await api("/api/device/sync", s.token, {
      version: s.version, platform: "browser", service_on: true, blocked_count: s.blocked,
      app_version: chrome.runtime.getManifest().version, model: browserName(), usage_min,
    });
    const patch = { lockUntil: r.lock_until || 0, passUntil: r.pass_until || 0, childName: r.child_name || s.childName || "", lastSync: Date.now(), name: r.name || s.name };
    if (r.settings) Object.assign(patch, { settings: r.settings, version: r.version });
    await chrome.storage.local.set(patch);
  } catch (e) {
    if (e.unpaired) await chrome.storage.local.remove(["token", "version", "lockUntil", "passUntil", "childName"]);
    throw e;
  }
}

function browserName() {
  const ua = navigator.userAgent;
  const b = /Edg\//.test(ua) ? "Edge" : "Chrome";
  const os = /Windows/.test(ua) ? "Windows" : /Mac OS/.test(ua) ? "Mac" : /CrOS/.test(ua) ? "Chromebook" : "Linux";
  return `${b} · ${os}`;
}

/* ------------------------------------------------------------------ screen time & gates */

const hostOf = (url) => { try { return new URL(url).hostname.replace(/^www\./, ""); } catch { return ""; } };
const matchesDomain = (host, d) => host === d || host.endsWith("." + d);

async function addUsage(host, secs) {
  if (!host) return;
  const s = await state();
  const usage = s.usage?.day === today() ? s.usage : { day: today(), sites: {} };
  usage.sites[host] = (usage.sites[host] || 0) + secs;
  await chrome.storage.local.set({ usage });
}

function bedtimeActive(b, now = new Date()) {
  if (!b?.enabled) return false;
  const toMin = (t) => { const [h, m] = t.split(":").map(Number); return h * 60 + m; };
  const start = toMin(b.start), end = toMin(b.end), m = now.getHours() * 60 + now.getMinutes();
  const day = now.getDay() + 1, yesterday = day === 1 ? 7 : day - 1;
  if (start === end) return false;
  if (start < end) return b.days.includes(day) && m >= start && m < end;
  return (b.days.includes(day) && m >= start) || (b.days.includes(yesterday) && m < end);
}

/** Why this page must not open, or null. */
async function gate(url) {
  if (!/^https?:/.test(url)) return null;
  const host = hostOf(url);
  if (matchesDomain(host, hostOf(VEILA_API))) return null;
  const s = await state();
  const p = s.settings.policy;
  if ((p.always_allowed_apps || []).some((d) => matchesDomain(host, d.toLowerCase()))) return null;
  if (s.lockUntil > Date.now()) {
    const t = new Date(s.lockUntil).toLocaleTimeString("he-IL", { hour: "2-digit", minute: "2-digit" });
    return { kind: "lock", msg: `🔒 ההורה נעל את המחשב עד ${t}` };
  }
  // Extra time from a parent pauses bedtime and the limits.
  const onPass = s.passUntil > Date.now();
  if (!onPass && bedtimeActive(p.bedtime)) return { kind: "bedtime", msg: `🌙 זמן מנוחה. אפשר להמשיך ב-${p.bedtime.end}` };
  const sites = s.usage?.day === today() ? s.usage.sites : {};
  const total = Object.values(sites).reduce((a, b) => a + b, 0);
  if (!onPass && p.daily_limit_min > 0 && total >= p.daily_limit_min * 60) return { kind: "daily", msg: "⏰ זמן המסך להיום נגמר. נתראה מחר!" };
  for (const [name, min] of Object.entries(onPass ? {} : p.app_limits || {})) {
    const d = name.toLowerCase().replace(/^https?:\/\//, "").replace(/^www\./, "");
    if (!matchesDomain(host, d)) continue;
    const used = Object.entries(sites).filter(([h]) => matchesDomain(h, d)).reduce((a, [, v]) => a + v, 0);
    if (used >= min * 60) return { kind: "applimit", msg: `⏰ הזמן היומי ל-${name} נגמר (${min} דקות)` };
  }
  const blocked = (p.blocked_domains || []).find((d) => matchesDomain(host, d.toLowerCase()));
  if (blocked && !(p.allowed_domains || []).some((d) => matchesDomain(host, d))) return { kind: "domain", msg: `האתר ${blocked} חסום במחשב הזה` };
  return null;
}

async function enforce(tabId, url) {
  const g = await gate(url);
  if (!g) return;
  const page = chrome.runtime.getURL(`blocked.html?k=${g.kind}&m=${encodeURIComponent(g.msg)}&u=${encodeURIComponent(url)}`);
  chrome.tabs.update(tabId, { url: page }).catch(() => {});
  count(1);
}

async function gateAllTabs() {
  for (const t of await chrome.tabs.query({})) if (t.url) await enforce(t.id, t.url);
}

chrome.tabs.onUpdated.addListener((tabId, info, tab) => {
  if (info.url || info.status === "loading") enforce(tabId, info.url || tab.url || "");
});

chrome.storage.onChanged.addListener((c) => {
  if (c.settings || c.lockUntil || c.passUntil) gateAllTabs();
});

async function count(n) {
  const { blocked = 0 } = await chrome.storage.local.get("blocked");
  await chrome.storage.local.set({ blocked: blocked + n });
}

/* ------------------------------------------------------------------ image model (offscreen page) */

let creating = null;
async function ensureOffscreen() {
  if (await chrome.offscreen.hasDocument?.()) return;
  creating ??= chrome.offscreen.createDocument({
    url: "offscreen.html",
    reasons: ["WORKERS"],
    justification: "Runs Veila's on-device image classifier.",
  }).catch(() => {}).finally(() => { creating = null; });
  await creating;
}

/* ------------------------------------------------------------------ messages */

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (msg.target === "offscreen") return false;
  (async () => {
    switch (msg.type) {
      case "heartbeat": {
        const host = hostOf(sender.tab?.url || "");
        await addUsage(host, msg.secs);
        if (sender.tab?.id !== undefined) await enforce(sender.tab.id, sender.tab.url || "");
        return reply({ ok: true });
      }
      case "classify": {
        await ensureOffscreen();
        const r = await chrome.runtime.sendMessage({ target: "offscreen", ...msg }).catch((e) => ({ error: String(e) }));
        return reply(r);
      }
      case "hidden": await count(msg.n || 1); return reply({ ok: true });
      case "pair": {
        try {
          const r = await api("/api/device/pair", null, { code: msg.code, name: msg.name, platform: "browser" });
          await chrome.storage.local.set({ token: r.device_token, name: msg.name, version: 0 });
          await sync();
          reply({ ok: true });
        } catch (e) { reply({ error: e.message }); }
        return;
      }
      case "sync": try { await sync(); reply({ ok: true }); } catch (e) { reply({ error: e.message }); } return;
      case "unpair": await chrome.storage.local.remove(["token", "version", "lockUntil", "passUntil", "childName"]); return reply({ ok: true });
    }
  })();
  return true;
});

setup();
