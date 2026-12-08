package app.hunch

import org.json.JSONArray
import org.json.JSONObject

/** One market card of a round. Every number here comes from Coingecko, through the Hunch proxy. */
data class Card(
    val slot: String,
    val symbol: String,
    val name: String?,
    val image: String?,
    val mint: String,
    val pool: String,
    val poolName: String?,
    val dex: String?,
    val line: Double,
    val lineAt: Long,
    val spark: List<Double>,
    val facts: Facts,
    val sentimentUp: Double?,
    val source: String?,
    val issuer: String?,
    val weekend: Weekend?,
)

data class Facts(
    val liquidityUsd: Double?,
    val volume24hUsd: Double?,
    val change1hPct: Double?,
    val change24hPct: Double?,
    val poolAgeDays: Int?,
    val buys24h: Double?,
    val sells24h: Double?,
    val holders: Double?,
    val top10Pct: Double?,
    val gtScore: Double?,
    val mintAuthority: String?,
    val freezeAuthority: String?,
    val honeypot: String?,
    val session: String?,
)

/** Weekend Gap's record for a tokenized stock: how often Friday's close called Monday's direction. */
data class Weekend(val scored: Int, val hits: Int, val hitRate: Double)

/** A call on one card: U (higher than the line) or D (lower), with a confidence of 50 to 95. */
data class Call(val dir: Char, val conf: Int) {
    val token: String get() = "$dir$conf"
}

data class Outcome(val dir: Char, val close: Double?, val closeAt: Long?)

data class CardResult(val void: Boolean, val hit: Boolean, val brier: Double?, val points: Int?)

data class Seal(
    val roundId: String,
    val calls: List<Call>,
    val network: String,
    val signature: String,
    val sealedAt: Long,
    val sponsored: Boolean,
    val scored: Int?,
    val hits: Int?,
    val brier: Double?,
    val points: Int?,
    val result: List<CardResult>?,
)

data class Crowd(val players: Int, val upShare: List<Double>?)

data class Round(
    val id: String,
    val kind: String,
    val day: String,
    val opensAt: Long,
    val closesAt: Long,
    val resolveAt: Long,
    val state: String,
    val cards: List<Card>?,
    val outcome: List<Outcome>?,
    val crowd: Crowd?,
    val mine: Seal?,
) {
    val isDaily: Boolean get() = kind == "daily"
}

data class Today(
    val now: Long,
    val daily: Round,
    val previous: Round?,
    val next: Round,
    val dailyHorizonMin: Int,
    val practiceHorizonMin: Int,
)

data class LivePrice(val symbol: String, val line: Double, val price: Double?, val vsLinePct: Double?)

data class Live(val at: Long, val cards: List<LivePrice>)

data class BuiltSeal(
    val roundId: String,
    val network: String,
    val memo: String,
    val sponsored: Boolean,
    val transaction: ByteArray,
    val closesAt: Long,
)

data class SlotStats(val n: Int, val hitRate: Double?, val skill: Double?)

data class CalibrationBand(val from: Int, val to: Int, val n: Int, val stated: Double?, val actual: Double?)

data class RecentRound(
    val seal: Seal,
    val kind: String,
    val day: String,
    val symbols: List<String>,
    val outcome: List<Char>?,
    val resolveAt: Long,
)

data class Me(
    val wallet: String,
    val roundsTotal: Int,
    val roundsDaily: Int,
    val roundsPending: Int,
    val calls: Int,
    val hits: Int,
    val hitRate: Double?,
    val brier: Double?,
    val skill: Double?,
    val points: Int,
    val streak: Int,
    val bySlot: Map<String, SlotStats>,
    val calibration: List<CalibrationBand>,
    val seekerMint: String?,
    val recent: List<RecentRound>,
)

data class LeagueRow(
    val rank: Int,
    val wallet: String,
    val points: Int,
    val rounds: Int,
    val hitRate: Double?,
    val skill: Double?,
    val seeker: Boolean,
)

