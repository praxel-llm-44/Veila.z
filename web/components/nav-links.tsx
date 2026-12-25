"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { AUTH_EVENT, storedSession } from "@/lib/client/auth";

/** Header links: "sign in" only for visitors; a signed-in parent sees their account instead. */
type Labels = { computer: string; demo: string; download: string; login: string; signup: string; account: string };

export function NavLinks({ t }: { t: Labels }) {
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
      <Link href="/download" className="hide-sm" data-testid="nav-download">{t.download}</Link>
      <Link href="/computer" className="hide-md">{t.computer}</Link>
      <Link href="/demo" className="hide-md">{t.demo}</Link>
      {signedIn === false && <Link href="/login?mode=login" data-testid="nav-login">{t.login}</Link>}
      <Link href="/app" className="nav-cta">{signedIn === false ? t.signup : t.account}</Link>
    </div>
  );
}
