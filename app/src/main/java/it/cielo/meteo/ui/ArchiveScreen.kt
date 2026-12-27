package it.cielo.meteo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Archive
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Rank
import it.cielo.meteo.data.Span
import it.cielo.meteo.data.Units
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** Le frasi dell'archivio. */
object ArchiveText {
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, Locale.ITALIAN)
    private val long = f("EEEE d MMMM yyyy"); private val short = f("d MMM yyyy"); private val dm = f("d MMMM"); private val my = f("MMMM yyyy"); private val m = f("MMMM")

    fun date(d: LocalDate): String = d.format(long).replaceFirstChar { it.uppercase() }
    fun brief(d: LocalDate): String = d.format(short)
    fun dayMonth(d: LocalDate): String = if (d.dayOfMonth == 1) "1º ${d.format(m)}" else d.format(dm)
    fun month(y: YearMonth): String = y.format(my).replaceFirstChar { it.uppercase() }
    fun monthName(month: Int): String = YearMonth.of(2000, month).format(m)

    /** "2,3° sopra la media 1991-2020" */
    fun anomaly(c: Double?, u: Units): String? {
        if (c == null) return null
        val d = u.deltaT(c)
        val norm = "media ${Archive.NORM.first}-${Archive.NORM.last}"
        return if (abs(d) < 0.25) "Nella $norm" else "%.1f° %s la %s".format(abs(d), if (d > 0) "sopra" else "sotto", norm)
    }

    /** [what] è "dicembre" oppure "anno". */
    fun rank(r: Rank?, what: String): String? = r?.takeIf(::telling)?.let {
        val how = if (it.warm) "più caldo" else "più freddo"
        if (it.place == 1) (if (what == "anno") "L'anno " else if (what[0] in "a") "L'$what " else "Il $what ") + "$how dal ${Archive.FROM}" else "${it.place}º $what $how su ${it.of}"
    }

    fun rankDay(r: Rank?, d: LocalDate): String? = r?.takeIf(::telling)?.let {
        "È il ${if (it.place == 1) "" else "${it.place}º "}più ${if (it.warm) "caldo" else "freddo"} tra i ${it.of} \"${dayMonth(d)}\" dell'archivio"
    }

    /** A metà classifica un posto non dice niente. */
    private fun telling(r: Rank) = r.place <= 10

    fun ofDay(d: LocalDate) = (if (d.dayOfMonth == 8 || d.dayOfMonth == 11) "L'" else "Il ") + dayMonth(d)

    fun decade(d: Int): String = if (d < 2000) "Anni '${d % 100}" else "$d-${d + 9}"
}

private enum class Look(val label: String) { DAY("Giorno"), MONTH("Mese"), YEAR("Anno"), RECORDS("Record") }

