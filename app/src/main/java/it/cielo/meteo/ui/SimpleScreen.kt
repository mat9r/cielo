package it.cielo.meteo.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Masks
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Insights
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.aqiLabel
import it.cielo.meteo.data.cardinal
import it.cielo.meteo.data.dayName
import it.cielo.meteo.data.uvLabel
import java.time.Duration
import java.time.format.DateTimeFormatter

private val hm = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun SimpleScreen(f: Forecast, air: AirQuality?, contentPadding: PaddingValues) {
    val u = LocalUnits.current
    val h = f.hourly
    val i0 = f.nowIndex
    val isDay = (f.cur("is_day") ?: 1.0) > 0.5
    val code = f.cur("weather_code")?.toInt()

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        // ------------------------------------------------ eroe
        item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WeatherIcon(WeatherCodes.sky(code), isDay, size = 96.dp)
                Text(u.t(f.cur("temperature_2m")), style = MaterialTheme.typography.displayLarge, color = Palette.text)
                Text(WeatherCodes.describe(code), style = MaterialTheme.typography.titleLarge, color = Palette.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Percepita ${u.t(f.cur("apparent_temperature"))}  ·  Max ${u.t(f.daily.at("temperature_2m_max", 0))}  Min ${u.t(f.daily.at("temperature_2m_min", 0))}",
                    color = Palette.dim, style = MaterialTheme.typography.bodyLarge,
                )
            }
        }

        // ------------------------------------------------ in breve
        item {
            GlassCard {
                SectionTitle("In breve", Icons.Filled.Lightbulb)
                Text(Insights.headline(f, u), color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Insights.simple(f, u, air).forEach { ins ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                        Text(ins.icon, fontSize = 18.sp, modifier = Modifier.width(30.dp))
                        Text(ins.text, color = Palette.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        LevelDot(ins.level, Modifier.padding(top = 6.dp))
                    }
                }
            }
        }

        // ------------------------------------------------ prossime ore
        item {
            GlassCard(padding = 0.dp) {
                SectionTitle("Prossime 24 ore", Icons.Filled.Schedule, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
                val range = (i0 until minOf(i0 + 25, h.time.size)).toList()
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                    items(range) { i ->
                        val t = h.time[i]
                        val prob = h.at("precipitation_probability", i) ?: 0.0
                        Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (i == i0) "Ora" else t.format(DateTimeFormatter.ofPattern("HH")), color = Palette.dim, fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            WeatherIcon(WeatherCodes.sky(h.at("weather_code", i)?.toInt()), (h.at("is_day", i) ?: 1.0) > 0.5, size = 30.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(u.t(h.at("temperature_2m", i)), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (prob >= 10) "%.0f%%".format(prob) else " ",
                                color = Palette.rain, fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }

        // ------------------------------------------------ prossimi giorni
        item {
            GlassCard {
                SectionTitle("Prossimi ${f.daily.date.size} giorni", Icons.Filled.CalendarMonth)
                val d = f.daily
                val mins = d["temperature_2m_min"].filterNotNull()
                val maxs = d["temperature_2m_max"].filterNotNull()
                val absMin = mins.minOrNull() ?: 0.0
                val absMax = maxs.maxOrNull() ?: 1.0
                val today = f.currentTime.toLocalDate()
                var expanded by remember { mutableStateOf<Int?>(null) }
                d.date.forEachIndexed { i, date ->
                    if (i > 0) Divider(color = Palette.faint.copy(alpha = 0.15f))
                    Column(Modifier.fillMaxWidth().clickable { expanded = if (expanded == i) null else i }.padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(dayName(date, today), color = Palette.text, modifier = Modifier.width(72.dp), fontWeight = FontWeight.Medium)
                            WeatherIcon(WeatherCodes.sky(d.at("weather_code", i)?.toInt()), true, size = 28.dp)
                            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                                val p = d.at("precipitation_probability_max", i) ?: 0.0
                                if (p >= 20) Text("%.0f%%".format(p), color = Palette.rain, fontSize = 12.sp)
                            }
                            Text(u.t(d.at("temperature_2m_min", i)), color = Palette.dim, modifier = Modifier.width(36.dp), textAlign = TextAlign.End, style = Tabular)
                            Spacer(Modifier.width(8.dp))
                            RangeBar(d.at("temperature_2m_min", i) ?: 0.0, d.at("temperature_2m_max", i) ?: 0.0, absMin, absMax, Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(u.t(d.at("temperature_2m_max", i)), color = Palette.text, modifier = Modifier.width(36.dp), style = Tabular)
                        }
                        AnimatedVisibility(expanded == i) {
                            Column(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
                                Text(WeatherCodes.describe(d.at("weather_code", i)?.toInt()), color = Palette.text, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                KeyValue("Pioggia", "%.1f mm in %.0f ore".format(d.at("precipitation_sum", i) ?: 0.0, d.at("precipitation_hours", i) ?: 0.0))
                                KeyValue("Vento max", "${u.w(d.at("wind_speed_10m_max", i))} da ${cardinal(d.at("wind_direction_10m_dominant", i))}")
                                KeyValue("Raffiche", u.w(d.at("wind_gusts_10m_max", i)))
                                KeyValue("Indice UV", "%.0f · %s".format(d.at("uv_index_max", i) ?: 0.0, uvLabel(d.at("uv_index_max", i)).first))
                                KeyValue("Sole", "%.1f ore".format((d.at("sunshine_duration", i) ?: 0.0) / 3600))
                                KeyValue("Alba / tramonto", "${d.sunrise.getOrNull(i)?.format(hm) ?: "–"} / ${d.sunset.getOrNull(i)?.format(hm) ?: "–"}")
                            }
                        }
                    }
                }
            }
        }

        // ------------------------------------------------ riquadri
        item {
            val uv = f.cur("uv_index")
            val (uvTxt, uvLvl) = uvLabel(f.daily.at("uv_index_max", 0))
            val aqi = air?.current?.get("european_aqi")
            val (aqiTxt, aqiLvl) = aqiLabel(aqi)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile("Vento", Icons.Filled.Air, Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(u.wNum(f.cur("wind_speed_10m")), color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                                Text(u.wind.label, color = Palette.dim, fontSize = 12.sp)
                                Text("Raffiche ${u.w(f.cur("wind_gusts_10m"))}", color = Palette.dim, fontSize = 12.sp)
                            }
                            Compass(f.cur("wind_direction_10m"), size = 64.dp)
                        }
                        Text("Da ${cardinal(f.cur("wind_direction_10m"))}", color = Palette.text, fontSize = 13.sp)
                    }
                    Tile("Umidità", Icons.Filled.WaterDrop, Modifier.weight(1f)) {
                        Text("%.0f%%".format(f.cur("relative_humidity_2m") ?: 0.0), color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        Text("Punto di rugiada ${u.t(f.cur("dew_point_2m"))}", color = Palette.dim, fontSize = 12.sp)
                        val td = f.cur("dew_point_2m") ?: 0.0
                        Text(
                            when { td >= 20 -> "Molto afoso"; td >= 16 -> "Afoso"; td >= 10 -> "Confortevole"; else -> "Aria secca" },
                            color = Palette.text, fontSize = 13.sp,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile("Indice UV", Icons.Filled.WbSunny, Modifier.weight(1f)) {
                        Text("%.0f".format(uv ?: 0.0), color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        Text("Max oggi %.0f".format(f.daily.at("uv_index_max", 0) ?: 0.0), color = Palette.dim, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) { LevelDot(uvLvl); Spacer(Modifier.width(6.dp)); Text(uvTxt, color = Palette.text, fontSize = 13.sp) }
                    }
                    Tile("Aria", Icons.Filled.Masks, Modifier.weight(1f)) {
                        Text(aqi?.let { "%.0f".format(it) } ?: "–", color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        Text("Indice europeo (EAQI)", color = Palette.dim, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) { LevelDot(aqiLvl); Spacer(Modifier.width(6.dp)); Text(aqiTxt, color = Palette.text, fontSize = 13.sp) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile("Sole", Icons.Filled.WbTwilight, Modifier.weight(1f)) {
                        val sr = f.daily.sunrise.getOrNull(0)
                        val ss = f.daily.sunset.getOrNull(0)
                        Text("↑ ${sr?.format(hm) ?: "–"}", color = Palette.text, fontSize = 20.sp)
                        Text("↓ ${ss?.format(hm) ?: "–"}", color = Palette.text, fontSize = 20.sp)
                        if (sr != null && ss != null) {
                            val dl = Duration.between(sr, ss)
                            Text("Luce: ${dl.toHours()}h ${dl.toMinutes() % 60}m", color = Palette.dim, fontSize = 12.sp)
                        }
                    }
                    Tile("Pressione", Icons.Filled.Compress, Modifier.weight(1f)) {
                        val p0 = f.cur("pressure_msl")
                        val p3 = h.at("pressure_msl", (i0 - 3).coerceAtLeast(0))
                        Text("%.0f".format(p0 ?: 0.0), color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        Text("hPa", color = Palette.dim, fontSize = 12.sp)
                        val trend = if (p0 != null && p3 != null) p0 - p3 else 0.0
                        Text(
                            when { trend <= -1 -> "↘ In calo"; trend >= 1 -> "↗ In aumento"; else -> "→ Stabile" },
                            color = Palette.text, fontSize = 13.sp,
                        )
                    }
                }
            }
        }

        item { Footer(f) }
    }
}

@Composable
fun Tile(title: String, icon: ImageVector, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    GlassCard(modifier.height(150.dp), padding = 14.dp) {
        SectionTitle(title, icon)
        content()
    }
}

@Composable
fun Footer(f: Forecast) {
    val ago = (System.currentTimeMillis() - f.fetchedAtMillis) / 60_000
    val agoTxt = when {
        ago < 1 -> "adesso"
        ago < 60 -> "$ago min fa"
        else -> "${ago / 60} h fa"
    }
    Text(
        "Aggiornato $agoTxt${if (f.fromCache) " (dati salvati)" else ""} · Dati Open-Meteo.com (CC BY 4.0)",
        color = Palette.dim.copy(alpha = 0.7f), fontSize = 11.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
    )
}
