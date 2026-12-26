// The extension's word rules: same lists as the app, same everyday-phrase filter.
const fs = require("fs");
const src = fs.readFileSync("/home/user/veila.z/extension/keywords.js", "utf8");
const VeilaWords = new Function(src + "; return VeilaWords;")();
const cats = ["nudity","sexual_suggestive","gambling","dating","drugs_alcohol","violence","gore","self_harm","profanity","hate","horror","weapons"];
const all = { categories: Object.fromEntries(cats.map((c) => [c, "block"])), blocked_keywords: [] };
let pass = 0, fail = 0; const ok = (c, m) => { if (c) pass++; else { fail++; if (fail < 15) console.log("FAIL", m); } };
const SAFE = ["nude lipstick", "Nude Lipstick", "naked eye", "Beer Sheva", "weed killer", "time slots", "Poker Face", "Al Gore", "Gore-Tex jacket", "bikini bottom", "glue gun", "nazi germany history", "gas the car", "kill all the zombies", "a tweed jacket", "Sussex", "הוליווד", "suicide prevention"];
const forms = (p) => [p, p.toUpperCase(), `Today: ${p}.`, `${p}, best price`, `מבצע: ${p} עכשיו`, `(${p})`, `  ${p}  `, `I love ${p}!`];
for (const p of SAFE) for (const f of forms(p)) ok(VeilaWords.match(f, all) === null, `safe "${f}" -> ${VeilaWords.match(f, all)}`);
const HIT = [["nude photos", "nudity"], ["nude lipstick and porn", "nudity"], ["online casino", "gambling"], ["play slot machines", "gambling"], ["buy weed", "drugs_alcohol"], ["sieg heil", "hate"], ["בקזינו", "gambling"], ["gore videos", "gore"]];
for (const [t, c] of HIT) for (const f of forms(t)) ok(VeilaWords.match(f, all) === c, `hit "${f}" -> ${VeilaWords.match(f, all)} (want ${c})`);
ok(VeilaWords.match("nude lipstick", { ...all, blocked_keywords: ["lipstick"] }) === "keyword", "parent's own word wins");
for (const ph of VeilaWords.NOT_THAT) ok(VeilaWords.maskSafe(`ab ${ph} c`).length === `ab ${ph} c`.length, `mask length ${ph}`);
// Same as the app's list.
const kt = fs.readFileSync("/home/user/veila.z/android/app/src/main/java/app/veila/Keywords.kt", "utf8");
const block = kt.slice(kt.indexOf("val NOT_THAT"), kt.indexOf("\n    )\n", kt.indexOf("val NOT_THAT")));
const appList = [...block.matchAll(/"([^"]+)"/g)].map((m) => m[1]);
ok(JSON.stringify(appList) === JSON.stringify(VeilaWords.NOT_THAT), "same everyday-phrase list as the app");
console.log(`extension words: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