data class League(val period: String, val from: String, val to: String, val rows: List<LeagueRow>)

data class PnlToken(val symbol: String?, val name: String?, val realizedUsd: Double?, val unrealizedUsd: Double?)

data class Pnl(val realizedUsd: Double?, val unrealizedUsd: Double?, val tokens: Int, val top: List<PnlToken>)

// ---- JSON ----

internal fun JSONObject.str(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
internal fun JSONObject.dbl(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key).takeIf { !it.isNaN() } else null
internal fun JSONObject.lng(key: String): Long? = if (has(key) && !isNull(key)) optLong(key) else null
internal fun JSONObject.int(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
internal fun JSONObject.obj(key: String): JSONObject? = if (has(key) && !isNull(key)) optJSONObject(key) else null
internal fun JSONObject.arr(key: String): JSONArray? = if (has(key) && !isNull(key)) optJSONArray(key) else null
internal fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

internal fun parseCard(o: JSONObject): Card {
    val f = o.obj("facts") ?: JSONObject()
    val spark = o.arr("spark")?.let { a -> List(a.length()) { a.optDouble(it) } } ?: emptyList()
    return Card(
        slot = o.getString("slot"),
        symbol = o.str("symbol") ?: "?",
        name = o.str("name"),
        image = o.str("image"),
        mint = o.getString("mint"),
        pool = o.getString("pool"),
        poolName = o.str("poolName"),
        dex = o.str("dex"),
        line = o.getDouble("line"),
        lineAt = o.getLong("lineAt"),
        spark = spark,
        facts = Facts(
            liquidityUsd = f.dbl("liquidityUsd"),
            volume24hUsd = f.dbl("volume24hUsd"),
            change1hPct = f.dbl("change1hPct"),
            change24hPct = f.dbl("change24hPct"),
            poolAgeDays = f.int("poolAgeDays"),
            buys24h = f.dbl("buys24h"),
            sells24h = f.dbl("sells24h"),
            holders = f.dbl("holders"),
            top10Pct = f.dbl("top10Pct"),
            gtScore = f.dbl("gtScore"),
            mintAuthority = f.str("mintAuthority"),
            freezeAuthority = f.str("freezeAuthority"),
            honeypot = f.str("honeypot"),
            session = f.str("session"),
        ),
        sentimentUp = o.dbl("sentimentUp"),
        source = o.str("source"),
        issuer = o.str("issuer"),
        weekend = o.obj("weekend")?.let { Weekend(it.optInt("scored"), it.optInt("hits"), it.optDouble("hitRate")) },
    )
}

internal fun parseCalls(a: JSONArray?): List<Call> =
    a?.objects()?.map { Call(it.getString("dir")[0], it.getInt("conf")) } ?: emptyList()

internal fun parseSeal(o: JSONObject): Seal = Seal(
    roundId = o.getString("roundId"),
    calls = parseCalls(o.arr("calls")),
    network = o.str("network") ?: "devnet",
    signature = o.getString("signature"),
    sealedAt = o.lng("sealedAt") ?: 0,
    sponsored = o.optBoolean("sponsored"),
    scored = o.int("scored"),
    hits = o.int("hits"),
    brier = o.dbl("brier"),
    points = o.int("points"),
    result = o.arr("result")?.objects()?.map {
        CardResult(it.optBoolean("void"), it.optBoolean("hit"), it.dbl("brier"), it.int("points"))
    },
)

internal fun parseRound(o: JSONObject): Round = Round(
    id = o.getString("id"),
    kind = o.str("kind") ?: "daily",
    day = o.str("day") ?: "",
    opensAt = o.getLong("opensAt"),
    closesAt = o.getLong("closesAt"),
    resolveAt = o.getLong("resolveAt"),
    state = o.str("state") ?: "upcoming",
    cards = o.arr("cards")?.objects()?.map(::parseCard),
    outcome = o.arr("outcome")?.objects()?.map { Outcome(it.getString("dir")[0], it.dbl("close"), it.lng("closeAt")) },
    crowd = o.obj("crowd")?.let { c ->
        Crowd(c.optInt("players"), c.arr("upShare")?.let { a -> List(a.length()) { a.optDouble(it) } })
    },
    mine = o.obj("mine")?.let(::parseSeal),
)

internal fun parseToday(o: JSONObject): Today {
    val h = o.obj("horizons") ?: JSONObject()
    return Today(
        now = o.getLong("now"),
        daily = parseRound(o.getJSONObject("daily")),
        previous = o.obj("previous")?.let(::parseRound),
        next = parseRound(o.getJSONObject("next")),
        dailyHorizonMin = h.optInt("dailyMin", 60),
        practiceHorizonMin = h.optInt("practiceMin", 10),
    )
}

internal fun parseLive(o: JSONObject): Live = Live(
    at = o.getLong("at"),
    cards = o.getJSONArray("cards").objects().map {
        LivePrice(it.str("symbol") ?: "?", it.getDouble("line"), it.dbl("price"), it.dbl("vsLinePct"))
    },
)

internal fun parseMe(o: JSONObject): Me {
    val rounds = o.obj("rounds") ?: JSONObject()
    val slots = o.obj("bySlot") ?: JSONObject()
    return Me(
        wallet = o.getString("wallet"),
        roundsTotal = rounds.optInt("total"),
        roundsDaily = rounds.optInt("daily"),
        roundsPending = rounds.optInt("pending"),
        calls = o.optInt("calls"),
        hits = o.optInt("hits"),
        hitRate = o.dbl("hitRate"),
        brier = o.dbl("brier"),
        skill = o.dbl("skill"),
        points = o.optInt("points"),
        streak = o.optInt("streak"),
        bySlot = slots.keys().asSequence().associateWith { k ->
            val s = slots.getJSONObject(k)
            SlotStats(s.optInt("n"), s.dbl("hitRate"), s.dbl("skill"))
        },
        calibration = o.arr("calibration")?.objects()?.map {
            CalibrationBand(it.optInt("from"), it.optInt("to"), it.optInt("n"), it.dbl("said"), it.dbl("hitRate"))
        } ?: emptyList(),
        seekerMint = o.obj("seeker")?.str("mint"),
        recent = o.arr("recent")?.objects()?.map {
            RecentRound(
                seal = parseSeal(it),
                kind = it.str("kind") ?: "daily",
                day = it.str("day") ?: "",
                symbols = it.arr("symbols")?.let { a -> List(a.length()) { i -> a.getString(i) } } ?: emptyList(),
                outcome = it.arr("outcome")?.let { a -> List(a.length()) { i -> a.getString(i)[0] } },
                resolveAt = it.lng("resolveAt") ?: 0,
            )
        } ?: emptyList(),
    )
}

internal fun parseLeague(o: JSONObject): League = League(
    period = o.optString("period"),
    from = o.optString("from"),
    to = o.optString("to"),
    rows = o.getJSONArray("rows").objects().map {
        LeagueRow(
            rank = it.optInt("rank"),
            wallet = it.getString("wallet"),
            points = it.optInt("points"),
            rounds = it.optInt("rounds"),
            hitRate = it.dbl("hitRate"),
            skill = it.dbl("skill"),
            seeker = it.optBoolean("seeker"),
        )
    },
)

internal fun parsePnl(o: JSONObject): Pnl = Pnl(
    realizedUsd = o.dbl("realizedUsd"),
    unrealizedUsd = o.dbl("unrealizedUsd"),
    tokens = o.optInt("tokens"),
    top = o.arr("top")?.objects()?.map { PnlToken(it.str("symbol"), it.str("name"), it.dbl("realizedUsd"), it.dbl("unrealizedUsd")) } ?: emptyList(),
)
