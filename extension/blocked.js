const q = new URLSearchParams(location.search);
document.getElementById("m").textContent = q.get("m") || "הדף הזה חסום";
document.getElementById("s").textContent = ["lock", "bedtime", "daily", "applimit"].includes(q.get("k"))
  ? "אפשר לפנות להורה אם צריך את המחשב עכשיו."
  : "ההגדרות של Veila חוסמות את הדף הזה.";
document.getElementById("back").onclick = () => (history.length > 2 ? history.go(-2) : location.replace("about:blank"));
// Opens again by itself when the time limit or lock is over.
setInterval(async () => {
  const u = q.get("u");
  if (!u || !["lock", "bedtime"].includes(q.get("k"))) return;
  const { lockUntil = 0 } = await chrome.storage.local.get("lockUntil");
  if (q.get("k") === "lock" && lockUntil < Date.now()) location.replace(u);
}, 30000);
