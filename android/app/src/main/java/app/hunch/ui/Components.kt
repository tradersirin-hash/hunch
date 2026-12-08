package app.hunch.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import app.hunch.CalibrationBand

const val COINGECKO_API_URL = "https://www.coingecko.com/en/api"

/** The device clock corrected by the server's, ticking once a second. */
@Composable
fun rememberNow(offset: Long): State<Long> = produceState(System.currentTimeMillis() + offset, offset) {
    while (true) {
        value = System.currentTimeMillis() + offset
        delay(1000)
    }
}

fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Coingecko attribution, placed wherever its data is shown. */
@Composable
fun Attribution(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Text(
        "Powered by Coingecko API",
        modifier = modifier
            .clickable { openUrl(context, COINGECKO_API_URL) }
            .padding(vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = Hue.Muted,
        textDecoration = TextDecoration.Underline,
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, borderColor: Color = Hue.Outline, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Hue.Surface)
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
fun Label(text: String, color: Color = Hue.Muted, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = color, modifier = modifier)
}

@Composable
fun Pill(text: String, color: Color = Hue.Muted, filled: Boolean = false) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = Hue.Text) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = color, fontFamily = Numbers)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
    }
}

@Composable
fun FactRow(items: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { (k, v) ->
            Column(Modifier.weight(1f)) {
                Text(v, style = MaterialTheme.typography.labelLarge, color = Hue.Text, fontFamily = Numbers, maxLines = 1)
                Text(k, style = MaterialTheme.typography.bodySmall, color = Hue.Muted, maxLines = 1)
            }
        }
    }
}

/** Last three hours of 5-minute closes, with the call line dashed across. */
@Composable
fun Sparkline(values: List<Double>, line: Double?, modifier: Modifier = Modifier, livePrice: Double? = null) {
    if (values.size < 2) return
    val up = values.last() >= values.first()
    val color = if (up) Hue.Up else Hue.Down
    Canvas(modifier.fillMaxWidth().height(64.dp)) {
        val all = values + listOfNotNull(line, livePrice)
        val lo = all.min()
        val hi = all.max()
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(v: Double) = (size.height - ((v - lo) / span * size.height)).toFloat()
        val step = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * step, y(v)) }
        drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        if (line != null) {
            drawLine(
                Hue.Muted,
                Offset(0f, y(line)),
                Offset(size.width, y(line)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )
        }
        if (livePrice != null) {
            drawCircle(Hue.Amber, radius = 4.dp.toPx(), center = Offset(size.width, y(livePrice)))
        }
    }
}

private val imageCache = ConcurrentHashMap<String, ImageBitmap>()

@Composable
fun TokenImage(url: String?, symbol: String, size: Dp = 40.dp) {
    var bitmap by remember(url) { mutableStateOf(url?.let { imageCache[it] }) }
    LaunchedEffect(url) {
        if (url == null || bitmap != null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }?.also { imageCache[url] = it }
    }
    val b = bitmap
    if (b != null) {
        Image(b, contentDescription = symbol, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(Hue.SurfaceHigh), contentAlignment = Alignment.Center) {
            Text(symbol.take(1), color = Hue.Text, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Stated confidence against how often those calls were right. Points on the diagonal are
 * perfectly calibrated; above it the player is better than they think, below it overconfident.
 */
@Composable
fun CalibrationChart(bands: List<CalibrationBand>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(180.dp)) {
        val pad = 8.dp.toPx()
        val w = size.width - pad * 2
        val h = size.height - pad * 2
        fun x(p: Double) = pad + ((p - 0.5) / 0.5 * w).toFloat()
        fun y(p: Double) = pad + (h - p * h).toFloat()
        // grid: 50%..100% across, 0%..100% up
        for (i in 0..4) {
            val gy = pad + h * i / 4f
            drawLine(Hue.Outline, Offset(pad, gy), Offset(pad + w, gy), strokeWidth = 1f)
        }
        drawLine(Hue.Muted, Offset(x(0.5), y(0.5)), Offset(x(1.0), y(1.0)), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        val maxN = bands.maxOfOrNull { it.n }?.coerceAtLeast(1) ?: 1
        val pts = bands.filter { it.n > 0 && it.stated != null && it.actual != null }
        val path = Path()
        pts.forEachIndexed { i, b ->
            val px = x(b.stated!!)
            val py = y(b.actual!!)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        if (pts.size > 1) drawPath(path, Hue.Accent, style = Stroke(width = 2.dp.toPx()))
        pts.forEach { b ->
            val r = (4 + 6 * b.n / maxN.toFloat()).dp.toPx()
            drawCircle(Hue.Accent, radius = r, center = Offset(x(b.stated!!), y(b.actual!!)))
        }
    }
}

@Composable
fun Centered(text: String, color: Color = Hue.Muted, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = color, style = MaterialTheme.typography.bodyMedium)
}

/** Tiny line icons for the bottom bar, drawn so the app needs no icon library. */
@Composable
fun NavGlyph(kind: String, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = size.minDimension
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        when (kind) {
            "today" -> {
                drawCircle(color, radius = s * 0.42f, style = stroke)
                drawCircle(color, radius = s * 0.12f)
            }
            "league" -> {
                drawLine(color, Offset(s * 0.2f, s * 0.9f), Offset(s * 0.2f, s * 0.5f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(s * 0.5f, s * 0.9f), Offset(s * 0.5f, s * 0.15f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(s * 0.8f, s * 0.9f), Offset(s * 0.8f, s * 0.35f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            else -> {
                drawCircle(color, radius = s * 0.2f, center = Offset(s / 2, s * 0.3f), style = stroke)
                drawArc(color, 200f, 140f, false, topLeft = Offset(s * 0.12f, s * 0.58f), size = androidx.compose.ui.geometry.Size(s * 0.76f, s * 0.7f), style = stroke)
            }
        }
    }
}
