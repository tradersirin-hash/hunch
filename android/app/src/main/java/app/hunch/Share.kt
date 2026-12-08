package app.hunch

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File

/** Draws a result card and hands it to the share sheet with a link to the seal on the explorer. */
object Share {
    private const val W = 1080
    private const val H = 1350

    fun round(context: Context, round: Round, seal: Seal) {
        val bitmap = draw(round, seal)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "hunch-${round.id}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val text = "${title(round)}: ${Fmt.signed(seal.points)} points, ${seal.hits ?: 0}/${seal.scored ?: 0} right on Hunch. " +
            "Calls sealed on Solana before the result: ${Fmt.explorerTx(seal.signature, seal.network)}"
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        context.startActivity(Intent.createChooser(send, "Share your Hunch").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The calibration card: the honest summary of a player's last 30 days, for the share sheet. */
    fun calibration(context: Context, me: Me) {
        val bitmap = drawCalibration(me)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "hunch-calibration.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val hit = me.hitRate?.let { " Hit rate ${Fmt.share(it)} over ${me.calls} calls." } ?: ""
        val text = "My Hunch calibration, last 30 days: ${Fmt.versusCoinFlip(me.skill, advice = false)}$hit Every call sealed on Solana before the result."
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        context.startActivity(Intent.createChooser(send, "Share your calibration").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun drawCalibration(me: Me): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(11, 14, 19))
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        fun paint(size: Float, color: Int, face: Typeface = Typeface.DEFAULT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = face
        }
        val text = Color.rgb(233, 238, 244)
        val muted = Color.rgb(139, 151, 167)
        val up = Color.rgb(47, 211, 138)
        val down = Color.rgb(255, 92, 108)
        val accent = Color.rgb(154, 140, 255)
        val line = Color.rgb(38, 46, 58)

        c.drawText("Hunch", 80f, 160f, paint(100f, text, bold))
        c.drawText("Calibration · last 30 days", 84f, 225f, paint(40f, muted))
        val sk = me.skill
        val big = when {
            sk == null -> "—"
            sk >= 0 -> "+${Math.round(sk * 100)}%"
            else -> "−${Math.round(-sk * 100)}%"
        }
        c.drawText(big, 80f, 390f, paint(150f, if ((sk ?: 0.0) >= 0) up else down, bold))
        c.drawText("vs a coin flip (Brier score)", 84f, 450f, paint(40f, muted))
        c.drawText("${me.calls} calls · hit rate ${Fmt.share(me.hitRate)}", 84f, 510f, paint(40f, text))

        // Chart: across = stated confidence 50..100%, up = how often right 0..100%. Dashed diagonal = honest.
        val left = 120f
        val top = 600f
        val w = W - 240f
        val h = 360f
        fun x(p: Double) = left + ((p - 0.5) / 0.5 * w).toFloat()
        fun y(p: Double) = top + (h - p * h).toFloat()
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; strokeWidth = 2f }
        for (i in 0..4) c.drawLine(left, top + h * i / 4f, left + w, top + h * i / 4f, grid)
        val diag = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted
            strokeWidth = 4f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)
        }
        c.drawLine(x(0.5), y(0.5), x(1.0), y(1.0), diag)
        c.drawText("↑ how often you were right", left, top - 40f, paint(28f, muted))
        val pts = me.calibration.filter { it.n > 0 && it.stated != null && it.actual != null }
        val maxN = pts.maxOfOrNull { it.n }?.coerceAtLeast(1) ?: 1
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = 6f }
        pts.zipWithNext().forEach { (a, b) -> c.drawLine(x(a.stated!!), y(a.actual!!), x(b.stated!!), y(b.actual!!), joint) }
        pts.forEach { b -> c.drawCircle(x(b.stated!!), y(b.actual!!), 12f + 16f * b.n / maxN, dot) }
        c.drawText("how sure you said you were →", left, top + h + 50f, paint(30f, muted))
        c.drawText("50%", left, top + h + 90f, paint(28f, muted))
        c.drawText("100%", left + w - 60f, top + h + 90f, paint(28f, muted))

        var rowY = top + h + 150f
        listOf("major" to "Solana majors", "longtail" to "Long-tail tokens", "stock" to "Tokenized stocks").forEach { (k, name) ->
            val st = me.bySlot[k]
            c.drawText(name, 84f, rowY, paint(36f, text))
            val v = if (st == null || st.n == 0) "—" else "${Fmt.share(st.hitRate)} right · ${st.n} calls"
            c.drawText(v, W - 84f, rowY, paint(34f, muted).apply { textAlign = Paint.Align.RIGHT })
            rowY += 52f
        }
        c.drawText("Calls sealed on Solana · Market data: Powered by Coingecko API", 80f, H - 50f, paint(28f, muted))
        return bmp
    }

    private fun title(round: Round) = if (round.isDaily) "Daily Hunch ${round.day}" else "Hunch practice ${round.day}"

    private fun draw(round: Round, seal: Seal): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(11, 14, 19))
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val mono = Typeface.MONOSPACE
        fun paint(size: Float, color: Int, face: Typeface = Typeface.DEFAULT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = face
        }
        val text = Color.rgb(233, 238, 244)
        val muted = Color.rgb(139, 151, 167)
        val up = Color.rgb(47, 211, 138)
        val down = Color.rgb(255, 92, 108)
        val accent = Color.rgb(154, 140, 255)

        c.drawText("Hunch", 80f, 170f, paint(110f, text, bold))
        c.drawText(title(round), 84f, 240f, paint(40f, muted))
        val pts = seal.points ?: 0
        c.drawText(Fmt.signed(seal.points), 80f, 420f, paint(170f, if (pts >= 0) up else down, bold))
        c.drawText("points · ${seal.hits ?: 0}/${seal.scored ?: 0} right", 84f, 490f, paint(44f, muted))

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 25, 32) }
        val cards = round.cards.orEmpty()
        cards.forEachIndexed { i, card ->
            val top = 570f + i * 190f
            c.drawRoundRect(RectF(60f, top, W - 60f, top + 160f), 36f, 36f, cardPaint)
            val call = seal.calls.getOrNull(i)
            val res = seal.result?.getOrNull(i)
            val out = round.outcome?.getOrNull(i)
            c.drawText(card.symbol, 100f, top + 72f, paint(56f, text, bold))
            c.drawText(Fmt.slotLabel(card.slot), 102f, top + 122f, paint(28f, muted))
            val callText = if (call == null) "" else "${if (call.dir == 'U') "▲" else "▼"} ${call.conf}%"
            c.drawText(callText, 470f, top + 72f, paint(52f, if (call?.dir == 'U') up else down, mono))
            c.drawText(
                when (out?.dir) {
                    'U' -> "closed above"
                    'D' -> "closed below"
                    null -> ""
                    else -> "void"
                },
                472f, top + 122f, paint(28f, muted),
            )
            val mark = when {
                res == null -> ""
                res.void -> "·"
                res.hit -> "✓ ${Fmt.signed(res.points)}"
                else -> "✗ ${Fmt.signed(res.points)}"
            }
            val markPaint = paint(48f, if (res?.hit == true) up else if (res?.void == true) muted else down, bold).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(mark, W - 100f, top + 96f, markPaint)
        }
        c.drawText("Sealed on Solana ${seal.network} · ${Fmt.shortAddress(seal.signature)}", 80f, H - 150f, paint(34f, accent))
        c.drawText("Market data: Powered by Coingecko API", 80f, H - 90f, paint(30f, muted))
        return bmp
    }
}
