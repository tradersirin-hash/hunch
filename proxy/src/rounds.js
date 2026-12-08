// Rounds and their three cards, all built from Coingecko data.
//   major     a Solana blue chip (SOL, JUP, BONK...), its most liquid pool, community sentiment
//   longtail  a trending Solana pool that passes liquidity, age and activity filters (megafilter on Analyst,
//             trending pools otherwise), with the token's holder concentration and authorities from token info
//   stock     a tokenized stock on Solana (Weekend Gap's shortlist), with the NYSE session right now
// The line of each card is the latest close of the card's pool; the outcome is the close of the minute candle
// that contains the resolve time, from the same pool. Same source, same pool, so the two are comparable.

import { session } from "./calendar.js";
import { STOCKS, WEEKEND_SEASON } from "./stocks.js";

export const DAILY_WINDOW_MS = 3 * 60e3; // the daily round takes seals for 3 minutes after it opens
export const DAILY_HORIZON_MIN = 60;
export const PRACTICE_WINDOW_MS = 3 * 60e3;
export const PRACTICE_HORIZON_MIN = 10;
export const DAILY_FROM_MIN = 12 * 60; // the daily moment falls between 12:00 and 20:00 UTC
export const DAILY_SPAN_MIN = 8 * 60;

export const MAJORS = [
  { symbol: "SOL", name: "Solana", mint: "So11111111111111111111111111111111111111112", coinId: "solana" },
  { symbol: "JUP", name: "Jupiter", mint: "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", coinId: "jupiter-exchange-solana" },
  { symbol: "BONK", name: "Bonk", mint: "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", coinId: "bonk" },
  { symbol: "JTO", name: "Jito", mint: "jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL", coinId: "jito-governance-token" },
  { symbol: "PYTH", name: "Pyth Network", mint: "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3", coinId: "pyth-network" },
  { symbol: "RAY", name: "Raydium", mint: "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R", coinId: "raydium" },
  { symbol: "WIF", name: "dogwifhat", mint: "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm", coinId: "dogwifcoin" },
  { symbol: "cbBTC", name: "Coinbase Wrapped BTC", mint: "cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", coinId: "coinbase-wrapped-btc" },
  // SKR is the Seeker ecosystem token; it rotates in like the other majors.
  { symbol: "SKR", name: "Seeker", mint: "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3", coinId: "seeker" },
];

const SOL = "So11111111111111111111111111111111111111112";
const USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v";
const USDT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB";
const QUOTES = new Set([SOL, USDC, USDT]);
const EXCLUDED_BASES = new Set([SOL, USDC, USDT, ...MAJORS.map((m) => m.mint), ...STOCKS.map((s) => s.mint)]);

/** 32-bit FNV-1a, used to pick the daily minute and the cards deterministically from a seed string. */
export function hash32(str) {
  let h = 0x811c9dc5;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h >>> 0;
}

