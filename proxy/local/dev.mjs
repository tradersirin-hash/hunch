// Runs the proxy on this machine without Wrangler: node:http in front of the Worker's handler, SQLite for D1,
// memory for the cache, and the cron every minute.
// Usage: node local/dev.mjs [port]   (reads ../.env, then .env and .dev.vars; the devnet sponsor from .secrets/sponsor-devnet.json)
// Secrets are read into memory and never printed.

import { createServer } from "node:http";
import { existsSync, readFileSync } from "node:fs";
import { MemoryCache } from "../src/coingecko.js";
import { context, handle, tick } from "../src/index.js";
import { parseSecret } from "../src/solana.js";
import { openD1 } from "./d1.mjs";

const port = Number(process.argv[2] || 8787);
const env = { ...readVars("../.env"), ...readVars(".env"), ...readVars(".dev.vars") };
for (const k of Object.keys(env)) if (env[k] === "") delete env[k];
if (!env.SPONSOR_DEVNET_SECRET && existsSync(".secrets/sponsor-devnet.json")) env.SPONSOR_DEVNET_SECRET = readFileSync(".secrets/sponsor-devnet.json", "utf8");
env.DB = openD1(env.LOCAL_DB || "local/hunch.sqlite");
env.__cache = new MemoryCache();

console.log(`Coingecko key: ${env.COINGECKO_API_KEY ? "set" : "MISSING"} (plan ${env.COINGECKO_PLAN || "pro"})`);
console.log(`Devnet sponsor: ${env.SPONSOR_DEVNET_SECRET ? parseSecret(env.SPONSOR_DEVNET_SECRET).publicKey : "not set"}`);

createServer(async (req, res) => {
  try {
    const chunks = [];
    for await (const c of req) chunks.push(c);
    const body = chunks.length ? Buffer.concat(chunks) : undefined;
    const request = new Request(`http://localhost:${port}${req.url}`, { method: req.method, headers: req.headers, body: req.method === "GET" ? undefined : body });
    const response = await handle(request, context(env, null));
    res.writeHead(response.status, Object.fromEntries(response.headers));
    res.end(Buffer.from(await response.arrayBuffer()));
    console.log(`${req.method} ${req.url} ${response.status}`);
  } catch (e) {
    console.error(e);
    res.writeHead(500);
    res.end("error");
  }
}).listen(port, () => console.log(`Hunch proxy on http://localhost:${port}`));

const run = () => tick(context(env, null)).catch((e) => console.error("tick", e?.message || e));
setInterval(run, 60e3);
run();

function readVars(file) {
  if (!existsSync(file)) return {};
  const out = {};
  for (const line of readFileSync(file, "utf8").split(/\r?\n/)) {
    const m = /^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/.exec(line);
    if (m && !line.trim().startsWith("#")) out[m[1]] = m[2].replace(/^"(.*)"$/, "$1");
  }
  return out;
}
