// Solana pieces the proxy needs, without an SDK: the seal transaction (one memo instruction),
// Ed25519 signing through WebCrypto (Workers and Node both have it), JSON-RPC calls, seal verification
// and the Seeker Genesis Token check.

import { b58decode, b58encode, parseAddress } from "./b58.js";

export const MEMO_PROGRAM = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr";
export const TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb";
/** Token group every Seeker Genesis Token is a member of (docs.solanamobile.com, Seeker Genesis Token). */
export const SGT_GROUP = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te";

// Tried in order. The Solana Foundation endpoints answer 403 to Cloudflare Workers, so keyless public
// endpoints that accept Worker traffic come first. SOLANA_RPC_DEVNET / SOLANA_RPC_MAINNET override (comma-separated).
export const RPC_DEFAULTS = {
  devnet: "https://solana-devnet.gateway.tatum.io,https://solana-devnet.api.onfinality.io/public,https://api.devnet.solana.com",
  mainnet: "https://solana-rpc.publicnode.com,https://solana.api.onfinality.io/public,https://api.mainnet-beta.solana.com",
};

const enc = new TextEncoder();
const dec = new TextDecoder();

/** Compact-u16 length prefix used throughout the transaction wire format. */
export function shortvec(n) {
  const out = [];
  let rest = n;
  for (;;) {
    let elem = rest & 0x7f;
    rest >>= 7;
    if (rest === 0) {
      out.push(elem);
      return out;
    }
    elem |= 0x80;
    out.push(elem);
  }
}

function concat(parts) {
  const len = parts.reduce((n, p) => n + p.length, 0);
  const out = new Uint8Array(len);
  let o = 0;
  for (const p of parts) {
    out.set(p, o);
    o += p.length;
  }
  return out;
}

/**
 * A legacy transaction with one memo instruction signed by `signer`. When `feePayer` differs from the signer,
 * the fee payer is account 0 and signs first; the signer is a read-only signer, so a wallet holding 0 SOL can seal.
 * Returns the message bytes and the unsigned wire transaction (empty signature slots).
 */
export function buildMemoTransaction({ feePayer, signer, memo, blockhash }) {
  const memoBytes = enc.encode(memo);
  if (memoBytes.length > 566) throw new Error("Memo too long");
  const payer = mustAddress(feePayer, "fee payer");
  const user = mustAddress(signer, "signer");
  const program = mustAddress(MEMO_PROGRAM, "memo program");
  const sponsored = feePayer !== signer;
  const keys = sponsored ? [payer, user, program] : [user, program];
  const header = sponsored ? [2, 1, 1] : [1, 0, 1];
  const signerIndex = sponsored ? 1 : 0;
  const programIndex = keys.length - 1;
  const instruction = concat([
    Uint8Array.of(programIndex),
    Uint8Array.from(shortvec(1)),
    Uint8Array.of(signerIndex),
    Uint8Array.from(shortvec(memoBytes.length)),
    memoBytes,
  ]);
  const message = concat([
    Uint8Array.from(header),
    Uint8Array.from(shortvec(keys.length)),
    ...keys,
    mustBytes(b58decode(blockhash), 32, "blockhash"),
    Uint8Array.from(shortvec(1)),
    instruction,
  ]);
  const numSignatures = header[0];
  const transaction = concat([Uint8Array.from(shortvec(numSignatures)), new Uint8Array(64 * numSignatures), message]);
  return { message, transaction, numSignatures, sponsored };
}

/** Writes a 64-byte signature into slot `index` of a wire transaction (single-byte signature count prefix). */
export function putSignature(transaction, index, signature) {
  const out = transaction.slice();
  out.set(signature, 1 + 64 * index);
  return out;
}

function mustAddress(str, what) {
  const bytes = parseAddress(str);
  if (!bytes) throw new Error(`Invalid ${what} address`);
  return bytes;
}

function mustBytes(bytes, len, what) {
  if (bytes.length !== len) throw new Error(`Invalid ${what}`);
  return bytes;
}

// ---- keys and signing ----

const PKCS8_ED25519_PREFIX = Uint8Array.from([0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20]);

/**
 * Reads a Solana keypair secret: a JSON array of 64 numbers (solana-keygen format) or base58 of the same 64 bytes.
 * Returns the 32-byte seed and the base58 public key.
 */
