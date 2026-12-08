// Hunch proxy (Cloudflare Worker). The app talks only to this; the Coingecko key and the devnet sponsor key
// stay here as secrets. Every minute a cron opens the daily round when its moment comes and scores rounds
// whose horizon has passed.

import { ICON_PNG_BASE64 } from "./icon.js";
import { parseAddress } from "./b58.js";
import { Coingecko, CoingeckoError, WorkersCache } from "./coingecko.js";
import {
  DAILY_HORIZON_MIN,
  PRACTICE_HORIZON_MIN,
  buildCards,
  closeAt,
  dailyTiming,
  livePrices,
  practiceTiming,
  utcDay,
} from "./rounds.js";
import { calibration, formatCalls, normaliseCalls, outcomeOf, parseCalls, round as r4, scoreSeal, skill, streak } from "./score.js";
import {
  RPC_DEFAULTS,
  buildMemoTransaction,
  getTransaction,
  importSigningKey,
  latestBlockhash,
  parseSecret,
  putSignature,
  rpc,
  seekerGenesisMints,
  sign,
  toBase64,
  verifySeal,
} from "./solana.js";

export const VERSION = "0.1.0";
const MEMO_PREFIX = "hunch:1";
const LIMITS = { practicePerDay: 15, sponsoredPerDay: 20, sponsoredGlobalPerDay: 5000 };
const SEAL_GRACE_MS = 30e3; // block time may trail the moment the wallet sent the transaction
const GIVE_UP_MS = 2 * 3600e3;

export class HttpError extends Error {
  constructor(status, code, message) {
    super(message || code);
    this.status = status;
    this.code = code;
  }
}

export default {
  async fetch(request, env, ctx) {
    return handle(request, context(env, ctx));
  },
  async scheduled(_event, env, ctx) {
    ctx.waitUntil(tick(context(env, ctx)));
  },
};

/** Everything a handler needs. Tests and the local runner pass their own cache, clock and fetch. */
export function context(env, exec) {
  const cache = env.__cache || new WorkersCache(caches.default);
  return {
    env,
    db: env.DB,
    now: env.__now ? env.__now() : Date.now(),
    cg: new Coingecko({ key: env.COINGECKO_API_KEY, plan: env.COINGECKO_PLAN || "pro", cache, fetchImpl: env.__fetch }),
    rpcUrl: { devnet: env.SOLANA_RPC_DEVNET || RPC_DEFAULTS.devnet, mainnet: env.SOLANA_RPC_MAINNET || RPC_DEFAULTS.mainnet },
    rpcOpts: env.__fetch ? { fetchImpl: env.__fetch } : undefined,
    salt: env.HUNCH_SALT || "",
    waitUntil: (p) => (exec?.waitUntil ? exec.waitUntil(p) : p),
  };
}

export async function handle(request, ctx) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  try {
    if (request.method === "GET" || request.method === "HEAD") {
      if (path === "/") return text("Hunch proxy. The Android app is the client; see /v1/health.");
      if (path === "/v1/health") return json(await health(ctx, url.searchParams.has("rpc")));
      if (path === "/v1/today") return json(await today(ctx, url.searchParams.get("wallet")));
      if (path === "/v1/league") return json(await league(ctx, url.searchParams.get("period") || "week"));
      // Plain "application/json" with no charset: Digital Asset Links verifiers compare the type exactly.
      if (path === "/.well-known/assetlinks.json") return new Response(JSON.stringify(assetLinks(ctx.env)), { headers: { "content-type": "application/json", "cache-control": "public, max-age=3600" } });
      if (path === "/privacy") return html(PRIVACY);
      if (path === "/icon.png") return png(ICON_PNG_BASE64);
      let m;
      if ((m = /^\/v1\/round\/([\w-]+)$/.exec(path))) return json(await roundView(ctx, m[1], url.searchParams.get("wallet")));
      if ((m = /^\/v1\/live\/([\w-]+)$/.exec(path))) return json(await live(ctx, m[1]));
      if ((m = /^\/v1\/me\/(\w+)$/.exec(path))) return json(await me(ctx, wallet(m[1])));
      if ((m = /^\/v1\/pnl\/(\w+)$/.exec(path))) return json(await pnl(ctx, wallet(m[1])));
    }
    if (request.method === "POST") {
      const body = await request.json().catch(() => ({}));
      if (path === "/v1/practice") return json(await startPractice(ctx, wallet(body.wallet)));
      if (path === "/v1/seal/build") return json(await buildSeal(ctx, body));
      if (path === "/v1/seal/confirm") return json(await confirmSeal(ctx, body));
    }
    throw new HttpError(404, "not-found");
  } catch (e) {
    if (e instanceof HttpError) return json({ error: e.code, message: e.message }, e.status);
    if (e instanceof CoingeckoError) return json({ error: "coingecko", message: e.message, status: e.status }, 502);
    console.error(e);
    return json({ error: "internal", message: String(e?.message || e) }, 500);
  }
}

