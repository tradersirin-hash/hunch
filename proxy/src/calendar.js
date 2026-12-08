// NYSE calendar and session windows, in US Eastern time.
// Copied from Weekend Gap (github.com/tradersirin-hash/weekend-gap, site/lib/calendar.js, MIT, same author),
// cut down to the session lookup Hunch needs.
//
// Sessions, for a US-listed stock:
//   open      regular session, 9:30 to 16:00 ET (13:00 on early-close days)
//   extended  pre-market from 4:00 and after-hours until 20:00 ET (17:00 on early-close days)
//   overnight 20:00 to 4:00 ET on weeknights, when 24/5 venues trade the stock
//   closed    weekends and holidays: no US venue trades the stock, but Solana does

export const NYSE_HOLIDAYS = {
  "2025-01-01": "New Year's Day",
  "2025-01-09": "National Day of Mourning",
  "2025-01-20": "Martin Luther King Jr. Day",
  "2025-02-17": "Washington's Birthday",
  "2025-04-18": "Good Friday",
  "2025-05-26": "Memorial Day",
  "2025-06-19": "Juneteenth",
  "2025-07-04": "Independence Day",
  "2025-09-01": "Labor Day",
  "2025-11-27": "Thanksgiving",
  "2025-12-25": "Christmas",
  "2026-01-01": "New Year's Day",
  "2026-01-19": "Martin Luther King Jr. Day",
  "2026-02-16": "Washington's Birthday",
  "2026-04-03": "Good Friday",
  "2026-05-25": "Memorial Day",
  "2026-06-19": "Juneteenth",
  "2026-07-03": "Independence Day (observed)",
  "2026-09-07": "Labor Day",
  "2026-11-26": "Thanksgiving",
  "2026-12-25": "Christmas",
  "2027-01-01": "New Year's Day",
  "2027-01-18": "Martin Luther King Jr. Day",
  "2027-02-15": "Washington's Birthday",
  "2027-03-26": "Good Friday",
};

/** Days the regular session ends at 13:00 ET. */
export const NYSE_EARLY_CLOSES = new Set(["2025-07-03", "2025-11-28", "2025-12-24", "2026-11-27", "2026-12-24"]);

export const OPEN_MIN = 9 * 60 + 30;
export const PRE_MARKET_MIN = 4 * 60;
export const NIGHT_MIN = 20 * 60;
const HOUR = 3600e3;

const fmt = new Intl.DateTimeFormat("en-US", {
  timeZone: "America/New_York",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** Eastern-time date ("YYYY-MM-DD") and minutes after midnight for a UTC timestamp in ms. */
export function etParts(ms) {
  const p = {};
  for (const { type, value } of fmt.formatToParts(new Date(ms))) p[type] = value;
  return { date: `${p.year}-${p.month}-${p.day}`, min: Number(p.hour) * 60 + Number(p.minute) };
}

/** UTC ms for an Eastern wall-clock time on a date. */
export function etTime(date, minutes) {
  const [y, m, d] = date.split("-").map(Number);
  const naive = Date.UTC(y, m - 1, d, 0, minutes);
  for (const offset of [4, 5]) {
    const t = naive + offset * HOUR;
    const p = etParts(t);
    if (p.date === date && p.min === minutes) return t;
  }
  throw new Error(`No Eastern time ${date} +${minutes} min (DST gap)`);
}

export function addDays(date, n) {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
}

/** 0 = Sunday … 6 = Saturday */
export function weekday(date) {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).getUTCDay();
}

export function isSessionDay(date) {
  const wd = weekday(date);
  return wd !== 0 && wd !== 6 && !(date in NYSE_HOLIDAYS);
}

export function closeMinutes(date) {
  return NYSE_EARLY_CLOSES.has(date) ? 13 * 60 : 16 * 60;
}

/** "open" | "extended" | "overnight" | "closed" for a UTC timestamp in ms. */
export function session(ms) {
  const { date, min } = etParts(ms);
  const nextIsSession = isSessionDay(addDays(date, 1));
  if (isSessionDay(date)) {
    const close = closeMinutes(date);
    if (min >= OPEN_MIN && min < close) return "open";
    if (min < PRE_MARKET_MIN) return "overnight";
    if (min < OPEN_MIN || min < close + 240) return "extended";
    return nextIsSession ? "overnight" : "closed";
  }
  return min >= NIGHT_MIN && nextIsSession ? "overnight" : "closed";
}
