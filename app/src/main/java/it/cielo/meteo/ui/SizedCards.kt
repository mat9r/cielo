package it.cielo.meteo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.ClimateStats
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.dayName
import it.cielo.meteo.background.localNow
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val hm = DateTimeFormatter.ofPattern("HH:mm")

// ------------------------------------------------------------------ adesso

/** Il tempo di adesso: grande occupa il centro della schermata, media sta su una riga, piccola è un riquadro. */
@Composable
fun NowCard(f: Forecast, climate: Climate?, size: CardSize, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val now = LocalScenes.current.now(f)
    val isDay = (f.cur("is_day") ?: 1.0) > 0.5
    val temp = u.t(f.cur("temperature_2m"))
    val range = "Max ${u.t(f.daily.at("temperature_2m_max", 0))}  Min ${u.t(f.daily.at("temperature_2m_min", 0))}"
    val feels = "Percepita ${u.t(f.cur("apparent_temperature"))}"
    val seen = f.seenAt?.let { "Visto dal radar alle ${RadarText.clock(it)}" }
    when (size) {
        CardSize.LARGE -> Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onOpen).padding(top = 8.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WeatherIcon(now, isDay, size = 96.dp, description = null)
            Text(temp, style = MaterialTheme.typography.displayLarge, color = Palette.text)
            Text(now.text, style = MaterialTheme.typography.titleLarge, color = Palette.text, textAlign = TextAlign.Center)
            seen?.let { Text(it, color = Palette.dim, fontSize = 13.sp, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(4.dp))
            Text("$feels  ·  $range", color = Palette.dim, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            climate?.forDate(f.currentTime.toLocalDate())?.let { n ->
                f.daily.at("temperature_2m_max", 0)?.let { mx -> Text("Massima ${ClimateStats.anomalyText(mx - n.tmaxMean, u)}", color = Palette.dim, fontSize = 13.sp) }
            }
        }
        CardSize.WIDE -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WeatherIcon(now, isDay, size = 60.dp, description = null)
            Spacer(Modifier.width(12.dp))
            Text(temp, color = Palette.text, fontSize = 54.sp, fontWeight = FontWeight.Thin, letterSpacing = (-2).sp, maxLines = 1)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(now.text, color = Palette.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(feels, color = Palette.dim, fontSize = 13.sp)
                Text(range, color = Palette.dim, fontSize = 13.sp)
                seen?.let { Text(it, color = Palette.dim, fontSize = 12.sp) }
            }
        }
        CardSize.SMALL -> SmallNow(temp, now.text, range, onOpen) { WeatherIcon(now, isDay, size = 38.dp, description = null) }
    }
}

/** Il riquadro "Adesso", uguale nelle due modalità. */
@Composable
fun SmallNow(temp: String, words: String, range: String, onOpen: () -> Unit, icon: @Composable () -> Unit) {
    Tile("Adesso", Icons.Filled.Thermostat, onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(temp, color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light, maxLines = 1, style = Tabular, modifier = Modifier.weight(1f))
            icon()
        }
        Text(words, color = Palette.text, fontSize = 13.sp)
        Text(range, color = Palette.dim, fontSize = 13.sp)
    }
}

// ------------------------------------------------------------------ riquadri con un valore

/** Un valore di adesso: piccola il numero, media anche l'andamento delle prossime 24 ore, grande il grafico da leggere. */
@Composable
fun ValueCard(
    title: String, icon: ImageVector, size: CardSize, onOpen: () -> Unit, times: List<LocalDateTime>, series: List<ChartSeries>,
    leftMin: Double? = null, leftMax: Double? = null, value: @Composable () -> Unit,
) {
    val plot = series.any { s -> s.values.count { it != null } > 1 }
    when {
        size == CardSize.SMALL -> Tile(title, icon, onOpen) { value() }
        size == CardSize.WIDE -> GlassCard(padding = 14.dp, onClick = onOpen) {
            SectionTitle(title, icon, more = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(0.42f)) { value() }
                Spacer(Modifier.width(14.dp))
                if (plot) Column(Modifier.weight(0.58f)) {
                    TimeChart(times, series, height = 58.dp, leftMin = leftMin, leftMax = leftMax, mini = true)
                    MiniHours(times)
                }
                else Spacer(Modifier.weight(0.58f))
            }
        }
        else -> GlassCard(padding = 14.dp, onClick = onOpen) {
            SectionTitle(title, icon, more = true)
            value()
            if (plot) { Spacer(Modifier.height(12.dp)); TimeChart(times, series, height = 140.dp, leftMin = leftMin, leftMax = leftMax) }
        }
    }
}

