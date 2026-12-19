const root = document.getElementById("root");
const h = (html) => (root.innerHTML = html);

async function render() {
  const s = await chrome.storage.local.get(["token", "name", "usage", "blocked", "lastSync", "settings"]);
  const day = new Date().toLocaleDateString("sv-SE");
  const total = s.usage?.day === day ? Object.values(s.usage.sites).reduce((a, b) => a + b, 0) : 0;
  const stats = `<div class="stats"><div><b>${Math.round(total / 60)} דק׳</b><span class="muted">זמן מסך היום</span></div><div><b>${s.blocked || 0}</b><span class="muted">תכנים הוסתרו</span></div></div>`;
  if (!s.token) {
    h(`<div class="ok">● Veila פעילה בדפדפן הזה</div>${stats}
      <p class="muted">חיבור להורה: בחשבון ההורה בוחרים ילד, לוחצים "חבר מכשיר" ומקלידים כאן את הקוד.</p>
      <input id="code" placeholder="קוד, למשל K7M2Q9TX" dir="ltr">
      <input id="name" placeholder="שם המחשב, למשל: המחשב של דניאל">
      <button class="primary" id="pair">חבר להורה</button><p id="msg" class="muted"></p>`);
    document.getElementById("pair").onclick = async () => {
      const code = document.getElementById("code").value.replace(/[\s-]/g, "");
      const name = document.getElementById("name").value.trim() || "מחשב";
      document.getElementById("msg").textContent = "מתחבר…";
      const r = await chrome.runtime.sendMessage({ type: "pair", code, name });
      if (r?.error) { document.getElementById("msg").innerHTML = `<span class="err">${r.error}</span>`; return; }
      render();
    };
    return;
  }
  const ago = s.lastSync ? Math.round((Date.now() - s.lastSync) / 60000) : null;
  h(`<div class="ok">● ${s.name || "המחשב"} מנוהל על ידי ההורה</div>${stats}
    <p class="muted">סנכרון אחרון: ${ago === null ? "עוד לא" : ago < 1 ? "עכשיו" : `לפני ${ago} דק׳`}</p>
    <button id="sync">סנכרן עכשיו</button><button id="unpair">נתק מההורה</button><p id="msg" class="muted"></p>`);
  document.getElementById("sync").onclick = async () => { await chrome.runtime.sendMessage({ type: "sync" }); render(); };
  document.getElementById("unpair").onclick = async () => {
    const pin = s.settings?.pin;
    if (pin && prompt("קוד הורים:") !== pin) { document.getElementById("msg").innerHTML = '<span class="err">קוד שגוי</span>'; return; }
    await chrome.runtime.sendMessage({ type: "unpair" });
    render();
  };
}
render();
