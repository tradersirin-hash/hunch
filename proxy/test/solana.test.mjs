import test from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, verify, createPublicKey } from "node:crypto";
import { b58decode, b58encode, parseAddress } from "../src/b58.js";
import {
  MEMO_PROGRAM,
  buildMemoTransaction,
  importSigningKey,
  parseSecret,
  putSignature,
  shortvec,
  sign,
  verifySeal,
} from "../src/solana.js";

function keypair() {
  const { publicKey, privateKey } = generateKeyPairSync("ed25519");
  const seed = privateKey.export({ format: "der", type: "pkcs8" }).subarray(-32);
  const pub = publicKey.export({ format: "der", type: "spki" }).subarray(-32);
  return { seed: new Uint8Array(seed), pub: new Uint8Array(pub), address: b58encode(pub), publicKey };
}

const BLOCKHASH = "EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N";

test("base58 round-trips addresses and keeps leading zeros", () => {
  assert.equal(b58encode(b58decode(MEMO_PROGRAM)), MEMO_PROGRAM);
  assert.equal(b58encode(Uint8Array.of(0, 0, 1)), "112");
  assert.deepEqual([...b58decode("112")], [0, 0, 1]);
  assert.equal(b58encode(new Uint8Array(32)), "11111111111111111111111111111111");
  assert.equal(parseAddress("not an address"), null);
  assert.equal(parseAddress(MEMO_PROGRAM).length, 32);
});

test("shortvec encodes compact-u16", () => {
  assert.deepEqual(shortvec(0), [0]);
  assert.deepEqual(shortvec(127), [0x7f]);
  assert.deepEqual(shortvec(128), [0x80, 0x01]);
  assert.deepEqual(shortvec(300), [0xac, 0x02]);
});

test("sponsored memo transaction: fee payer first, player a read-only signer", async () => {
  const sponsor = keypair();
  const player = keypair();
  const memo = "hunch:1:d-2026-12-09:U70,D60,U55";
  const { message, transaction, numSignatures, sponsored } = buildMemoTransaction({
    feePayer: sponsor.address,
    signer: player.address,
    memo,
    blockhash: BLOCKHASH,
  });
  assert.equal(sponsored, true);
  assert.equal(numSignatures, 2);
  assert.deepEqual([...message.slice(0, 3)], [2, 1, 1]);
  assert.equal(message[3], 3); // three account keys
  assert.deepEqual(message.slice(4, 36), sponsor.pub);
  assert.deepEqual(message.slice(36, 68), player.pub);
  assert.equal(transaction[0], 2);
  assert.equal(transaction.length, 1 + 128 + message.length);
  assert.ok(new TextDecoder().decode(message).endsWith(memo));

  // Sponsor signs slot 0 with WebCrypto; Node's verifier accepts it over the message bytes.
  const key = await importSigningKey(sponsor.seed);
  const sig = await sign(key, message);
  assert.ok(verify(null, message, sponsor.publicKey, sig));
  const signed = putSignature(transaction, 0, sig);
  assert.deepEqual(signed.slice(1, 65), sig);
  assert.deepEqual(signed.slice(65, 129), new Uint8Array(64)); // player slot still empty
});

test("unsponsored memo transaction: the player pays and signs alone", () => {
  const player = keypair();
  const { message, numSignatures, sponsored } = buildMemoTransaction({
    feePayer: player.address,
    signer: player.address,
    memo: "hunch:1:p-1:U50,U50,D95",
    blockhash: BLOCKHASH,
  });
  assert.equal(sponsored, false);
  assert.equal(numSignatures, 1);
  assert.deepEqual([...message.slice(0, 4)], [1, 0, 1, 2]);
});

test("parseSecret reads solana-keygen JSON and base58 secrets", () => {
  const kp = keypair();
  const bytes = [...kp.seed, ...kp.pub];
  assert.equal(parseSecret(JSON.stringify(bytes)).publicKey, kp.address);
  assert.equal(parseSecret(b58encode(Uint8Array.from(bytes))).publicKey, kp.address);
  assert.throws(() => parseSecret("[1,2,3]"));
});

test("verifySeal accepts the right memo signed by the wallet and rejects the rest", () => {
  const sponsor = keypair().address;
  const wallet = keypair().address;
  const memo = "hunch:1:d-2026-12-09:U70,D60,U55";
  const tx = (memoText, keys = [sponsor, wallet, MEMO_PROGRAM], err = null) => ({
    slot: 1,
    blockTime: 1765300000,
    meta: { err },
    transaction: {
      message: {
        header: { numRequiredSignatures: 2 },
        accountKeys: keys,
        instructions: [{ programIdIndex: 2, accounts: [1], data: b58encode(new TextEncoder().encode(memoText)) }],
      },
    },
  });
  assert.deepEqual(verifySeal(tx(memo), { wallet, memo }), { ok: true, blockTimeMs: 1765300000000, slot: 1 });
  assert.equal(verifySeal(tx("hunch:1:other:U50,U50,U50"), { wallet, memo }).reason, "memo-mismatch");
  assert.equal(verifySeal(tx(memo, [sponsor, MEMO_PROGRAM, wallet]), { wallet, memo }).reason, "not-signed-by-wallet");
  assert.equal(verifySeal(tx(memo, undefined, { InstructionError: [0, "x"] }), { wallet, memo }).reason, "failed");
  assert.equal(verifySeal(null, { wallet, memo }).reason, "not-found");
});
