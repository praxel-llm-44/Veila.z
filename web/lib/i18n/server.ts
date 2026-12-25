import { cookies } from "next/headers";
import { texts } from "./index";
import { LANG_COOKIE, THEME_COOKIE } from "./langs";

/** The visitor's language (a cookie set by the language picker; Hebrew by default). */
export async function pageTexts() {
  const jar = await cookies();
  return texts(jar.get(LANG_COOKIE)?.value);
}

export async function theme(): Promise<"light" | "dark"> {
  const jar = await cookies();
  return jar.get(THEME_COOKIE)?.value === "light" ? "light" : "dark";
}
