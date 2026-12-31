package it.cielo.meteo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.CivilLevel
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.DaySpread
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.Insights
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.ProTab
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.aqiLabel
import it.cielo.meteo.data.cardinal
import it.cielo.meteo.data.dayName
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dh = DateTimeFormatter.ofPattern("EEE HH", Locale.ITALIAN)

/** Che cosa si confronta tra le fonti. */
enum class CompareVar(val label: String, val key: String) {
    TEMP("Temperatura", "temperature_2m"), RAIN("Pioggia", "precipitation"), WIND("Vento", "wind_speed_10m"), GUST("Raffiche", "wind_gusts_10m"),
    PRESSURE("Pressione", "pressure_msl"), HUMIDITY("Umidità", "relative_humidity_2m"), CLOUDS("Nubi", "cloud_cover");

    fun value(v: Double, u: Units): Double = when (this) { TEMP -> u.tc(v); WIND, GUST -> u.windValue(v); else -> v }
    fun text(shown: Double, u: Units): String = when (this) {
        TEMP -> "%.1f°".format(shown); RAIN -> "%.1f mm".format(shown); WIND, GUST -> "%.0f ${u.wind.label}".format(shown)
        PRESSURE -> "%.0f hPa".format(shown); HUMIDITY, CLOUDS -> "%.0f%%".format(shown)
    }
}

/** Quello che si è scelto nella Pro: resta uguale passando da una località all'altra. */
@Stable
class ProState {
    var tab by mutableStateOf(ProTab.NOW)
    var hours by mutableIntStateOf(48)
    var compare by mutableStateOf(CompareVar.TEMP)
    /** L'ora letta col dito: la stessa su tutti i grafici. */
    val cursor = ChartCursor()
}

@Composable
fun ProScreen(
    f: Forecast,
    air: AirQuality?,
    ens: Ensemble?,
    climate: Climate?,
    skill: Skill?,
    contentPadding: PaddingValues,
    onOpen: (Metric, Int) -> Unit,
    onRadar: () -> Unit = {},
    onMoments: () -> Unit = {},
    extra: HomeExtra = HomeExtra(),
    pro: ProState = remember { ProState() },
) {
    val draw = proCards(f, air, ens, climate, skill, pro, onOpen, onRadar, onMoments, extra)
    Column {
        ProTabs(pro.tab) { pro.tab = it }
        // Ogni pagina ricomincia dall'alto, con un elenco suo, ed entra dal lato della sua linguetta.
        AnimatedContent(pro.tab, transitionSpec = { Motion.side(targetState.ordinal - initialState.ordinal) }, label = "pagina") { tab ->
            val list = (extra.cards ?: HomeCard.of(pro = true)).filter { it.tab == tab }
            Column {
                if (tab == ProTab.CHARTS || tab == ProTab.COMPARE) Hours(pro)
                Cards(12.dp, 12.dp, contentPadding) {
                    if (tab == ProTab.NOW || (extra.civil?.worst ?: CivilLevel.NONE) > CivilLevel.NONE) civilItem(extra)
                    cards(list, extra.size, extra.onCards, draw)
                    if (list.isEmpty()) item("vuota", full = true) {
                        Text("Hai tolto tutte le schede di questa pagina.", color = Palette.dim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
                    }
                    item("fine", full = true) { Footer(f, extra) }
                }
            }
        }
    }
}

/** Le pagine della Pro, sempre in vista. */
@Composable
fun ProTabs(now: ProTab, onPick: (ProTab) -> Unit) {
    val density = LocalDensity.current
    val size = (14f * minOf(density.fontScale, 1.15f) / density.fontScale).sp
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup().slider(now.ordinal, ProTab.values().size, Palette.info, line = 2.dp)) {
        ProTab.values().forEach { t ->
            val on = t == now
            Column(Modifier.weight(1f).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).selectable(selected = on, role = Role.Tab) { onPick(t) }.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t.label, color = if (on) Palette.text else Palette.dim, fontSize = size, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(Palette.faint.copy(alpha = 0.12f)))
            }
        }
    }
}

@Composable
private fun Hours(pro: ProState) {
    Box(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp)) {
        Choice(listOf(24, 48, 168), pro.hours, { if (it == 168) "7 giorni" else "$it ore" }) { pro.hours = it }
    }
}

