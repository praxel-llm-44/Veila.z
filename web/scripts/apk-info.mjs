// Before each build: writes the size and fingerprint of public/veila.apk for the download page.
import { createHash } from "node:crypto";
import { existsSync, readFileSync, statSync, writeFileSync } from "node:fs";

const file = "public/veila.apk";
const info = existsSync(file)
  ? { bytes: statSync(file).size, sha256: createHash("sha256").update(readFileSync(file)).digest("hex"), built: statSync(file).mtime.toISOString() }
  : { bytes: 0, sha256: "", built: "" };
writeFileSync("lib/apk-info.json", JSON.stringify(info, null, 2) + "\n");
console.log("apk-info:", info.bytes, info.sha256.slice(0, 12));
