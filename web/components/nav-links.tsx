"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { AUTH_EVENT, storedSession } from "@/lib/client/auth";

/** Header links: "sign in" only for visitors; a signed-in parent sees their account instead. */
export function NavLinks() {
  const path = usePathname();
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  useEffect(() => {
    const check = () => setSignedIn(!!storedSession());
    check();
    window.addEventListener(AUTH_EVENT, check);
    window.addEventListener("storage", check);
    return () => {
      window.removeEventListener(AUTH_EVENT, check);
      window.removeEventListener("storage", check);
    };
  }, [path]);
  return (
    <div className="nav-links">
      <Link href="/computer" className="hide-sm">למחשב</Link>
      <Link href="/demo" className="hide-sm">הדגמה</Link>
      {signedIn === false && <Link href="/login?mode=login" data-testid="nav-login">כניסה</Link>}
      <Link href="/app" className="nav-cta">{signedIn === false ? "הרשמה" : "החשבון שלי"}</Link>
    </div>
  );
}
