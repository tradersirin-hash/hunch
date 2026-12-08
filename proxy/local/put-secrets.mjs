// Sets the Worker's secrets from the local files, piping each value to `wrangler secret put` on stdin,
// so no value is printed or passed on a command line. Run from proxy/: node local/put-secrets.mjs
//   COINGECKO_API_KEY, HUNCH_SALT  from .dev.vars (or ../.env)
//   SPONSOR_DEVNET_SECRET          from .dev.vars, or .secrets/sponsor-devnet.json
import { spawnSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";

function readVars(path) {
  if (!existsSync(path)) return {};
  const out = {};
  for (const line of readFileSync(path, "utf8").split(/\r?\n/)) {
    const i = line.indexOf("=");
    if (i > 0 && !line.trimStart().startsWith("#")) out[line.slice(0, i).trim()] = line.slice(i + 1).trim();
  }
  return out;
}

const vars = { ...readVars("../.env"), ...readVars(".dev.vars") };
if (!vars.SPONSOR_DEVNET_SECRET && existsSync(".secrets/sponsor-devnet.json")) {
  vars.SPONSOR_DEVNET_SECRET = readFileSync(".secrets/sponsor-devnet.json", "utf8").trim();
}

const wrangler = process.platform === "win32" ? "node_modules\\.bin\\wrangler.cmd" : "node_modules/.bin/wrangler";
let failed = false;
for (const name of ["COINGECKO_API_KEY", "SPONSOR_DEVNET_SECRET", "HUNCH_SALT"]) {
  if (!vars[name]) {
    console.log(`${name}: missing locally, skipped`);
    failed = true;
    continue;
  }
  const r = spawnSync(wrangler, ["secret", "put", name], { input: vars[name], stdio: ["pipe", "ignore", "pipe"], shell: process.platform === "win32" });
  if (r.status === 0) console.log(`${name}: set`);
  else {
    failed = true;
    console.log(`${name}: failed (${(r.stderr || "").toString().split("\n").find((l) => l.trim()) || r.status})`);
  }
}
process.exit(failed ? 1 : 0);
