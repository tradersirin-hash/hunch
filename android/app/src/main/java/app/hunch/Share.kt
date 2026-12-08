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
