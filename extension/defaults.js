// Settings used until a parent connects this browser (same shape as the server's settings).
var VEILA_API = "https://web-eosin-eta-59.vercel.app";
var VEILA_DEFAULT_SETTINGS = {
  policy: {
    mode: "self",
    sensitivity: "balanced",
    categories: {
      nudity: "block", sexual_suggestive: "blur", immodest_ads: "blur", violence: "allow", gore: "blur",
      weapons: "allow", drugs_alcohol: "allow", gambling: "block", profanity: "allow", hate: "allow",
      self_harm: "block", dating: "allow", horror: "allow",
    },
    blocked_domains: [], allowed_domains: [], blocked_apps: [], allowed_apps: [], blocked_keywords: [],
    block_message_he: "התוכן הוסתר כי הגדרת לחסום אותו",
    text_everywhere: false,
    bedtime: { enabled: false, start: "21:00", end: "07:00", days: [1, 2, 3, 4, 5, 6, 7] },
    daily_limit_min: 0,
    app_limits: {},
    always_allowed_apps: [],
  },
  blur: 70,
  speed: 1,
  pin: "",
};
