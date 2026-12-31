package it.cielo.meteo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Masks
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.ClimateStats
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.Insights
import it.cielo.meteo.data.Level
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.aqiLabel
import it.cielo.meteo.data.cardinal
import it.cielo.meteo.data.dayName
import it.cielo.meteo.data.uvLabel
import java.time.Duration
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val hm = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun SimpleScreen(
    f: Forecast,
    air: AirQuality?,
    climate: Climate?,
    contentPadding: PaddingValues,
    onOpen: (Metric, Int) -> Unit,
    onRadar: () -> Unit = {},
    onMoments: () -> Unit = {},
    extra: HomeExtra = HomeExtra(),
) {
    val draw = simpleCards(f, air, climate, onOpen, onRadar, onMoments, extra)

    Cards(14.dp, 16.dp, contentPadding) {
        val list = extra.cards ?: HomeCard.of(pro = false)
        // L'allerta sta subito sotto il tempo di adesso, se è in cima; altrimenti prima di tutto.
        val lead = if (list.firstOrNull() == HomeCard.NOW && extra.size(HomeCard.NOW) != CardSize.SMALL) 1 else 0
        cards(list.take(lead), extra.size, extra.onCards, draw)
        civilItem(extra)
        cards(list.drop(lead), extra.size, extra.onCards, draw)

        item("fine", full = true) { Footer(f, extra) }
    }
}

