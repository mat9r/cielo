package it.cielo.meteo.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.MapLayer
import it.cielo.meteo.data.Moments
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.Sea
import it.cielo.meteo.data.Shore
import it.cielo.meteo.data.Snow
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.radarCovers
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Le frasi di "Mare e neve". */
object GroundText {
    fun sea(s: Sea, t: LocalDateTime, u: Units): String = listOfNotNull(
        s.wave(t)?.let { "onde ${Moments.metres(it)}, ${Sea.words(it)}" }, s.water(t)?.let { "acqua ${u.t(it)}" },
    ).joinToString(" · ").ifEmpty { "dati non disponibili adesso" }

    fun depth(p: Pair<Int, Int>?): String = when {
        p == null -> "–"
        p.second < 1 -> "niente neve"
        p.first == p.second -> "circa ${p.first} cm"
        else -> "${p.first}–${p.second} cm"
    }

    fun fall(p: Pair<Double, Double>?): String {
        if (p == null) return "–"
        val a = Math.round(p.first); val b = Math.round(p.second)
        return when { p.second < 0.1 -> "niente"; b < 1 -> "meno di 1 cm"; a == b -> "$a cm"; else -> "$a–$b cm" }
    }

    fun freezing(p: Pair<Double, Double>?): String {
        if (p == null) return "–"
        fun r(v: Double) = Math.round(v / 100) * 100
        return if (r(p.first) == r(p.second)) "${r(p.first)} m" else "${r(p.first)}–${r(p.second)} m"
    }

    fun day(d: LocalDate, today: LocalDate): String = when (d) {
        today -> "Oggi"; today.plusDays(1) -> "Domani"
        else -> d.format(DateTimeFormatter.ofPattern("EEEE d", Locale.ITALIAN)).replaceFirstChar { it.uppercase() }
    }
}

/** Nella schermata principale: una riga che apre la sezione, con i dati dei posti scelti. */
@Composable
fun GroundCard(st: GroundState, small: Boolean = false, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val sea = st.sea?.takeIf { st.seaPlace != null }
    val snow = st.snow?.takeIf { st.snowPlace != null }
    if (small) {
        Tile("Mare e neve", Icons.Filled.Waves, onOpen) {
            if (sea?.sea == null && snow == null) Text("Onde, acqua e neve", color = Palette.text, fontSize = 13.sp)
            sea?.sea?.let { Text(sea.place.name, color = Palette.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(GroundText.sea(it, it.now(), u), color = Palette.text, fontSize = 13.sp) }
            snow?.let { Text(it.place.name, color = Palette.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Neve a terra ${GroundText.depth(it.snow.depth(it.snow.now()))}", color = Palette.text, fontSize = 13.sp) }
        }
        return
    }
    GlassCard(padding = 14.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Waves, null, tint = Palette.info, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Mare e neve", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                if (sea?.sea == null && snow == null) Text("Onde, acqua, neve a terra e in arrivo", color = Palette.dim, fontSize = 13.sp)
                sea?.sea?.let { Text("${sea.place.name}: ${GroundText.sea(it, it.now(), u)}", color = Palette.text, fontSize = 13.sp) }
                snow?.let { Text("${it.place.name}: neve a terra ${GroundText.depth(it.snow.depth(it.snow.now()))}", color = Palette.text, fontSize = 13.sp) }
            }
            Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
        }
    }
}

/** Quello che serve per scegliere un posto senza cambiare la località aperta. */
class PlacePicker(val saved: List<Place>, val results: List<Place>, val details: Map<String, String>, val searching: Boolean, val failed: Boolean, val search: (String) -> Unit, val clear: () -> Unit)

@Composable
fun GroundScreen(
    st: GroundState, open: Place, limits: Map<Activity, Limits>, picker: PlacePicker,
    onAltitude: (Int?) -> Unit, onMap: (MapLayer) -> Unit,
) {
    // Si parte dalla parte che interessa di più a chi l'ha già impostata; altrimenti dalla stagione.
    var snowTab by rememberSaveable {
        mutableStateOf(when { st.seaPlace != null && st.snowPlace == null -> false; st.snowPlace != null && st.seaPlace == null -> true; else -> LocalDate.now().monthValue !in 5..10 })
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    val alt = limits[Activity.SNOW]?.alt
    LaunchedEffect(open.key, snowTab) { if (snowTab) st.loadSnow(open, alt) else st.loadSea(open) }
    DisposableEffect(Unit) { onDispose { picker.clear() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        val close = { picking = false; picker.clear() }
        BackHandler(enabled = picking, onBack = close)
        ScreenTitle("Mare e neve", close.takeIf { picking })
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Color(0x26000000), RoundedCornerShape(50)).padding(4.dp).slider(if (snowTab) 1 else 0, 2, Color(0x40FFFFFF), 50.dp)) {
            listOf(false to "Mare", true to "Neve").forEach { (v, label) ->
                val sel = v == snowTab
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .selectable(selected = sel, role = Role.Tab) { snowTab = v; picking = false; picker.clear() }.padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (sel) Palette.text else Palette.dim, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }
        val chosen = if (snowTab) st.snowPlace else st.seaPlace
        val place = chosen ?: open
        if (picking) Picker(picker, open, if (snowTab) "Cerca una località di montagna" else "Cerca una località di mare", Modifier.weight(1f)) { p ->
            if (snowTab) st.pickSnow(p, open, alt) else st.pickSea(p, open)
            picking = false
            picker.clear()
        } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Place, null, tint = Palette.dim, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(place.name, color = Palette.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (chosen == null) "La località che hai aperto" else if (snowTab) "La tua montagna" else "La tua spiaggia", color = Palette.dim, fontSize = 13.sp)
                    }
                    TextButton(onClick = { picking = true }) { Text("Cambia") }
                }
            }
            if (snowTab) snowItems(st, place, alt, onAltitude, onMap) else seaItems(st, place, onMap)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
internal fun Waiting(error: String?) {
    if (error != null) Text(error, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
    else Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.text) }
}

