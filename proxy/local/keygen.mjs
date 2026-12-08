// Creates the devnet sponsor keypair (pays the fee of seal transactions on devnet) in solana-keygen format.
// Usage: node local/keygen.mjs [path]   (default .secrets/sponsor-devnet.json, gitignored)
// Prints only the public key. The file is a devnet-only key: never fund it on mainnet.

import { generateKeyPairSync } from "node:crypto";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { b58encode } from "../src/b58.js";

const path = resolve(process.argv[2] || ".secrets/sponsor-devnet.json");
if (existsSync(path)) {
  console.error(`${path} already exists; not overwriting.`);
  process.exit(1);
}
const { publicKey, privateKey } = generateKeyPairSync("ed25519");
const seed = privateKey.export({ format: "der", type: "pkcs8" }).subarray(-32);
const pub = publicKey.export({ format: "der", type: "spki" }).subarray(-32);
mkdirSync(dirname(path), { recursive: true });
writeFileSync(path, JSON.stringify([...seed, ...pub]), { mode: 0o600 });
console.log(`Devnet sponsor public key: ${b58encode(pub)}`);
console.log(`Written to ${path}`);