export function parseSecret(secret) {
  const text = String(secret || "").trim();
  if (!text) throw new Error("Empty secret");
  const bytes = text.startsWith("[") ? Uint8Array.from(JSON.parse(text)) : b58decode(text);
  if (bytes.length !== 64) throw new Error("Secret must be 64 bytes");
  return { seed: bytes.slice(0, 32), publicKey: b58encode(bytes.slice(32)) };
}

export async function importSigningKey(seed) {
  const pkcs8 = concat([PKCS8_ED25519_PREFIX, seed]);
  return crypto.subtle.importKey("pkcs8", pkcs8, { name: "Ed25519" }, false, ["sign"]);
}

export async function sign(key, message) {
  return new Uint8Array(await crypto.subtle.sign({ name: "Ed25519" }, key, message));
}

// ---- RPC ----

/** `urls` is one endpoint or a comma-separated list; on any failure the next one is tried. */
export async function rpc(urls, method, params, { fetchImpl = fetch } = {}) {
  const list = String(urls).split(",").map((u) => u.trim()).filter(Boolean);
  let last;
  for (const url of list) {
    try {
      return await rpcOnce(url, method, params, fetchImpl);
    } catch (e) {
      last = e;
    }
  }
  throw last || new Error(`Solana RPC ${method}: no endpoint`);
}

async function rpcOnce(url, method, params, fetchImpl) {
  const res = await fetchImpl(url, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method, params }),
  });
  if (!res.ok) throw new Error(`Solana RPC ${method}: HTTP ${res.status}`);
  const body = await res.json();
  if (body.error) throw new Error(`Solana RPC ${method}: ${body.error.message || JSON.stringify(body.error)}`);
  return body.result;
}

export async function latestBlockhash(url, opts) {
  const r = await rpc(url, "getLatestBlockhash", [{ commitment: "confirmed" }], opts);
  return { blockhash: r.value.blockhash, lastValidBlockHeight: r.value.lastValidBlockHeight };
}

export async function getTransaction(url, signature, opts) {
  return rpc(url, "getTransaction", [signature, { commitment: "confirmed", encoding: "json", maxSupportedTransactionVersion: 0 }], opts);
}

/**
 * Checks a confirmed transaction against an expected seal: it succeeded, `wallet` signed it, and it carries
 * exactly one memo instruction with the expected text. Returns { ok, blockTimeMs, reason }.
 */
export function verifySeal(tx, { wallet, memo }) {
  if (!tx) return { ok: false, reason: "not-found" };
  if (tx.meta?.err) return { ok: false, reason: "failed" };
  const msg = tx.transaction?.message;
  const keys = [...(msg?.accountKeys || []), ...(tx.meta?.loadedAddresses?.writable || []), ...(tx.meta?.loadedAddresses?.readonly || [])];
  const numSigners = msg?.header?.numRequiredSignatures ?? 0;
  const signerIndex = keys.indexOf(wallet);
  if (signerIndex < 0 || signerIndex >= numSigners) return { ok: false, reason: "not-signed-by-wallet" };
  const memos = (msg.instructions || [])
    .filter((ix) => keys[ix.programIdIndex] === MEMO_PROGRAM)
    .map((ix) => dec.decode(b58decode(ix.data)));
  if (memos.length !== 1 || memos[0] !== memo) return { ok: false, reason: "memo-mismatch" };
  return { ok: true, blockTimeMs: (tx.blockTime ?? 0) * 1000, slot: tx.slot };
}

/** Mints of the Seeker Genesis Tokens the wallet holds on mainnet (verified by token group membership). */
export async function seekerGenesisMints(url, wallet, opts) {
  const accounts = await rpc(url, "getTokenAccountsByOwner", [wallet, { programId: TOKEN_2022 }, { encoding: "jsonParsed", commitment: "confirmed" }], opts);
  const candidates = (accounts?.value || [])
    .map((a) => a.account?.data?.parsed?.info)
    .filter((info) => info && info.tokenAmount?.amount === "1" && info.tokenAmount?.decimals === 0)
    .map((info) => info.mint);
  if (!candidates.length) return [];
  const mints = await rpc(url, "getMultipleAccounts", [candidates.slice(0, 100), { encoding: "jsonParsed", commitment: "confirmed" }], opts);
  return candidates.filter((mint, i) => {
    const extensions = mints?.value?.[i]?.data?.parsed?.info?.extensions || [];
    return extensions.some((e) => e.extension === "tokenGroupMember" && e.state?.group === SGT_GROUP);
  });
}

export function toBase64(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
}

export function fromBase64(str) {
  return Uint8Array.from(atob(str), (c) => c.charCodeAt(0));
}