private fun LazyListScope.seaItems(st: GroundState, place: Place, onMap: (MapLayer) -> Unit) {
    val data = st.sea
    if (data == null) { item { Waiting(st.seaError) }; return }
    val s = data.sea
    if (s == null) {
        item { GlassCard { Text("${place.name} è lontana dal mare. Tocca \"Cambia\" e scegli una spiaggia: Cielo la ricorderà, senza cambiare la località del meteo.", color = Palette.text, style = MaterialTheme.typography.bodyMedium) } }
        mapItem(place, listOf(MapLayer.WAVES to "Onde sulla mappa", MapLayer.WATER to "Acqua sulla mappa"), onMap)
        return
    }
    val now = s.now()
    item { SeaNow(s, st.wind, now) }
    item {
        val t = s.times.filter { it >= now && it < now.plusHours(73) }
        GlassCard {
            SectionTitle("Onde nei prossimi 3 giorni", Icons.Filled.ShowChart)
            TimeChart(
                t, listOf(
                    ChartSeries("Onde", t.map(s::wave), Palette.rain, fill = true, format = { Moments.metres(it) }),
                    ChartSeries("Onda lunga", t.map(s::swell), Palette.sun, dashed = true, format = { Moments.metres(it) }),
                ), now = now, leftMin = 0.0, leftMax = Math.ceil(maxOf(0.4, t.mapNotNull(s::wave).maxOrNull() ?: 0.0) / 0.4 - 1e-6) * 0.4, leftFormat = { "%.1f".format(it) },
            )
            Text("L'onda lunga nasce lontano e può restare anche quando il vento è calato.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
    item {
        val u = LocalUnits.current
        GlassCard {
            SectionTitle("Giorno per giorno", Icons.Filled.DateRange)
            s.days(now).forEachIndexed { i, d ->
                val waves = (d.wave ?: 0.0) >= 0.1 // con il mare calmo ora e direzione non dicono niente
                if (i > 0) HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f))
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(GroundText.day(d.date, now.toLocalDate()), color = Palette.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            listOfNotNull(d.at?.takeIf { waves }?.let { "più alte verso le ${it.hour}" }, d.from?.takeIf { waves }?.let { "da ${RadarText.side(it)}" }, d.water?.let { "acqua ${u.t(it)}" }).joinToString(", ").replaceFirstChar { it.uppercase() },
                            color = Palette.dim, fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(d.wave?.let { if (waves) "fino a ${Moments.metres(it)}" else "quasi piatto" } ?: "–", color = Palette.text, style = MaterialTheme.typography.bodyMedium.merge(Tabular))
                        d.wave?.let { Text(Sea.words(it), color = Sea.level(it).color(), fontSize = 13.sp) }
                    }
                }
            }
        }
    }
    mapItem(place, listOf(MapLayer.WAVES to "Onde sulla mappa", MapLayer.WATER to "Acqua sulla mappa"), onMap)
    item { Text("Onde e acqua sono previste al largo, con dati di Copernicus Marine e altri modelli: a riva e nelle baie possono essere diverse. Prima di uscire in barca leggi il bollettino del mare ufficiale.", color = Palette.dim, fontSize = 12.sp) }
}

