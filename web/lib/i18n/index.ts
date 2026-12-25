import he, { type Messages } from "./messages/he";
import en from "./messages/en";
import ar from "./messages/ar";
import ru from "./messages/ru";
import fr from "./messages/fr";
import es from "./messages/es";
import de from "./messages/de";
import pt from "./messages/pt";
import it from "./messages/it";
import uk from "./messages/uk";
import tr from "./messages/tr";
import zh from "./messages/zh";
import { findLang, type Lang } from "./langs";

const ALL: Record<string, Messages> = { he, en, ar, ru, fr, es, de, pt, it, uk, tr, zh };

/** What a page shows for the chosen language: its own texts, or English (left to right) until it is translated. */
export function texts(code: string | undefined | null): { lang: Lang; shown: Lang; m: Messages } {
  const lang = findLang(code);
  const shown = ALL[lang.code] ? lang : findLang("en");
  return { lang, shown, m: ALL[shown.code] };
}

export type { Messages };
