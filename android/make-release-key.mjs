// Creates the release signing key once: ../.secrets/hunch-release.jks plus keystore.properties
// (both gitignored). The password is random and is never printed. Prints only the public
// SHA-256 certificate fingerprint, which goes into ANDROID_CERT_SHA256 for assetlinks.json.
//
//   node make-release-key.mjs            (needs keytool from a JDK on PATH or in JAVA_HOME)

import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const store = resolve(here, "..", ".secrets", "hunch-release.jks");
const props = join(here, "keystore.properties");
const keytool = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, "bin", "keytool") : "keytool";

if (!existsSync(store)) {
  if (existsSync(props)) throw new Error("keystore.properties exists but the keystore is missing; refusing to overwrite");
  mkdirSync(dirname(store), { recursive: true });
  const pass = randomBytes(24).toString("base64url");
  execFileSync(keytool, [
    "-genkeypair", "-keystore", store, "-storetype", "PKCS12", "-alias", "hunch",
    "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000",
    "-dname", "CN=Hunch", "-storepass:env", "HUNCH_KS_PASS", "-keypass:env", "HUNCH_KS_PASS",
  ], { env: { ...process.env, HUNCH_KS_PASS: pass }, stdio: ["ignore", "ignore", "inherit"] });
  const rel = "../.secrets/hunch-release.jks";
  writeFileSync(props, `storeFile=${rel}\nstorePassword=${pass}\nkeyAlias=hunch\nkeyPassword=${pass}\n`);
  console.log("created", store);
} else {
  console.log("keystore already exists");
}

const pass = (await import("node:fs")).readFileSync(props, "utf8").match(/storePassword=(.*)/)[1].trim();
const out = execFileSync(keytool, ["-list", "-v", "-keystore", store, "-alias", "hunch", "-storepass:env", "HUNCH_KS_PASS"], {
  env: { ...process.env, HUNCH_KS_PASS: pass },
  encoding: "utf8",
});
const sha = out.match(/SHA256:\s*([0-9A-F:]+)/);
console.log("ANDROID_CERT_SHA256=" + (sha ? sha[1] : "(not found)"));