@Composable
private fun SeaNow(s: Sea, wind: Shore?, now: LocalDateTime) {
    val u = LocalUnits.current
    val wave = s.wave(now)
    GlassCard {
        SectionTitle("Adesso", Icons.Filled.Waves)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Text(wave?.let(Moments::metres) ?: "–", color = Palette.text, fontSize = 40.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.width(14.dp))
            Column {
                if (wave != null) Text("Mare ${Sea.words(wave)}", color = Sea.level(wave).color(), style = MaterialTheme.typography.titleMedium)
                Text("altezza delle onde", color = Palette.dim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.padding(4.dp))
        KeyValue("Temperatura dell'acqua", u.t1(s.water(now)))
        s.from(now)?.let { KeyValue("Onde da", RadarText.side(it)) }
        s.period(now)?.let { KeyValue("Un'onda ogni", "%.0f secondi".format(it)) }
        wind?.wind(now)?.let { w -> KeyValue("Vento a riva", u.w(w) + (wind.from(now)?.let { " da " + RadarText.side(it) } ?: "")) }
        wind?.gust(now)?.let { KeyValue("Raffiche", u.w(it)) }
        if (s.km >= 5) Text("Il punto di mare più vicino è a circa %.0f km.".format(s.km), color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun LazyListScope.snowItems(st: GroundState, place: Place, alt: Int?, onAltitude: (Int?) -> Unit, onMap: (MapLayer) -> Unit) {
    item {
        GlassCard {
            Text("A che quota? (metri; il trattino è quella della località)", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            Choice(listOf(null, 1000, 1500, 2000, 2500, 3000), alt, { it?.toString() ?: "–" }, onAltitude)
        }
    }
    val s = st.snow?.snow
    if (s == null) { item { Waiting(st.snowError) }; return }
    val now = s.now()
    item { SnowNow(s, now) }
    item {
        val u = LocalUnits.current
        GlassCard {
            SectionTitle("Neve in arrivo a ${s.altitude} m", Icons.Filled.DateRange)
            s.days(now).forEachIndexed { i, d ->
                if (i > 0) HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f))
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(GroundText.day(d.date, now.toLocalDate()), color = Palette.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            listOfNotNull("Da ${u.t(d.min)} a ${u.t(d.max)}", d.freezing?.let { "zero a ${GroundText.freezing(it)}" }, d.gust?.takeIf { it >= 50 }?.let { "raffiche ${u.w(it)}" }).joinToString(", "),
                            color = Palette.dim, fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    val much = (d.fall?.second ?: 0.0) >= 1
                    Text(GroundText.fall(d.fall), color = if (much) Palette.snow else Palette.dim, style = MaterialTheme.typography.bodyMedium.merge(Tabular), fontWeight = if (much) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Text("Con due numeri, i modelli non sono d'accordo: il primo è quello che ne vede meno, il secondo quello che ne vede di più.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
    item {
        val u = LocalUnits.current
        val t = s.times.filter { it >= now && it < now.plusHours(73) }
        GlassCard {
            SectionTitle("Neve e temperatura", Icons.Filled.ShowChart)
            TimeChart(
                t, listOf(
                    ChartSeries("Neve (cm/h)", t.map(s::fall), Palette.snow, SeriesKind.BAR, format = { "%.1f cm".format(it) }),
                    ChartSeries("Temperatura", t.map { x -> s.temp(x)?.let(u::tc) }, Palette.temp, rightAxis = true, format = { "%.0f°".format(it) }),
                ), now = now, leftMin = 0.0, leftMax = maxOf(1.0, t.mapNotNull(s::fall).maxOrNull() ?: 0.0), leftFormat = { "%.1f".format(it) }, rightFormat = { "%.0f°".format(it) },
            )
        }
    }
    mapItem(place, listOf(MapLayer.SNOW to "Neve a terra sulla mappa"), onMap)
    item { Avalanches() }
}

@Composable
private fun SnowNow(s: Snow, now: LocalDateTime) {
    val u = LocalUnits.current
    val depth = s.depth(now)
    GlassCard {
        SectionTitle("Adesso", Icons.Filled.AcUnit)
        Text(GroundText.depth(depth).replaceFirstChar { it.uppercase() }, color = Palette.text, fontSize = 34.sp, fontWeight = FontWeight.Light)
        Text(if ((depth?.second ?: 0) < 1) "neve a terra nella zona, secondo i modelli" else "di neve a terra nella zona, secondo i modelli: in alto può essercene di più", color = Palette.dim, fontSize = 13.sp)
        Spacer(Modifier.padding(4.dp))
        KeyValue("Caduta nelle ultime 48 ore", s.fresh(now)?.let { GroundText.fall(it to it) } ?: "–")
        KeyValue("Temperatura a ${s.altitude} m", u.t(s.temp(now)))
        s.feels(now)?.let { KeyValue("Percepita", u.t(it)) }
        s.freezing(now)?.let { KeyValue("Zero termico", GroundText.freezing(it to it)) }
        s.gust(now)?.let { KeyValue("Raffiche", u.w(it)) }
    }
}

/** Il pericolo valanghe non si può stimare dal meteo: si rimanda al bollettino ufficiale. */
@Composable
private fun Avalanches() {
    val ctx = LocalContext.current
    GlassCard(padding = 14.dp, onClick = {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://bollettini.aineva.it/bulletin/latest"))) } catch (e: ActivityNotFoundException) { /* nessun browser */ }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = Palette.warn, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Pericolo valanghe", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text("Cielo non lo calcola. Per le Alpi italiane apri il bollettino ufficiale AINEVA prima di uscire dalle piste.", color = Palette.dim, fontSize = 13.sp)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
        }
    }
}

private fun LazyListScope.mapItem(place: Place, links: List<Pair<MapLayer, String>>, onMap: (MapLayer) -> Unit) {
    if (!radarCovers(place)) return
    item {
        GlassCard(padding = 4.dp) {
            links.forEach { (l, text) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { onMap(l) }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Map, null, tint = Palette.info, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(text, color = Palette.text, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
                }
            }
        }
    }
}

/** Cercare un posto senza cambiare la località aperta. */
@Composable
internal fun Picker(p: PlacePicker, open: Place, hint: String, modifier: Modifier, onPick: (Place?) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    Column(modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = q, onValueChange = { q = it; p.search(it) }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
            placeholder = { Text(hint, color = Palette.dim) }, leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.dim) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search), shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Palette.text, unfocusedTextColor = Palette.text),
        )
        if (p.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        val typed = q.trim().length >= 2
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (!typed) item(key = "aperta") { PickRow("Segui la località aperta", "Adesso ${open.name}") { onPick(null) } }
            items(if (typed) p.results else p.saved, key = { it.key }) { x -> PickRow(x.name, p.details[x.key].takeIf { typed } ?: x.subtitle) { onPick(x) } }
            if (typed && !p.searching && p.results.isEmpty()) item {
                Text(
                    if (p.failed) "La ricerca non funziona adesso: controlla la connessione e riprova." else "Nessuna località trovata per \"${q.trim()}\".",
                    color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun PickRow(name: String, detail: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp)) {
        Text(name, color = Palette.text, style = MaterialTheme.typography.bodyLarge)
        if (detail.isNotBlank()) Text(detail, color = Palette.dim, fontSize = 13.sp)
    }
}
