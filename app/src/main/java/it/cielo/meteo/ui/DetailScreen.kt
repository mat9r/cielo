package it.cielo.meteo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Masks
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.aqiLabel
import it.cielo.meteo.data.cardinal
import it.cielo.meteo.data.uvLabel
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class Metric(val label: String, val icon: ImageVector) {
    OVERVIEW("Panoramica", Icons.Filled.Info),
    TEMP("Temperatura", Icons.Filled.Thermostat),
    RAIN("Pioggia", Icons.Filled.Umbrella),
    WIND("Vento", Icons.Filled.Air),
    HUMIDITY("Umidità", Icons.Filled.WaterDrop),
    UV("UV e sole", Icons.Filled.WbSunny),
    PRESSURE("Pressione", Icons.Filled.Compress),
    CLOUDS("Nuvole", Icons.Filled.Cloud),
    AIR("Aria", Icons.Filled.Masks),
}

data class DetailTarget(val metric: Metric, val day: Int)

private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
private val hh = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun DetailScreen(
    target: DetailTarget,
    f: Forecast,
    ens: Ensemble?,
    air: AirQuality?,
    climate: Climate?,
    onChange: (DetailTarget) -> Unit,
    onBack: () -> Unit,
) {
    val u = LocalUnits.current
    val scenes = LocalScenes.current
    val day = target.day.coerceIn(0, f.daily.date.size - 1)
    val date = f.daily.date[day]
    val today = f.currentTime.toLocalDate()

    Column(Modifier.fillMaxSize()) {
        // ------------------------------------------------ barra
        Row(Modifier.statusBarsPadding().padding(start = 4.dp, end = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Indietro", tint = Palette.text) }
            Column(Modifier.weight(1f)) {
                Text(date.format(longDay).replaceFirstChar { it.uppercase() }, color = Palette.text, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Text("${f.place.name} · ${f.sourceLabel}", color = Palette.dim, fontSize = 12.sp, maxLines = 1)
            }
        }
        // giorni
        val dayState = rememberLazyListState()
        LaunchedEffect(day) { dayState.animateScrollToItem((day - 2).coerceAtLeast(0)) }
        LazyRow(state = dayState, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(f.daily.date) { i, d ->
                Chip(
                    selected = i == day,
                    onClick = { onChange(target.copy(day = i)) },
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (d == today) "Oggi" else d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).take(3).replaceFirstChar { it.uppercase() },
                            fontSize = 12.sp, color = if (i == day) Palette.text else Palette.dim,
                        )
                        WeatherIcon(scenes.day(f, i), true, size = 22.dp)
                        Text("${u.t(f.daily.at("temperature_2m_max", i))} ${u.t(f.daily.at("temperature_2m_min", i))}", fontSize = 11.sp, color = Palette.dim)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // argomenti
        val tabState = rememberLazyListState()
        LaunchedEffect(target.metric) { tabState.animateScrollToItem((target.metric.ordinal - 1).coerceAtLeast(0)) }
        LazyRow(state = tabState, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(Metric.values().toList()) { _, m ->
                Chip(selected = m == target.metric, onClick = { onChange(target.copy(metric = m)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(m.icon, null, tint = if (m == target.metric) Palette.text else Palette.dim, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(m.label, fontSize = 13.sp, color = if (m == target.metric) Palette.text else Palette.dim)
                    }
                }
            }
        }

        // Un giorno o un argomento scorrono di lato, dalla parte di quello toccato. Cambiando giorno si resta allo stesso punto della pagina.
        val seen = remember { arrayOfNulls<Pair<Metric, LazyListState>>(1) }
        AnimatedContent(DetailTarget(target.metric, day), Modifier.weight(1f), transitionSpec = {
            Motion.side(if (targetState.metric != initialState.metric) targetState.metric.ordinal - initialState.metric.ordinal else targetState.day - initialState.day)
        }, label = "dettaglio") { t ->
            val list = remember {
                val old = seen[0]?.takeIf { it.first == t.metric }?.second
                LazyListState(old?.firstVisibleItemIndex ?: 0, old?.firstVisibleItemScrollOffset ?: 0).also { seen[0] = t.metric to it }
            }
            DetailBody(t, f, ens, air, climate, list, onChange)
        }
    }
}

@Composable
private fun DetailBody(target: DetailTarget, f: Forecast, ens: Ensemble?, air: AirQuality?, climate: Climate?, list: LazyListState, onChange: (DetailTarget) -> Unit) {
    val u = LocalUnits.current
    val scenes = LocalScenes.current
    val day = target.day
    val date = f.daily.date[day]
    val h = f.hourly
    val hrs = h.time.indices.filter { h.time[it].toLocalDate() == date }
    val times = hrs.map { h.time[it] }
    fun s(name: String) = hrs.map { h.at(name, it) }
    fun sT(name: String) = s(name).map { v -> v?.let { u.tc(it) } }
    fun sW(name: String) = s(name).map { v -> v?.let { u.windValue(it) } }
    val now = f.currentTime.takeIf { it.toLocalDate() == date }
        LazyColumn(
            Modifier.fillMaxSize(), list,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hrs.isEmpty()) {
                item { GlassCard { Text("Dati orari non disponibili per questo giorno.", color = Palette.dim) } }
                return@LazyColumn
            }
            val d = f.daily
            val cd = climate?.forDate(date)
            when (target.metric) {
                // ================================================= panoramica
                Metric.OVERVIEW -> {
                    item {
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                WeatherIcon(scenes.day(f, day), true, size = 64.dp, description = null)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(scenes.day(f, day).text, color = Palette.text, style = MaterialTheme.typography.titleMedium)
                                    Text("Max ${u.t(d.at("temperature_2m_max", day))} · Min ${u.t(d.at("temperature_2m_min", day))}", color = Palette.text, fontSize = 18.sp)
                                    Text("Percepita ${u.t(d.at("apparent_temperature_min", day))}…${u.t(d.at("apparent_temperature_max", day))}", color = Palette.dim, fontSize = 13.sp)
                                }
                            }
                            if (cd != null) {
                                Spacer(Modifier.height(8.dp))
                                val mx = d.at("temperature_2m_max", day)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Media del giorno: max ${u.t(cd.tmaxMean)}, min ${u.t(cd.tminMean)}", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    if (mx != null) AnomalyChip(mx - cd.tmaxMean, mx > cd.recordMax)
                                }
                            }
                        }
                    }
                    item {
                        GlassCard(padding = 0.dp) {
                            LazyRow(contentPadding = PaddingValues(12.dp)) {
                                itemsIndexed(hrs) { k, i ->
                                    Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(times[k].format(DateTimeFormatter.ofPattern("HH")), color = Palette.dim, fontSize = 12.sp)
                                        WeatherIcon(scenes.hour(f, i), (h.at("is_day", i) ?: 1.0) > 0.5, size = 26.dp)
                                        Text(u.t(h.at("temperature_2m", i)), color = Palette.text, fontSize = 14.sp)
                                        val p = h.at("precipitation_probability", i) ?: 0.0
                                        Text(if (p >= 10) "%.0f%%".format(p) else " ", color = Palette.rain, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    f.trust.getOrNull(day)?.let { t ->
                        item {
                            GlassCard {
                                SectionTitle("Affidabilità", Icons.Filled.Hub)
                                Text(t.label, color = t.color(), style = MaterialTheme.typography.titleMedium)
                                Text(t.explanation, color = Palette.text, fontSize = 14.sp)
                            }
                        }
                    }
                    item {
                        val boxes = listOf(
                            Triple(Metric.RAIN, "Pioggia", "%.1f mm · %.0f%%".format(d.at("precipitation_sum", day) ?: 0.0, d.at("precipitation_probability_max", day) ?: 0.0)),
                            Triple(Metric.WIND, "Vento", "${u.w(d.at("wind_speed_10m_max", day))} ${cardinal(d.at("wind_direction_10m_dominant", day))}"),
                            Triple(Metric.WIND, "Raffiche", u.w(d.at("wind_gusts_10m_max", day))),
                            Triple(Metric.UV, "UV max", "%.0f · %s".format(d.at("uv_index_max", day) ?: 0.0, uvLabel(d.at("uv_index_max", day)).first)),
                            Triple(Metric.UV, "Sole", "%.1f ore".format((d.at("sunshine_duration", day) ?: 0.0) / 3600)),
                            Triple(Metric.UV, "Alba · tramonto", "${d.sunrise.getOrNull(day)?.format(hh) ?: "–"} · ${d.sunset.getOrNull(day)?.format(hh) ?: "–"}"),
                            Triple(Metric.HUMIDITY, "Umidità", "%.0f–%.0f%%".format(s("relative_humidity_2m").filterNotNull().minOrNull() ?: 0.0, s("relative_humidity_2m").filterNotNull().maxOrNull() ?: 0.0)),
                            Triple(Metric.PRESSURE, "Pressione", "%.0f–%.0f hPa".format(s("pressure_msl").filterNotNull().minOrNull() ?: 0.0, s("pressure_msl").filterNotNull().maxOrNull() ?: 0.0)),
                        )
                        GlassCard {
                            SectionTitle("In sintesi", Icons.Filled.Info)
                            boxes.forEach { (m, k, v) ->
                                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(target.copy(metric = m)) }) {
                                    KeyValue(k, v)
                                }
                            }
                        }
                    }
                    item {
                        ChartBox("Temperatura e pioggia", { onChange(target.copy(metric = Metric.TEMP)) }) {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("T", sT("temperature_2m"), Palette.temp, fill = true, format = { "%.1f°".format(it) }),
                                    ChartSeries("mm", s("precipitation"), Palette.rain, kind = SeriesKind.BAR, rightAxis = true, format = { "%.1f mm".format(it) }),
                                ), now = now, leftFormat = { "%.0f°".format(it) }, rightFormat = { "%.1f".format(it) }, rightMin = 0.0,
                                rightMax = maxOf(2.0, (s("precipitation").filterNotNull().maxOrNull() ?: 0.0) * 1.2),
                            )
                        }
                    }
                }

                // ================================================= temperatura
                Metric.TEMP -> {
                    val t = s("temperature_2m")
                    item {
                        val iMax = hrs.indices.maxByOrNull { t[it] ?: -999.0 }
                        val iMin = hrs.indices.minByOrNull { t[it] ?: 999.0 }
                        Stats(
                            "Massima" to "${u.t1(iMax?.let { t[it] })} alle ${iMax?.let { times[it].format(hh) } ?: "–"}",
                            "Minima" to "${u.t1(iMin?.let { t[it] })} alle ${iMin?.let { times[it].format(hh) } ?: "–"}",
                            "Media" to u.t1(t.filterNotNull().takeIf { it.isNotEmpty() }?.average()),
                            "Percepita" to "${u.t(d.at("apparent_temperature_min", day))}…${u.t(d.at("apparent_temperature_max", day))}",
                        )
                    }
                    item {
                        val hasBand = f.hourly.has("temperature_2m_models_max")
                        ChartBox("Andamento orario") {
                            TimeChart(
                                times, listOfNotNull(
                                    if (hasBand) ChartSeries("Forbice fonti", sT("temperature_2m_models_max"), Palette.temp, kind = SeriesKind.BAND, lower = sT("temperature_2m_models_min"), format = { "%.0f°".format(it) }) else null,
                                    ChartSeries("T", sT("temperature_2m"), Palette.temp, format = { "%.1f°".format(it) }),
                                    ChartSeries("Percepita", sT("apparent_temperature"), Palette.feels, dashed = true, format = { "%.1f°".format(it) }),
                                    ChartSeries("Rugiada", sT("dew_point_2m"), Palette.dew, format = { "%.1f°".format(it) }),
                                ), now = now, height = 200.dp, leftFormat = { "%.0f°".format(it) }, zeroLine = true,
                            )
                            if (hasBand) Note("La fascia mostra la temperatura più bassa e più alta prevista dalle diverse fonti: più è stretta, più la previsione è sicura.")
                        }
                    }
                    if (cd != null) item { ClimateDayCard(cd, climate, d.at("temperature_2m_max", day), d.at("temperature_2m_min", day), u) }
                    if (ens != null) item { SourcesTable(ens, date, "temperature_2m", u, Metric.TEMP) }
                    item {
                        HourTable(
                            listOf("Ora" to 56.dp, "" to 30.dp, "T" to 52.dp, "Perc." to 52.dp, "Rugiada" to 60.dp),
                            hrs.mapIndexed { k, i ->
                                listOf(times[k].format(hh), "@icon$i", u.t1(h.at("temperature_2m", i)), u.t1(h.at("apparent_temperature", i)), u.t1(h.at("dew_point_2m", i)))
                            }, f,
                        )
                    }
                    item { Explain("La temperatura è misurata all'ombra a 2 metri dal suolo. La percepita tiene conto di vento, umidità e sole: è quella che \"senti\" sulla pelle. Il punto di rugiada indica quanta umidità c'è nell'aria: sopra i 16° l'aria diventa afosa.") }
                }

                // ================================================= pioggia
                Metric.RAIN -> {
                    val p = s("precipitation")
                    item {
                        val wetHours = p.count { (it ?: 0.0) >= 0.1 }
                        val first = hrs.indices.firstOrNull { (p[it] ?: 0.0) >= 0.1 }
                        Stats(
                            "Totale" to "%.1f mm".format(p.sumOf { it ?: 0.0 }),
                            "Ore di pioggia" to "$wetHours",
                            "Probabilità max" to "%.0f%%".format(d.at("precipitation_probability_max", day) ?: 0.0),
                            "Inizio" to (first?.let { times[it].format(hh) } ?: "nessuna"),
                            "Neve" to "%.1f cm".format(s("snowfall").sumOf { it ?: 0.0 }),
                            "Media del periodo" to (cd?.let { "%.1f mm · piove il %.0f%% dei giorni".format(it.precipMean, it.wetPct) } ?: "–"),
                        )
                    }
                    item {
                        ChartBox("Pioggia ora per ora") {
                            TimeChart(
                                times, listOfNotNull(
                                    ChartSeries("mm/h", p, Palette.rain, kind = SeriesKind.BAR, format = { "%.1f mm".format(it) }),
                                    if (f.hourly.has("precipitation_models_max")) ChartSeries("Max fonti", s("precipitation_models_max"), Palette.rain.copy(alpha = 0.6f), dashed = true, format = { "%.1f".format(it) }) else null,
                                    ChartSeries("Probabilità", s("precipitation_probability"), Palette.info, rightAxis = true, dashed = true, format = { "%.0f%%".format(it) }),
                                ), now = now, height = 190.dp, leftFormat = { "%.1f".format(it) }, rightFormat = { "%.0f%%".format(it) },
                                leftMin = 0.0, leftMax = maxOf(2.0, (s("precipitation_models_max").filterNotNull() + p.filterNotNull()).maxOrNull()?.times(1.1) ?: 2.0),
                                rightMin = 0.0, rightMax = 100.0,
                            )
                            if (f.sourceCount > 1) Note("Con la media delle fonti la probabilità è la quota di fonti che prevedono pioggia in quell'ora.")
                        }
                    }
                    if (ens != null) item { SourcesTable(ens, date, "precipitation", u, Metric.RAIN) }
                    item {
                        HourTable(
                            listOf("Ora" to 56.dp, "" to 30.dp, "mm" to 52.dp, "Prob." to 52.dp, "Neve cm" to 64.dp),
                            hrs.mapIndexed { k, i ->
                                listOf(times[k].format(hh), "@icon$i", "%.1f".format(h.at("precipitation", i) ?: 0.0), "%.0f%%".format(h.at("precipitation_probability", i) ?: 0.0), "%.1f".format(h.at("snowfall", i) ?: 0.0))
                            }, f,
                        )
                    }
                    item { Explain("1 mm di pioggia = 1 litro d'acqua per metro quadro. Sotto 1 mm/h è pioggia debole, 2-6 mm/h moderata, oltre 8 mm/h forte. La probabilità indica quanto è sicuro che piova, non quanto.") }
                }

                // ================================================= vento
                Metric.WIND -> {
                    val w = s("wind_speed_10m")
                    val g = s("wind_gusts_10m")
                    item {
                        val mx = w.filterNotNull().maxOrNull()
                        Stats(
                            "Vento massimo" to u.w(mx),
                            "Raffica massima" to u.w(g.filterNotNull().maxOrNull()),
                            "Direzione prevalente" to "${cardinal(d.at("wind_direction_10m_dominant", day))} (%.0f°)".format(d.at("wind_direction_10m_dominant", day) ?: 0.0),
                            "Scala Beaufort" to (mx?.let { "${Units.beaufort(it)} · ${beaufortName(Units.beaufort(it))}" } ?: "–"),
                            "Vento a 120 m" to u.w(s("wind_speed_120m").filterNotNull().maxOrNull()),
                        )
                    }
                    item {
                        ChartBox("Velocità (${u.wind.label})") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Medio", sW("wind_speed_10m"), Palette.wind, fill = true, format = { "%.0f".format(it) }),
                                    ChartSeries("Raffiche", sW("wind_gusts_10m"), Palette.gust, format = { "%.0f".format(it) }),
                                    ChartSeries("120 m", sW("wind_speed_120m"), Palette.info, dashed = true, format = { "%.0f".format(it) }),
                                ), now = now, height = 190.dp, leftMin = 0.0,
                            )
                            Row(Modifier.fillMaxWidth().padding(start = 34.dp, end = 8.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                hrs.indices.filter { it % 3 == 0 }.forEach { k -> WindArrow(s("wind_direction_10m")[k], size = 12.dp, color = Palette.dim) }
                            }
                        }
                    }
                    if (ens != null) item { SourcesTable(ens, date, "wind_speed_10m", u, Metric.WIND) }
                    item {
                        HourTable(
                            listOf("Ora" to 56.dp, "Dir." to 70.dp, "Vento" to 60.dp, "Raffiche" to 64.dp, "120 m" to 56.dp),
                            hrs.mapIndexed { k, i ->
                                listOf(times[k].format(hh), "@wind$i", u.wNum(h.at("wind_speed_10m", i)), u.wNum(h.at("wind_gusts_10m", i)), u.wNum(h.at("wind_speed_120m", i)))
                            }, f,
                        )
                    }
                    item { Explain("Il vento medio è misurato a 10 metri dal suolo; le raffiche sono i picchi di pochi secondi. La freccia indica verso dove soffia il vento: la direzione scritta (es. \"da NE\") è invece da dove arriva.") }
                }

                // ================================================= umidità
                Metric.HUMIDITY -> {
                    val rh = s("relative_humidity_2m")
                    item {
                        val td = s("dew_point_2m").filterNotNull()
                        Stats(
                            "Umidità min" to "%.0f%%".format(rh.filterNotNull().minOrNull() ?: 0.0),
                            "Umidità max" to "%.0f%%".format(rh.filterNotNull().maxOrNull() ?: 0.0),
                            "Punto di rugiada" to "${u.t(td.minOrNull())}…${u.t(td.maxOrNull())}",
                            "Sensazione" to humidityFeel(
                                s("temperature_2m").filterNotNull().maxOrNull(), rh.filterNotNull().takeIf { it.isNotEmpty() }?.average(), td.maxOrNull(),
                            ).lowercase(),
                        )
                    }
                    item {
                        ChartBox("Umidità relativa e punto di rugiada") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Umidità", rh, Palette.info, fill = true, format = { "%.0f%%".format(it) }),
                                    ChartSeries("Rugiada", sT("dew_point_2m"), Palette.dew, rightAxis = true, format = { "%.1f°".format(it) }),
                                ), now = now, height = 180.dp, leftMin = 0.0, leftMax = 100.0, leftFormat = { "%.0f%%".format(it) }, rightFormat = { "%.0f°".format(it) },
                            )
                        }
                    }
                    item {
                        HourTable(
                            listOf("Ora" to 56.dp, "Umidità" to 64.dp, "Rugiada" to 64.dp, "Visib. km" to 70.dp),
                            hrs.mapIndexed { k, i ->
                                listOf(times[k].format(hh), "%.0f%%".format(h.at("relative_humidity_2m", i) ?: 0.0), u.t1(h.at("dew_point_2m", i)), h.at("visibility", i)?.let { "%.1f".format(it / 1000) } ?: "–")
                            }, f,
                        )
                    }
                    item { Explain("L'umidità relativa dice quanto l'aria è vicina alla saturazione: al 100% si forma nebbia o rugiada. Di notte sale perché l'aria si raffredda. Per capire se fa afa conta di più il punto di rugiada.") }
                }

                // ================================================= UV e sole
                Metric.UV -> {
                    val uv = s("uv_index")
                    item {
                        val sr = d.sunrise.getOrNull(day); val ss = d.sunset.getOrNull(day)
                        val iMax = hrs.indices.maxByOrNull { uv[it] ?: -1.0 }
                        Stats(
                            "UV massimo" to "%.1f · %s".format(d.at("uv_index_max", day) ?: 0.0, uvLabel(d.at("uv_index_max", day)).first),
                            "Ora del picco" to (iMax?.let { times[it].format(hh) } ?: "–"),
                            "Ore di sole" to "%.1f su %.1f di luce".format((d.at("sunshine_duration", day) ?: 0.0) / 3600, (d.at("daylight_duration", day) ?: 0.0) / 3600),
                            "Alba" to (sr?.format(hh) ?: "–"),
                            "Tramonto" to (ss?.format(hh) ?: "–"),
                            "Durata del giorno" to (if (sr != null && ss != null) Duration.between(sr, ss).let { "${it.toHours()}h ${it.toMinutes() % 60}m" } else "–"),
                        )
                    }
                    item {
                        ChartBox("Indice UV e soleggiamento") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Sole (min/h)", s("sunshine_duration").map { it?.div(60) }, Palette.sun.copy(alpha = 0.6f), kind = SeriesKind.BAR, rightAxis = true, format = { "%.0f min".format(it) }),
                                    ChartSeries("UV", uv, Palette.sun, fill = true, format = { "%.1f".format(it) }),
                                ), now = now, height = 180.dp, leftMin = 0.0, leftMax = maxOf(4.0, (uv.filterNotNull().maxOrNull() ?: 0.0) + 1), rightMin = 0.0, rightMax = 60.0,
                            )
                        }
                    }
                    item { Explain("L'indice UV misura la forza dei raggi del sole che scottano: fino a 2 basso, 3-5 moderato (cappello e occhiali), 6-7 alto (crema solare), 8 o più molto alto (evita il sole tra le 11 e le 16). Anche con nuvole sottili gli UV possono essere alti.") }
                }

                // ================================================= pressione
                Metric.PRESSURE -> {
                    val p = s("pressure_msl")
                    item {
                        val first = p.firstOrNull { it != null }; val last = p.lastOrNull { it != null }
                        Stats(
                            "Minima" to "%.1f hPa".format(p.filterNotNull().minOrNull() ?: 0.0),
                            "Massima" to "%.1f hPa".format(p.filterNotNull().maxOrNull() ?: 0.0),
                            "Variazione nel giorno" to (if (first != null && last != null) "%+.1f hPa".format(last - first) else "–"),
                            "Tendenza" to (if (first != null && last != null) when { last - first <= -4 -> "in forte calo: peggioramento"; last - first <= -1 -> "in calo"; last - first >= 4 -> "in forte aumento: miglioramento"; last - first >= 1 -> "in aumento"; else -> "stabile" } else "–"),
                        )
                    }
                    item {
                        ChartBox("Pressione al livello del mare") {
                            TimeChart(times, listOf(ChartSeries("hPa", p, Palette.pressure, fill = true, format = { "%.1f hPa".format(it) })), now = now, height = 170.dp)
                        }
                    }
                    if (ens != null) item { SourcesTable(ens, date, "pressure_msl", u, Metric.PRESSURE) }
                    item { Explain("La pressione è il \"peso\" dell'aria. Valori alti (sopra 1020 hPa) di solito portano tempo stabile e sereno; valori bassi (sotto 1005 hPa) nuvole, pioggia e vento. Più della cifra conta come cambia: un calo rapido annuncia un peggioramento.") }
                }

                // ================================================= nuvole
                Metric.CLOUDS -> {
                    item {
                        Stats(
                            "Copertura media" to "%.0f%%".format(s("cloud_cover").filterNotNull().takeIf { it.isNotEmpty() }?.average() ?: 0.0),
                            "Visibilità minima" to (s("visibility").filterNotNull().minOrNull()?.let { "%.1f km".format(it / 1000) } ?: "–"),
                            "Zero termico" to (s("freezing_level_height").filterNotNull().takeIf { it.isNotEmpty() }?.let { "%.0f–%.0f m".format(it.min(), it.max()) } ?: "–"),
                        )
                    }
                    item {
                        ChartBox("Nuvolosità per livello") {
                            TimeChart(
                                times, listOf(
                                    ChartSeries("Bassa", s("cloud_cover_low"), Palette.low, fill = true, format = { "%.0f%%".format(it) }),
                                    ChartSeries("Media", s("cloud_cover_mid"), Palette.mid, format = { "%.0f%%".format(it) }),
                                    ChartSeries("Alta", s("cloud_cover_high"), Palette.high, dashed = true, format = { "%.0f%%".format(it) }),
                                ), now = now, height = 180.dp, leftMin = 0.0, leftMax = 100.0,
                            )
                        }
                    }
                    item {
                        ChartBox("Visibilità (km)") {
                            TimeChart(times, listOf(ChartSeries("km", s("visibility").map { it?.div(1000) }, Palette.info, fill = true, format = { "%.1f km".format(it) })), now = now, height = 140.dp, leftMin = 0.0)
                        }
                    }
                    item { Explain("Le nuvole basse (sotto 2 km) sono quelle grigie che portano pioggia e coprono il sole; le alte (oltre 6 km) sono velature sottili. Una visibilità sotto 1 km indica nebbia.") }
                }

                // ================================================= aria
                Metric.AIR -> {
                    val ah = air?.hourly
                    val aIdx = ah?.time?.indices?.filter { ah.time[it].toLocalDate() == date } ?: emptyList()
                    if (ah == null || aIdx.isEmpty()) {
                        item { GlassCard { Text("Previsione della qualità dell'aria disponibile solo per i prossimi 4 giorni.", color = Palette.dim) } }
                    } else {
                        val at = aIdx.map { ah.time[it] }
                        fun a(n: String) = aIdx.map { ah.at(n, it) }
                        item {
                            val eaqi = a("european_aqi").filterNotNull()
                            Stats(
                                "Indice europeo max" to (eaqi.maxOrNull()?.let { "%.0f · %s".format(it, aqiLabel(it).first) } ?: "–"),
                                "Indice medio" to (eaqi.takeIf { it.isNotEmpty() }?.let { "%.0f".format(it.average()) } ?: "–"),
                                "PM2.5 max" to (a("pm2_5").filterNotNull().maxOrNull()?.let { "%.0f µg/m³".format(it) } ?: "–"),
                                "PM10 max" to (a("pm10").filterNotNull().maxOrNull()?.let { "%.0f µg/m³".format(it) } ?: "–"),
                                "Ozono max" to (a("ozone").filterNotNull().maxOrNull()?.let { "%.0f µg/m³".format(it) } ?: "–"),
                            )
                        }
                        item {
                            ChartBox("Indice europeo (EAQI)") {
                                TimeChart(at, listOf(ChartSeries("EAQI", a("european_aqi"), Palette.warn, fill = true, format = { "%.0f".format(it) })), now = now, height = 150.dp, leftMin = 0.0)
                            }
                        }
                        item {
                            ChartBox("Inquinanti (µg/m³)") {
                                TimeChart(
                                    at, listOf(
                                        ChartSeries("PM2.5", a("pm2_5"), Palette.warn, format = { "%.0f".format(it) }),
                                        ChartSeries("PM10", a("pm10"), Palette.mid, format = { "%.0f".format(it) }),
                                        ChartSeries("NO₂", a("nitrogen_dioxide"), Palette.gust, format = { "%.0f".format(it) }),
                                        ChartSeries("O₃", a("ozone"), Palette.info, dashed = true, format = { "%.0f".format(it) }),
                                    ), now = now, height = 170.dp, leftMin = 0.0,
                                )
                            }
                        }
                    }
                    item { Explain("L'indice europeo va da 0 a oltre 100: fino a 40 l'aria è buona, 40-60 discreta, oltre 60 scadente (meglio limitare lo sport all'aperto se si è sensibili). Le polveri sottili PM2.5 sono le più dannose.") }
                }
            }
        }
}

