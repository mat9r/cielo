package it.cielo.meteo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.Insights
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.aqiLabel
import it.cielo.meteo.data.cardinal
import it.cielo.meteo.data.dayName
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dh = DateTimeFormatter.ofPattern("EEE HH", Locale.ITALIAN)

@OptIn(ExperimentalMaterial3Api::class)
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
) {
    val u = LocalUnits.current
    val h = f.hourly
    val i0 = f.nowIndex
    var hours by rememberSaveable { mutableStateOf(48) }

    val from = (i0 - 3).coerceAtLeast(0)
    val to = minOf(i0 + hours, h.time.size)
    val times = h.time.subList(from, to)
    fun s(name: String) = h[name].subList(from, to)
    fun sT(name: String) = s(name).map { v -> v?.let { u.tc(it) } }
    fun sW(name: String) = s(name).map { v -> v?.let { u.windValue(it) } }

    Cards(12.dp, 12.dp, contentPadding) {
        civilItem(extra)

        val draw: (HomeCard) -> Unit = { card ->
            when (card) {
                HomeCard.RAIN -> rainItem(f, extra, onRadar)
                HomeCard.ANALYSIS -> {
                    item {
                        GlassCard {
                            SectionTitle("Analisi attuale · ${f.currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))}", Icons.Filled.Science) {
                                Text(f.elevation?.let { "%.0f m s.l.m.".format(it) } ?: "", color = Palette.dim, fontSize = 11.sp)
                                ShareButton(f)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                WeatherIcon(WeatherCodes.sky(f.cur("weather_code")?.toInt()), (f.cur("is_day") ?: 1.0) > 0.5, size = 44.dp, description = null)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(u.t1(f.cur("temperature_2m")), color = Palette.text, fontSize = 32.sp, fontWeight = FontWeight.Light, style = Tabular)
                                    Text("${WeatherCodes.describe(f.cur("weather_code")?.toInt())} · WMO ${f.cur("weather_code")?.toInt() ?: "–"}" + (f.seenAt?.let { " · radar ${RadarText.clock(it)}" } ?: ""), color = Palette.dim, fontSize = 12.sp)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val t = f.cur("temperature_2m"); val td = f.cur("dew_point_2m")
                            val pairs = listOf(
                                "Temperatura" to u.t1(t),
                                "Percepita" to u.t1(f.cur("apparent_temperature")),
                                "Punto di rugiada" to u.t1(td),
                                "Spread T–Td" to if (t != null && td != null) "%.1f°".format(u.deltaT(t - td)) else "–",
                                "Umidità rel." to "%.0f %%".format(f.cur("relative_humidity_2m") ?: 0.0),
                                "Pressione" to "%.1f hPa".format(f.cur("pressure_msl") ?: 0.0),
                                "Vento 10 m" to "%03.0f° %s".format(f.cur("wind_direction_10m") ?: 0.0, u.w(f.cur("wind_speed_10m"))),
                                "Raffiche" to u.w(f.cur("wind_gusts_10m")),
                                "Vento 80/120" to "${u.wNum(h.at("wind_speed_80m", i0))} / ${u.w(h.at("wind_speed_120m", i0))}",
                                "Visibilità" to (f.cur("visibility")?.let { if (it >= 10000) "%.0f km".format(it / 1000) else "%.1f km".format(it / 1000) } ?: "–"),
                                "Nubi tot." to "%.0f %%".format(f.cur("cloud_cover") ?: 0.0),
                                "Nubi B/M/A" to "%.0f / %.0f / %.0f %%".format(h.at("cloud_cover_low", i0) ?: 0.0, h.at("cloud_cover_mid", i0) ?: 0.0, h.at("cloud_cover_high", i0) ?: 0.0),
                                "Precipitazione" to "%.1f mm/h".format(f.cur("precipitation") ?: 0.0),
                                "Indice UV" to "%.1f".format(f.cur("uv_index") ?: 0.0),
                                "CAPE" to (h.at("cape", i0)?.let { "%.0f J/kg".format(it) } ?: "–"),
                                "Lifted Index" to (h.at("lifted_index", i0)?.let { "%.1f".format(it) } ?: "–"),
                                "CIN" to (h.at("convective_inhibition", i0)?.let { "%.0f J/kg".format(it) } ?: "–"),
                                "Zero termico" to (h.at("freezing_level_height", i0)?.let { "%.0f m".format(it) } ?: "–"),
                                "Strato limite" to (h.at("boundary_layer_height", i0)?.let { "%.0f m".format(it) } ?: "–"),
                                "T 850 hPa" to u.t1(h.at("temperature_850hPa", i0)),
                                "T 500 hPa" to u.t1(h.at("temperature_500hPa", i0)),
                                "Z 500 hPa" to (h.at("geopotential_height_500hPa", i0)?.let { "%.0f m".format(it) } ?: "–"),
                            )
                            pairs.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    row.forEach { (k, v) -> KeyValue(k, v, Modifier.weight(1f)) }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                HomeCard.GROUND -> extra.shore?.takeIf { it.chosen }?.let { st -> item { GroundCard(st, extra.onGround) } }
                HomeCard.WORDS -> {
                    item {
                        GlassCard {
                            SectionTitle("Analisi meteorologica", Icons.Filled.Insights)
                            Insights.pro(f, u, ens, climate).forEach { ins ->
                                Row(Modifier.padding(vertical = 5.dp)) {
                                    Box(Modifier.padding(top = 6.dp, end = 10.dp)) { LevelDot(ins.level) }
                                    Text(ins.text, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                HomeCard.CHARTS -> {
                    item(full = true) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Grafici", color = Palette.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 4.dp))
                            listOf(24 to "24 h", 48 to "48 h", 168 to "7 giorni").forEach { (v, l) ->
                                FilterChip(
                                    selected = hours == v, onClick = { hours = v }, label = { Text(l) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Palette.info.copy(alpha = 0.25f), selectedLabelColor = Palette.text, labelColor = Palette.dim,
                                    ),
                                )
                            }
                        }
                    }
                    item {
                        ChartCard("Temperatura", { onOpen(Metric.TEMP, 0) }) {
                            TimeChart(
                                times, listOfNotNull(
                                    if (h.has("temperature_2m_models_max")) ChartSeries("Forbice fonti", sT("temperature_2m_models_max"), Palette.temp, kind = SeriesKind.BAND, lower = sT("temperature_2m_models_min"), format = { "%.0f°".format(it) }) else null,
                                    ChartSeries("T", sT("temperature_2m"), Palette.temp, fill = !h.has("temperature_2m_models_max"), format = { "%.1f°".format(it) }),
                                    ChartSeries("Td", sT("dew_point_2m"), Palette.dew, format = { "%.1f°".format(it) }),
                                    ChartSeries("Percepita", sT("apparent_temperature"), Palette.feels, dashed = true, format = { "%.1f°".format(it) }),
                                ), now = f.currentTime, leftFormat = { "%.0f°".format(it) }, zeroLine = true,
                            )
                        }
                    }
                    item {
                        ChartCard("Precipitazioni", { onOpen(Metric.RAIN, 0) }) {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("mm/h", s("precipitation"), Palette.rain, kind = SeriesKind.BAR, format = { "%.1f mm".format(it) }),
                                    ChartSeries("Probabilità", s("precipitation_probability"), Palette.info.copy(alpha = 0.8f), rightAxis = true, dashed = true, format = { "%.0f%%".format(it) }),
                                ), now = f.currentTime, leftFormat = { "%.1f".format(it) }, rightFormat = { "%.0f%%".format(it) },
                                leftMax = maxOf(2.0, (s("precipitation").filterNotNull().maxOrNull() ?: 0.0) * 1.1), rightMin = 0.0, rightMax = 100.0,
                            )
                        }
                    }
                    item {
                        ChartCard("Pressione al livello del mare", { onOpen(Metric.PRESSURE, 0) }) {
                            TimeChart(
                                times, listOf(ChartSeries("hPa", s("pressure_msl"), Palette.pressure, fill = true, format = { "%.1f hPa".format(it) })),
                                now = f.currentTime,
                            )
                        }
                    }
                    item {
                        ChartCard("Vento (${u.wind.label})", { onOpen(Metric.WIND, 0) }) {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Medio 10 m", sW("wind_speed_10m"), Palette.wind, fill = true, format = { "%.0f".format(it) }),
                                    ChartSeries("Raffiche", sW("wind_gusts_10m"), Palette.gust, format = { "%.0f".format(it) }),
                                    ChartSeries("120 m", sW("wind_speed_120m"), Palette.info, dashed = true, format = { "%.0f".format(it) }),
                                ), now = f.currentTime, leftMin = 0.0,
                            )
                            // direzione ogni 3 ore
                            val step = if (hours > 48) 12 else 3
                            Row(Modifier.fillMaxWidth().padding(start = 34.dp, end = 8.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                times.indices.filter { it % step == 0 }.forEach { i ->
                                    WindArrow(s("wind_direction_10m")[i], size = 12.dp, color = Palette.dim)
                                }
                            }
                        }
                    }
                    item {
                        ChartCard("Nuvolosità per livello (%)", { onOpen(Metric.CLOUDS, 0) }) {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Bassa", s("cloud_cover_low"), Palette.low, fill = true, format = { "%.0f%%".format(it) }),
                                    ChartSeries("Media", s("cloud_cover_mid"), Palette.mid, format = { "%.0f%%".format(it) }),
                                    ChartSeries("Alta", s("cloud_cover_high"), Palette.high, dashed = true, format = { "%.0f%%".format(it) }),
                                ), now = f.currentTime, leftMin = 0.0, leftMax = 100.0,
                            )
                        }
                    }
                    item {
                        ChartCard("Convezione: CAPE e Lifted Index") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("CAPE J/kg", s("cape"), Palette.bolt, fill = true, format = { "%.0f".format(it) }),
                                    ChartSeries("LI", s("lifted_index"), Palette.danger, rightAxis = true, format = { "%.1f".format(it) }),
                                ), now = f.currentTime, leftMin = 0.0, rightFormat = { "%.0f".format(it) },
                            )
                        }
                    }
                    item {
                        ChartCard("Quota: zero termico e T850") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Zero termico m", s("freezing_level_height"), Palette.snow, fill = true, format = { "%.0f m".format(it) }),
                                    ChartSeries("T850", sT("temperature_850hPa"), Palette.temp, rightAxis = true, format = { "%.1f°".format(it) }),
                                ), now = f.currentTime, leftMin = 0.0, rightFormat = { "%.0f°".format(it) },
                            )
                        }
                    }
                }
                HomeCard.SOURCES -> {
                    item {
                        GlassCard {
                            SectionTitle("Confronto tra le fonti · temperatura 2 m", Icons.Filled.Layers)
                            if (ens == null) {
                                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Palette.info, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                                }
                            } else {
                                val start = ens.time.indexOfFirst { !it.isBefore(f.currentTime.withMinute(0)) }.coerceAtLeast(0)
                                val end = minOf(start + minOf(hours, 168), ens.time.size)
                                TimeChart(
                                    ens.time.subList(start, end),
                                    ens.members.filter { m -> (start until end).any { m.at("temperature_2m", it) != null } }.map { m ->
                                        ChartSeries(m.source.label, m.data["temperature_2m"]!!.subList(start, end).map { x -> x?.let { u.tc(it) } }, Color(m.source.color), format = { "%.1f°".format(it) })
                                    },
                                    now = f.currentTime, height = 220.dp, leftFormat = { "%.0f°".format(it) },
                                )
                                Spacer(Modifier.height(12.dp))
                                Text("Pioggia cumulata prevista (mm)", color = Palette.dim, fontSize = 12.sp)
                                Spacer(Modifier.height(4.dp))
                                Row(Modifier.fillMaxWidth()) {
                                    Text("Fonte", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.6f))
                                    Text("24 h", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                                    Text("72 h", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                                    Text("7 gg", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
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
                    }
                }
                HomeCard.YESTERDAY -> extra.yesterday?.let { y -> item(key = "ieri") { YesterdayCard(y) } }
                HomeCard.SKILL -> if (skill != null) item { SkillCard(skill) }
                HomeCard.CLIMATE -> {
                    if (climate != null) item {
                        val d = f.daily
                        val days = d.date.indices.filter { climate.forDate(d.date[it]) != null }
                        if (days.size >= 3) GlassCard(padding = 12.dp) {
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
                        GlassCard {
                            SectionTitle("Qualità dell'aria e pollini", Icons.Filled.LocalFlorist)
                            val c = air.current
                            val (lab, lvl) = aqiLabel(c["european_aqi"])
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
                HomeCard.TABLE -> {
                    item {
                        GlassCard(padding = 12.dp) {
                            SectionTitle("Tabella oraria · 48 h", Icons.Filled.TableChart)
                            val cols: List<Pair<String, Dp>> = listOf(
                                "Ora" to 52.dp, "" to 30.dp, "T" to 44.dp, "Td" to 44.dp, "UR" to 40.dp, "mm" to 40.dp, "%" to 36.dp,
                                "Vento" to 70.dp, "Raff" to 40.dp, "hPa" to 52.dp, "Nubi" to 40.dp, "Vis km" to 48.dp, "CAPE" to 46.dp, "0°C m" to 52.dp,
                            )
                            Column(Modifier.horizontalScroll(rememberScrollState())) {
                                Row { cols.forEach { (l, w) -> Text(l, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.width(w), textAlign = TextAlign.Center) } }
                                for (i in i0 until minOf(i0 + 48, h.time.size)) {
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
                HomeCard.MOMENTS -> item { MomentsCard(f, extra.activities, extra.limits, extra.ground, onMoments) }
                else -> {}
            }
        }

        (extra.cards ?: HomeCard.of(pro = true)).forEach(draw)

        item(full = true) { Footer(f, extra.onCards) }
    }
}

@Composable
private fun ChartCard(title: String, onOpen: (() -> Unit)? = null, content: @Composable () -> Unit) {
    GlassCard(padding = 12.dp) {
        SectionTitle(title, Icons.Filled.ShowChart, more = onOpen != null, modifier = if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
        content()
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
