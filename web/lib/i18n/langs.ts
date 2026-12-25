/** Every language in the picker. `full` = the public pages are translated into it; the rest show English for now. */
export type Lang = { code: string; name: string; en: string; flag: string; dir: "rtl" | "ltr"; full?: boolean };

export const LANGS: Lang[] = [
  { code: "he", name: "עברית", en: "Hebrew", flag: "🇮🇱", dir: "rtl", full: true },
  { code: "en", name: "English", en: "English", flag: "🇺🇸", dir: "ltr", full: true },
  { code: "ar", name: "العربية", en: "Arabic", flag: "🇸🇦", dir: "rtl", full: true },
  { code: "ru", name: "Русский", en: "Russian", flag: "🇷🇺", dir: "ltr", full: true },
  { code: "fr", name: "Français", en: "French", flag: "🇫🇷", dir: "ltr", full: true },
  { code: "es", name: "Español", en: "Spanish", flag: "🇪🇸", dir: "ltr", full: true },
  { code: "de", name: "Deutsch", en: "German", flag: "🇩🇪", dir: "ltr", full: true },
  { code: "pt", name: "Português", en: "Portuguese", flag: "🇵🇹", dir: "ltr", full: true },
  { code: "it", name: "Italiano", en: "Italian", flag: "🇮🇹", dir: "ltr", full: true },
  { code: "uk", name: "Українська", en: "Ukrainian", flag: "🇺🇦", dir: "ltr", full: true },
  { code: "tr", name: "Türkçe", en: "Turkish", flag: "🇹🇷", dir: "ltr", full: true },
  { code: "zh", name: "中文", en: "Chinese", flag: "🇨🇳", dir: "ltr", full: true },
  { code: "am", name: "አማርኛ", en: "Amharic", flag: "🇪🇹", dir: "ltr" },
  { code: "ja", name: "日本語", en: "Japanese", flag: "🇯🇵", dir: "ltr" },
  { code: "ko", name: "한국어", en: "Korean", flag: "🇰🇷", dir: "ltr" },
  { code: "hi", name: "हिन्दी", en: "Hindi", flag: "🇮🇳", dir: "ltr" },
  { code: "bn", name: "বাংলা", en: "Bengali", flag: "🇧🇩", dir: "ltr" },
  { code: "ur", name: "اردو", en: "Urdu", flag: "🇵🇰", dir: "rtl" },
  { code: "fa", name: "فارسی", en: "Persian", flag: "🇮🇷", dir: "rtl" },
  { code: "id", name: "Bahasa Indonesia", en: "Indonesian", flag: "🇮🇩", dir: "ltr" },
  { code: "ms", name: "Bahasa Melayu", en: "Malay", flag: "🇲🇾", dir: "ltr" },
  { code: "th", name: "ไทย", en: "Thai", flag: "🇹🇭", dir: "ltr" },
  { code: "vi", name: "Tiếng Việt", en: "Vietnamese", flag: "🇻🇳", dir: "ltr" },
  { code: "tl", name: "Filipino", en: "Filipino", flag: "🇵🇭", dir: "ltr" },
  { code: "nl", name: "Nederlands", en: "Dutch", flag: "🇳🇱", dir: "ltr" },
  { code: "pl", name: "Polski", en: "Polish", flag: "🇵🇱", dir: "ltr" },
  { code: "ro", name: "Română", en: "Romanian", flag: "🇷🇴", dir: "ltr" },
  { code: "cs", name: "Čeština", en: "Czech", flag: "🇨🇿", dir: "ltr" },
  { code: "sk", name: "Slovenčina", en: "Slovak", flag: "🇸🇰", dir: "ltr" },
  { code: "hu", name: "Magyar", en: "Hungarian", flag: "🇭🇺", dir: "ltr" },
  { code: "el", name: "Ελληνικά", en: "Greek", flag: "🇬🇷", dir: "ltr" },
  { code: "sv", name: "Svenska", en: "Swedish", flag: "🇸🇪", dir: "ltr" },
  { code: "no", name: "Norsk", en: "Norwegian", flag: "🇳🇴", dir: "ltr" },
  { code: "da", name: "Dansk", en: "Danish", flag: "🇩🇰", dir: "ltr" },
  { code: "fi", name: "Suomi", en: "Finnish", flag: "🇫🇮", dir: "ltr" },
  { code: "bg", name: "Български", en: "Bulgarian", flag: "🇧🇬", dir: "ltr" },
  { code: "sr", name: "Српски", en: "Serbian", flag: "🇷🇸", dir: "ltr" },
  { code: "hr", name: "Hrvatski", en: "Croatian", flag: "🇭🇷", dir: "ltr" },
  { code: "sl", name: "Slovenščina", en: "Slovenian", flag: "🇸🇮", dir: "ltr" },
  { code: "lt", name: "Lietuvių", en: "Lithuanian", flag: "🇱🇹", dir: "ltr" },
  { code: "lv", name: "Latviešu", en: "Latvian", flag: "🇱🇻", dir: "ltr" },
  { code: "et", name: "Eesti", en: "Estonian", flag: "🇪🇪", dir: "ltr" },
  { code: "ka", name: "ქართული", en: "Georgian", flag: "🇬🇪", dir: "ltr" },
  { code: "hy", name: "Հայերեն", en: "Armenian", flag: "🇦🇲", dir: "ltr" },
  { code: "az", name: "Azərbaycan", en: "Azerbaijani", flag: "🇦🇿", dir: "ltr" },
  { code: "kk", name: "Қазақ", en: "Kazakh", flag: "🇰🇿", dir: "ltr" },
  { code: "uz", name: "Oʻzbek", en: "Uzbek", flag: "🇺🇿", dir: "ltr" },
  { code: "sw", name: "Kiswahili", en: "Swahili", flag: "🇰🇪", dir: "ltr" },
];

export const LANG_COOKIE = "veila_lang";
export const THEME_COOKIE = "veila_theme";

export function findLang(code: string | undefined | null): Lang {
  return LANGS.find((l) => l.code === code) ?? LANGS[0];
}