// ---- rounds ----

async function today(ctx, w) {
  const day = utcDay(ctx.now);
  const t = dailyTiming(day, ctx.salt);
  const next = dailyTiming(utcDay(Date.parse(`${day}T00:00:00Z`) + 86400e3), ctx.salt);
  const prev = dailyTiming(utcDay(Date.parse(`${day}T00:00:00Z`) - 86400e3), ctx.salt);
  if (ctx.now >= t.opensAt - 60e3) await ensureDaily(ctx, day);
  return {
    now: ctx.now,
    // A daily round that was never dealt (server down or Coingecko unreachable in its window) is "missed", not "resolving".
    daily: await roundView(ctx, t.id, w).catch(() => ({ ...publicTiming(t), state: ctx.now > t.closesAt ? "missed" : stateOf(t, null, ctx.now) })),
    previous: await roundView(ctx, prev.id, w).catch(() => null),
    next: publicTiming(next),
    horizons: { dailyMin: DAILY_HORIZON_MIN, practiceMin: PRACTICE_HORIZON_MIN },
  };
}

async function ensureDaily(ctx, day) {
  const t = dailyTiming(day, ctx.salt);
  const existing = await ctx.db.prepare("SELECT id FROM rounds WHERE id = ?").bind(t.id).first();
  if (existing || ctx.now < t.opensAt - 60e3 || ctx.now > t.closesAt) return;
  const cards = await buildCards(ctx.cg, { seed: `${t.id}|${ctx.salt}`, now: ctx.now });
  await insertRound(ctx, t, cards);
}