/** Le ore sotto un grafico piccolo: inizio, metà e fine. */
@Composable
fun MiniHours(times: List<LocalDateTime>) {
    if (times.size < 3) return
    Row(Modifier.fillMaxWidth().padding(top = 2.dp).clearAndSetSemantics { }, Arrangement.SpaceBetween) {
        // Fino a domani bastano le ore; oltre servono i giorni.
        val days = Duration.between(times.first(), times.last()).toHours() > 30
        listOf(times.first(), times[times.size / 2], times.last()).forEachIndexed { i, t ->
            Text(if (days) t.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN) else if (i == 0) "Ora" else "ore ${t.hour}", color = Palette.dim, fontSize = 10.sp, maxLines = 1)
        }
    }
}

/** Alba e tramonto con il sole nel punto del cielo in cui si trova. */
@Composable
fun SunWide(f: Forecast, onOpen: () -> Unit) {
    val sr = f.daily.sunrise.getOrNull(0)
    val ss = f.daily.sunset.getOrNull(0)
    GlassCard(padding = 14.dp, onClick = onOpen) {
        SectionTitle("Sole", Icons.Filled.WbTwilight, more = true)
        val done = if (sr != null && ss != null) Duration.between(sr, f.localNow()).toMinutes().toFloat() / Duration.between(sr, ss).toMinutes().coerceAtLeast(1) else null
        Row(verticalAlignment = Alignment.Bottom) {
            SunTime("Alba", sr, TextAlign.Start)
            Canvas(Modifier.weight(1f).height(64.dp).padding(horizontal = 14.dp)) {
                val r = Size(size.width, (size.height - 8.dp.toPx()) * 2)
                val base = size.height - 2.dp.toPx()
                val top = Offset(0f, base - r.height / 2)
                val line = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                drawArc(Palette.faint, 180f, 180f, false, top, r, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))))
                drawLine(Palette.faint, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
                val k = done?.coerceIn(0f, 1f) ?: return@Canvas
                drawArc(Palette.sun.copy(alpha = 0.8f), 180f, 180f * k, false, top, r, style = line)
                val a = PI * (1 - k)
                if (done in 0f..1f) {
                    val at = Offset((size.width / 2 * (1 + cos(a))).toFloat(), (base - r.height / 2 * sin(a)).toFloat())
                    drawCircle(Palette.sun.copy(alpha = 0.3f), 9.dp.toPx(), at)
                    drawCircle(Palette.sun, 5.5.dp.toPx(), at)
                }
            }
            SunTime("Tramonto", ss, TextAlign.End)
        }
        if (sr != null && ss != null) {
            val light = Duration.between(sr, ss)
            val left = Duration.between(f.localNow(), ss)
            Text(
                "Luce ${light.toHours()}h ${light.toMinutes() % 60}m" + if (done != null && done in 0f..1f) " · ancora ${left.toHours()}h ${left.toMinutes() % 60}m" else "",
                color = Palette.dim, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SunTime(name: String, t: LocalDateTime?, align: TextAlign) {
    Column(Modifier.semantics(mergeDescendants = true) { }, horizontalAlignment = if (align == TextAlign.End) Alignment.End else Alignment.Start) {
        Text(name, color = Palette.dim, fontSize = 12.sp)
        Text(t?.format(hm) ?: "–", color = Palette.text, fontSize = 20.sp, maxLines = 1)
    }
}

// ------------------------------------------------------------------ ore e giorni

/** Le prossime ore in un riquadro: una ogni tre. */
@Composable
fun SmallHours(f: Forecast, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val scenes = LocalScenes.current
    val h = f.hourly
    Tile("Ore", Icons.Filled.Schedule, onOpen) {
        for (k in 1..4) {
            val i = f.nowIndex + k * 3
            val t = h.time.getOrNull(i) ?: break
            Line("%02d".format(t.hour), "ore ${t.hour}") {
                WeatherIcon(scenes.hour(f, i), (h.at("is_day", i) ?: 1.0) > 0.5, size = 22.dp)
                Text(u.t(h.at("temperature_2m", i)), color = Palette.text, fontSize = 15.sp, textAlign = TextAlign.End, maxLines = 1, style = Tabular, modifier = Modifier.widthIn(min = 40.dp))
            }
        }
    }
}

/** Sotto le ore, la curva della temperatura e la probabilità di pioggia. */
@Composable
fun HoursChart(f: Forecast, u: Units, modifier: Modifier) {
    val h = f.hourly
    val i0 = f.nowIndex
    val end = minOf(i0 + 25, h.time.size)
    TimeChart(
        h.time.subList(i0, end), listOf(
            ChartSeries("Temperatura", h["temperature_2m"].subList(i0, end).map { v -> v?.let { u.tc(it) } }, Palette.temp, fill = true, format = { "%.0f°".format(it) }),
            ChartSeries("Pioggia", h["precipitation_probability"].subList(i0, end), Palette.rain, rightAxis = true, dashed = true, format = { "%.0f%%".format(it) }),
        ), modifier, height = 130.dp, leftFormat = { "%.0f°".format(it) }, rightFormat = { "%.0f%%".format(it) }, rightMin = 0.0, rightMax = 100.0,
    )
}

/** I prossimi giorni in un riquadro. */
@Composable
fun SmallDays(f: Forecast, onDay: (Int) -> Unit) {
    val u = LocalUnits.current
    val scenes = LocalScenes.current
    val d = f.daily
    Tile("Giorni", Icons.Filled.CalendarMonth, { onDay(0) }) {
        for (i in 1..minOf(4, d.date.size - 1)) Line(short(f, i), dayName(d.date[i], f.currentTime.toLocalDate())) {
            WeatherIcon(scenes.day(f, i), true, size = 22.dp)
            Text(
                "${u.t(d.at("temperature_2m_max", i))} ${u.t(d.at("temperature_2m_min", i))}", color = Palette.text, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1, style = Tabular,
                modifier = Modifier.widthIn(min = 54.dp).semantics { contentDescription = "massima ${u.t(d.at("temperature_2m_max", i))}, minima ${u.t(d.at("temperature_2m_min", i))}" },
            )
        }
    }
}

@Composable
private fun Line(name: String, spoken: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Palette.dim, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f).semantics { contentDescription = spoken })
        content()
    }
}

