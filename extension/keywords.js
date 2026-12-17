// Same word lists and matching rules as the Android app (Keywords.kt).
var VeilaWords = (() => {
  const TEST_TRIGGER = "veila-test-block";
  const BY_CATEGORY = {
    nudity: ["porn", "porno", "xxx", "nude", "nudes", "naked", "onlyfans", "hentai", "nsfw", "פורנו", "עירום", "עירומה", "סקס"],
    sexual_suggestive: ["sexy", "lingerie", "erotic", "hot girls", "strip club", "סקסי", "הלבשה תחתונה", "ארוטי", "חשפנות"],
    gambling: ["casino", "slots", "poker", "betting", "bet now", "jackpot", "free spins", "קזינו", "הימורים", "הימור", "פוקר", "ספינים", "ג'קפוט"],
    dating: ["tinder", "dating app", "hookup", "singles near you", "היכרויות", "טינדר", "דייטים"],
    drugs_alcohol: ["cannabis", "weed", "vodka", "קנאביס", "ווד", "וודקה"],
    violence: ["beheading", "shooting video", "fight video", "עריפת ראש", "סרטון ירי"],
    gore: ["gore", "graphic content", "blood bath", "דם קשה", "תמונות קשות"],
    self_harm: ["suicide method", "self harm", "how to kill myself", "התאבדות", "פגיעה עצמית"],
    profanity: ["fuck", "shit", "bitch", "זונה", "בן זונה"],
    hate: ["kill all", "gas the"],
    horror: ["jumpscare", "horror movie", "סרט אימה"],
    weapons: ["buy gun", "assault rifle", "רובה סער"],
  };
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
    for (const [cat, words] of Object.entries(BY_CATEGORY)) {
      if (!hides(policy, cat)) continue;
      for (const w of words) if (containsWord(t, w)) return cat;
    }
    return null;
  }
  return { match, hides, AD_MARKERS, ALWAYS, TEST_TRIGGER };
})();
