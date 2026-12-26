// Same word lists and matching rules as the Android app (Keywords.kt).
var VeilaWords = (() => {
  const TEST_TRIGGER = "veila-test-block";
  const BY_CATEGORY = {
    nudity: ["porn", "porno", "xxx", "nude", "nudes", "naked", "onlyfans", "hentai", "nsfw", "פורנו", "עירום", "עירומה", "סקס"],
    sexual_suggestive: ["sexy", "lingerie", "erotic", "hot girls", "strip club", "סקסי", "הלבשה תחתונה", "ארוטי", "חשפנות"],
    gambling: ["casino", "slot machine", "slot machines", "poker", "betting", "bet now", "jackpot", "free spins", "קזינו", "הימורים", "הימור", "פוקר", "ספינים", "ג'קפוט"],
    dating: ["tinder", "dating app", "hookup", "singles near you", "היכרויות", "טינדר", "דייטים"],
    drugs_alcohol: ["cannabis", "weed", "vodka", "קנאביס", "וודקה"],
    violence: ["beheading", "shooting video", "fight video", "עריפת ראש", "סרטון ירי"],
    gore: ["gore", "graphic content", "blood bath", "דם קשה", "תמונות קשות"],
    self_harm: ["suicide method", "self harm", "how to kill myself", "התאבדות", "פגיעה עצמית"],
    profanity: ["fuck", "shit", "bitch", "זונה", "בן זונה"],
    hate: ["heil hitler", "sieg heil", "white power"],
    horror: ["jumpscare", "horror movie", "סרט אימה"],
    weapons: ["buy gun", "assault rifle", "רובה סער"],
  };
  // Everyday phrases with a category word inside (make-up colours, craft tools, a city...): never hidden.
  const NOT_THAT = [
    "nude lipstick", "nude lip", "nude lips", "nude color", "nude colour", "nude colors", "nude colours", "nude shade",
    "nude shades", "nude makeup", "nude make-up", "nude nails", "nude nail", "nude heels", "nude shoes", "nude palette",
    "nude pink", "nude beige", "nude tights", "nude bra", "naked eye", "naked juice", "naked truth", "naked mole rat",
    "naked mole-rat", "glue gun", "hot glue gun", "water gun", "water guns", "nerf gun", "nerf guns", "heat gun",
    "top gun", "staple gun", "nail gun", "spray gun", "massage gun", "gun metal", "gunmetal", "pistol shrimp",
    "rifle bird", "אקדח דבק", "אקדח מים", "רובה מים", "אקדח עיסוי", "אקדח סיכות", "אקדח חום", "אקדח צבע",
    "weed killer", "weed control", "weed killers", "root beer", "ginger beer", "beer sheva", "beer-sheva", "beer sheba",
    "time slots", "carbon dating", "radiocarbon dating", "dating back", "dates back", "poker face", "al gore", "gore-tex",
    "goretex", "עשר המכות", "מכות מצרים", "suicide squad", "suicide prevention", "suicide hotline", "bikini bottom",
  ];
  function maskSafe(t) {
    let out = t;
    for (const ph of NOT_THAT) {
      for (let i = t.indexOf(ph); i >= 0; i = t.indexOf(ph, i + 1)) {
        const end = i + ph.length, before = t[i - 1], after = t[end];
        const okB = before === undefined || !isWordChar(before) || (isHeb(ph[0]) && "הובלמשכ".includes(before));
        const okA = after === undefined || !isWordChar(after) || (after === "s" && (t[end + 1] === undefined || !isWordChar(t[end + 1])));
        if (okB && okA) out = out.slice(0, i) + " ".repeat(ph.length) + out.slice(end);
      }
    }
    return out;
  }
  const AD_MARKERS = ["sponsored", "promoted", "ממומן", "מודעה", "פרסומת", "ad ·", "ad•"];
  const ALWAYS = new Set(["test", "keyword"]);
  const isWordChar = (c) => /[\p{L}\p{N}]/u.test(c);
  const isHeb = (c) => c >= "א" && c <= "ת";

  function okBefore(text, i, word) {
    let j = i - 1, prefixes = 0;
    while (j >= 0 && "הובלמשכ".includes(text[j]) && isHeb(word[0]) && prefixes < 3) { j--; prefixes++; }
    return j < 0 || !isWordChar(text[j]);
  }
  function startsWord(text, word) {
    if (!word) return false;
    for (let i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + 1)) if (okBefore(text, i, word)) return true;
    return false;
  }
  function containsWord(text, word) {
    for (let i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + 1)) {
      const after = text[i + word.length];
      if (okBefore(text, i, word) && (after === undefined || !isWordChar(after))) return true;
    }
    return false;
  }
  function hides(policy, cat) { return (policy.categories?.[cat] ?? "allow") !== "allow"; }
  function match(raw, policy) {
    const t = raw.toLowerCase();
    if (t.includes(TEST_TRIGGER)) return "test";
    for (const kw of policy.blocked_keywords ?? []) if (kw.trim() && startsWord(t, kw.trim().toLowerCase())) return "keyword";
    const safe = maskSafe(t);
    for (const [cat, words] of Object.entries(BY_CATEGORY)) {
      if (!hides(policy, cat)) continue;
      for (const w of words) if (containsWord(safe, w)) return cat;
    }
    return null;
  }
  return { match, hides, maskSafe, AD_MARKERS, ALWAYS, TEST_TRIGGER, NOT_THAT };
})();
