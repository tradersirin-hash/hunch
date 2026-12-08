// Coingecko API client for the proxy. The key lives only here (a Worker secret); the app never sees it.
//   pro   COINGECKO_API_KEY + COINGECKO_PLAN=pro   -> pro-api.coingecko.com, x-cg-pro-api-key (Analyst and paid plans)
//   demo  COINGECKO_API_KEY + COINGECKO_PLAN=demo  -> api.coingecko.com, x-cg-demo-api-key (free Demo key)
// Responses are cached (Workers cache or memory) so many phones asking at once cost one call.

const PLANS = {
  pro: { base: "https://pro-api.coingecko.com/api/v3", header: "x-cg-pro-api-key" },
  demo: { base: "https://api.coingecko.com/api/v3", header: "x-cg-demo-api-key" },
};

export class CoingeckoError extends Error {
  constructor(status, path, detail) {
    super(`Coingecko ${status} for ${path}${detail ? `: ${detail}` : ""}`);
    this.status = status;
    this.path = path;
  }
}

export class Coingecko {
  constructor({ key, plan = "pro", cache, fetchImpl = (...a) => fetch(...a) }) {
    this.plan = PLANS[plan] ? plan : "pro";
    this.key = key;
    this.cache = cache;
    this.fetchImpl = fetchImpl;
    this.calls = 0;
  }

  get isPro() {
    return this.plan === "pro";
  }

  async get(path, params = {}, { ttl = 60 } = {}) {
    const qs = new URLSearchParams(
      Object.entries(params)
        .filter(([, v]) => v !== undefined && v !== null && v !== "")
        .map(([k, v]) => [k, String(v)]),
    ).toString();
    const cacheKey = `cg/${this.plan}${path}${qs ? `?${qs}` : ""}`;
    if (ttl > 0 && this.cache) {
      const hit = await this.cache.get(cacheKey);
      if (hit) return hit;
    }
    if (!this.key) throw new CoingeckoError(0, path, "COINGECKO_API_KEY is not set");
    const { base, header } = PLANS[this.plan];
    const res = await this.fetchImpl(`${base}${path}${qs ? `?${qs}` : ""}`, {
      headers: { accept: "application/json", [header]: this.key },
    });
    this.calls++;
    if (!res.ok) {
      let detail = "";
      try {
        detail = (await res.text()).slice(0, 160);
      } catch {}
      throw new CoingeckoError(res.status, path, detail);
    }
    const data = await res.json();
    if (ttl > 0 && this.cache) await this.cache.put(cacheKey, data, ttl);
    return data;
  }

  // ---- onchain (GeckoTerminal) ----

  /** Pool attributes for up to 30 pools on Solana. */
  pools(addresses, { ttl = 30 } = {}) {
    return this.get(`/onchain/networks/solana/pools/multi/${addresses.join(",")}`, { include: "base_token" }, { ttl });
  }

  /** Minute or hour candles of one pool, newest first: [[ts, o, h, l, c, v], ...]. */
  async ohlcv(pool, { timeframe = "minute", aggregate = 1, limit = 60, before, token, ttl = 30 } = {}) {
    const res = await this.get(
      `/onchain/networks/solana/pools/${pool}/ohlcv/${timeframe}`,
      { aggregate, limit, before_timestamp: before, currency: "usd", token },
      { ttl },
    );
    return res?.data?.attributes?.ohlcv_list || [];
  }

  /** Most liquid pools of a token on Solana. */
  tokenPools(mint, { ttl = 6 * 3600 } = {}) {
    return this.get(`/onchain/networks/solana/tokens/${mint}/pools`, { page: 1, include: "base_token,quote_token,dex" }, { ttl });
  }

  /** Token info: name, image, GT score, holders and their concentration, mint and freeze authority. */
  tokenInfo(mint, { ttl = 3600 } = {}) {
    return this.get(`/onchain/networks/solana/tokens/${mint}/info`, {}, { ttl });
  }

  /** Solana trending pools (works on every plan). */
  trendingPools({ duration = "1h", ttl = 300 } = {}) {
    return this.get(`/onchain/networks/solana/trending_pools`, { include: "base_token,quote_token,dex", duration, page: 1 }, { ttl });
  }

  /** Pool megafilter (Analyst and above). */
  megafilter(params, { ttl = 300 } = {}) {
    return this.get(`/onchain/pools/megafilter`, { networks: "solana", include: "base_token,quote_token,dex", ...params }, { ttl });
  }

  /** Realised and unrealised PnL of a wallet on Solana (Analyst and above). */
  walletPnl(wallet, { ttl = 600 } = {}) {
    return this.get(`/onchain/wallets/${wallet}/pnl`, { networks: "solana", sort: "realized_pnl_usd_desc", per_page: 20 }, { ttl });
  }

  // ---- coins ----

  /** Community sentiment (share of votes "up") and links for a Coingecko coin id. */
  coin(id, { ttl = 1800 } = {}) {
    return this.get(
      `/coins/${id}`,
      { localization: false, tickers: false, market_data: false, community_data: false, developer_data: false, sparkline: false },
      { ttl },
    );
  }
}

/** Memory cache with expiry, for local runs and tests. */
export class MemoryCache {
  constructor() {
    this.map = new Map();
  }
  async get(key) {
    const hit = this.map.get(key);
    if (!hit) return null;
    if (hit.expires < Date.now()) {
      this.map.delete(key);
      return null;
    }
    return hit.value;
  }
  async put(key, value, ttl) {
    this.map.set(key, { value, expires: Date.now() + ttl * 1000 });
  }
}

/** Workers Cache API adapter (per data centre). */
export class WorkersCache {
  constructor(cache) {
    this.cache = cache;
  }
  url(key) {
    return `https://cache.hunch.internal/${encodeURIComponent(key)}`;
  }
  async get(key) {
    const res = await this.cache.match(this.url(key));
    return res ? res.json() : null;
  }
  async put(key, value, ttl) {
    await this.cache.put(
      this.url(key),
      new Response(JSON.stringify(value), { headers: { "content-type": "application/json", "cache-control": `max-age=${ttl}` } }),
    );
  }
}
