/* Veila on web pages: hides blocked words and images, checks playing videos, counts screen time. */
(() => {
  if (window.top !== window && innerWidth < 120) return;
  let settings = null;
  const SPEED_MS = [4000, 1800, 900, 500];
  const checked = new WeakSet();
  const veils = new Map(); // element -> overlay
  const LEVEL = { strict: 0, balanced: 1, relaxed: 2 };
  const T = {
    explicit: [0.3, 0.5, 0.75], sexy: [0.4, 0.6, 0.85],
    weapons: [0.25, 0.35, 0.5], alcohol: [0.3, 0.45, 0.6], gambling: [0.4, 0.55, 0.7], swim: [0.3, 0.45, 0.6],
  };

  chrome.storage.local.get("settings").then((s) => { settings = s.settings ?? VEILA_DEFAULT_SETTINGS; start(); });
  chrome.storage.onChanged.addListener((c) => {
    if (!c.settings) return;
    settings = c.settings.newValue ?? VEILA_DEFAULT_SETTINGS;
    resetAll();
    scanAll();
  });

  const policy = () => settings.policy;
  const hides = (c) => VeilaWords.hides(policy(), c);

  /* ---------------------------------------------------------------- text */

  const SKIP = new Set(["SCRIPT", "STYLE", "NOSCRIPT", "TEXTAREA", "INPUT", "SELECT", "OPTION", "CODE", "PRE"]);

  function nearAd(el) {
    // Like the phone: a few levels up, only inside a small block (an ad card), never the whole page.
    let e = el;
    for (let i = 0; i < 4 && e && e !== document.body; i++, e = e.parentElement) {
      const id = `${e.id} ${typeof e.className === "string" ? e.className : ""}`.toLowerCase();
      if (/(^|[\s_-])(ad|ads|advert|advertisement|sponsor|sponsored|promoted)([\s_-]|$)/.test(id)) return true;
      const t = (e.innerText || "").toLowerCase();
      if (t.length > 400) break;
      if (VeilaWords.AD_MARKERS.some((m) => t.includes(m))) return true;
    }
    return false;
  }

  function hideText(el) {
    if (el.dataset.veilaText) return;
    const bg = backgroundOf(el);
    el.dataset.veilaText = "1";
    el.style.setProperty("--veila-chip", bg.chip);
    el.style.setProperty("--veila-ink", bg.ink);
    el.classList.add("veila-text");
    hidden(1);
  }

  function backgroundOf(el) {
    let e = el, c = "";
    while (e && e !== document.documentElement) {
      c = getComputedStyle(e).backgroundColor;
      if (c && c !== "transparent" && !/rgba\(.*,\s*0\)$/.test(c)) break;
      e = e.parentElement; c = "";
    }
    const m = (c || "rgb(255,255,255)").match(/\d+/g).map(Number);
    const light = (m[0] * 299 + m[1] * 587 + m[2] * 114) / 1000 > 140;
    const mix = (v) => Math.round(light ? v * 0.93 : v + (255 - v) * 0.1);
    return { chip: `rgb(${mix(m[0])},${mix(m[1])},${mix(m[2])})`, ink: light ? "rgba(0,0,0,.55)" : "rgba(255,255,255,.65)" };
  }

  function scanText(root) {
    const p = policy();
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    const hits = [];
    for (let n = walker.nextNode(); n; n = walker.nextNode()) {
      const v = n.nodeValue;
      if (!v || v.trim().length < 2) continue;
      const el = n.parentElement;
      if (!el || SKIP.has(el.tagName) || el.isContentEditable || el.closest("[contenteditable=''],[contenteditable=true],.veila-text")) continue;
      const cat = VeilaWords.match(v, p);
      if (!cat) continue;
      if (!VeilaWords.ALWAYS.has(cat) && !p.text_everywhere && !nearAd(el)) continue;
      hits.push(el);
    }
    hits.forEach(hideText);
  }

  /* ---------------------------------------------------------------- images & video */

  function decide(s, isAd) {
    const L = LEVEL[policy().sensitivity] ?? 1;
    const explicit = s.porn + s.hentai;
    if (explicit >= T.explicit[L] && hides("nudity")) return "nudity";
    if (s.sexy + explicit >= T.sexy[L]) {
      if (isAd && hides("immodest_ads")) return "immodest_ads";
      if (hides("sexual_suggestive")) return "sexual_suggestive";
      if (hides("nudity") && explicit >= T.explicit[L] * 0.8) return "nudity";
    }
    if (hides("weapons") && s.weapons >= T.weapons[L]) return "weapons";
    if (hides("drugs_alcohol") && s.alcohol >= T.alcohol[L]) return "drugs_alcohol";
    if (hides("gambling") && s.gambling >= T.gambling[L]) return "gambling";
    if (s.swimwear >= T.swim[L]) {
      if (isAd && hides("immodest_ads")) return "immodest_ads";
      if (hides("sexual_suggestive")) return "sexual_suggestive";
    }
    return "";
  }

  const imageCats = ["nudity", "sexual_suggestive", "immodest_ads", "weapons", "drugs_alcohol", "gambling"];
  const wantImages = () => imageCats.some(hides);

  function visibleBigEnough(el, min = 72) {
    const r = el.getBoundingClientRect();
    return r.width >= min && r.height >= min && r.bottom > -200 && r.top < innerHeight + 600;
  }

  async function classify(src) {
    try {
      const r = await chrome.runtime.sendMessage({ type: "classify", src });
      return r && !r.error ? r : null;
    } catch { return null; }
  }

  let busy = 0;
  async function checkImage(img) {
    if (checked.has(img) || busy > 3) return;
    const src = img.currentSrc || img.src;
    if (!src || !/^(https?:|data:image)/.test(src) || !img.complete || img.naturalWidth < 48) return;
    checked.add(img);
    busy++;
    const s = await classify(src);
    busy--;
    if (!s) return;
    const cat = decide(s, nearAd(img));
    if (cat) veil(img, cat);
  }

  const frame = document.createElement("canvas");
  async function checkVideo(v) {
    if (v.paused || v.readyState < 2 || veils.has(v) || !visibleBigEnough(v, 120)) return;
    const w = 320, h = Math.round((v.videoHeight / v.videoWidth) * 320) || 180;
    frame.width = w; frame.height = h;
    let url;
    try {
      frame.getContext("2d").drawImage(v, 0, 0, w, h);
      url = frame.toDataURL("image/jpeg", 0.8);
    } catch { return; } // cross-origin frame we may not read
    const s = await classify(url);
    if (!s) return;
    const cat = decide(s, nearAd(v));
    if (cat) { v.pause(); veil(v, cat); }
  }

  function veil(el, cat) {
    if (veils.has(el)) return;
    const strength = settings.blur ?? 70;
    el.classList.add("veila-blurred");
    el.style.setProperty("--veila-blur", `${8 + strength * 0.4}px`);
    const o = document.createElement("div");
    o.className = "veila-veil" + (strength >= 100 ? " solid" : "");
    o.innerHTML = `<div class="veila-card"><img alt="" src="${chrome.runtime.getURL("icons/logo.png")}"><span></span></div>`;
    o.querySelector("span").textContent = policy().block_message_he;
    o.dataset.cat = cat;
    o.addEventListener("click", (e) => { e.preventDefault(); e.stopPropagation(); }, true);
    document.documentElement.appendChild(o);
    veils.set(el, o);
    place(el, o);
    hidden(1);
  }

  function place(el, o) {
    const r = el.getBoundingClientRect();
    if (!el.isConnected || r.width < 2) { o.style.display = "none"; return; }
    Object.assign(o.style, { display: "", top: `${r.top + scrollY}px`, left: `${r.left + scrollX}px`, width: `${r.width}px`, height: `${r.height}px` });
    o.classList.toggle("tiny", r.width < 170 || r.height < 110);
  }
  let raf = 0;
  const replace = () => { if (!raf) raf = requestAnimationFrame(() => { raf = 0; veils.forEach((o, el) => place(el, o)); }); };
  addEventListener("scroll", replace, { passive: true, capture: true });
  addEventListener("resize", replace);

  function resetAll() {
    veils.forEach((o, el) => { o.remove(); el.classList.remove("veila-blurred"); });
    veils.clear();
    document.querySelectorAll(".veila-text").forEach((e) => { e.classList.remove("veila-text"); delete e.dataset.veilaText; });
  }

  function hidden(n) { chrome.runtime.sendMessage({ type: "hidden", n }).catch(() => {}); }

  /* ---------------------------------------------------------------- driving */

  function scanAll() {
    if (!settings || !document.body) return;
    scanText(document.body);
    if (wantImages()) document.querySelectorAll("img").forEach((img) => visibleBigEnough(img) && checkImage(img));
    replace();
  }

  let pending = 0;
  function soon() { clearTimeout(pending); pending = setTimeout(scanAll, 250); }

  function start() {
    scanAll();
    new MutationObserver(soon).observe(document.documentElement, { childList: true, subtree: true, characterData: true });
    addEventListener("scroll", soon, { passive: true });
    document.addEventListener("load", (e) => e.target.tagName === "IMG" && soon(), true);
    (function videoLoop() {
      if (wantImages()) document.querySelectorAll("video").forEach(checkVideo);
      setTimeout(videoLoop, SPEED_MS[settings.speed ?? 1] ?? 1800);
    })();
    // Screen time: count while this tab is in front and the window has focus.
    if (window.top === window) setInterval(() => {
      if (document.visibilityState === "visible" && document.hasFocus()) chrome.runtime.sendMessage({ type: "heartbeat", secs: 15 }).catch(() => {});
    }, 15000);
  }
})();
