// End-to-end flow of the proxy against a fake Coingecko and a fake Solana RPC (no network).

import test from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, createPublicKey, verify } from "node:crypto";
import { b58encode } from "../src/b58.js";
import { MemoryCache } from "../src/coingecko.js";
import { context, handle, tick } from "../src/index.js";
import { MAJORS, dailyOpenAt, utcDay } from "../src/rounds.js";
import { MEMO_PROGRAM, fromBase64 } from "../src/solana.js";
import { STOCKS } from "../src/stocks.js";
import { openD1 } from "../local/d1.mjs";

const USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v";
const SOL = "So11111111111111111111111111111111111111112";
const LONGTAIL = "4LgYMg3GrtNUSWEZbM8Bnv5f7J8iFfo6cVaM1x7rpump";

function keypair() {
  const { publicKey, privateKey } = generateKeyPairSync("ed25519");
  const seed = privateKey.export({ format: "der", type: "pkcs8" }).subarray(-32);
  const pub = publicKey.export({ format: "der", type: "spki" }).subarray(-32);
  return { secret: JSON.stringify([...seed, ...pub]), address: b58encode(pub), publicKey };
}

const sponsor = keypair();
const player = keypair();

/** Fake world: prices rise for majors, fall for the long tail, stay flat for stocks after the line. */
function world(clock) {
  const sent = new Map(); // signature -> memo
  let lastMemo = null;
  const pool = (address, base, quote, extra = {}) => ({
    id: `solana_${address}`,
    attributes: {
      address,
      name: "X / USDC",
      base_token_price_usd: "100",
      quote_token_price_usd: "1",
      reserve_in_usd: "900000",
      volume_usd: { h24: "2500000" },
      price_change_percentage: { h1: "1.2", h24: "-3.4" },
      transactions: { h24: { buys: 5000, sells: 4800 } },
      pool_created_at: "2026-10-01T00:00:00Z",
      ...extra,
    },
    relationships: { base_token: { data: { id: `solana_${base}` } }, quote_token: { data: { id: `solana_${quote}` } }, dex: { data: { id: "raydium" } } },
  });
  const candles = (url) => {
    const before = url.searchParams.get("before_timestamp");
    const token = url.searchParams.get("token");
    const isStock = STOCKS.some((s) => s.mint === token);
    const isLongtail = token === LONGTAIL;
    if (!before) {
      const t = Math.floor(clock.now / 1000 / 300) * 300;
      return Array.from({ length: 36 }, (_, i) => [t - i * 300, 100, 101, 99, 100 - i * 0.01, 1000]);
    }
    const t = Math.floor(Number(before) / 60) * 60;
    if (isStock) return []; // no trade since the line: the card is void
    return [[t, 100, 102, 98, isLongtail ? 97 : 103, 500]];
  };
  async function fetchImpl(input, init = {}) {
    const url = new URL(typeof input === "string" ? input : input.url);
    if (url.hostname.includes("solana.com")) {
      const { method, params } = JSON.parse(init.body);
      if (method === "getLatestBlockhash") return ok({ result: { value: { blockhash: "EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N", lastValidBlockHeight: 1000 } } });
      if (method === "getTransaction") {
        const memo = sent.get(params[0]);
        if (!memo) return ok({ result: null });
        return ok({
          result: {
            slot: 42,
            blockTime: Math.floor((clock.now - 5000) / 1000),
            meta: { err: null },
            transaction: {
              message: {
                header: { numRequiredSignatures: 2 },
                accountKeys: [sponsor.address, player.address, MEMO_PROGRAM],
                instructions: [{ programIdIndex: 2, accounts: [1], data: b58encode(new TextEncoder().encode(memo)) }],
              },
            },
          },
        });
      }
      if (method === "getTokenAccountsByOwner") return ok({ result: { value: [] } });
      throw new Error(`unexpected rpc ${method}`);
    }
    assert.ok(init.headers["x-cg-pro-api-key"], "key header sent");
    const p = url.pathname.replace("/api/v3", "");
    let m;
    if ((m = /^\/onchain\/networks\/solana\/tokens\/(\w+)\/pools$/.exec(p))) return ok({ data: [pool(`P${m[1].slice(0, 20)}`, m[1], m[1] === SOL ? USDC : SOL)], included: [{ id: `solana_${m[1]}`, attributes: { symbol: "TKN", name: "Token", image_url: "https://img/x.png" } }] });
    if ((m = /^\/onchain\/networks\/solana\/pools\/(\w+)\/ohlcv\/minute$/.exec(p))) return ok({ data: { attributes: { ohlcv_list: candles(url) } } });
    if (/^\/coins\//.test(p)) return ok({ sentiment_votes_up_percentage: 71.5 });
    if (p === "/onchain/pools/megafilter")
      return ok({
        data: [pool("LTpool111111111111111111111111111111111111", LONGTAIL, SOL)],
        included: [{ id: `solana_${LONGTAIL}`, attributes: { symbol: "LONG", name: "Long Tail Token", image_url: "missing.png" } }],
      });
    if ((m = /^\/onchain\/networks\/solana\/tokens\/(\w+)\/info$/.exec(p)))
      return ok({ data: { attributes: { gt_score: 81.5, holders: { count: 19901, distribution_percentage: { top_10: "32.95" } }, mint_authority: "no", freeze_authority: "no", image_url: "https://img/long.png" } } });
    if ((m = /^\/onchain\/networks\/solana\/pools\/multi\/(.+)$/.exec(p)))
      return ok({ data: m[1].split(",").map((a) => pool(a, STOCKS.find((s) => s.pool === a)?.mint || LONGTAIL, USDC)), included: [] });
    if ((m = /^\/onchain\/wallets\/(\w+)\/pnl$/.exec(p)))
      return ok({ data: { attributes: { total_realized_pnl_usd: "-120.5", total_unrealized_pnl_usd: "33.1", total_tokens: 4, token_stats: [{ address: "x", name: "BONK", realized_pnl_usd: "-100", unrealized_pnl_usd: "10" }] } } });
    throw new Error(`unexpected coingecko path ${p}`);
  }
  return { fetchImpl, sent, setMemo: (m) => (lastMemo = m), get lastMemo() { return lastMemo; } };
}

function ok(body) {
  return new Response(JSON.stringify(body), { status: 200, headers: { "content-type": "application/json" } });
}

function setup() {
  const clock = { now: Date.parse("2026-12-09T09:00:00Z") };
  const w = world(clock);
  const env = {
    DB: openD1(),
    COINGECKO_API_KEY: "test-key",
    COINGECKO_PLAN: "pro",
    SPONSOR_DEVNET_SECRET: sponsor.secret,
    HUNCH_SALT: "test",
    __cache: new MemoryCache(),
    __now: () => clock.now,
    __fetch: w.fetchImpl,
  };
  const call = async (method, path, body) => {
    const res = await handle(new Request(`http://x${path}`, { method, body: body ? JSON.stringify(body) : undefined }), context(env, null));
    return { status: res.status, body: await res.json() };
  };
  return { clock, w, env, call };
}

async function sealRound(t, roundId, calls) {
  const build = await t.call("POST", "/v1/seal/build", { roundId, wallet: player.address, network: "devnet", calls });
  assert.equal(build.status, 200, JSON.stringify(build.body));
  assert.equal(build.body.sponsored, true);
  assert.equal(build.body.feePayer, sponsor.address);
  // The sponsor's signature in slot 0 verifies over the message; the player's slot is left for the wallet.
  const tx = fromBase64(build.body.transaction);
  const message = tx.slice(1 + 128);
  assert.ok(verify(null, message, sponsor.publicKey, tx.slice(1, 65)));
  assert.deepEqual(tx.slice(65, 129), new Uint8Array(64));
  // The wallet would sign and send; the fake chain records the memo under a signature.
  const signature = b58encode(Uint8Array.from({ length: 64 }, (_, i) => (i * 7 + roundId.length) % 256));
  t.w.sent.set(signature, build.body.memo);
  const confirm = await t.call("POST", "/v1/seal/confirm", { roundId, wallet: player.address, network: "devnet", calls, signature });
  assert.equal(confirm.status, 200, JSON.stringify(confirm.body));
  assert.equal(confirm.body.ok, true);
  return { build: build.body, confirm: confirm.body, signature };
}

test("practice round: start, seal (sponsored), resolve, score, profile", async () => {
  const t = setup();
  const start = await t.call("POST", "/v1/practice", { wallet: player.address });
  assert.equal(start.status, 200, JSON.stringify(start.body));
  const r = start.body;
  assert.equal(r.state, "open");
  assert.deepEqual(r.cards.map((c) => c.slot), ["major", "longtail", "stock"]);
  assert.equal(r.cards[1].symbol, "LONG");
  assert.equal(r.cards[1].facts.holders, 19901);
  assert.equal(r.cards[1].facts.top10Pct, 32.95);
  assert.equal(r.cards[1].source, "megafilter");
  assert.equal(r.cards[0].sentimentUp, 71.5);
  assert.equal(r.cards[0].spark.length, 36);
  assert.ok(["open", "extended", "overnight", "closed"].includes(r.cards[2].facts.session));

  t.clock.now += 20e3;
  const { build } = await sealRound(t, r.id, "U70,D60,U55");
  assert.equal(build.memo, `hunch:1:${r.id}:U70,D60,U55`);

  // A second seal of the same round is refused.
  const again = await t.call("POST", "/v1/seal/build", { roundId: r.id, wallet: player.address, network: "devnet", calls: "U50,U50,U50" });
  assert.equal(again.status, 409);

  // The crowd is visible to a player who sealed.
  const view = await t.call("GET", `/v1/round/${r.id}?wallet=${player.address}`);
  assert.deepEqual(view.body.crowd, { players: 1, upShare: [1, 0, 1] });

  // Ten minutes later plus the settle delay, the cron scores it.
  t.clock.now += 11 * 60e3 + 20e3;
  await tick(context(t.env, null));
  const done = await t.call("GET", `/v1/round/${r.id}?wallet=${player.address}`);
  assert.equal(done.body.state, "resolved");
  assert.deepEqual(done.body.outcome.map((o) => o.dir), ["U", "D", "F"]);
  // U70 on an up move: brier 0.09 -> 64 points; D60 on a down move: brier 0.16 -> 36 points; stock void.
  assert.equal(done.body.mine.points, 100);
  assert.equal(done.body.mine.hits, 2);
  assert.equal(done.body.mine.scored, 2);

  const me = await t.call("GET", `/v1/me/${player.address}`);
  assert.equal(me.body.calls, 2);
  assert.equal(me.body.hitRate, 1);
  assert.equal(me.body.rounds.practice, 1);
  assert.equal(me.body.bySlot.major.n, 1);
  assert.equal(me.body.calibration.find((b) => b.from === 70).hits, 1);
  assert.equal(me.body.seeker, null);
});

test("daily round opens at its moment, closes after 3 minutes, and ranks in the league", async () => {
  const t = setup();
  const day = utcDay(t.clock.now);
  const opensAt = dailyOpenAt(day, "test");
  t.clock.now = opensAt - 10 * 60e3;
  const before = await t.call("GET", `/v1/today?wallet=${player.address}`);
  assert.equal(before.body.daily.state, "upcoming");
  assert.equal(before.body.daily.cards ?? null, null);

  t.clock.now = opensAt + 30e3;
  const open = await t.call("GET", `/v1/today?wallet=${player.address}`);
  assert.equal(open.body.daily.state, "open");
  assert.equal(open.body.daily.cards.length, 3);
  // Same day, same cards for everyone: the daily picks are deterministic.
  const id = open.body.daily.id;
  assert.equal(id, `d-${day}`);
  await sealRound(t, id, "D90,U95,U50");

  t.clock.now = opensAt + 4 * 60e3;
  const late = await t.call("POST", "/v1/seal/build", { roundId: id, wallet: keypair().address, network: "devnet", calls: "U50,U50,U50" });
  assert.equal(late.status, 409);
  assert.equal(late.body.error, "closed");

  t.clock.now = opensAt + 62 * 60e3;
  await tick(context(t.env, null));
  const league = await t.call("GET", "/v1/league?period=week");
  assert.equal(league.body.rows.length, 1);
  // D90 on an up move: brier 0.81 -> -224; U95 on a down move: brier 0.9025 -> -261; stock void.
  assert.equal(league.body.rows[0].points, -485);
  assert.equal(league.body.rows[0].hitRate, 0);
  const dayBoard = await t.call("GET", "/v1/league?period=day");
  assert.equal(dayBoard.body.from, day);
});

test("input validation and wallet PnL summary", async () => {
  const t = setup();
  assert.equal((await t.call("POST", "/v1/practice", { wallet: "nope" })).status, 400);
  const start = await t.call("POST", "/v1/practice", { wallet: player.address });
  const bad = await t.call("POST", "/v1/seal/build", { roundId: start.body.id, wallet: player.address, network: "devnet", calls: "U99,U50,U50" });
  assert.equal(bad.status, 400);
  assert.equal(bad.body.error, "bad-calls");
  const pnl = await t.call("GET", `/v1/pnl/${player.address}`);
  assert.equal(pnl.body.realizedUsd, -120.5);
  assert.equal(pnl.body.top[0].name, "BONK");
  const health = await t.call("GET", "/v1/health");
  assert.equal(health.body.sponsorDevnet, sponsor.address);
});