async function insertRound(ctx, t, cards) {
  await ctx.db
    .prepare("INSERT OR IGNORE INTO rounds (id, kind, day, opens_at, closes_at, resolve_at, cards, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
    .bind(t.id, t.kind, t.day, t.opensAt, t.closesAt, t.resolveAt, JSON.stringify(cards), ctx.now)
    .run();
}

async function loadRound(ctx, id) {
  const row = await ctx.db.prepare("SELECT * FROM rounds WHERE id = ?").bind(id).first();
  if (!row) throw new HttpError(404, "round-not-found");
  return {
    id: row.id,
    kind: row.kind,
    day: row.day,
    opensAt: row.opens_at,
    closesAt: row.closes_at,
    resolveAt: row.resolve_at,
    cards: JSON.parse(row.cards),
    outcome: row.outcome ? JSON.parse(row.outcome) : null,
  };
}

function publicTiming(t) {
  return { id: t.id, kind: t.kind, day: t.day, opensAt: t.opensAt, closesAt: t.closesAt, resolveAt: t.resolveAt };
}

function stateOf(t, outcome, now) {
  if (outcome) return "resolved";
  if (now < t.opensAt) return "upcoming";
  if (now < t.closesAt) return "open";
  if (now < t.resolveAt) return "running";
  return "resolving";
}

async function roundView(ctx, id, w) {
  const r = await loadRound(ctx, id);
  const state = stateOf(r, r.outcome, ctx.now);
  const seals = (await ctx.db.prepare("SELECT wallet, calls FROM seals WHERE round_id = ?").bind(id).all()).results || [];
  const mine = w ? await ctx.db.prepare("SELECT * FROM seals WHERE round_id = ? AND wallet = ?").bind(id, w).first() : null;
  const showCrowd = state !== "open" || mine;
  const crowd = showCrowd ? crowdOf(seals) : { players: seals.length };
  return {
    ...publicTiming(r),
    state,
    cards: state === "upcoming" ? null : r.cards,
    outcome: r.outcome,
    crowd,
    mine: mine ? sealView(mine) : null,
  };
}

function crowdOf(seals) {
  const up = [0, 0, 0];
  for (const s of seals) parseCalls(s.calls).forEach((c, i) => c.dir === "U" && up[i]++);
  return { players: seals.length, upShare: seals.length ? up.map((n) => r4(n / seals.length)) : null };
}

function sealView(s) {
  return {
    roundId: s.round_id,
    calls: parseCalls(s.calls),
    network: s.network,
    signature: s.signature,
    sealedAt: s.sealed_at,
    sponsored: !!s.sponsored,
    scored: s.scored,
    hits: s.hits,
    brier: s.brier,
    points: s.points,
    result: s.result ? JSON.parse(s.result) : null,
  };
}

async function startPractice(ctx, w) {
  const day = utcDay(ctx.now);
  const used = await quota(ctx, w, day);
  if (used.practice >= LIMITS.practicePerDay) throw new HttpError(429, "practice-limit", "Daily practice limit reached");
  const t = practiceTiming(ctx.now);
  const cards = await buildCards(ctx.cg, { seed: t.id, now: ctx.now });
  await insertRound(ctx, t, cards);
  await bumpQuota(ctx, w, day, "practice");
  return roundView(ctx, t.id, w);
}

async function live(ctx, id) {
  const r = await loadRound(ctx, id);
  const prices = await livePrices(ctx.cg, r.cards);
  return {
    id,
    at: ctx.now,
    cards: r.cards.map((c, i) => ({ symbol: c.symbol, line: c.line, price: prices[i], vsLinePct: prices[i] && c.line ? r4(((prices[i] - c.line) / c.line) * 100) : null })),
  };
}

// ---- seals ----

function memoOf(roundId, calls) {
  return `${MEMO_PREFIX}:${roundId}:${formatCalls(calls)}`;
}

function network(n) {
  if (n !== "devnet" && n !== "mainnet") throw new HttpError(400, "bad-network", "network must be devnet or mainnet");
  return n;
}

function wallet(w) {
  if (!parseAddress(w)) throw new HttpError(400, "bad-wallet", "Not a Solana address");
  return w;
}

async function buildSeal(ctx, body) {
  const w = wallet(body.wallet);
  const net = network(body.network);
  const calls = callsOf(body.calls);
  const r = await loadRound(ctx, String(body.roundId || ""));
  if (ctx.now < r.opensAt) throw new HttpError(409, "not-open", "This round has not opened yet");
  if (ctx.now > r.closesAt) throw new HttpError(409, "closed", "This round no longer takes calls");
  const existing = await ctx.db.prepare("SELECT signature FROM seals WHERE round_id = ? AND wallet = ?").bind(r.id, w).first();
  if (existing) throw new HttpError(409, "already-sealed", "You already sealed this round");

  const memo = memoOf(r.id, calls);
  const { blockhash, lastValidBlockHeight } = await latestBlockhash(ctx.rpcUrl[net], ctx.rpcOpts);
  let sponsored = false;
  let feePayer = w;
  let sponsor = null;
  if (net === "devnet") {
    if (!ctx.env.SPONSOR_DEVNET_SECRET) throw new HttpError(503, "no-sponsor", "Devnet sponsor is not configured");
    const day = utcDay(ctx.now);
    const used = await quota(ctx, w, day);
    if (used.sponsored >= LIMITS.sponsoredPerDay) throw new HttpError(429, "sponsor-limit", "Daily sponsored seal limit reached");
    if ((await counter(ctx, `sponsored:${day}`)) >= LIMITS.sponsoredGlobalPerDay) throw new HttpError(429, "sponsor-budget", "Sponsor budget for today is used up");
    sponsor = parseSecret(ctx.env.SPONSOR_DEVNET_SECRET);
    feePayer = sponsor.publicKey;
    sponsored = true;
  }
  const { message, transaction } = buildMemoTransaction({ feePayer, signer: w, memo, blockhash });
  let tx = transaction;
  if (sponsored) {
    const key = await importSigningKey(sponsor.seed);
    tx = putSignature(transaction, 0, await sign(key, message));
    await bumpQuota(ctx, w, utcDay(ctx.now), "sponsored");
    await bumpCounter(ctx, `sponsored:${utcDay(ctx.now)}`);
  }
  return { roundId: r.id, network: net, memo, sponsored, feePayer, transaction: toBase64(tx), blockhash, lastValidBlockHeight, closesAt: r.closesAt };
}

function callsOf(calls) {
  try {
    return typeof calls === "string" ? parseCalls(calls) : normaliseCalls(calls);
  } catch (e) {
    throw new HttpError(400, "bad-calls", e.message);
  }
}

async function confirmSeal(ctx, body) {
  const w = wallet(body.wallet);
  const net = network(body.network);
  const calls = callsOf(body.calls);
  const signature = String(body.signature || "");
  if (!/^[1-9A-HJ-NP-Za-km-z]{64,90}$/.test(signature)) throw new HttpError(400, "bad-signature");
  const r = await loadRound(ctx, String(body.roundId || ""));
  const memo = memoOf(r.id, calls);

  const already = await ctx.db.prepare("SELECT * FROM seals WHERE round_id = ? AND wallet = ?").bind(r.id, w).first();
  if (already) {
    if (already.signature === signature) return { ok: true, seal: sealView(already) };
    throw new HttpError(409, "already-sealed");
  }
  const tx = await getTransaction(ctx.rpcUrl[net], signature, ctx.rpcOpts);
  if (!tx) return { ok: false, pending: true };
  const v = verifySeal(tx, { wallet: w, memo });
  if (!v.ok) throw new HttpError(422, v.reason);
  if (v.blockTimeMs > r.closesAt + SEAL_GRACE_MS) throw new HttpError(409, "late", "The seal landed after the round closed");
  if (v.blockTimeMs < r.opensAt - SEAL_GRACE_MS) throw new HttpError(409, "early");
  const sponsored = tx.transaction.message.accountKeys[0] !== w ? 1 : 0;
  await ctx.db
    .prepare("INSERT OR IGNORE INTO seals (round_id, wallet, kind, day, network, signature, calls, sealed_at, slot, sponsored) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
    .bind(r.id, w, r.kind, r.day, net, signature, formatCalls(calls), v.blockTimeMs, v.slot ?? null, sponsored)
    .run();
  await ctx.db.prepare("INSERT OR IGNORE INTO players (wallet, created_at) VALUES (?, ?)").bind(w, ctx.now).run();
  ctx.waitUntil(refreshSeeker(ctx, w).catch(() => {}));
  const row = await ctx.db.prepare("SELECT * FROM seals WHERE round_id = ? AND wallet = ?").bind(r.id, w).first();
  return { ok: true, seal: sealView(row) };
}

// ---- scoring (cron) ----

export async function tick(ctx) {
  const day = utcDay(ctx.now);
  await ensureDaily(ctx, day).catch((e) => console.error("daily", e?.message || e));
  const due = (
    await ctx.db
      .prepare("SELECT id FROM rounds WHERE resolved_at IS NULL AND resolve_at <= ? ORDER BY resolve_at LIMIT 10")
      .bind(ctx.now - 75e3)
      .all()
  ).results || [];
  for (const { id } of due) await resolveRound(ctx, id).catch((e) => console.error("resolve", id, e?.message || e));
  await ctx.db.prepare("DELETE FROM rounds WHERE kind = 'practice' AND resolved_at IS NULL AND resolve_at < ? AND id NOT IN (SELECT round_id FROM seals)").bind(ctx.now - 75e3).run();
}

export async function resolveRound(ctx, id) {
  const r = await loadRound(ctx, id);
  if (r.outcome) return r.outcome;
  const giveUp = ctx.now > r.resolveAt + GIVE_UP_MS;
  const outcome = [];
  for (const card of r.cards) {
    try {
      const c = await closeAt(ctx.cg, card, r.resolveAt);
      outcome.push(c ? { dir: outcomeOf(card.line, c.close), close: c.close, closeAt: c.closeAt } : { dir: "F", close: null, closeAt: null });
    } catch (e) {
      if (!giveUp) throw e;
      outcome.push({ dir: "F", close: null, closeAt: null, error: true });
    }
  }
  await ctx.db.prepare("UPDATE rounds SET outcome = ?, resolved_at = ? WHERE id = ?").bind(JSON.stringify(outcome), ctx.now, id).run();
  const seals = (await ctx.db.prepare("SELECT wallet, calls FROM seals WHERE round_id = ?").bind(id).all()).results || [];
  for (const s of seals) {
    const sc = scoreSeal(parseCalls(s.calls), outcome.map((o) => o.dir));
    await ctx.db
      .prepare("UPDATE seals SET scored = ?, hits = ?, brier = ?, points = ?, result = ? WHERE round_id = ? AND wallet = ?")
      .bind(sc.scored, sc.hits, sc.brier, sc.points, JSON.stringify(sc.cards), id, s.wallet)
      .run();
  }
  return outcome;
}

// ---- players ----

const RECORD_DAYS = 30;

async function me(ctx, w) {
  const rows = (
    await ctx.db
      // The record covers the last RECORD_DAYS days: recent calls say more about a player than old ones.
      .prepare("SELECT s.*, r.cards AS r_cards, r.outcome AS r_outcome, r.resolve_at AS r_resolve_at FROM seals s JOIN rounds r ON r.id = s.round_id WHERE s.wallet = ? AND s.sealed_at >= ? ORDER BY s.sealed_at DESC LIMIT 400")
      .bind(w, ctx.now - RECORD_DAYS * 86400e3)
      .all()
  ).results || [];
  const slots = ["major", "longtail", "stock"];
  const perCall = [];
  const bySlot = Object.fromEntries(slots.map((s) => [s, { n: 0, hits: 0, brierSum: 0 }]));
  for (const row of rows) {
    if (!row.result) continue;
    const calls = parseCalls(row.calls);
    JSON.parse(row.result).forEach((res, i) => {
      if (res.void) return;
      perCall.push({ conf: calls[i].conf, hit: res.hit, brier: res.brier });
      const b = bySlot[slots[i]];
      b.n++;
      b.hits += res.hit ? 1 : 0;
      b.brierSum += res.brier;
    });
  }
  const meanBrier = perCall.length ? perCall.reduce((s, c) => s + c.brier, 0) / perCall.length : null;
  const dailyDays = rows.filter((r) => r.kind === "daily").map((r) => r.day);
  const player = await refreshSeeker(ctx, w).catch(() => null);
  return {
    wallet: w,
    days: RECORD_DAYS,
    rounds: { total: rows.length, daily: dailyDays.length, practice: rows.length - dailyDays.length, pending: rows.filter((r) => !r.result).length },
    calls: perCall.length,
    hits: perCall.filter((c) => c.hit).length,
    hitRate: perCall.length ? r4(perCall.filter((c) => c.hit).length / perCall.length) : null,
    brier: meanBrier == null ? null : r4(meanBrier),
    skill: skill(meanBrier),
    points: rows.reduce((s, r) => s + (r.points || 0), 0),
    streak: streak(dailyDays, utcDay(ctx.now)),
    bySlot: Object.fromEntries(
      Object.entries(bySlot).map(([k, b]) => [k, { n: b.n, hitRate: b.n ? r4(b.hits / b.n) : null, skill: b.n ? skill(b.brierSum / b.n) : null }]),
    ),
    calibration: calibration(perCall),
    seeker: player?.sgt_mint ? { mint: player.sgt_mint } : null,
    recent: rows.slice(0, 20).map((row) => ({
      ...sealView(row),
      kind: row.kind,
      day: row.day,
      symbols: JSON.parse(row.r_cards).map((c) => c.symbol),
      outcome: row.r_outcome ? JSON.parse(row.r_outcome).map((o) => o.dir) : null,
      resolveAt: row.r_resolve_at,
    })),
  };
}

async function refreshSeeker(ctx, w) {
  const row = await ctx.db.prepare("SELECT * FROM players WHERE wallet = ?").bind(w).first();
  if (row && row.sgt_checked_at && ctx.now - row.sgt_checked_at < 6 * 3600e3) return row;
  const mints = await seekerGenesisMints(ctx.rpcUrl.mainnet, w, ctx.rpcOpts);
  const mint = mints[0] || null;
  await ctx.db
    .prepare("INSERT INTO players (wallet, sgt_mint, sgt_checked_at, created_at) VALUES (?, ?, ?, ?) ON CONFLICT(wallet) DO UPDATE SET sgt_mint = excluded.sgt_mint, sgt_checked_at = excluded.sgt_checked_at")
    .bind(w, mint, ctx.now, ctx.now)
    .run();
  return { wallet: w, sgt_mint: mint, sgt_checked_at: ctx.now };
}

async function league(ctx, period) {
  const day = utcDay(ctx.now);
  let from = "0000-00-00";
  let to = day;
  if (period === "day") {
    const last = await ctx.db.prepare("SELECT day FROM rounds WHERE kind = 'daily' AND resolved_at IS NOT NULL ORDER BY day DESC LIMIT 1").first();
    from = to = last?.day || day;
  } else if (period === "week") {
    const d = new Date(`${day}T00:00:00Z`);
    const monday = new Date(d.getTime() - ((d.getUTCDay() + 6) % 7) * 86400e3);
    from = monday.toISOString().slice(0, 10);
  } else if (period !== "all") throw new HttpError(400, "bad-period");
  const rows = (
    await ctx.db
      .prepare(
        "SELECT s.wallet, SUM(s.points) AS points, COUNT(*) AS rounds, SUM(s.hits) AS hits, SUM(s.scored) AS scored, AVG(s.brier) AS brier, p.sgt_mint FROM seals s LEFT JOIN players p ON p.wallet = s.wallet WHERE s.kind = 'daily' AND s.scored IS NOT NULL AND s.day >= ? AND s.day <= ? GROUP BY s.wallet ORDER BY points DESC, brier ASC LIMIT 100",
      )
      .bind(from, to)
      .all()
  ).results || [];
  const seenSgt = new Set();
  return {
    period,
    from,
    to,
    rows: rows.map((row, i) => {
      const seeker = !!row.sgt_mint && !seenSgt.has(row.sgt_mint);
      if (row.sgt_mint) seenSgt.add(row.sgt_mint);
      return { rank: i + 1, wallet: row.wallet, points: row.points, rounds: row.rounds, hitRate: row.scored ? r4(row.hits / row.scored) : null, skill: skill(row.brier), seeker };
    }),
  };
}

async function pnl(ctx, w) {
  if (!ctx.cg.isPro) throw new HttpError(501, "needs-analyst", "Wallet PnL needs a Coingecko Analyst plan");
  const res = await ctx.cg.walletPnl(w);
  const a = res?.data?.attributes || {};
  const num = (x) => (x == null || x === "" ? null : Number(x));
  const tokens = (a.token_stats || []).map((t) => ({
    symbol: t.symbol || null,
    name: t.name || null,
    address: t.address,
    realizedUsd: num(t.realized_pnl_usd),
    unrealizedUsd: num(t.unrealized_pnl_usd),
    buys: t.total_buy_count ?? null,
    sells: t.total_sell_count ?? null,
  }));
  return {
    wallet: w,
    realizedUsd: num(a.total_realized_pnl_usd),
    unrealizedUsd: num(a.total_unrealized_pnl_usd),
    tokens: a.total_tokens ?? tokens.length,
    top: tokens.slice(0, 5),
    at: ctx.now,
  };
}

async function health(ctx, checkRpc = false) {
  let sponsor = null;
  if (ctx.env.SPONSOR_DEVNET_SECRET) {
    try {
      sponsor = parseSecret(ctx.env.SPONSOR_DEVNET_SECRET).publicKey;
    } catch {
      sponsor = "invalid";
    }
  }
  const out = { ok: true, version: VERSION, now: ctx.now, coingeckoPlan: ctx.cg.plan, sponsorDevnet: sponsor };
  if (checkRpc) {
    // Which endpoints answer from where this Worker runs (the first that works is the one in use).
    out.rpc = {};
    for (const net of ["devnet", "mainnet"]) {
      out.rpc[net] = [];
      for (const u of String(ctx.rpcUrl[net]).split(",").map((s) => s.trim()).filter(Boolean)) {
        const host = new URL(u).host;
        try {
          await rpc(u, "getLatestBlockhash", [{ commitment: "confirmed" }], ctx.rpcOpts);
          out.rpc[net].push({ host, ok: true });
        } catch (e) {
          out.rpc[net].push({ host, ok: false, error: String(e?.message || e).slice(0, 80) });
        }
      }
    }
  }
  return out;
}

// ---- quota and counters ----

async function quota(ctx, w, day) {
  return (await ctx.db.prepare("SELECT practice, sponsored FROM quota WHERE wallet = ? AND day = ?").bind(w, day).first()) || { practice: 0, sponsored: 0 };
}

async function bumpQuota(ctx, w, day, field) {
  const col = field === "practice" ? "practice" : "sponsored";
  await ctx.db
    .prepare(`INSERT INTO quota (wallet, day, ${col}) VALUES (?, ?, 1) ON CONFLICT(wallet, day) DO UPDATE SET ${col} = ${col} + 1`)
    .bind(w, day)
    .run();
}

async function counter(ctx, key) {
  return (await ctx.db.prepare("SELECT value FROM counters WHERE key = ?").bind(key).first())?.value || 0;
}

async function bumpCounter(ctx, key) {
  await ctx.db.prepare("INSERT INTO counters (key, value) VALUES (?, 1) ON CONFLICT(key) DO UPDATE SET value = value + 1").bind(key).run();
}

// ---- small responses ----

function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });
}

