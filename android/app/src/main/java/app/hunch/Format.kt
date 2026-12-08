package app.hunch

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

object Fmt {
    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /** Skill is 1 − Brier ÷ 0.25: the share by which a player's Brier score beats an always-50% guess. */
    fun versusCoinFlip(skill: Double?, advice: Boolean = true): String = when {
        skill == null -> "Seal a round to see how your calls compare with a coin flip."
        skill >= 0.005 -> "Your calls are ${Math.round(skill * 100)}% more accurate than a coin flip (Brier score)."
        skill <= -0.005 -> "Your calls are ${Math.round(-skill * 100)}% less accurate than a coin flip so far (Brier score)." +
            if (advice) " Lower your confidence where you miss." else ""
        else -> "Your calls are as accurate as a coin flip so far (Brier score)."
    }

    /** Price with enough significant digits for both BONK and cbBTC. */
    fun price(p: Double?): String {
        if (p == null || p.isNaN()) return "-"
        val a = abs(p)
        return when {
            a >= 1000 -> String.format(Locale.US, "$%,.0f", p)
            a >= 1 -> String.format(Locale.US, "$%,.2f", p)
            a >= 0.01 -> String.format(Locale.US, "$%.4f", p)
            a == 0.0 -> "$0"
            else -> {
                val digits = (-kotlin.math.log10(a)).toInt() + 3
                String.format(Locale.US, "$%.${digits}f", p)
            }
        }
    }

    fun usd(v: Double?): String {
        if (v == null) return "-"
        val a = abs(v)
        val s = when {
            a >= 1e9 -> String.format(Locale.US, "%.1fB", a / 1e9)
            a >= 1e6 -> String.format(Locale.US, "%.1fM", a / 1e6)
            a >= 1e3 -> String.format(Locale.US, "%.0fK", a / 1e3)
            else -> String.format(Locale.US, "%.0f", a)
        }
        return (if (v < 0) "-$" else "$") + s
    }

    fun count(v: Double?): String {
        if (v == null) return "-"
        return when {
            v >= 1e6 -> String.format(Locale.US, "%.1fM", v / 1e6)
            v >= 1e3 -> String.format(Locale.US, "%.1fK", v / 1e3)
            else -> v.roundToInt().toString()
        }
    }

    fun pct(v: Double?, digits: Int = 1): String {
        if (v == null) return "-"
        val sign = if (v > 0) "+" else ""
        return sign + String.format(Locale.US, "%.${digits}f%%", v)
    }

    /** A 0..1 share as a whole percent. */
    fun share(v: Double?): String = if (v == null) "-" else "${(v * 100).roundToInt()}%"

    fun signed(n: Int?): String = when {
        n == null -> "-"
        n > 0 -> "+$n"
        else -> "$n"
    }

    fun localClock(ms: Long): String = clock.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun utcClock(ms: Long): String = clock.format(Instant.ofEpochMilli(ms).atZone(ZoneId.of("UTC")))

    /** "2h 05m", "4m 10s", "12s". */
    fun countdown(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return when {
            h > 0 -> String.format(Locale.US, "%dh %02dm", h, m)
            m > 0 -> String.format(Locale.US, "%dm %02ds", m, sec)
            else -> "${sec}s"
        }
    }

    fun shortAddress(a: String): String = if (a.length <= 10) a else "${a.take(4)}…${a.takeLast(4)}"

    fun explorerTx(signature: String, network: String): String =
        "https://explorer.solana.com/tx/$signature" + if (network == Wallet.MAINNET) "" else "?cluster=devnet"

    fun slotLabel(slot: String): String = when (slot) {
        "major" -> "SOLANA MAJOR"
        "longtail" -> "LONG TAIL"
        "stock" -> "TOKENIZED STOCK"
        else -> slot.uppercase()
    }

    fun session(s: String?): String = when (s) {
        "open" -> "NYSE open"
        "extended" -> "NYSE extended hours"
        "overnight" -> "NYSE overnight"
        "closed" -> "NYSE closed"
        else -> "-"
    }
}

/** Points for a call, the same rule the proxy scores with: 100 × (1 − 4 × Brier). */
object Points {
    fun ifRight(conf: Int): Int = (100 * (1 - 4 * (1 - conf / 100.0).pow(2))).roundToInt()
    fun ifWrong(conf: Int): Int = (100 * (1 - 4 * (conf / 100.0).pow(2))).roundToInt()
}
