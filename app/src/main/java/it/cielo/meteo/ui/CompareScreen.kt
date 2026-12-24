package it.cielo.meteo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Compare
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.dayName

/** Due località una accanto all'altra, giorno per giorno. */
@Composable
fun CompareScreen(vm: WeatherViewModel, onBack: () -> Unit) {
    val all = vm.comparable
    LaunchedEffect(Unit) {
        val p = vm.pair?.takeIf { (a, b) -> all.any { it.key == a.key } && all.any { it.key == b.key } }
        val a = p?.first ?: vm.selected?.takeIf { s -> all.any { it.key == s.key } } ?: all.firstOrNull() ?: return@LaunchedEffect
        val b = p?.second ?: all.firstOrNull { it.key != a.key } ?: return@LaunchedEffect
        vm.compare(a, b)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Confronto", onBack) {
            if (vm.comparing) CircularProgressIndicator(Modifier.padding(14.dp).height(20.dp).width(20.dp), color = Palette.text, strokeWidth = 2.dp)
        }
        val (a, b) = vm.pair ?: return@Column
        CompareContent(
            a, b, all, vm.compared[a.key], vm.compared[b.key], vm.compareError, Modifier.weight(1f),
            onFirst = { vm.compare(it, if (it.key == b.key) a else b) }, onSecond = { vm.compare(if (it.key == a.key) b else a, it) },
        )
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
internal fun CompareContent(
    a: Place, b: Place, all: List<Place>, fa: Forecast?, fb: Forecast?, error: String?, modifier: Modifier,
    onFirst: (Place) -> Unit, onSecond: (Place) -> Unit,
) {
    val u = LocalUnits.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Picker(a, all, "Prima località", Modifier.weight(1f), onFirst)
            Picker(b, all, "Seconda località", Modifier.weight(1f), onSecond)
        }
        if (error != null) Text(error, color = Palette.warn, fontSize = 14.sp)
        if (fa == null || fb == null) {
            if (error == null) Text("Carico le previsioni…", color = Palette.dim)
            return@Column
        }
        val rows = remember(fa, fb) { Compare.rows(fa, fb) }
        val week = remember(rows) { Compare.weekend(rows) }
        if (week.isNotEmpty()) GlassCard {
            SectionTitle("Nel fine settimana", Icons.Filled.Weekend)
            Text(Compare.words(fa, fb, week, u), color = Palette.text, style = MaterialTheme.typography.bodyLarge)
        }
        GlassCard {
            val today = fa.currentTime.toLocalDate()
            Row(Modifier.padding(bottom = 6.dp)) {
                Spacer(Modifier.width(64.dp))
                listOf(a, b).forEach { Text(it.name, color = Palette.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp)) }
            }
            rows.forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f))
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayName(r.date, today), color = Palette.text, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, modifier = Modifier.width(64.dp))
                    Day(fa, r.a, Modifier.weight(1f))
                    Day(fb, r.b, Modifier.weight(1f))
                }
            }
        }
        Text("Massima e minima del giorno, probabilità di pioggia e raffiche di vento in ${u.wind.label}, se superano ${u.wNum(40.0)}.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 24.dp))
    }
}

@Composable
private fun Day(f: Forecast, i: Int, modifier: Modifier) {
    val u = LocalUnits.current
    val d = f.daily
    val max = u.t(d.at("temperature_2m_max", i)); val min = u.t(d.at("temperature_2m_min", i))
    val rain = "%.0f%%".format(d.at("precipitation_probability_max", i) ?: 0.0)
    val gust = d.at("wind_gusts_10m_max", i)?.takeIf { it >= 40 }
    val code = d.at("weather_code", i)?.toInt()
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = "${f.place.name}: ${WeatherCodes.describe(code)}, massima $max, minima $min, pioggia $rain" + (gust?.let { ", raffiche ${u.w(it)}" } ?: "")
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WeatherIcon(WeatherCodes.sky(code), true, size = 28.dp)
        Spacer(Modifier.width(8.dp))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(max, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, style = Tabular)
                Text("  $min", color = Palette.dim, fontSize = 14.sp, style = Tabular)
            }
            Text(rain, color = Palette.rainText, fontSize = 13.sp, style = Tabular)
            if (gust != null) Text("Vento ${u.wNum(gust)}", color = Palette.dim, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun Picker(p: Place, all: List<Place>, label: String, modifier: Modifier, onPick: (Place) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        GlassCard(padding = 12.dp, onClick = { open = true }) {
            Text(label, color = Palette.dim, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, color = Palette.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ExpandMore, "Cambia", tint = Palette.dim)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            all.forEach { x ->
                DropdownMenuItem(text = { Text(if (x.isGps) "${x.name} (dove ti trovi)" else x.name) }, onClick = { open = false; if (x.key != p.key) onPick(x) })
            }
        }
    }
}
