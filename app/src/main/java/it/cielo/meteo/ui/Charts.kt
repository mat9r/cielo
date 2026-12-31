package it.cielo.meteo.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

enum class SeriesKind { LINE, BAR, BAND }

data class ChartSeries(
    val label: String,
    val values: List<Double?>,
    val color: Color,
    val kind: SeriesKind = SeriesKind.LINE,
    val dashed: Boolean = false,
    val fill: Boolean = false,
    val rightAxis: Boolean = false,
    val format: (Double) -> String = { "%.1f".format(it) },
    /** Solo per [SeriesKind.BAND]: limite inferiore della fascia ([values] è quello superiore). */
    val lower: List<Double?>? = null,
)

/** L'ora che si sta leggendo su un grafico. */
@Stable
class ChartCursor { var at by mutableStateOf<LocalDateTime?>(null) }

private val dayHour = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ITALIAN)
private val dayOnly = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)

/**
 * Grafico temporale con asse sinistro (e destro opzionale), linea "adesso"
 * e lettura dei valori toccando o trascinando il dito.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeChart(
    times: List<LocalDateTime>,
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
    now: LocalDateTime? = null,
    leftFormat: (Double) -> String = { "%.0f".format(it) },
    rightFormat: (Double) -> String = { "%.0f".format(it) },
    leftMin: Double? = null,
    leftMax: Double? = null,
    rightMin: Double? = null,
    rightMax: Double? = null,
    zeroLine: Boolean = false,
    /** Un punto al giorno: etichette con il giorno invece dell'ora. */
    daily: Boolean = false,
    /** Asse con scritte proprie (gli anni, i giorni di un mese): null = niente scritta in quel punto. [title] è la data nella lettura. */
    axis: ((LocalDateTime) -> String?)? = null,
    title: ((LocalDateTime) -> String)? = null,
    /** Condiviso, muove insieme la lettura di più grafici. */
    cursor: ChartCursor? = null,
    /** Solo la linea, senza scritte né lettura col dito: per le schede più piccole. */
    mini: Boolean = false,
) {
    val own = remember(times) { ChartCursor() }
    val cur by rememberUpdatedState(cursor ?: own)
    val selected = cur.at?.let { times.indexOf(it) }?.takeIf { it >= 0 }
    val n = times.size
    if (n < 2) return

    Column(modifier.fillMaxWidth()) {
        // Legenda / lettura
        if (!mini) Box(Modifier.fillMaxWidth().heightIn(min = 20.dp).padding(bottom = 6.dp)) {
            val sel = selected
            if (sel != null && sel in times.indices) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        (if (title != null) title(times[sel]) else if (daily) times[sel].format(dayOnly) else times[sel].format(dayHour)).replaceFirstChar { it.uppercase() },
                        color = Palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    )
                    series.forEach { s ->
                        val v = s.values.getOrNull(sel)
                        val lo = s.lower?.getOrNull(sel)
                        val txt = when {
                            v == null -> "–"
                            s.kind == SeriesKind.BAND && lo != null -> "${s.format(lo)}…${s.format(v)}"
                            else -> s.format(v)
                        }
                        LegendItem(s.color, "${s.label} $txt")
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    series.filter { it.label.isNotEmpty() }.forEach {
                        LegendItem(if (it.kind == SeriesKind.BAND) it.color.copy(alpha = 0.45f) else it.color, it.label, dashed = it.dashed)
                    }
                }
            }
        }

        val density = androidx.compose.ui.platform.LocalDensity.current
        val labelPaint = remember {
            Paint().apply {
                isAntiAlias = true
                color = Palette.dim.toArgb()
                textSize = with(density) { 10.sp.toPx() }
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
        }
        val hasRight = series.any { it.rightAxis }

        // Per il lettore di schermo: minimo, massimo e quando, serie per serie.
        val spoken = remember(times, series) {
            fun at(t: LocalDateTime) = title?.invoke(t) ?: t.format(if (daily) dayOnly else dayHour)
            "Grafico. " + series.filter { it.label.isNotEmpty() && it.kind != SeriesKind.BAND }.mapNotNull { s ->
                val idx = s.values.indices.filter { s.values[it] != null && it < n }
                val lo = idx.minByOrNull { s.values[it]!! } ?: return@mapNotNull null
                val hi = idx.maxByOrNull { s.values[it]!! }!!
                if (s.values[lo] == s.values[hi]) "${s.label}: sempre ${s.format(s.values[lo]!!)}"
                else "${s.label}: minimo ${s.format(s.values[lo]!!)} ${at(times[lo])}, massimo ${s.format(s.values[hi]!!)} ${at(times[hi])}"
            }.joinToString(". ")
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .semantics { contentDescription = spoken }
                .then(if (mini) Modifier else Modifier.pointerInput(times) {
                    detectTapGestures { pos ->
                        val left = 34.dp.toPx(); val right = size.width - if (hasRight) 34.dp.toPx() else 8.dp.toPx()
                        val idx = (((pos.x - left) / (right - left)) * (n - 1)).toInt().coerceIn(0, n - 1)
                        cur.at = times[idx].takeIf { it != cur.at }
                    }
                }
                .pointerInput(times) {
                    detectHorizontalDragGestures(onDragEnd = { }) { change, _ ->
                        val left = 34.dp.toPx(); val right = size.width - if (hasRight) 34.dp.toPx() else 8.dp.toPx()
                        cur.at = times[(((change.position.x - left) / (right - left)) * (n - 1)).toInt().coerceIn(0, n - 1)]
                    }
                })
        ) {
            val left = if (mini) 2.dp.toPx() else 34.dp.toPx()
            val right = size.width - if (mini) 2.dp.toPx() else if (hasRight) 34.dp.toPx() else 8.dp.toPx()
            val top = if (mini) 3.dp.toPx() else 6.dp.toPx()
            val bottom = size.height - if (mini) 3.dp.toPx() else 18.dp.toPx()
            val w = right - left
            val h = bottom - top
            fun x(i: Int) = left + w * i / (n - 1).toFloat()

            fun range(list: List<ChartSeries>, fMin: Double?, fMax: Double?): Pair<Double, Double> {
                val all = list.flatMap { s -> s.values.filterNotNull() + (s.lower?.filterNotNull() ?: emptyList()) }
                var lo = fMin ?: (all.minOrNull() ?: 0.0)
                var hi = fMax ?: (all.maxOrNull() ?: 1.0)
                if (list.any { it.kind == SeriesKind.BAR } && fMin == null) lo = minOf(lo, 0.0)
                if (hi - lo < 1e-6) { hi += 1; if (fMin == null) lo -= 1 }
                val pad = (hi - lo) * 0.08
                if (fMax == null) hi += pad
                if (fMin == null && list.none { it.kind == SeriesKind.BAR }) lo -= pad
                return nice(lo, hi)
            }

            val leftS = series.filter { !it.rightAxis }
            val rightS = series.filter { it.rightAxis }
            val (lMin, lMax) = range(leftS, leftMin, leftMax)
            val (rMin, rMax) = if (rightS.isNotEmpty()) range(rightS, rightMin, rightMax) else 0.0 to 1.0
            fun yL(v: Double) = bottom - ((v - lMin) / (lMax - lMin) * h).toFloat()
            fun yR(v: Double) = bottom - ((v - rMin) / (rMax - rMin) * h).toFloat()

            // griglia orizzontale + etichette
            val steps = 4
            if (mini) drawLine(Palette.faint.copy(alpha = 0.2f), Offset(left, bottom), Offset(right, bottom), 1f)
            else drawIntoCanvas { cv ->
                for (k in 0..steps) {
                    val y = bottom - h * k / steps
                    drawLine(Palette.faint.copy(alpha = 0.12f), Offset(left, y), Offset(right, y), 1f)
                    val lv = lMin + (lMax - lMin) * k / steps
                    labelPaint.textAlign = Paint.Align.RIGHT
                    cv.nativeCanvas.drawText(leftFormat(lv), left - 5.dp.toPx(), y + 4.dp.toPx(), labelPaint)
                    if (rightS.isNotEmpty()) {
                        val rv = rMin + (rMax - rMin) * k / steps
                        labelPaint.textAlign = Paint.Align.LEFT
                        cv.nativeCanvas.drawText(rightFormat(rv), right + 5.dp.toPx(), y + 4.dp.toPx(), labelPaint)
                    }
                }
            }
            if (zeroLine && lMin < 0 && lMax > 0) {
                drawLine(Palette.info.copy(alpha = 0.5f), Offset(left, yL(0.0)), Offset(right, yL(0.0)), 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            }

            // separatori dei giorni ed etichette orarie
            val spanH = n
            val labelEvery = when {
                spanH <= 30 -> 3
                spanH <= 54 -> 6
                else -> 24
            }
            if (mini) Unit
            else if (axis != null) drawIntoCanvas { cv ->
                for (i in 0 until n) axis(times[i])?.let {
                    labelPaint.textAlign = if (i == 0) Paint.Align.LEFT else Paint.Align.CENTER // la prima non deve finire sotto i gradi
                    cv.nativeCanvas.drawText(it, x(i), size.height - 4.dp.toPx(), labelPaint)
                }
            } else if (daily) drawIntoCanvas { cv ->
                labelPaint.textAlign = Paint.Align.CENTER
                val every = if (n > 10) 2 else 1
                for (i in 0 until n step every) {
                    val t = times[i]
                    cv.nativeCanvas.drawText(
                        t.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).take(3) + " " + t.dayOfMonth,
                        x(i), size.height - 4.dp.toPx(), labelPaint,
                    )
                }
            } else drawIntoCanvas { cv ->
                labelPaint.textAlign = Paint.Align.CENTER
                for (i in 0 until n) {
                    val t = times[i]
                    if (t.hour == 0 && i > 0) {
                        drawLine(Palette.faint.copy(alpha = 0.25f), Offset(x(i), top), Offset(x(i), bottom), 1f)
                    }
                    val isLabel = if (labelEvery == 24) t.hour == 12 else t.hour % labelEvery == 0
                    if (isLabel) {
                        val txt = if (labelEvery == 24) t.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).take(3)
                        else if (t.hour == 0) t.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).take(3)
                        else "%02d".format(t.hour)
                        cv.nativeCanvas.drawText(txt, x(i), size.height - 4.dp.toPx(), labelPaint)
                    }
                }
            }

            // fasce (forbice tra i modelli, variabilità climatica)
            series.filter { it.kind == SeriesKind.BAND && it.lower != null }.forEach { s ->
                fun yy(v: Double) = if (s.rightAxis) yR(v) else yL(v)
                var seg = ArrayList<Int>()
                fun flush() {
                    if (seg.size >= 2) {
                        val path = Path()
                        seg.forEachIndexed { k, i -> if (k == 0) path.moveTo(x(i), yy(s.values[i]!!)) else path.lineTo(x(i), yy(s.values[i]!!)) }
                        seg.asReversed().forEach { i -> path.lineTo(x(i), yy(s.lower!![i]!!)) }
                        path.close()
                        drawPath(path, s.color.copy(alpha = 0.22f))
                    }
                    seg = ArrayList()
                }
                for (i in 0 until n) if (s.values.getOrNull(i) != null && s.lower!!.getOrNull(i) != null) seg += i else flush()
                flush()
            }

            // barre
            val barW = (w / n) * 0.7f
            series.filter { it.kind == SeriesKind.BAR }.forEach { s ->
                val y0 = if (s.rightAxis) yR(maxOf(rMin, 0.0)) else yL(maxOf(lMin, 0.0))
                s.values.forEachIndexed { i, v ->
                    if (v != null && v > 0) {
                        val y = if (s.rightAxis) yR(v) else yL(v)
                        drawRect(s.color, Offset(x(i) - barW / 2, y), Size(barW, (y0 - y).coerceAtLeast(1f)))
                    }
                }
            }

            // linee
            series.filter { it.kind == SeriesKind.LINE }.forEach { s ->
                val path = Path()
                var started = false
                var firstX = 0f; var lastX = 0f
                s.values.forEachIndexed { i, v ->
                    if (v == null) { started = false; return@forEachIndexed }
                    val px = x(i); val py = if (s.rightAxis) yR(v) else yL(v)
                    if (!started) { path.moveTo(px, py); started = true; if (i == 0 || firstX == 0f) firstX = px } else path.lineTo(px, py)
                    lastX = px
                }
                if (s.fill) {
                    val fillPath = Path().apply { addPath(path); lineTo(lastX, bottom); lineTo(firstX, bottom); close() }
                    drawPath(fillPath, Brush.verticalGradient(listOf(s.color.copy(alpha = 0.35f), s.color.copy(alpha = 0.02f)), top, bottom))
                }
                drawPath(
                    path, s.color,
                    style = Stroke(
                        width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                        pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null,
                    ),
                )
            }

            // adesso
            if (now != null && !daily) {
                val ni = times.indexOfLast { !it.isAfter(now) }
                if (ni in 0 until n) {
                    drawLine(Palette.sun.copy(alpha = 0.8f), Offset(x(ni), top), Offset(x(ni), bottom), 1.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
                }
            }

            // selezione
            selected?.takeIf { it in 0 until n && !mini }?.let { si ->
                drawLine(Palette.text.copy(alpha = 0.7f), Offset(x(si), top), Offset(x(si), bottom), 1.5f)
                series.filter { it.kind != SeriesKind.BAND }.forEach { s ->
                    val v = s.values.getOrNull(si) ?: return@forEach
                    val py = if (s.rightAxis) yR(v) else yL(v)
                    drawCircle(Color.Black.copy(alpha = 0.5f), 5.5.dp.toPx(), Offset(x(si), py))
                    drawCircle(s.color, 4.dp.toPx(), Offset(x(si), py))
                }
            }
        }
    }
}