function text(body) {
  return new Response(body, { headers: { "content-type": "text/plain; charset=utf-8" } });
}

function png(base64) {
  const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
  return new Response(bytes, { headers: { "content-type": "image/png", "cache-control": "public, max-age=86400" } });
}

function html(body) {
  return new Response(body, { headers: { "content-type": "text/html; charset=utf-8" } });
}

function assetLinks(env) {
  const fingerprints = String(env.ANDROID_CERT_SHA256 || "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  return [
    {
      // get_login_creds is the relation wallets check to verify the app behind a Mobile Wallet Adapter identity URI.
      relation: ["delegate_permission/common.handle_all_urls", "delegate_permission/common.get_login_creds"],
      target: { namespace: "android_app", package_name: env.ANDROID_PACKAGE || "app.hunch", sha256_cert_fingerprints: fingerprints },
    },
  ];
}

const PRIVACY = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Hunch privacy</title>
<style>body{font:16px/1.5 system-ui,sans-serif;max-width:40rem;margin:2rem auto;padding:0 1rem;color:#111}</style>
<h1>Hunch privacy</h1>
<p>Hunch stores your public wallet address, your calls and their scores, and whether the address held a Seeker Genesis Token when checked. Calls are also written on the Solana blockchain in the seal transaction you sign, which is public by design.</p>
<p>Hunch has no accounts, no email, no analytics and no ads. It never holds your keys or your funds: your wallet signs every transaction.</p>
<p>Market data comes from the Coingecko API through the Hunch server; Coingecko does not receive your wallet address except when you open the wallet PnL view, which asks Coingecko for that address's public onchain PnL.</p>`;
