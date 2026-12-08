// Scoring. Each call is a direction (U up, D down) and a confidence from 50 to 95 percent.
// It is scored with the Brier score, a proper scoring rule: the best long-run strategy is to state your real
// confidence. A coin flip (50 percent) scores 0.25 whatever happens; points rescale that so 50 percent is 0,
// a confident hit approaches +100 and a confident miss costs up to -261.

export const CONF_MIN = 50;
export const CONF_MAX = 95;
export const CONF_STEP = 5;
export const CARDS_PER_ROUND = 3;

/** "U70,D60,U55" -> [{ dir: "U", conf: 70 }, ...]; throws on anything else. */
export function parseCalls(text) {
  const parts = String(text).split(",");
  if (parts.length !== CARDS_PER_ROUND) throw new Error(`Expected ${CARDS_PER_ROUND} calls`);
  return parts.map((p) => {
    const m = /^([UD])(\d{2})$/.exec(p);
    if (!m) throw new Error(`Bad call "${p}"`);
    const conf = Number(m[2]);
    if (conf < CONF_MIN || conf > CONF_MAX || conf % CONF_STEP !== 0) throw new Error(`Bad confidence ${conf}`);
    return { dir: m[1], conf };
  });
}

export function formatCalls(calls) {
  return calls.map((c) => `${c.dir}${c.conf}`).join(",");
}

/** Normalises calls sent as JSON ([{dir, conf}]) through the same validation as the memo text. */
export function normaliseCalls(calls) {
  if (!Array.isArray(calls)) throw new Error("calls must be an array");
  return parseCalls(calls.map((c) => `${c?.dir}${String(c?.conf ?? "").padStart(2, "0")}`).join(","));
}

/** Direction between the line and the close: "U", "D", or "F" (flat: no move, the card is void). */
export function outcomeOf(line, close) {
  if (!Number.isFinite(line) || !Number.isFinite(close)) return "F";
  if (close > line) return "U";
  if (close < line) return "D";
  return "F";
}

export function probUp({ dir, conf }) {
  return dir === "U" ? conf / 100 : 1 - conf / 100;
}

export function brier(call, outcome) {
  const y = outcome === "U" ? 1 : 0;
  return (probUp(call) - y) ** 2;
}

export function points(b) {
  return Math.round(100 * (1 - 4 * b));
}

/** Scores one sealed round. Void cards (flat or missing data) are left out of every total. */
export function scoreSeal(calls, outcomes) {
  const cards = calls.map((call, i) => {
    const outcome = outcomes[i];
    if (outcome !== "U" && outcome !== "D") return { void: true };
    const b = brier(call, outcome);
    return { hit: call.dir === outcome, brier: round(b), points: points(b) };
  });
  const scored = cards.filter((c) => !c.void);
  return {
    cards,
    scored: scored.length,
    hits: scored.filter((c) => c.hit).length,
    brier: scored.length ? round(scored.reduce((s, c) => s + c.brier, 0) / scored.length) : null,
    points: scored.reduce((s, c) => s + c.points, 0),
  };
}

/** Skill against a coin flip: 1 is perfect, 0 is no better than always saying 50 percent, negative is worse. */
export function skill(meanBrier) {
  return meanBrier == null ? null : round(1 - meanBrier / 0.25);
}

/**
 * Calibration table from individual calls [{ conf, hit }]: for each confidence band, how often the call was right.
 * A calibrated player is right about as often as they said.
 */
export function calibration(calls) {
  const bands = [
    [50, 55],
    [60, 65],
    [70, 75],
    [80, 85],
    [90, 95],
  ];
  return bands.map(([lo, hi]) => {
    const inBand = calls.filter((c) => c.conf >= lo && c.conf <= hi);
    const hits = inBand.filter((c) => c.hit).length;
    return { from: lo, to: hi, n: inBand.length, hits, hitRate: inBand.length ? round(hits / inBand.length) : null, said: (lo + hi) / 200 };
  });
}

/** Consecutive UTC days, ending today or yesterday, on which the player sealed the daily round. */
export function streak(days, today) {
  const set = new Set(days);
  let d = set.has(today) ? today : prevDay(today);
  let n = 0;
  while (set.has(d)) {
    n++;
    d = prevDay(d);
  }
  return n;
}

function prevDay(date) {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d - 1)).toISOString().slice(0, 10);
}

export function round(x, d = 4) {
  return Math.round(x * 10 ** d) / 10 ** d;
}