/** Come si disegna ogni scheda della modalità Semplice. */
@Composable
fun simpleCards(
    f: Forecast, air: AirQuality?, climate: Climate?, onOpen: (Metric, Int) -> Unit, onRadar: () -> Unit, onMoments: () -> Unit, extra: HomeExtra,
): DrawCard {
    val u = LocalUnits.current
    val h = f.hourly
    val i0 = f.nowIndex
    val scenes = LocalScenes.current
    val now = scenes.now(f)
    // Le prossime 24 ore, per i grafici dei riquadri.
    val end = minOf(i0 + 25, h.time.size)
    val day = h.time.subList(i0, end)
    fun next(name: String) = h[name].subList(i0, end)
    fun wind(name: String) = next(name).map { v -> v?.let { u.windValue(it) } }
    return { card, size ->
        when (card) {
            HomeCard.NOW -> item { NowCard(f, climate, size) { onOpen(Metric.OVERVIEW, 0) } }
            HomeCard.RAIN -> rainItem(f, extra, size, onRadar)
            HomeCard.BRIEF -> {
                if (size == CardSize.SMALL) item { SmallText("In breve", Icons.Filled.Lightbulb, { onOpen(Metric.OVERVIEW, 0) }, Insights.headline(f, u)) }
                else item {
                    GlassCard {
                        SectionTitle("In breve", Icons.Filled.Lightbulb, trailing = { ShareButton(f) })
                        Text(Insights.headline(f, u), color = Palette.text, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        Insights.simple(f, u, air, climate).let { if (size == CardSize.WIDE) it.take(2) else it }.forEach { ins ->
                            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                                Text(ins.icon, fontSize = 18.sp, modifier = Modifier.width(30.dp))
                                Text(ins.text, color = Palette.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                LevelDot(ins.level, Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            HomeCard.GROUND -> extra.shore?.takeIf { it.chosen }?.let { st -> item { GroundCard(st, size == CardSize.SMALL, extra.onGround) } }
            HomeCard.HOURS -> {
                if (size == CardSize.SMALL) item { SmallHours(f) { onOpen(Metric.TEMP, 0) } }
                else item {
                    GlassCard(padding = 0.dp) {
                        SectionTitle(
                            "Prossime 24 ore", Icons.Filled.Schedule, more = true,
                            modifier = Modifier.clickable { onOpen(Metric.TEMP, 0) }.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                        )
                        val range = (i0 until minOf(i0 + 25, h.time.size)).toList()
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                            items(range) { i ->
                                val t = h.time[i]
                                val prob = h.at("precipitation_probability", i) ?: 0.0
                                val day = f.daily.date.indexOf(t.toLocalDate()).coerceAtLeast(0)
                                Column(
                                    Modifier.widthIn(min = 58.dp).clickable { onOpen(Metric.TEMP, day) }.padding(horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(if (i == i0) "Ora" else t.format(DateTimeFormatter.ofPattern("HH")), color = Palette.dim, fontSize = 13.sp, modifier = Modifier.semantics { if (i != i0) contentDescription = "ore ${t.hour}" })
                                    Spacer(Modifier.height(6.dp))
                                    WeatherIcon(if (i == i0) now else scenes.hour(f, i), (h.at("is_day", i) ?: 1.0) > 0.5, size = 30.dp)
                                    Spacer(Modifier.height(6.dp))
                                    Text(u.t(h.at("temperature_2m", i)), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                    Text(if (prob >= 10) "%.0f%%".format(prob) else " ", color = Palette.rainText, fontSize = 11.sp, maxLines = 1, modifier = Modifier.rainChance(prob, 10))
                                }
                            }
                        }
                        if (size == CardSize.LARGE) HoursChart(f, u, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp))
                    }
                }
            }
            HomeCard.DAYS -> {
                if (size == CardSize.SMALL) item { SmallDays(f) { onOpen(Metric.OVERVIEW, it) } }
                else if (size == CardSize.WIDE) item { DaysStrip(f) { onOpen(Metric.OVERVIEW, it) } }
                else item {
                    GlassCard {
                        SectionTitle("Prossimi ${f.daily.date.size} giorni", Icons.Filled.CalendarMonth)
                        val d = f.daily
                        val absMin = d["temperature_2m_min"].filterNotNull().minOrNull() ?: 0.0
                        val absMax = d["temperature_2m_max"].filterNotNull().maxOrNull() ?: 1.0
                        val today = f.currentTime.toLocalDate()
                        if (f.trust.any { it != null }) Text(
                            "Sotto ogni giorno: quanto sono d'accordo le fonti.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp),
                        )
                        d.date.forEachIndexed { i, date ->
                            if (i > 0) Divider(color = Palette.faint.copy(alpha = 0.15f))
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpen(Metric.OVERVIEW, i) }.padding(vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1.25f)) {
                                    Text(dayName(date, today), color = Palette.text, fontWeight = FontWeight.Medium, maxLines = 1)
                                    f.trust.getOrNull(i)?.let { Text(it.label, color = it.color(), fontSize = 11.sp, maxLines = 1) }
                                }
                                WeatherIcon(scenes.day(f, i), true, size = 28.dp)
                                Box(Modifier.weight(0.8f), contentAlignment = Alignment.Center) {
                                    val p = d.at("precipitation_probability_max", i) ?: 0.0
                                    if (p >= 20) Text("%.0f%%".format(p), color = Palette.rainText, fontSize = 12.sp, maxLines = 1, modifier = Modifier.rainChance(p, 20))
                                }
                                Text(u.t(d.at("temperature_2m_min", i)), color = Palette.dim, modifier = Modifier.widthIn(min = 38.dp).semantics { contentDescription = "minima ${u.t(d.at("temperature_2m_min", i))}" }, textAlign = TextAlign.End, style = Tabular, maxLines = 1)
                                Spacer(Modifier.width(8.dp))
                                RangeBar(d.at("temperature_2m_min", i) ?: 0.0, d.at("temperature_2m_max", i) ?: 0.0, absMin, absMax, Modifier.weight(1.6f))
                                Spacer(Modifier.width(8.dp))
                                Text(u.t(d.at("temperature_2m_max", i)), color = Palette.text, modifier = Modifier.widthIn(min = 38.dp).semantics { contentDescription = "massima ${u.t(d.at("temperature_2m_max", i))}" }, style = Tabular, maxLines = 1)
                            }
                        }
                    }
                }
            }
            HomeCard.MOMENTS -> item { MomentsCard(f, extra.activities, extra.limits, extra.ground, size == CardSize.SMALL, onMoments) }
            HomeCard.YESTERDAY -> extra.yesterday?.let { y -> item(key = "ieri") { YesterdayCard(y, size == CardSize.SMALL) } }
            HomeCard.CLIMATE -> if (climate != null) item {
                if (size == CardSize.SMALL) SmallClimate(f, climate, Icons.Filled.BarChart) { onOpen(Metric.TEMP, 0) } else ClimateCard(f, climate, if (size == CardSize.WIDE) 3 else Int.MAX_VALUE) { onOpen(Metric.TEMP, it) }
            }
            HomeCard.WIND -> item {
                ValueCard("Vento", Icons.Filled.Air, size, { onOpen(Metric.WIND, 0) }, day, listOf(
                    ChartSeries("Vento", wind("wind_speed_10m"), Palette.wind, fill = true, format = { "%.0f ${u.wind.label}".format(it) }),
                    ChartSeries("Raffiche", wind("wind_gusts_10m"), Palette.gust, format = { "%.0f".format(it) }),
                ), leftMin = 0.0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BigValue(u.wNum(f.cur("wind_speed_10m")))
                            Text(u.wind.label, color = Palette.dim, fontSize = 12.sp)
                        }
                        Compass(f.cur("wind_direction_10m"), size = 52.dp)
                    }
                    Small("Da ${cardinal(f.cur("wind_direction_10m"))}")
                    Small("Raffiche ${u.w(f.cur("wind_gusts_10m"))}", dim = true)
                }
            }
            HomeCard.HUMIDITY -> item {
                ValueCard("Umidità", Icons.Filled.WaterDrop, size, { onOpen(Metric.HUMIDITY, 0) }, day,
                    listOf(ChartSeries("Umidità", next("relative_humidity_2m"), Palette.dew, fill = true, format = { "%.0f%%".format(it) })), leftMin = 0.0, leftMax = 100.0) {
                    BigValue("%.0f%%".format(f.cur("relative_humidity_2m") ?: 0.0))
                    Small(humidityFeel(f.cur("temperature_2m"), f.cur("relative_humidity_2m"), f.cur("dew_point_2m")))
                    Small("Rugiada ${u.t(f.cur("dew_point_2m"))}", dim = true)
                }
            }
            HomeCard.UV -> item {
                ValueCard("UV", Icons.Filled.WbSunny, size, { onOpen(Metric.UV, 0) }, day,
                    listOf(ChartSeries("Indice UV", next("uv_index"), Palette.sun, fill = true, format = { "%.1f".format(it) })), leftMin = 0.0, leftMax = maxOf(4.0, next("uv_index").maxOf { it ?: 0.0 })) {
                    val (txt, lvl) = uvLabel(f.daily.at("uv_index_max", 0))
                    BigValue("%.0f".format(f.cur("uv_index") ?: 0.0))
                    LevelLine(lvl, txt)
                    Small("Max oggi %.0f".format(f.daily.at("uv_index_max", 0) ?: 0.0), dim = true)
                }
            }
            HomeCard.AIR_NOW -> item {
                val ah = air?.hourly
                val a0 = ah?.indexOf(f.currentTime) ?: 0
                val hours = ah?.time?.let { it.subList(a0.coerceIn(0, it.size), minOf(a0 + 25, it.size)) }.orEmpty()
                ValueCard("Aria", Icons.Filled.Masks, size, { onOpen(Metric.AIR, 0) }, hours,
                    if (hours.isEmpty()) emptyList() else listOf(ChartSeries("Indice europeo", ah!!["european_aqi"].subList(a0, a0 + hours.size), Palette.warn, fill = true, format = { "%.0f".format(it) })), leftMin = 0.0) {
                    val aqi = air?.current?.get("european_aqi")
                    val (txt, lvl) = aqiLabel(aqi)
                    BigValue(aqi?.let { "%.0f".format(it) } ?: "–")
                    LevelLine(lvl, txt)
                    Small("Indice europeo", dim = true)
                }
            }
            HomeCard.SUN -> item {
                if (size == CardSize.WIDE) SunWide(f) { onOpen(Metric.UV, 0) }
                else Tile("Sole", Icons.Filled.WbTwilight, { onOpen(Metric.UV, 0) }) {
                    val sr = f.daily.sunrise.getOrNull(0)
                    val ss = f.daily.sunset.getOrNull(0)
                    Text("↑ ${sr?.format(hm) ?: "–"}", color = Palette.text, fontSize = 20.sp, maxLines = 1, modifier = Modifier.semantics { contentDescription = "alba ${sr?.format(hm) ?: "–"}" })
                    Text("↓ ${ss?.format(hm) ?: "–"}", color = Palette.text, fontSize = 20.sp, maxLines = 1, modifier = Modifier.semantics { contentDescription = "tramonto ${ss?.format(hm) ?: "–"}" })
                    if (sr != null && ss != null) {
                        val dl = Duration.between(sr, ss)
                        Small("Luce ${dl.toHours()}h ${dl.toMinutes() % 60}m", dim = true)
                    }
                }
            }
            HomeCard.PRESSURE -> item {
                ValueCard("Pressione", Icons.Filled.Compress, size, { onOpen(Metric.PRESSURE, 0) }, day,
                    listOf(ChartSeries("hPa", next("pressure_msl"), Palette.pressure, fill = true, format = { "%.0f hPa".format(it) }))) {
                    BigValue("%.0f".format(f.cur("pressure_msl") ?: 0.0))
                    Text("hPa", color = Palette.dim, fontSize = 12.sp)
                    Small(pressureTrend(f))
                }
            }
            HomeCard.POLLEN -> {
                if (air != null && Pollen.values().any { air.hourly?.has(it.key) == true }) item {
                    PollenCard(air, f.currentTime.toLocalDate(), extra.allergies, size == CardSize.SMALL, extra.onAllergy)
                }
            }
            else -> {}
        }
    }
}

/** Dove va la pressione rispetto a tre ore fa. */
fun pressureTrend(f: Forecast): String {
    val d = (f.cur("pressure_msl") ?: return "–") - (f.hourly.at("pressure_msl", (f.nowIndex - 3).coerceAtLeast(0)) ?: return "–")
    return when { d <= -1 -> "↘ In calo"; d >= 1 -> "↗ In aumento"; else -> "→ Stabile" }
}

private fun Modifier.rainChance(p: Double, min: Int): Modifier = semantics { if (p >= min) contentDescription = "pioggia %.0f%%".format(p) }

/** Previsione dei prossimi giorni a confronto con la media 1996-2025 dello stesso periodo. */
@Composable
fun ClimateCard(f: Forecast, climate: Climate, days: Int = Int.MAX_VALUE, onDay: (Int) -> Unit) {
    val u = LocalUnits.current
    val d = f.daily
    val today = f.currentTime.toLocalDate()
    GlassCard {
        SectionTitle("Rispetto alla norma", Icons.Filled.BarChart)
        Text(
            "Massime previste e media degli ultimi 30 anni (${climate.fromYear}-${climate.toYear}) per gli stessi giorni.",
            color = Palette.dim, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("Giorno", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.3f))
            Text("Prevista", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            Text("Media", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            Text("Differenza", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.2f), textAlign = TextAlign.End)
        }
        var fcSum = 0.0
        var normSum = 0.0
        d.date.forEachIndexed { i, date ->
            val n = climate.forDate(date) ?: return@forEachIndexed
            val mx = d.at("temperature_2m_max", i) ?: return@forEachIndexed
            fcSum += d.at("precipitation_sum", i) ?: 0.0
            normSum += n.precipMean
            if (i >= days) return@forEachIndexed
            val delta = mx - n.tmaxMean
            Row(
                Modifier.fillMaxWidth().clickable { onDay(i) }.padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(dayName(date, today), color = Palette.text, fontSize = 14.sp, modifier = Modifier.weight(1.3f), maxLines = 1)
                Text(u.t(mx), color = Palette.text, fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End, style = Tabular)
                Text(u.t(n.tmaxMean), color = Palette.dim, fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End, style = Tabular)
                Box(Modifier.weight(1.2f), contentAlignment = Alignment.CenterEnd) {
                    AnomalyChip(delta, mx > n.recordMax)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val ratio = if (normSum > 0.1) fcSum / normSum else null
        Text(
            "Pioggia prevista nei ${d.date.size} giorni: %.0f mm (media del periodo %.0f mm)".format(fcSum, normSum) +
                (ratio?.let { r -> when { r < 0.5 -> " · più secco del solito"; r > 1.5 -> " · più piovoso del solito"; else -> " · nella norma" } } ?: ""),
            color = Palette.dim, fontSize = 12.sp,
        )
    }
}

@Composable
fun AnomalyChip(deltaC: Double, record: Boolean = false) {
    val u = LocalUnits.current
    val d = u.deltaT(deltaC)
    val col = when {
        record -> Palette.danger
        d >= 5 -> Palette.danger
        d >= 2 -> Palette.warn
        d <= -5 -> androidx.compose.ui.graphics.Color(0xFF7FA8FF)
        d <= -2 -> Palette.info
        else -> Palette.good
    }
    Text(
        (if (record) "record " else "") + (if (abs(d) < 0.5) "±0°" else "%+.0f°".format(d)),
        color = col, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.background(col.copy(alpha = 0.15f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Due riquadri affiancati con la stessa altezza: quella del contenuto più lungo. */
@Composable
fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun Tile(title: String, icon: ImageVector, onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    GlassCard(Modifier.fillMaxHeight(), padding = 14.dp, onClick = onClick) {
        SectionTitle(title, icon, more = onClick != null)
        content()
    }
}

@Composable
private fun BigValue(text: String) {
    Text(text, color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light, maxLines = 1, style = Tabular)
}

@Composable
private fun Small(text: String, dim: Boolean = false) {
    Text(text, color = if (dim) Palette.dim else Palette.text, fontSize = 13.sp)
}

@Composable
private fun LevelLine(level: it.cielo.meteo.data.Level, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LevelDot(level); Spacer(Modifier.width(6.dp)); Text(text, color = Palette.text, fontSize = 13.sp)
    }
}

@Composable
fun Footer(f: Forecast, extra: HomeExtra) {
    val ago = (System.currentTimeMillis() - f.fetchedAtMillis) / 60_000
    val agoTxt = when {
        ago < 1 -> "adesso"
        ago < 60 -> "$ago min fa"
        else -> "${ago / 60} h fa"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        extra.onCards?.let {
            TextButton(onClick = { it(null) }) {
                Icon(Icons.Filled.Dashboard, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sistema le schede")
            }
            Text("Oppure tieni premuta una scheda: puoi spostarla e ingrandirla.", color = Palette.dim, fontSize = 12.sp)
        }
        Text(
            "Aggiornato $agoTxt${if (f.fromCache) " (dati salvati)" else ""} · ${f.sourceLabel}\n" +
                "Dati Open-Meteo.com (CC BY 4.0) e MET Norway (CC BY 4.0) · Clima: ERA5",
            color = Palette.dim.copy(alpha = 0.7f), fontSize = 11.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
    }
}