/** Come si disegna ogni scheda della modalità Pro. */
@Composable
fun proCards(
    f: Forecast, air: AirQuality?, ens: Ensemble?, climate: Climate?, skill: Skill?, pro: ProState,
    onOpen: (Metric, Int) -> Unit, onRadar: () -> Unit, onMoments: () -> Unit, extra: HomeExtra,
): DrawCard {
    val u = LocalUnits.current
    val h = f.hourly
    val i0 = f.nowIndex
    val hours = pro.hours

    val from = (i0 - 3).coerceAtLeast(0)
    val to = minOf(i0 + hours, h.time.size)
    val times = h.time.subList(from, to)
    fun s(name: String) = h[name].subList(from, to)
    fun sT(name: String) = s(name).map { v -> v?.let { u.tc(it) } }
    fun sW(name: String) = s(name).map { v -> v?.let { u.windValue(it) } }
    fun now(name: String, text: (Double) -> String) = (f.cur(name) ?: h.at(name, i0))?.let(text) ?: "–"

    return { card, size ->
        when (card) {
            HomeCard.RAIN -> rainItem(f, extra, size, onRadar)
            HomeCard.ANALYSIS -> item {
                val sky = WeatherCodes.sky(f.cur("weather_code")?.toInt()); val lit = (f.cur("is_day") ?: 1.0) > 0.5
                if (size == CardSize.SMALL) SmallNow(
                    u.t1(f.cur("temperature_2m")), WeatherCodes.describe(f.cur("weather_code")?.toInt()), "Max ${u.t(f.daily.at("temperature_2m_max", 0))}  Min ${u.t(f.daily.at("temperature_2m_min", 0))}",
                    { onOpen(Metric.OVERVIEW, 0) },
                ) { WeatherIcon(sky, lit, size = 34.dp, description = null) }
                else GlassCard {
                    SectionTitle("Adesso in cifre · ${f.currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))}", Icons.Filled.Science) {
                        Text(f.elevation?.let { "%.0f m s.l.m.".format(it) } ?: "", color = Palette.dim, fontSize = 11.sp)
                        ShareButton(f)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WeatherIcon(sky, lit, size = 52.dp, description = null)
                        Spacer(Modifier.width(12.dp))
                        Text(u.t1(f.cur("temperature_2m")), color = Palette.text, fontSize = 40.sp, fontWeight = FontWeight.Light, style = Tabular)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${WeatherCodes.describe(f.cur("weather_code")?.toInt())} · WMO ${f.cur("weather_code")?.toInt() ?: "–"}", color = Palette.text, fontSize = 13.sp)
                            Text("Max ${u.t(f.daily.at("temperature_2m_max", 0))}  Min ${u.t(f.daily.at("temperature_2m_min", 0))}", color = Palette.dim, fontSize = 13.sp)
                            Text("Pioggia ${now("precipitation") { "%.1f mm/h".format(it) }}" + (f.seenAt?.let { " · radar ${RadarText.clock(it)}" } ?: ""), color = Palette.dim, fontSize = 13.sp)
                        }
                    }
                }
            }
            HomeCard.PRO_HUMID -> item {
                val t = f.cur("temperature_2m"); val td = f.cur("dew_point_2m")
                Values("Umidità", Icons.Filled.WaterDrop, size, { onOpen(Metric.HUMIDITY, 0) }, listOf(
                    "Relativa" to now("relative_humidity_2m") { "%.0f %%".format(it) },
                    "Percepita" to u.t1(f.cur("apparent_temperature")),
                    "Rugiada" to u.t1(td),
                    "Spread" to if (t != null && td != null) "%.1f°".format(u.deltaT(t - td)) else "–",
                ))
            }
            HomeCard.PRO_WIND -> item {
                Values("Vento", Icons.Filled.Air, size, { onOpen(Metric.WIND, 0) }, listOf(
                    "Da" to now("wind_direction_10m") { "${cardinal(it)} %.0f°".format(it) },
                    "10 m" to u.w(f.cur("wind_speed_10m")),
                    "Raffiche" to u.w(f.cur("wind_gusts_10m")),
                    "80 m" to u.w(h.at("wind_speed_80m", i0)),
                    "120 m" to u.w(h.at("wind_speed_120m", i0)),
                ))
            }
            HomeCard.PRO_CLOUDS -> item {
                Values("Nubi", Icons.Filled.Cloud, size, { onOpen(Metric.CLOUDS, 0) }, listOf(
                    "Totali" to now("cloud_cover") { "%.0f %%".format(it) },
                    "Basse" to now("cloud_cover_low") { "%.0f %%".format(it) },
                    "Medie" to now("cloud_cover_mid") { "%.0f %%".format(it) },
                    "Alte" to now("cloud_cover_high") { "%.0f %%".format(it) },
                    "Visibilità" to now("visibility") { if (it >= 10000) "%.0f km".format(it / 1000) else "%.1f km".format(it / 1000) },
                ))
            }
            HomeCard.PRO_PRESSURE -> item {
                fun ago(k: Int) = f.cur("pressure_msl")?.let { p -> h.at("pressure_msl", i0 - k)?.let { "%+.1f".format(p - it) } } ?: "–"
                Values("Pressione", Icons.Filled.Compress, size, { onOpen(Metric.PRESSURE, 0) }, listOf(
                    "hPa" to now("pressure_msl") { "%.1f".format(it) },
                    "Ultime 3 ore" to ago(3),
                    "Prossime 24" to (f.cur("pressure_msl")?.let { p -> h.at("pressure_msl", i0 + 24)?.let { "%+.1f".format(it - p) } } ?: "–"),
                    "Indice UV" to now("uv_index") { "%.1f".format(it) },
                ))
            }
            HomeCard.PRO_STORM -> item {
                val cape = h.at("cape", i0)
                Values("Temporali", Icons.Filled.Bolt, size, null, listOf(
                    "CAPE" to (cape?.let { "%.0f J/kg".format(it) } ?: "–"),
                    "CIN" to now("convective_inhibition") { "%.0f J/kg".format(it) },
                    "Lifted Index" to now("lifted_index") { "%.1f".format(it) },
                    "Strato limite" to now("boundary_layer_height") { "%.0f m".format(it) },
                ), cape?.let { when { it >= 1000 -> Palette.danger; it >= 300 -> Palette.warn; else -> null } })
            }
            HomeCard.PRO_UPPER -> item {
                Values("In quota", Icons.Filled.Terrain, size, null, listOf(
                    "Zero termico" to now("freezing_level_height") { "%.0f m".format(it) },
                    "T 850 hPa" to u.t1(h.at("temperature_850hPa", i0)),
                    "T 500 hPa" to u.t1(h.at("temperature_500hPa", i0)),
                    "Z 500 hPa" to now("geopotential_height_500hPa") { "%.0f m".format(it) },
                ))
            }
            HomeCard.GROUND -> extra.shore?.takeIf { it.chosen }?.let { st -> item { GroundCard(st, size == CardSize.SMALL, extra.onGround) } }
            HomeCard.WORDS -> {
                item {
                    GlassCard {
                        SectionTitle("Analisi meteorologica", Icons.Filled.Insights)
                        Insights.pro(f, u, ens, climate).let { if (size == CardSize.WIDE) it.take(3) else it }.forEach { ins ->
                            Row(Modifier.padding(vertical = 5.dp)) {
                                Box(Modifier.padding(top = 6.dp, end = 10.dp)) { LevelDot(ins.level) }
                                Text(ins.text, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            HomeCard.CH_TEMP -> item {
                ChartCard("Temperatura", "Temperatura", size, u.t1(f.cur("temperature_2m")), times, { onOpen(Metric.TEMP, 0) }) { tall, mini ->
                    TimeChart(
                        times, listOfNotNull(
                            if (h.has("temperature_2m_models_max")) ChartSeries("Forbice fonti", sT("temperature_2m_models_max"), Palette.temp, kind = SeriesKind.BAND, lower = sT("temperature_2m_models_min"), format = { "%.0f°".format(it) }) else null,
                            ChartSeries("T", sT("temperature_2m"), Palette.temp, fill = !h.has("temperature_2m_models_max"), format = { "%.1f°".format(it) }),
                            ChartSeries("Td", sT("dew_point_2m"), Palette.dew, format = { "%.1f°".format(it) }),
                            ChartSeries("Percepita", sT("apparent_temperature"), Palette.feels, dashed = true, format = { "%.1f°".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftFormat = { "%.0f°".format(it) }, zeroLine = true,
                    )
                }
            }
            HomeCard.CH_RAIN -> item {
                ChartCard("Precipitazioni", "Pioggia", size, now("precipitation") { "%.1f mm".format(it) }, times, { onOpen(Metric.RAIN, 0) }) { tall, mini ->
                    TimeChart(
                        times, listOf(
                            ChartSeries("mm/h", s("precipitation"), Palette.rain, kind = SeriesKind.BAR, format = { "%.1f mm".format(it) }),
                            ChartSeries("Probabilità", s("precipitation_probability"), Palette.info.copy(alpha = 0.8f), rightAxis = true, dashed = true, format = { "%.0f%%".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftFormat = { "%.1f".format(it) }, rightFormat = { "%.0f%%".format(it) },
                        leftMax = maxOf(2.0, (s("precipitation").filterNotNull().maxOrNull() ?: 0.0) * 1.1), rightMin = 0.0, rightMax = 100.0,
                    )
                }
            }
            HomeCard.CH_PRESSURE -> item {
                ChartCard("Pressione al livello del mare", "Pressione", size, now("pressure_msl") { "%.0f hPa".format(it) }, times, { onOpen(Metric.PRESSURE, 0) }) { tall, mini ->
                    TimeChart(
                        times, listOf(ChartSeries("hPa", s("pressure_msl"), Palette.pressure, fill = true, format = { "%.1f hPa".format(it) })),
                        now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini,
                    )
                }
            }
            HomeCard.CH_WIND -> item {
                ChartCard("Vento (${u.wind.label})", "Vento", size, u.w(f.cur("wind_speed_10m")), times, { onOpen(Metric.WIND, 0) }) { tall, mini ->
                    TimeChart(
                        times, listOf(
                            ChartSeries("Medio 10 m", sW("wind_speed_10m"), Palette.wind, fill = true, format = { "%.0f".format(it) }),
                            ChartSeries("Raffiche", sW("wind_gusts_10m"), Palette.gust, format = { "%.0f".format(it) }),
                            ChartSeries("120 m", sW("wind_speed_120m"), Palette.info, dashed = true, format = { "%.0f".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftMin = 0.0,
                    )
                    if (mini) return@ChartCard
                    // direzione ogni 3 ore
                    val step = if (hours > 48) 12 else 3
                    Row(Modifier.fillMaxWidth().padding(start = 34.dp, end = 8.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        times.indices.filter { it % step == 0 }.forEach { i ->
                            WindArrow(s("wind_direction_10m")[i], size = 12.dp, color = Palette.dim)
                        }
                    }
                }
            }
            HomeCard.CH_CLOUDS -> item {
                ChartCard("Nuvolosità per livello (%)", "Nuvole", size, now("cloud_cover") { "%.0f%%".format(it) }, times, { onOpen(Metric.CLOUDS, 0) }) { tall, mini ->
                    TimeChart(
                        times, listOf(
                            ChartSeries("Bassa", s("cloud_cover_low"), Palette.low, fill = true, format = { "%.0f%%".format(it) }),
                            ChartSeries("Media", s("cloud_cover_mid"), Palette.mid, format = { "%.0f%%".format(it) }),
                            ChartSeries("Alta", s("cloud_cover_high"), Palette.high, dashed = true, format = { "%.0f%%".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftMin = 0.0, leftMax = 100.0,
                    )
                }
            }
            HomeCard.CH_STORM -> item {
                ChartCard("Convezione: CAPE e Lifted Index", "CAPE", size, now("cape") { "%.0f J/kg".format(it) }, times) { tall, mini ->
                    TimeChart(
                        times, listOf(
                            ChartSeries("CAPE J/kg", s("cape"), Palette.bolt, fill = true, format = { "%.0f".format(it) }),
                            ChartSeries("LI", s("lifted_index"), Palette.danger, rightAxis = true, format = { "%.1f".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftMin = 0.0, rightFormat = { "%.0f".format(it) },
                    )
                }
            }
            HomeCard.CH_UPPER -> item {
                ChartCard("Quota: zero termico e T850", "Zero termico", size, now("freezing_level_height") { "%.0f m".format(it) }, times) { tall, mini ->
                    TimeChart(
                        times, listOf(
                            ChartSeries("Zero termico m", s("freezing_level_height"), Palette.snow, fill = true, format = { "%.0f m".format(it) }),
                            ChartSeries("T850", sT("temperature_850hPa"), Palette.temp, rightAxis = true, format = { "%.1f°".format(it) }),
                        ), now = f.currentTime, cursor = pro.cursor, height = tall, mini = mini, leftMin = 0.0, rightFormat = { "%.0f°".format(it) },
                    )
                }
            }
            HomeCard.SOURCES -> item { SourcesCard(f, ens, pro, size == CardSize.LARGE) }
            HomeCard.YESTERDAY -> extra.yesterday?.let { y -> item { YesterdayCard(y, size == CardSize.SMALL) } }
            HomeCard.SKILL -> if (skill != null) item { SkillCard(skill) }
            HomeCard.CLIMATE -> {
                if (climate != null) item {
                    val d = f.daily
                    val days = d.date.indices.filter { climate.forDate(d.date[it]) != null }
                    if (size == CardSize.SMALL) SmallClimate(f, climate, Icons.Filled.ShowChart) { onOpen(Metric.TEMP, 0) }
                    else if (days.size >= 3) GlassCard(padding = 12.dp) {
                        SectionTitle("Anomalie rispetto al clima ${climate.fromYear}-${climate.toYear}", Icons.Filled.ShowChart)
                        val cds = days.map { climate.forDate(d.date[it])!! }
                        TimeChart(
                            days.map { d.date[it].atTime(12, 0) },
                            listOf(
                                ChartSeries("Tmax normale 10-90%", cds.map { u.tc(it.tmaxP90) }, Palette.temp, kind = SeriesKind.BAND, lower = cds.map { u.tc(it.tmaxP10) }, format = { "%.0f°".format(it) }),
                                ChartSeries("Tmin normale 10-90%", cds.map { u.tc(it.tminP90) }, Palette.dew, kind = SeriesKind.BAND, lower = cds.map { u.tc(it.tminP10) }, format = { "%.0f°".format(it) }),
                                ChartSeries("Tmax media", cds.map { u.tc(it.tmaxMean) }, Palette.temp.copy(alpha = 0.7f), dashed = true, format = { "%.1f°".format(it) }),
                                ChartSeries("Tmin media", cds.map { u.tc(it.tminMean) }, Palette.dew.copy(alpha = 0.7f), dashed = true, format = { "%.1f°".format(it) }),
                                ChartSeries("Tmax prevista", days.map { d.at("temperature_2m_max", it)?.let(u::tc) }, Palette.temp, format = { "%.1f°".format(it) }),
                                ChartSeries("Tmin prevista", days.map { d.at("temperature_2m_min", it)?.let(u::tc) }, Palette.dew, format = { "%.1f°".format(it) }),
                            ),
                            height = 220.dp, leftFormat = { "%.0f°".format(it) }, daily = true,
                        )
                        if (size == CardSize.WIDE) return@GlassCard
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth()) {
                            listOf("Giorno" to 1.3f, "Tmax" to 0.8f, "Δ" to 0.9f, "Tmin" to 0.8f, "Δ" to 0.9f, "Record" to 1.3f).forEach { (l, w) ->
                                Text(l, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(w), textAlign = if (l == "Giorno") TextAlign.Start else TextAlign.End)
                            }
                        }
                        days.forEachIndexed { k, i ->
                            val c = cds[k]
                            val mx = d.at("temperature_2m_max", i)
                            val mn = d.at("temperature_2m_min", i)
                            Row(Modifier.fillMaxWidth().clickable { onOpen(Metric.TEMP, i) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it.cielo.meteo.data.dayName(d.date[i], f.currentTime.toLocalDate()), color = Palette.text, fontSize = 12.sp, modifier = Modifier.weight(1.3f), maxLines = 1)
                                Text(u.t(mx), color = Palette.text, fontSize = 12.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End, style = Tabular)
                                Text(mx?.let { "%+.1f".format(u.deltaT(it - c.tmaxMean)) } ?: "–", color = mx?.let { anomalyColor(it - c.tmaxMean) } ?: Palette.dim, fontSize = 12.sp, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End, style = Tabular)
                                Text(u.t(mn), color = Palette.text, fontSize = 12.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End, style = Tabular)
                                Text(mn?.let { "%+.1f".format(u.deltaT(it - c.tminMean)) } ?: "–", color = mn?.let { anomalyColor(it - c.tminMean) } ?: Palette.dim, fontSize = 12.sp, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End, style = Tabular)
                                Text("${u.t(c.recordMax)} '%02d".format(c.recordMaxYear % 100), color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.3f), textAlign = TextAlign.End, style = Tabular, maxLines = 1)
                            }
                        }
                        Text("Δ = differenza dalla media 30 anni. Record = massima più alta in quella settimana dell'anno (anno).", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            HomeCard.AIR -> {
                if (air != null) item {
                    val c = air.current
                    val (lab, lvl) = aqiLabel(c["european_aqi"])
                    if (size == CardSize.SMALL) SmallText("Aria", Icons.Filled.LocalFlorist, { onOpen(Metric.AIR, 0) }, "EAQI ${c["european_aqi"]?.let { "%.0f".format(it) } ?: "–"} · $lab", c["pm2_5"]?.let { "PM2.5 %.0f µg/m³".format(it) })
                    else GlassCard {
                        SectionTitle("Qualità dell'aria e pollini", Icons.Filled.LocalFlorist)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c["european_aqi"]?.let { "%.0f".format(it) } ?: "–", color = lvl.color(), fontSize = 30.sp, fontWeight = FontWeight.Light)
                            Spacer(Modifier.width(10.dp))
                            Column { Text("EAQI · $lab", color = Palette.text); Text("Indice europeo della qualità dell'aria", color = Palette.dim, fontSize = 11.sp) }
                        }
                        Spacer(Modifier.height(8.dp))
                        val pol = listOf(
                            "PM2.5" to "pm2_5", "PM10" to "pm10", "NO₂" to "nitrogen_dioxide",
                            "O₃" to "ozone", "SO₂" to "sulphur_dioxide", "CO" to "carbon_monoxide",
                        ).map { (l, k) -> l to (c[k]?.let { "%.0f µg/m³".format(it) } ?: "–") }
                        pol.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { row.forEach { (k, v) -> KeyValue(k, v, Modifier.weight(1f)) } }
                        }
                        val pollen = Pollen.values().toList()
                        if (pollen.any { c[it.key] != null }) {
                            Spacer(Modifier.height(8.dp))
                            Text("Pollini (granuli/m³)", color = Palette.dim, fontSize = 12.sp)
                            pollen.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    row.forEach { p ->
                                        val v = c[p.key]
                                        val col = v?.let { p.amount(it).level.color() } ?: Palette.dim
                                        KeyValue(p.label, v?.let { "%.0f".format(it) } ?: "–", Modifier.weight(1f), valueColor = col)
                                    }
                                }
                            }
                        }
                        air.hourly?.let { ah ->
                            val a0 = ah.indexOf(f.currentTime)
                            val a1 = minOf(a0 + 72, ah.time.size)
                            if (a1 - a0 > 2) {
                                Spacer(Modifier.height(10.dp))
                                TimeChart(
                                    ah.time.subList(a0, a1), listOf(
                                        ChartSeries("PM2.5", ah["pm2_5"].subList(a0, a1), Palette.warn, format = { "%.0f".format(it) }),
                                        ChartSeries("PM10", ah["pm10"].subList(a0, a1), Palette.mid, format = { "%.0f".format(it) }),
                                        ChartSeries("O₃", ah["ozone"].subList(a0, a1), Palette.info, dashed = true, format = { "%.0f".format(it) }),
                                    ), height = 130.dp, now = f.currentTime, leftMin = 0.0,
                                )
                            }
                        }
                    }
                }
            }
            HomeCard.PRO_DAYS -> item { DaysTable(f, ens) { onOpen(Metric.OVERVIEW, it) } }
            HomeCard.TABLE -> {
                item {
                    GlassCard(padding = 12.dp) {
                        val rows = if (size == CardSize.LARGE) 48 else 12
                        SectionTitle("Tabella oraria · $rows h", Icons.Filled.TableChart)
                        val cols: List<Pair<String, Dp>> = listOf(
                            "Ora" to 52.dp, "" to 30.dp, "T" to 44.dp, "Td" to 44.dp, "UR" to 40.dp, "mm" to 40.dp, "%" to 36.dp,
                            "Vento" to 70.dp, "Raff" to 40.dp, "hPa" to 52.dp, "Nubi" to 40.dp, "Vis km" to 48.dp, "CAPE" to 46.dp, "0°C m" to 52.dp,
                        )
                        Column(Modifier.horizontalScroll(rememberScrollState())) {
                            Row { cols.forEach { (l, w) -> Text(l, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.width(w), textAlign = TextAlign.Center) } }
                            for (i in i0 until minOf(i0 + rows, h.time.size)) {
                                val time = h.time[i]
                                val prob = h.at("precipitation_probability", i) ?: 0.0
                                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Cell(time.format(dh).replaceFirstChar { it.uppercase() }, 52.dp, Palette.dim, if (time.hour == 0) FontWeight.Bold else FontWeight.Normal)
                                    Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                                        WeatherIcon(WeatherCodes.sky(h.at("weather_code", i)?.toInt()), (h.at("is_day", i) ?: 1.0) > 0.5, size = 20.dp)
                                    }
                                    Cell(u.t1(h.at("temperature_2m", i)), 44.dp, tempColor(h.at("temperature_2m", i) ?: 10.0))
                                    Cell(u.t1(h.at("dew_point_2m", i)), 44.dp)
                                    Cell("%.0f".format(h.at("relative_humidity_2m", i) ?: 0.0), 40.dp)
                                    val mm = h.at("precipitation", i) ?: 0.0
                                    Cell(if (mm > 0) "%.1f".format(mm) else "·", 40.dp, if (mm > 0) Palette.rain else Palette.dim)
                                    Cell("%.0f".format(prob), 36.dp, if (prob >= 50) Palette.rain else Palette.dim)
                                    Row(Modifier.width(70.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                        WindArrow(h.at("wind_direction_10m", i), size = 11.dp, color = Palette.dim)
                                        Spacer(Modifier.width(3.dp))
                                        Text("${cardinal(h.at("wind_direction_10m", i))} ${u.wNum(h.at("wind_speed_10m", i))}", color = Palette.text, fontSize = 12.sp, style = Tabular)
                                    }
                                    val g = h.at("wind_gusts_10m", i) ?: 0.0
                                    Cell(u.wNum(g), 40.dp, if (g >= 50) Palette.warn else Palette.text)
                                    Cell("%.0f".format(h.at("pressure_msl", i) ?: 0.0), 52.dp)
                                    Cell("%.0f".format(h.at("cloud_cover", i) ?: 0.0), 40.dp)
                                    Cell(h.at("visibility", i)?.let { "%.0f".format(it / 1000) } ?: "–", 48.dp)
                                    val cape = h.at("cape", i) ?: 0.0
                                    Cell("%.0f".format(cape), 46.dp, when { cape >= 1000 -> Palette.danger; cape >= 300 -> Palette.warn; else -> Palette.text })
                                    Cell(h.at("freezing_level_height", i)?.let { "%.0f".format(it) } ?: "–", 52.dp)
                                }
                            }
                        }
                    }
                }
            }
            HomeCard.MOMENTS -> item { MomentsCard(f, extra.activities, extra.limits, extra.ground, size == CardSize.SMALL, onMoments) }
            else -> {}
        }
    }
}

/** Un gruppo di valori di adesso: in colonna nella mezza riga, a coppie sulla riga intera. */
@Composable
private fun Values(title: String, icon: ImageVector, size: CardSize, onClick: (() -> Unit)?, rows: List<Pair<String, String>>, first: Color? = null) {
    Tile(title, icon, onClick) {
        rows.withIndex().chunked(if (size == CardSize.SMALL) 1 else 2).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                line.forEach { (i, x) -> KeyValue(x.first, x.second, Modifier.weight(1f), valueColor = first.takeIf { i == 0 } ?: Palette.text) }
                if (line.size == 1 && size != CardSize.SMALL) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Una grandezza vista da tutte le fonti, e quanta pioggia sommano. */
@Composable
private fun SourcesCard(f: Forecast, ens: Ensemble?, pro: ProState, all: Boolean) {
    val u = LocalUnits.current
    val what = pro.compare
    GlassCard(padding = 12.dp) {
        SectionTitle("Confronto tra le fonti", Icons.Filled.Layers)
        if (ens == null) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Palette.info, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
            return@GlassCard
        }
        ChipRow(CompareVar.values().toList(), { it.label }, { it == what }) { pro.compare = it }
        Spacer(Modifier.height(6.dp))
        val start = ens.time.indexOfFirst { !it.isBefore(f.currentTime.withMinute(0)) }.coerceAtLeast(0)
        val end = minOf(start + pro.hours, ens.time.size)
        val series = remember(ens, what, u, start, end) {
            ens.members.mapNotNull { m ->
                val v = m.data[what.key]?.subList(start, end)?.takeIf { l -> l.any { it != null } } ?: return@mapNotNull null
                ChartSeries(m.source.label, v.map { x -> x?.let { what.value(it, u) } }, Color(m.source.color), format = { what.text(it, u) })
            }
        }
        if (series.isEmpty()) Text("Nessuna fonte dà questo valore.", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 24.dp))
        else TimeChart(
            ens.time.subList(start, end), series, now = f.currentTime, height = 220.dp, cursor = pro.cursor,
            leftFormat = { if (what == CompareVar.RAIN) "%.1f".format(it) else if (what == CompareVar.TEMP) "%.0f°".format(it) else "%.0f".format(it) },
            leftMin = if (what == CompareVar.TEMP || what == CompareVar.PRESSURE) null else 0.0,
            leftMax = if (what == CompareVar.HUMIDITY || what == CompareVar.CLOUDS) 100.0 else null,
        )
        if (!all) return@GlassCard
        Spacer(Modifier.height(12.dp))
        Text("Pioggia cumulata prevista (mm)", color = Palette.dim, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("Fonte", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.6f))
            listOf("24 h", "72 h", "7 gg").forEach { Text(it, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End) }
        }
        ens.members.forEach { m ->
            val p = m.data["precipitation"] ?: return@forEach
            fun sum(hh: Int): String {
                val sl = p.subList(start, minOf(start + hh, p.size))
                // se la fonte non copre tutto l'intervallo il totale sarebbe falsato
                return if (sl.count { it != null } < hh * 0.9) "–" else "%.1f".format(sl.sumOf { it ?: 0.0 })
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1.6f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(Color(m.source.color), RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(m.source.label, color = Palette.text, fontSize = 13.sp, maxLines = 1)
                        Text(m.source.origin, color = Palette.dim, fontSize = 10.sp, maxLines = 1)
                    }
                }
                listOf(24, 72, 168).forEach {
                    Text(sum(it), color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End, style = Tabular)
                }
            }
        }
        Text(
            "${ens.members.size} fonti. I modelli ad alta risoluzione (ICON-2I, AROME, Harmonie, MeteoSwiss) coprono solo i primi 2-5 giorni: \"–\" quando non coprono tutto il periodo.",
            color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** I giorni in cifre: per le massime anche quanto si allargano le fonti. */
@Composable
private fun DaysTable(f: Forecast, ens: Ensemble?, onDay: (Int) -> Unit) {
    val u = LocalUnits.current
    val d = f.daily
    val today = f.currentTime.toLocalDate()
    val spread = remember(ens, d) { d.date.map { DaySpread.max(ens, it) } }
    GlassCard(padding = 12.dp) {
        SectionTitle("Tabella dei giorni", Icons.Filled.CalendarMonth)
        val cols = listOf("Giorno" to 74.dp, "" to 34.dp, "Min" to 42.dp, "Max" to 42.dp, "Max fonti" to 74.dp, "mm" to 46.dp, "%" to 40.dp, "Vento" to 50.dp, "Raff" to 46.dp, "Da" to 40.dp, "UV" to 36.dp, "Previsione" to 84.dp)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row { cols.forEach { (l, w) -> Text(l, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.width(w), textAlign = if (l == "Giorno") TextAlign.Start else TextAlign.Center) } }
            d.date.forEachIndexed { i, date ->
                Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onDay(i) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayName(date, today), color = Palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(74.dp))
                    Box(Modifier.width(34.dp), Alignment.Center) { WeatherIcon(WeatherCodes.sky(d.at("weather_code", i)?.toInt()), true, size = 22.dp) }
                    Cell(u.t(d.at("temperature_2m_min", i)), 42.dp, tempColor(d.at("temperature_2m_min", i) ?: 10.0))
                    Cell(u.t(d.at("temperature_2m_max", i)), 42.dp, tempColor(d.at("temperature_2m_max", i) ?: 10.0))
                    Cell(spread[i]?.let { (lo, hi) -> "${u.t(lo)} – ${u.t(hi)}" } ?: "–", 74.dp, Palette.dim)
                    val mm = d.at("precipitation_sum", i) ?: 0.0
                    Cell(if (mm >= 0.1) "%.1f".format(mm) else "·", 46.dp, if (mm >= 0.1) Palette.rainText else Palette.dim)
                    val p = d.at("precipitation_probability_max", i)
                    Cell(p?.let { "%.0f".format(it) } ?: "–", 40.dp, if ((p ?: 0.0) >= 50) Palette.rainText else Palette.dim)
                    Cell(u.wNum(d.at("wind_speed_10m_max", i)), 50.dp)
                    val g = d.at("wind_gusts_10m_max", i)
                    Cell(u.wNum(g), 46.dp, if ((g ?: 0.0) >= 50) Palette.warn else Palette.text)
                    Cell(d.at("wind_direction_10m_dominant", i)?.let { cardinal(it) } ?: "–", 40.dp, Palette.dim)
                    Cell(d.at("uv_index_max", i)?.let { "%.0f".format(it) } ?: "–", 36.dp)
                    val t = f.trust.getOrNull(i)
                    Cell(t?.label ?: "–", 84.dp, t?.color() ?: Palette.dim)
                }
            }
        }
        Text("Max fonti: la massima più bassa e la più alta tra i modelli. Vento e raffiche in ${u.wind.label}.", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Un grafico: piccolo è il valore di adesso con la sua linea, grande è più alto. [content] riceve l'altezza e se è quello piccolo. */
@Composable
private fun ChartCard(
    title: String, short: String, size: CardSize, value: String, times: List<LocalDateTime>, onOpen: (() -> Unit)? = null, content: @Composable ColumnScope.(Dp, Boolean) -> Unit,
) {
    if (size == CardSize.SMALL) Tile(short, Icons.Filled.ShowChart, onOpen) {
        Text(value, color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Light, maxLines = 1, style = Tabular, modifier = Modifier.padding(bottom = 6.dp))
        Column { content(54.dp, true); MiniHours(times) }
    }
    else GlassCard(padding = 12.dp) {
        SectionTitle(title, Icons.Filled.ShowChart, more = onOpen != null, modifier = if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
        content(if (size == CardSize.LARGE) 290.dp else 170.dp, false)
    }
}

@Composable
private fun Cell(text: String, width: Dp, color: Color = Palette.text, weight: FontWeight = FontWeight.Normal) {
    Text(text, color = color, fontSize = 12.sp, fontWeight = weight, modifier = Modifier.width(width), textAlign = TextAlign.Center, style = Tabular, maxLines = 1)
}


private fun anomalyColor(deltaC: Double): Color = when {
    deltaC >= 5 -> Palette.danger
    deltaC >= 2 -> Palette.warn
    deltaC <= -5 -> Color(0xFF7FA8FF)
    deltaC <= -2 -> Palette.info
    else -> Palette.good
}