/** L'archivio delle temperature dal 1940: un giorno, un mese, un anno, i record. */
@Composable
fun ArchiveScreen(st: ArchiveState, open: Place, picker: PlacePicker) {
    var look by rememberSaveable { mutableStateOf(Look.DAY) }
    // Una data sola per tutte le viste: passando da "Giorno" a "Mese" si resta nello stesso periodo.
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var allYears by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(open.key) { st.load(open) }
    DisposableEffect(Unit) { onDispose { picker.clear() } }
    val place = st.picked ?: open

    Column(Modifier.fillMaxSize().imePadding()) {
        val close = { picking = false; picker.clear() }
        BackHandler(enabled = picking, onBack = close)
        ScreenTitle("Archivio", close.takeIf { picking })
        if (picking) {
            Picker(picker, open, "Cerca una località", Modifier.weight(1f)) { p -> st.pick(p, open); close() }
            return@Column
        }
        val where = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Place, null, tint = Palette.dim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(place.name, color = Palette.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Temperature dal ${Archive.FROM}", color = Palette.dim, fontSize = 13.sp)
                }
                TextButton(onClick = { picking = true }) { Text("Cambia") }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp)) { Choice(Look.values().toList(), look, { it.label }) { look = it } }
        val a = st.data
        if (a == null) { Box(Modifier.padding(16.dp)) { where() }; Loading(st, open); return@Column }
        val date = (chosen?.let(LocalDate::ofEpochDay) ?: a.end).coerceIn(a.start, a.end)
        val go: (LocalDate) -> Unit = { chosen = it.coerceIn(a.start, a.end).toEpochDay() }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(key = "posto") { where() }
            when (look) {
                Look.DAY -> dayItems(a, date, allYears, { allYears = !allYears }, go)
                Look.MONTH -> monthItems(a, date, go) { look = Look.DAY; go(it) }
                Look.YEAR -> yearItems(a, date, go) { look = Look.MONTH; go(it) }
                Look.RECORDS -> recordItems(a) { l, d -> look = l; go(d) }
            }
            item {
                Text(
                    "Dati Open-Meteo (ERA5 ed ECMWF), aggiornati al ${ArchiveText.brief(a.end)}. Sono ricostruzioni fatte da un modello con le misure dell'epoca, non i numeri di una stazione: " +
                        "possono sbagliare di un grado o due, di più nelle valli e negli anni più lontani.",
                    color = Palette.dim, fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun Loading(st: ArchiveState, open: Place) {
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        val e = st.error
        if (e != null) {
            Text(e, color = Palette.text, textAlign = TextAlign.Center)
            TextButton(onClick = { st.load(open) }) { Text("Riprova") }
        } else {
            CircularProgressIndicator(color = Palette.text)
            Text(
                if (st.waiting) "Troppe richieste in poco tempo: riprovo da solo tra un minuto." else "Scarico le temperature dal ${Archive.FROM}. Serve solo la prima volta: poi restano sul telefono.",
                color = Palette.dim, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/** Avanti e indietro nel tempo; toccando la scritta si sceglie la data. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stepper(text: String, unit: String, back: (() -> Unit)?, next: (() -> Unit)?, yearBack: (() -> Unit)? = null, yearNext: (() -> Unit)? = null, years: Boolean = false, onPick: () -> Unit) {
    GlassCard(padding = 6.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { back?.invoke() }, enabled = back != null) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "$unit prima", tint = if (back != null) Palette.text else Palette.faint) }
            Text(
                text, color = Palette.text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Scegli", role = Role.Button, onClick = onPick).padding(vertical = 12.dp),
            )
            IconButton(onClick = { next?.invoke() }, enabled = next != null) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "$unit dopo", tint = if (next != null) Palette.text else Palette.faint) }
        }
        if (years) FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            TextButton(onClick = { yearBack?.invoke() }, enabled = yearBack != null) { Text("Un anno prima") }
            TextButton(onClick = onPick) { Text("Scegli") }
            TextButton(onClick = { yearNext?.invoke() }, enabled = yearNext != null) { Text("Un anno dopo") }
        }
    }
}

/** Estremi del grafico con quattro intervalli interi: niente gradi con la virgola sull'asse. */
internal fun wholeAxis(values: List<Double?>): Pair<Double, Double> {
    val v = values.filterNotNull().ifEmpty { return 0.0 to 4.0 }
    val lo = v.min(); val hi = v.max()
    for (step in listOf(1.0, 2.0, 5.0, 10.0, 20.0)) {
        val a = floor(lo / step) * step
        if (a + 4 * step >= hi) return a to a + 4 * step
    }
    return lo to hi
}

private val yearAxis: (LocalDateTime) -> String? = { t -> if (t.year % 20 == 0) "${t.year}" else null }
private fun jan(y: Int) = LocalDate.of(y, 1, 1).atStartOfDay()

@OptIn(ExperimentalMaterial3Api::class)
private fun LazyListScope.dayItems(a: Archive, date: LocalDate, all: Boolean, onAll: () -> Unit, go: (LocalDate) -> Unit) {
    item(key = "giorno") {
        var pick by rememberSaveable { mutableStateOf(false) }
        fun to(d: LocalDate): (() -> Unit)? = if (d in a.start..a.end) ({ go(d) }) else null
        Stepper(ArchiveText.date(date), "Giorno", to(date.minusDays(1)), to(date.plusDays(1)), to(date.minusYears(1)), to(date.plusYears(1)), years = true) { pick = true }
        if (pick) {
            val ms = 86_400_000L
            val s = rememberDatePickerState(
                initialSelectedDateMillis = date.toEpochDay() * ms, yearRange = a.years,
                selectableDates = remember(a) { object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / ms in a.start.toEpochDay()..a.end.toEpochDay() } },
            )
            DatePickerDialog(
                onDismissRequest = { pick = false },
                confirmButton = { TextButton(onClick = { pick = false; s.selectedDateMillis?.let { go(LocalDate.ofEpochDay(it / ms)) } }) { Text("Vai") } },
                dismissButton = { TextButton(onClick = { pick = false }) { Text("Annulla") } },
            ) { DatePicker(s, title = null) }
        }
    }
    item(key = "valori") {
        val u = LocalUnits.current
        val t = a.at(date); val n = a.norm(date)
        GlassCard {
            SectionTitle("Che temperatura faceva", Icons.Filled.Thermostat)
            if (t == null) Text("Per questo giorno non ci sono dati.", color = Palette.dim)
            else {
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                    Big("Minima", u.t1(t.min), Modifier.weight(1f)); Big("Massima", u.t1(t.max), Modifier.weight(1f))
                }
                Facts(ArchiveText.anomaly(n?.let { t.mean - it.mean }, u), ArchiveText.rankDay(a.rankDay(date), date))
                if (n != null) Text("In questo periodo di solito: ${u.t(n.min)} di minima e ${u.t(n.max)} di massima.", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    item(key = "anni") {
        val u = LocalUnits.current
        val list = remember(a, date.monthValue, date.dayOfMonth) { a.sameDay(date.monthValue, date.dayOfMonth) }
        GlassCard {
            SectionTitle("${ArchiveText.ofDay(date)} negli anni", Icons.Filled.ShowChart)
            val times = remember(list) { list.map { jan(it.first) } }
            val (lo, hi) = wholeAxis(list.flatMap { listOf(u.tc(it.second.min), u.tc(it.second.max)) })
            TimeChart(
                times, listOf(
                    ChartSeries("Massima", list.map { u.tc(it.second.max) }, Palette.temp, format = { "%.1f°".format(it) }),
                    ChartSeries("Minima", list.map { u.tc(it.second.min) }, Palette.rain, format = { "%.1f°".format(it) }),
                ), leftMin = lo, leftMax = hi, leftFormat = { "%.0f°".format(it) }, axis = yearAxis.takeIf { list.size > 40 } ?: { "${it.year}".takeIf { _ -> it.year % 16 == 0 } }, title = { "${it.year}" },
            )
            Spacer(Modifier.padding(4.dp))
            list.maxByOrNull { it.second.max }?.let { (y, t) -> LinkRow("Massima più alta", "${u.t1(t.max)} nel $y") { go(date.withYear(y)) } }
            list.minByOrNull { it.second.min }?.let { (y, t) -> LinkRow("Minima più bassa", "${u.t1(t.min)} nel $y") { go(date.withYear(y)) } }
            TextButton(onClick = onAll, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(if (all) "Nascondi l'elenco" else "Tutti gli anni in elenco") }
            if (all) {
                Cells("Anno", "Min", "Max", head = true)
                list.asReversed().forEach { (y, t) -> Cells("$y", u.t1(t.min), u.t1(t.max), on = y == date.year) { go(date.withYear(y)) } }
            }
        }
    }
}

private fun LazyListScope.monthItems(a: Archive, date: LocalDate, go: (LocalDate) -> Unit, openDay: (LocalDate) -> Unit) {
    val m = YearMonth.from(date)
    val first = YearMonth.from(a.start); val last = YearMonth.from(a.end)
    fun jump(x: YearMonth) = go(x.atDay(minOf(date.dayOfMonth, x.lengthOfMonth())))
    item(key = "mese") {
        var pick by rememberSaveable { mutableStateOf(false) }
        fun to(x: YearMonth): (() -> Unit)? = if (x in first..last) ({ jump(x) }) else null
        Stepper(ArchiveText.month(m), "Mese", to(m.minusMonths(1)), to(m.plusMonths(1)), to(m.minusYears(1)), to(m.plusYears(1)), years = true) { pick = true }
        if (pick) WhenDialog(a.years, m.year, m.monthValue, { pick = false }) { y, mm -> pick = false; jump(YearMonth.of(y, mm ?: m.monthValue).coerceIn(first, last)) }
    }
    val s = a.month(m)
    if (s == null) { item { Text("Per questo mese non ci sono dati.", color = Palette.dim) }; return }
    item(key = "medie") { Averages(s, if (s.whole) "Le medie del mese" else "Le medie finora", ArchiveText.rank(a.rankMonth(m), ArchiveText.monthName(m.monthValue)), a, openDay) }
    item(key = "giorni") {
        val u = LocalUnits.current
        val days = (1..m.lengthOfMonth()).map(m::atDay)
        val (lo, hi) = wholeAxis(days.flatMap { d -> listOf(a.norm(d), a.at(d)).flatMap { t -> listOf(t?.let { u.tc(it.min) }, t?.let { u.tc(it.max) }) } })
        GlassCard {
            SectionTitle("Giorno per giorno", Icons.Filled.DateRange)
            TimeChart(
                remember(m) { days.map { it.atStartOfDay() } }, listOf(
                    ChartSeries("Di solito", days.map { d -> a.norm(d)?.let { u.tc(it.max) } }, Palette.dim, SeriesKind.BAND, format = { "%.0f°".format(it) }, lower = days.map { d -> a.norm(d)?.let { u.tc(it.min) } }),
                    ChartSeries("Massima", days.map { d -> a.at(d)?.let { u.tc(it.max) } }, Palette.temp, format = { "%.1f°".format(it) }),
                    ChartSeries("Minima", days.map { d -> a.at(d)?.let { u.tc(it.min) } }, Palette.rain, format = { "%.1f°".format(it) }),
                ), leftMin = lo, leftMax = hi, leftFormat = { "%.0f°".format(it) }, axis = { t -> if (t.dayOfMonth == 1 || t.dayOfMonth % 5 == 0) "${t.dayOfMonth}" else null }, title = { ArchiveText.dayMonth(it.toLocalDate()) },
            )
            Text("La fascia chiara va dalla minima alla massima medie ${Archive.NORM.first}-${Archive.NORM.last}.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
    item(key = "mese negli anni") {
        val u = LocalUnits.current
        val list = remember(a, m.monthValue) { a.years.mapNotNull { y -> a.month(YearMonth.of(y, m.monthValue))?.takeIf { it.whole }?.let { y to it.mean } } }
        val norm = a.monthNorm(m.monthValue)?.mean
        if (list.size > 1) GlassCard {
            SectionTitle("${ArchiveText.monthName(m.monthValue).replaceFirstChar { it.uppercase() }} negli anni", Icons.Filled.ShowChart)
            YearsChart(list, norm, u)
        }
    }
}

private fun LazyListScope.yearItems(a: Archive, date: LocalDate, go: (LocalDate) -> Unit, openMonth: (LocalDate) -> Unit) {
    val y = date.year
    item(key = "anno") {
        var pick by rememberSaveable { mutableStateOf(false) }
        fun to(x: Int): (() -> Unit)? = if (x in a.years) ({ go(date.withYear(x)) }) else null
        Stepper("$y", "Anno", to(y - 1), to(y + 1)) { pick = true }
        if (pick) WhenDialog(a.years, y, null, { pick = false }) { x, _ -> pick = false; go(date.withYear(x)) }
    }
    val s = a.year(y) ?: return
    item(key = "medie") { Averages(s, if (s.whole) "Le medie dell'anno" else "Le medie finora", ArchiveText.rank(a.rankYear(y), "anno"), a, null) }
    item(key = "mesi") {
        val u = LocalUnits.current
        GlassCard {
            SectionTitle("Mese per mese", Icons.Filled.CalendarMonth)
            Cells("", "Min", "Max", "Dalla media", head = true)
            val short = LocalDensity.current.fontScale > 1.3f
            (1..12).forEach { m ->
                val ym = YearMonth.of(y, m)
                a.month(ym)?.let { t ->
                    Cells(ArchiveText.monthName(m).replaceFirstChar { it.uppercase() }.let { if (short) it.take(3) else it }, u.t1(t.min), u.t1(t.max), t.anomaly?.let { "%+.1f°".format(u.deltaT(it)) } ?: "–", tint = t.anomaly) { openMonth(ym.atDay(1)) }
                }
            }
        }
    }
    item(key = "tutti") {
        val u = LocalUnits.current
        val list = remember(a) { a.years.mapNotNull { x -> a.year(x)?.takeIf { it.whole }?.let { x to it.mean } } }
        if (list.size > 1) GlassCard {
            SectionTitle("Tutti gli anni", Icons.Filled.ShowChart)
            YearsChart(list, a.yearNorm(), u)
        }
    }
}

private fun LazyListScope.recordItems(a: Archive, open: (Look, LocalDate) -> Unit) {
    item(key = "caldi") {
        val u = LocalUnits.current
        GlassCard {
            SectionTitle("I giorni più caldi", Icons.Filled.WbSunny)
            a.hottestDays.forEach { d -> LinkRow(ArchiveText.brief(d), u.t1(a.at(d)?.max)) { open(Look.DAY, d) } }
        }
    }
    item(key = "freddi") {
        val u = LocalUnits.current
        GlassCard {
            SectionTitle("Le notti più fredde", Icons.Filled.AcUnit)
            a.coldestNights.forEach { d -> LinkRow(ArchiveText.brief(d), u.t1(a.at(d)?.min)) { open(Look.DAY, d) } }
            Text("Un solo giorno per ogni ondata di caldo o di freddo.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
    item(key = "anni caldi") {
        val u = LocalUnits.current
        val l = remember(a) { a.yearsByHeat() }
        if (l.size >= 10) GlassCard {
            SectionTitle("Gli anni più caldi e più freddi", Icons.Filled.CalendarMonth)
            l.take(3).forEach { (y, t) -> LinkRow("$y", u.t1(t)) { open(Look.YEAR, jan(y).toLocalDate()) } }
            HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f), modifier = Modifier.padding(vertical = 4.dp))
            l.takeLast(3).reversed().forEach { (y, t) -> LinkRow("$y", u.t1(t)) { open(Look.YEAR, jan(y).toLocalDate()) } }
        }
    }
    item(key = "decenni") {
        val u = LocalUnits.current
        val l = remember(a) { a.decades() }
        if (l.size >= 2) GlassCard {
            SectionTitle("Com'è cambiata", Icons.Filled.ShowChart)
            Text("Temperatura media di ogni decennio:", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
            l.forEach { (d, t) -> KeyValue(ArchiveText.decade(d), u.t1(t)) }
            Text("I decenni più lontani si basano su meno misure: il confronto è indicativo.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun YearsChart(list: List<Pair<Int, Double>>, norm: Double?, u: Units) {
    val (lo, hi) = wholeAxis((list.map { it.second } + listOfNotNull(norm)).map(u::tc))
    TimeChart(
        remember(list) { list.map { jan(it.first) } }, listOfNotNull(
            ChartSeries("Media", list.map { u.tc(it.second) }, Palette.temp, format = { "%.1f°".format(it) }),
            norm?.let { n -> ChartSeries("Media ${Archive.NORM.first}-${Archive.NORM.last}", list.map { u.tc(n) }, Palette.dim, dashed = true, format = { "%.1f°".format(it) }) },
        ), leftMin = lo, leftMax = hi, leftFormat = { "%.0f°".format(it) }, axis = yearAxis, title = { "${it.year}" },
    )
}

@Composable
private fun Averages(s: Span, title: String, rank: String?, a: Archive, openDay: ((LocalDate) -> Unit)?) {
    val u = LocalUnits.current
    GlassCard {
        SectionTitle(title, Icons.Filled.Thermostat)
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Big("Minima", u.t1(s.min), Modifier.weight(1f)); Big("Massima", u.t1(s.max), Modifier.weight(1f))
        }
        Facts(ArchiveText.anomaly(s.anomaly, u), rank)
        Spacer(Modifier.padding(3.dp))
        val hot = u.t1(a.at(s.hottest)?.max); val cold = u.t1(a.at(s.coldest)?.min)
        if (openDay != null) {
            LinkRow("Giorno più caldo", "$hot il ${s.hottest.dayOfMonth}") { openDay(s.hottest) }
            LinkRow("Notte più fredda", "$cold il ${s.coldest.dayOfMonth}") { openDay(s.coldest) }
        } else {
            KeyValue("Giorno più caldo", "$hot, ${ArchiveText.dayMonth(s.hottest)}")
            KeyValue("Notte più fredda", "$cold, ${ArchiveText.dayMonth(s.coldest)}")
        }
        if (s.hot > 0) KeyValue("Giorni da ${u.t(Archive.HOT)} in su", "${s.hot}")
        if (s.tropical > 0) KeyValue("Notti sopra i ${u.t(Archive.TROPICAL)}", "${s.tropical}")
        if (s.frost > 0) KeyValue("Giorni con gelo", "${s.frost}")
    }
}

@Composable
private fun Big(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, color = Palette.text, fontSize = 34.sp, fontWeight = FontWeight.Light, maxLines = 1)
        Text(label, color = Palette.dim, fontSize = 13.sp)
    }
}

@Composable
private fun Facts(vararg lines: String?) {
    Column(Modifier.padding(top = 8.dp)) { lines.filterNotNull().forEach { Text(it, color = Palette.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) } }
}

/** Una riga che porta al giorno o all'anno di cui parla. */
@Composable
private fun LinkRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Palette.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, color = Palette.text, style = MaterialTheme.typography.bodyMedium.merge(Tabular), fontWeight = FontWeight.Medium)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Palette.dim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Cells(vararg cells: String, head: Boolean = false, on: Boolean = false, tint: Double? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (on) Modifier.background(Palette.info.copy(alpha = 0.2f)) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).semantics(mergeDescendants = true) {}.padding(vertical = if (head) 4.dp else 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cells.forEachIndexed { i, c ->
            val color = when { head -> Palette.dim; i == 3 && tint != null && tint > 0.25 -> Palette.warn; i == 3 && tint != null && tint < -0.25 -> Palette.info; else -> Palette.text }
            Text(
                c, color = color, fontSize = if (head) 12.sp else 14.sp, style = Tabular, maxLines = if (head) 2 else 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End, modifier = Modifier.weight(if (i == 0 || i == 3) 1.2f else 1f),
            )
        }
    }
}

/** Scegliere un anno e, se serve, il mese. */
@Composable
private fun WhenDialog(years: IntRange, year: Int, month: Int?, onClose: () -> Unit, onPick: (Int, Int?) -> Unit) {
    var y by rememberSaveable { mutableStateOf(year) }
    var m by rememberSaveable { mutableStateOf(month) }
    @Composable
    fun cell(text: String, on: Boolean, click: () -> Unit) = Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Palette.info.copy(alpha = 0.35f) else Color.Transparent).selectable(selected = on, role = Role.RadioButton, onClick = click).padding(vertical = 11.dp),
        Alignment.Center,
    ) { Text(text, color = if (on) Palette.text else Palette.dim, fontSize = 14.sp, maxLines = 1) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (month == null) "Scegli l'anno" else "Scegli mese e anno") },
        confirmButton = { TextButton(onClick = { onPick(y, m) }) { Text("Vai") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Annulla") } },
        text = {
            Column {
                if (month != null) {
                    (1..12).chunked(4).forEach { r ->
                        Row { r.forEach { x -> Box(Modifier.weight(1f)) { cell(ArchiveText.monthName(x).take(3).replaceFirstChar { it.uppercase() }, x == m) { m = x } } } }
                    }
                    HorizontalDivider(color = Palette.faint.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 6.dp))
                }
                val all = remember(years) { years.reversed().toList() }
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 240.dp), state = rememberLazyGridState(maxOf(0, all.indexOf(year) - 8))) {
                    items(all) { x -> cell("$x", x == y) { y = x } }
                }
            }
        },
    )
}