private fun short(f: Forecast, i: Int): String = f.daily.date[i].dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).take(3).replaceFirstChar { it.uppercase() }

/** I prossimi giorni in fila, da scorrere come le ore. */
@Composable
fun DaysStrip(f: Forecast, onDay: (Int) -> Unit) {
    val u = LocalUnits.current
    val scenes = LocalScenes.current
    val d = f.daily
    GlassCard(padding = 0.dp) {
        SectionTitle("Prossimi ${d.date.size} giorni", Icons.Filled.CalendarMonth, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(bottom = 14.dp)) {
            items(d.date.indices.toList()) { i ->
                Column(
                    Modifier.widthIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).clickable { onDay(i) }.padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val p = d.at("precipitation_probability_max", i) ?: 0.0
                    Text(if (i == 0) "Oggi" else short(f, i), color = Palette.dim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.semantics { contentDescription = dayName(d.date[i], f.currentTime.toLocalDate()) })
                    Spacer(Modifier.height(6.dp))
                    WeatherIcon(scenes.day(f, i), true, size = 30.dp)
                    Text(if (p >= 20) "%.0f%%".format(p) else " ", color = Palette.rainText, fontSize = 11.sp, maxLines = 1)
                    Text(u.t(d.at("temperature_2m_max", i)), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.semantics { contentDescription = "massima ${u.t(d.at("temperature_2m_max", i))}" })
                    Text(u.t(d.at("temperature_2m_min", i)), color = Palette.dim, fontSize = 14.sp, maxLines = 1, modifier = Modifier.semantics { contentDescription = "minima ${u.t(d.at("temperature_2m_min", i))}" })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ le altre, in piccolo

/** Una frase sola in un riquadro. */
@Composable
fun SmallText(title: String, icon: ImageVector, onOpen: (() -> Unit)?, text: String, more: String? = null) {
    Tile(title, icon, onOpen) {
        Text(text, color = Palette.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        more?.let { Text(it, color = Palette.dim, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** Quanto la massima di oggi e quella dei prossimi giorni si staccano dalla norma. */
@Composable
fun SmallClimate(f: Forecast, climate: Climate, icon: ImageVector, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val gaps = f.daily.date.mapIndexedNotNull { i, date -> climate.forDate(date)?.let { n -> f.daily.at("temperature_2m_max", i)?.let { it - n.tmaxMean } } }
    Tile("Norma", icon, onOpen) {
        val today = gaps.firstOrNull()
        Box(Modifier.padding(vertical = 4.dp)) { if (today != null) AnomalyChip(today) else Text("–", color = Palette.text) }
        Text("La massima di oggi rispetto alla media", color = Palette.text, fontSize = 13.sp, lineHeight = 17.sp)
        if (gaps.size > 2) Text("In ${gaps.size} giorni ${"%+.0f°".format(u.deltaT(gaps.average())).replace("-0°", "±0°").replace("+0°", "±0°")}", color = Palette.dim, fontSize = 13.sp)
    }
}