export function utcDay(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

/** When the daily round of a UTC date opens (ms). The same minute for every player. */
export function dailyOpenAt(day, salt = "") {
  const minute = DAILY_FROM_MIN + (hash32(`${day}|${salt}`) % DAILY_SPAN_MIN);
  return Date.parse(`${day}T00:00:00Z`) + minute * 60e3;
}

export function dailyId(day) {
  return `d-${day}`;
}

export function dailyTiming(day, salt) {
  const opensAt = dailyOpenAt(day, salt);
  return { id: dailyId(day), kind: "daily", day, opensAt, closesAt: opensAt + DAILY_WINDOW_MS, resolveAt: opensAt + DAILY_HORIZON_MIN * 60e3 };
}

export function practiceTiming(now, rand = Math.random) {
  const suffix = Math.floor(rand() * 36 ** 4).toString(36).padStart(4, "0");
  return {
    id: `p-${now.toString(36)}-${suffix}`,
    kind: "practice",
    day: utcDay(now),
    opensAt: now,
    closesAt: now + PRACTICE_WINDOW_MS,
    resolveAt: now + PRACTICE_HORIZON_MIN * 60e3,
  };
}

/** Builds the three cards of a round. `seed` makes the picks deterministic for a daily round. */
export async function buildCards(cg, { seed, now }) {
  const h = hash32(seed);
  const [major, longtail, stock] = await Promise.all([
    majorCard(cg, h, now),
    longtailCard(cg, h, now).catch((e) => fallbackLongtail(cg, h, now, e)),
    stockCard(cg, h, now),
  ]);
  return [major, longtail, stock];
}

// ---- major ----

// A line must be recent: a pool that has not traded for half an hour makes a stale, likely void card.
export const FRESH_MS = 30 * 60e3;

/** Tries `items` from `start` until a card with a fresh line comes back; else the freshest card built. */
async function firstFresh(items, start, tries, build, now) {
  let best = null;
  let lastErr = null;
  for (let i = 0; i < Math.min(tries, items.length); i++) {
    try {
      const card = await build(items[(start + i) % items.length]);
      if (now - card.lineAt <= FRESH_MS) return card;
      if (!best || card.lineAt > best.lineAt) best = card;
    } catch (e) {
      lastErr = e;
    }
  }
  if (best) return best;
  throw lastErr || new Error("No card");
}

function majorCard(cg, h, now) {
  return firstFresh(MAJORS, h % MAJORS.length, 4, (pick) => majorFor(cg, pick, now), now);
}

async function majorFor(cg, pick, now) {
  const pool = await bestPool(cg, pick.mint);
  const candles = await cg.ohlcv(pool.address, { aggregate: 5, limit: 36, token: pick.mint, ttl: 45 });
  let sentimentUp = null;
  try {
    const coin = await cg.coin(pick.coinId);
    sentimentUp = num(coin?.sentiment_votes_up_percentage);
  } catch {}
  return {
    slot: "major",
    symbol: pick.symbol,
    name: pick.name,
    image: pool.image,
    mint: pick.mint,
    pool: pool.address,
    poolName: pool.name,
    dex: pool.dex,
    ...lineFrom(candles, now),
    facts: { liquidityUsd: pool.reserveUsd, volume24hUsd: pool.volume24hUsd, change24hPct: pool.change24hPct },
    sentimentUp,
  };
}

/** The busiest pool (24h volume) of a token against SOL, USDC or USDT with real liquidity: it has the freshest candles. */
export async function bestPool(cg, mint) {
  const res = await cg.tokenPools(mint);
  const included = indexIncluded(res);
  const pools = (res?.data || [])
    .map((p) => poolView(p, included, mint))
    .filter((p) => p && QUOTES.has(p.otherMint) && p.reserveUsd > 50_000)
    .sort((a, b) => (b.volume24hUsd ?? 0) - (a.volume24hUsd ?? 0) || b.reserveUsd - a.reserveUsd);
  if (!pools.length) throw new Error(`No liquid pool for ${mint}`);
  return pools[0];
}

// ---- long tail ----

async function longtailCard(cg, h, now) {
  let res = null;
  if (cg.isPro) {
    res = await cg.megafilter({
      sort: "h1_trending",
      reserve_in_usd_min: 150_000,
      h24_volume_usd_min: 300_000,
      pool_created_hour_min: 72,
      tx_count_min: 2000,
      tx_count_duration: "24h",
      checks: "on_coingecko",
    });
  } else {
    res = await cg.trendingPools();
  }
  const card = await pickLongtail(cg, res, h, now);
  if (!card) throw new Error("No long-tail pool passed the filters");
  card.source = cg.isPro ? "megafilter" : "trending";
  return card;
}

async function fallbackLongtail(cg, h, now, err) {
  const res = await cg.trendingPools();
  const card = await pickLongtail(cg, res, h, now);
  if (!card) throw err;
  card.source = "trending";
  return card;
}

async function pickLongtail(cg, res, h, now) {
  const included = indexIncluded(res);
  const minAgeMs = 72 * 3600e3;
  const candidates = (res?.data || [])
    .map((p) => {
      const base = mintOf(p.relationships?.base_token);
      const quote = mintOf(p.relationships?.quote_token);
      return { p, base, quote };
    })
    .filter(({ base, quote }) => base && quote && QUOTES.has(quote) && !EXCLUDED_BASES.has(base))
    .map(({ p, base }) => poolView(p, included, base))
    .filter((v) => v && v.reserveUsd >= 150_000 && v.createdAt && now - v.createdAt >= minAgeMs)
    .slice(0, 8);
  if (!candidates.length) return null;
  return firstFresh(candidates, h % candidates.length, candidates.length, (pool) => longtailFor(cg, pool, now), now);
}

async function longtailFor(cg, pool, now) {
  const [candles, info] = await Promise.all([
    cg.ohlcv(pool.address, { aggregate: 5, limit: 36, token: pool.mint, ttl: 45 }),
    cg.tokenInfo(pool.mint).catch(() => null),
  ]);
  const a = info?.data?.attributes || {};
  return {
    slot: "longtail",
    symbol: pool.symbol,
    name: pool.tokenName,
    image: a.image_url && a.image_url !== "missing.png" ? a.image_url : pool.image,
    mint: pool.mint,
    pool: pool.address,
    poolName: pool.name,
    dex: pool.dex,
    ...lineFrom(candles, now),
    facts: {
      liquidityUsd: pool.reserveUsd,
      volume24hUsd: pool.volume24hUsd,
      change1hPct: pool.change1hPct,
      change24hPct: pool.change24hPct,
      poolAgeDays: Math.floor((now - pool.createdAt) / 86400e3),
      buys24h: pool.buys24h,
      sells24h: pool.sells24h,
      holders: num(a.holders?.count),
      top10Pct: num(a.holders?.distribution_percentage?.top_10),
      gtScore: num(a.gt_score),
      mintAuthority: a.mint_authority ?? null,
      freezeAuthority: a.freeze_authority ?? null,
      honeypot: a.is_honeypot ?? null,
    },
  };
}

// ---- tokenized stock ----

function stockCard(cg, h, now) {
  const shortlist = STOCKS.slice(0, 12);
  return firstFresh(shortlist, (h >>> 8) % shortlist.length, 6, (s) => stockFor(cg, s, now), now);
}

async function stockFor(cg, s, now) {
  const [candles, pools] = await Promise.all([
    cg.ohlcv(s.pool, { aggregate: 5, limit: 36, token: s.mint, ttl: 45 }),
    cg.pools([s.pool]).catch(() => null),
  ]);
  const included = indexIncluded(pools);
  const view = pools?.data?.[0] ? poolView(pools.data[0], included, s.mint) : null;
  return {
    slot: "stock",
    symbol: s.symbol,
    name: s.name,
    image: s.image,
    mint: s.mint,
    pool: s.pool,
    poolName: view?.name || `${s.tokenSymbol} / USDC`,
    dex: s.dex || view?.dex,
    issuer: s.issuer,
    tokenSymbol: s.tokenSymbol,
    ...lineFrom(candles, now),
    facts: {
      liquidityUsd: view?.reserveUsd ?? null,
      volume24hUsd: view?.volume24hUsd ?? null,
      change24hPct: view?.change24hPct ?? null,
      session: session(now),
    },
    weekend: s.weekend ? { ...s.weekend, season: WEEKEND_SEASON } : null,
  };
}

// ---- outcome ----

/** Close of the minute candle that contains `at` (ms) for a card, or null when the pool had no trade after the line. */
export async function closeAt(cg, card, at) {
  const candles = await cg.ohlcv(card.pool, { aggregate: 1, limit: 10, before: Math.floor(at / 1000), token: card.mint, ttl: 0 });
  const candle = candles.find((c) => c[0] * 1000 <= at);
  if (!candle) return null;
  if (candle[0] * 1000 < card.lineAt) return null; // no trade since the line
  return { close: Number(candle[4]), closeAt: candle[0] * 1000 };
}

// ---- helpers ----

function lineFrom(candles, now) {
  if (!candles.length) throw new Error("No candles");
  const newest = candles[0];
  const spark = candles
    .slice(0, 36)
    .reverse()
    .map((c) => Number(c[4]));
  return { line: Number(newest[4]), lineAt: Math.min(newest[0] * 1000, now), spark };
}

function indexIncluded(res) {
  const map = new Map();
  for (const item of res?.included || []) map.set(item.id, item);
  return map;
}

function mintOf(rel) {
  const id = rel?.data?.id || "";
  return id.startsWith("solana_") ? id.slice(7) : null;
}

function poolView(p, included, mint) {
  const a = p?.attributes;
  if (!a) return null;
  const base = mintOf(p.relationships?.base_token);
  const quote = mintOf(p.relationships?.quote_token);
  const side = base === mint ? "base" : quote === mint ? "quote" : null;
  if (!side) return null;
  const tokenRel = side === "base" ? p.relationships?.base_token : p.relationships?.quote_token;
  const token = included.get(tokenRel?.data?.id)?.attributes || {};
  const dex = included.get(p.relationships?.dex?.data?.id)?.attributes?.name || p.relationships?.dex?.data?.id || null;
  return {
    address: a.address,
    name: a.name,
    dex,
    mint,
    side,
    otherMint: side === "base" ? quote : base,
    symbol: token.symbol || null,
    tokenName: token.name || null,
    image: token.image_url && token.image_url !== "missing.png" ? token.image_url : null,
    priceUsd: num(side === "base" ? a.base_token_price_usd : a.quote_token_price_usd),
    reserveUsd: num(a.reserve_in_usd) ?? 0,
    volume24hUsd: num(a.volume_usd?.h24),
    change1hPct: side === "base" ? num(a.price_change_percentage?.h1) : null,
    change24hPct: side === "base" ? num(a.price_change_percentage?.h24) : null,
    buys24h: num(a.transactions?.h24?.buys),
    sells24h: num(a.transactions?.h24?.sells),
    createdAt: a.pool_created_at ? Date.parse(a.pool_created_at) : null,
  };
}

/** Live USD price of each card's token from its pool (for the widget and the round screen). */
export async function livePrices(cg, cards) {
  const res = await cg.pools(cards.map((c) => c.pool), { ttl: 30 });
  const included = indexIncluded(res);
  const byAddress = new Map((res?.data || []).map((p) => [p.attributes?.address, p]));
  return cards.map((c) => {
    const view = byAddress.has(c.pool) ? poolView(byAddress.get(c.pool), included, c.mint) : null;
    return view?.priceUsd ?? null;
  });
}

function num(x) {
  const n = Number(x);
  return x === null || x === undefined || x === "" || !Number.isFinite(n) ? null : n;
}