// ---------------------------------------------------------------- pezzi riusati

@Composable
private fun Chip(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0x40FFFFFF) else Color(0x1AFFFFFF))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Stats(vararg pairs: Pair<String, String>) {
    GlassCard {
        pairs.forEach { (k, v) -> KeyValue(k, v) }
    }
}

@Composable
private fun ChartBox(title: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    GlassCard(padding = 12.dp) {
        SectionTitle(title, Icons.Filled.ShowChart, more = onClick != null, modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        content()
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Explain(text: String) {
    GlassCard {
        SectionTitle("Cosa significa", Icons.Filled.Info)
        Text(text, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Il giorno a confronto con i 30 anni dell'archivio. */
@Composable
private fun ClimateDayCard(cd: it.cielo.meteo.data.ClimateDay, climate: Climate?, tmax: Double?, tmin: Double?, u: Units) {
    GlassCard {
        SectionTitle("Rispetto agli ultimi 30 anni", Icons.Filled.WbTwilight)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Massima prevista ${u.t(tmax)}", color = Palette.text, modifier = Modifier.weight(1f))
            if (tmax != null) AnomalyChip(tmax - cd.tmaxMean, tmax > cd.recordMax)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text("Minima prevista ${u.t(tmin)}", color = Palette.text, modifier = Modifier.weight(1f))
            if (tmin != null) AnomalyChip(tmin - cd.tminMean, tmin < cd.recordMin)
        }
        Spacer(Modifier.height(8.dp))
        KeyValue("Massima media", u.t1(cd.tmaxMean))
        KeyValue("Massima normale (10-90%)", "${u.t(cd.tmaxP10)}…${u.t(cd.tmaxP90)}")
        KeyValue("Minima media", u.t1(cd.tminMean))
        KeyValue("Minima normale (10-90%)", "${u.t(cd.tminP10)}…${u.t(cd.tminP90)}")
        KeyValue("Record di caldo", "${u.t1(cd.recordMax)} (${cd.recordMaxYear})")
        KeyValue("Record di freddo", "${u.t1(cd.recordMin)} (${cd.recordMinYear})")
        Note("Dati ERA5 ${climate?.fromYear ?: ""}-${climate?.toYear ?: ""}, una settimana intorno a questa data. \"Normale\" = 8 anni su 10 sono stati in questo intervallo.")
    }
}

/** Confronto tra le fonti per il giorno scelto. */
@Composable
private fun SourcesTable(ens: Ensemble, date: java.time.LocalDate, variable: String, u: Units, metric: Metric) {
    val idx = ens.time.indices.filter { ens.time[it].toLocalDate() == date }
    data class Row3(val label: String, val origin: String, val color: Long, val a: Double?, val b: Double?)
    val rows = ens.members.mapNotNull { m ->
        val v = idx.mapNotNull { m.at(variable, it) }
        if (v.size < 18) return@mapNotNull null
        when (metric) {
            Metric.RAIN -> Row3(m.source.label, m.source.origin, m.source.color, v.sum(), v.count { it >= 0.1 }.toDouble())
            Metric.WIND -> Row3(m.source.label, m.source.origin, m.source.color, v.max(), idx.mapNotNull { m.at("wind_gusts_10m", it) }.maxOrNull())
            else -> Row3(m.source.label, m.source.origin, m.source.color, v.min(), v.max())
        }
    }
    if (rows.isEmpty()) return
    val (ha, hb) = when (metric) {
        Metric.RAIN -> "mm" to "ore"
        Metric.WIND -> "vento" to "raffiche"
        else -> "min" to "max"
    }
    fun fmt(v: Double?, second: Boolean) = when {
        v == null -> "–"
        metric == Metric.RAIN -> if (second) "%.0f".format(v) else "%.1f".format(v)
        metric == Metric.WIND -> u.wNum(v)
        metric == Metric.PRESSURE -> "%.0f".format(v)
        else -> u.t1(v)
    }
    GlassCard {
        SectionTitle("Confronto tra le fonti (${rows.size})", Icons.Filled.Hub)
        Row(Modifier.fillMaxWidth()) {
            Text("Fonte", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.6f))
            Text(ha, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
            Text(hb, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
        }
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(Color(r.color), RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1.6f)) {
                    Text(r.label, color = Palette.text, fontSize = 13.sp, maxLines = 1)
                    Text(r.origin, color = Palette.dim, fontSize = 10.sp, maxLines = 1)
                }
                Text(fmt(r.a, false), color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End, style = Tabular)
                Text(fmt(r.b, true), color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End, style = Tabular)
            }
        }
        val all = rows.mapNotNull { if (metric == Metric.RAIN || metric == Metric.WIND) it.a else it.b }
        Blend.stdDev(all)?.let { sd ->
            Note(
                when (metric) {
                    Metric.RAIN -> "Le fonti vanno da %.1f a %.1f mm.".format(all.min(), all.max())
                    else -> "Differenza tipica tra le fonti: ±%.1f.".format(if (metric == Metric.TEMP) u.deltaT(sd) else sd)
                }
            )
        }
    }
}

/** Tabella oraria: una cella "@iconN" mostra l'icona del tempo, "@windN" la freccia del vento. */
@Composable
private fun HourTable(cols: List<Pair<String, Dp>>, rows: List<List<String>>, f: Forecast) {
    val h = f.hourly
    val scenes = LocalScenes.current
    GlassCard(padding = 12.dp) {
        SectionTitle("Ora per ora", Icons.Filled.TableChart)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row { cols.forEach { (l, w) -> Text(l, color = Palette.dim, fontSize = 11.sp, modifier = Modifier.width(w), textAlign = TextAlign.Center) } }
            rows.forEach { r ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    r.forEachIndexed { c, v ->
                        val w = cols[c].second
                        when {
                            v.startsWith("@icon") -> Box(Modifier.width(w), contentAlignment = Alignment.Center) {
                                val i = v.removePrefix("@icon").toInt()
                                WeatherIcon(scenes.hour(f, i), (h.at("is_day", i) ?: 1.0) > 0.5, size = 20.dp)
                            }
                            v.startsWith("@wind") -> Row(Modifier.width(w), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                val i = v.removePrefix("@wind").toInt()
                                WindArrow(h.at("wind_direction_10m", i), size = 11.dp, color = Palette.dim)
                                Spacer(Modifier.width(4.dp))
                                Text(cardinal(h.at("wind_direction_10m", i)), color = Palette.text, fontSize = 12.sp)
                            }
                            else -> Text(v, color = if (c == 0) Palette.dim else Palette.text, fontSize = 12.sp, modifier = Modifier.width(w), textAlign = TextAlign.Center, style = Tabular, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

fun beaufortName(b: Int): String = listOf(
    "calma", "bava di vento", "brezza leggera", "brezza tesa", "vento moderato", "vento teso",
    "vento fresco", "vento forte", "burrasca", "burrasca forte", "tempesta", "fortunale", "uragano",
)[b.coerceIn(0, 12)]

