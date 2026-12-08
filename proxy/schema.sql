-- Hunch proxy storage (Cloudflare D1 / SQLite).

CREATE TABLE IF NOT EXISTS rounds (
  id TEXT PRIMARY KEY,
  kind TEXT NOT NULL,              -- daily | practice
  day TEXT NOT NULL,               -- UTC date of the open
  opens_at INTEGER NOT NULL,
  closes_at INTEGER NOT NULL,      -- last moment a seal may land on chain
  resolve_at INTEGER NOT NULL,
  cards TEXT NOT NULL,             -- JSON, three cards
  outcome TEXT,                    -- JSON, one entry per card, set when resolved
  resolved_at INTEGER,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS rounds_pending ON rounds (resolved_at, resolve_at);

CREATE TABLE IF NOT EXISTS seals (
  round_id TEXT NOT NULL,
  wallet TEXT NOT NULL,
  kind TEXT NOT NULL,
  day TEXT NOT NULL,
  network TEXT NOT NULL,           -- devnet | mainnet
  signature TEXT NOT NULL,
  calls TEXT NOT NULL,             -- "U70,D60,U55", exactly as in the memo
  sealed_at INTEGER NOT NULL,      -- block time of the seal transaction (ms)
  slot INTEGER,
  sponsored INTEGER NOT NULL DEFAULT 0,
  scored INTEGER,
  hits INTEGER,
  brier REAL,
  points INTEGER,
  result TEXT,                     -- JSON, per-card result
  PRIMARY KEY (round_id, wallet)
);
CREATE UNIQUE INDEX IF NOT EXISTS seals_signature ON seals (signature);
CREATE INDEX IF NOT EXISTS seals_wallet ON seals (wallet, day);
CREATE INDEX IF NOT EXISTS seals_kind_day ON seals (kind, day);

CREATE TABLE IF NOT EXISTS players (
  wallet TEXT PRIMARY KEY,
  sgt_mint TEXT,                   -- a Seeker Genesis Token the wallet held when last checked
  sgt_checked_at INTEGER,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS players_sgt ON players (sgt_mint);

CREATE TABLE IF NOT EXISTS quota (
  wallet TEXT NOT NULL,
  day TEXT NOT NULL,
  practice INTEGER NOT NULL DEFAULT 0,  -- practice rounds started
  sponsored INTEGER NOT NULL DEFAULT 0, -- sponsored seal transactions built
  PRIMARY KEY (wallet, day)
);

CREATE TABLE IF NOT EXISTS counters (
  key TEXT PRIMARY KEY,
  value INTEGER NOT NULL
);