@Composable
fun LegendItem(color: Color, text: String, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = if (dashed) 12.dp else 10.dp, height = if (dashed) 2.dp else 10.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(5.dp))
        Text(text, color = Palette.dim, fontSize = 12.sp, style = MaterialTheme.typography.bodySmall.merge(Tabular))
    }
}

/** Arrotonda gli estremi dell'asse a valori "puliti". */
private fun nice(lo: Double, hi: Double): Pair<Double, Double> {
    val span = hi - lo
    if (span <= 0) return lo to hi + 1
    val raw = span / 4
    val mag = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
    val nlo = floor(lo / step) * step
    val nhi = ceil(hi / step) * step
    return (if (abs(nlo) < 1e-9) 0.0 else nlo) to nhi
}

/** Barra min–max stile "range" per la lista dei giorni. */
@Composable
fun RangeBar(min: Double, max: Double, absMin: Double, absMax: Double, modifier: Modifier = Modifier) {
    Canvas(modifier.height(6.dp)) {
        val span = (absMax - absMin).takeIf { it > 0 } ?: 1.0
        val x0 = ((min - absMin) / span * size.width).toFloat()
        val x1 = ((max - absMin) / span * size.width).toFloat()
        drawRoundRect(Palette.faint, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        drawRoundRect(
            Brush.horizontalGradient(listOf(tempColor(min), tempColor(max)), x0, x1),
            Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(size.height), size.height),
            androidx.compose.ui.geometry.CornerRadius(size.height / 2),
        )
    }
}

fun tempColor(c: Double): Color = when {
    c < -5 -> Color(0xFF9FA8FF)
    c < 0 -> Color(0xFF7FB2FF)
    c < 8 -> Color(0xFF6FD3E8)
    c < 15 -> Color(0xFF8BE0A4)
    c < 22 -> Color(0xFFFFE07A)
    c < 29 -> Color(0xFFFFAA5C)
    else -> Color(0xFFFF6B5E)
}
