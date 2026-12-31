package it.cielo.meteo.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Grade
import it.cielo.meteo.data.Ground
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.Moment
import it.cielo.meteo.data.Moments

/** Riassunto nella schermata principale: per ogni attività scelta il prossimo momento buono. */
@Composable
fun MomentsCard(f: Forecast, active: Set<Activity>, limits: Map<Activity, Limits>, ground: Ground, small: Boolean = false, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val today = f.currentTime.toLocalDate()
    val picks = remember(f, u, active, limits, ground) {
        Activity.values().filter { it in active }.mapNotNull { a -> Moments.pick(Moments.plan(f, a, u, limits[a] ?: Limits(), g = ground)) }
    }
    if (small) {
        Tile("Attività", Icons.Filled.EventAvailable, onOpen) {
            if (picks.isEmpty()) Text("Tocca per scegliere le tue.", color = Palette.dim, fontSize = 13.sp)
            // Le due che vengono meglio.
            picks.sortedBy { it.grade }.take(2).forEach { m ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Emoji(m.activity)
                    Column(Modifier.weight(1f)) {
                        Text(m.activity.label, color = Palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${m.dayLabel(today)}, ${m.hours()}", color = Palette.dim, fontSize = 12.sp, lineHeight = 15.sp)
                    }
                }
            }
        }
        return
    }
    GlassCard(onClick = onOpen) {
        SectionTitle("Quando mi conviene?", Icons.Filled.EventAvailable, more = true)
        if (picks.isEmpty()) Text("Tocca per scegliere le tue attività.", color = Palette.dim, fontSize = 13.sp)
        picks.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Emoji(m.activity)
                Column(Modifier.weight(1f)) {
                    Text(m.activity.label, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
                    Text("${m.dayLabel(today)}, ${m.hours()}", color = Palette.dim, fontSize = 13.sp)
                }
                GradeChip(m.grade)
            }
        }
    }
}

@Composable
fun MomentsScreen(
    f: Forecast, active: Set<Activity>, limits: Map<Activity, Limits>, ground: Ground,
    onToggle: (Activity) -> Unit, onLimits: (Activity, Limits) -> Unit,
) {
    val u = LocalUnits.current
    val today = f.currentTime.toLocalDate()
    val plans = remember(f, u, active, limits, ground) { Activity.values().filter { it in active }.map { it to Moments.plan(f, it, u, limits[it] ?: Limits(), g = ground) } }
    var editing by rememberSaveable { mutableStateOf<Activity?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Quando mi conviene?", null, f.place.name)
        LazyColumn(
            Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "scelta") {
                Text("Tocca le attività che ti interessano:", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                ChipRow(Activity.values().toList(), { "${it.icon} ${it.label}" }, { it in active }, onToggle)
            }
            items(plans, key = { it.first }) { (a, list) ->
                val lim = limits[a] ?: Limits()
                GlassCard(Modifier.animateContentSize()) {
                    Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Emoji(a)
                        Text(a.label, color = Palette.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).asHeading())
                        TextButton(onClick = { editing = if (editing == a) null else a }) { Text(if (editing == a) "Fatto" else if (lim.any) "I tuoi limiti" else "Limiti") }
                    }
                    if (editing == a) LimitsEditor(a, lim) { onLimits(a, it) }
                    if (list.isEmpty()) Text("Nessuna ora adatta nei prossimi giorni.", color = Palette.dim, fontSize = 13.sp)
                    list.forEachIndexed { i, m ->
                        if (i > 0) HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f))
                        MomentRow(m, m.dayLabel(today))
                    }
                    note(a, lim, ground)?.let { Text(it, color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
                    Text("Conta: ${a.about}.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            item {
                Text("Per ogni giorno sono indicate le ore di fila migliori, calcolate dalla previsione che stai guardando.", color = Palette.dim, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** Da dove vengono onde e neve, o perché mancano. */
private fun note(a: Activity, l: Limits, g: Ground): String? = when (a) {
    Activity.SEA -> when {
        g.sea != null && g.sea.km >= 5 -> "Mare a circa %.0f km: onde e acqua sono di quel punto.".format(g.sea.km)
        g.sea != null -> null
        g.noSea -> "Qui il mare è troppo lontano: onde e acqua non sono contate."
        else -> "Onde e acqua non sono ancora disponibili, quindi non sono contate."
    }
    Activity.SNOW -> when {
        g.snow == null -> "La neve a terra non è ancora disponibile, quindi non è contata."
        l.alt == null -> "Temperatura e neve fresca sono a ${g.snow.altitude} m, la quota di questa località: tocca \"Limiti\" per scegliere quella delle piste. La neve a terra è una stima della zona."
        else -> "Temperatura e neve fresca sono alla quota scelta. La neve a terra è una stima della zona: in alto può essercene di più."
    }
    else -> null
}

/** I limiti personali: fuori da questi l'ora risulta "Meglio di no". */
@Composable
private fun LimitsEditor(a: Activity, l: Limits, onChange: (Limits) -> Unit) {
    val u = LocalUnits.current
    @Composable
    fun row(title: String, options: List<Int>, now: Int?, text: (Int) -> String, set: (Int?) -> Unit) {
        Text(title, color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        Choice(listOf<Int?>(null) + options, now, { it?.let(text) ?: "–" }, set)
    }
    Column(Modifier.padding(bottom = 12.dp)) {
        if (a == Activity.SNOW) {
            Text("A che quota vai? (metri; il trattino è quella della località)", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
            Choice(listOf(null, 1000, 1500, 2000, 2500, 3000), l.alt, { it?.toString() ?: "–" }) { onChange(l.copy(alt = it)) }
            Spacer(Modifier.height(12.dp))
        }
        Text("Fuori da questi limiti Cielo dirà \"Meglio di no\". Il trattino vuol dire nessun limite.", color = Palette.dim, fontSize = 12.sp)
        row("Non sotto i", listOf(-5, 0, 5, 10, 15), l.minT, { u.t(it.toDouble()) }) { onChange(l.copy(minT = it)) }
        row("Non sopra i", listOf(20, 25, 30, 35), l.maxT, { u.t(it.toDouble()) }) { onChange(l.copy(maxT = it)) }
        row("Raffiche non oltre (${u.wind.label})", listOf(20, 30, 40, 50), l.gust, { u.wNum(it.toDouble()) }) { onChange(l.copy(gust = it)) }
        row("Probabilità di pioggia non oltre", listOf(10, 30, 50), l.rain, { "$it%" }) { onChange(l.copy(rain = it)) }
        if (a == Activity.SEA) row("Onde non oltre", listOf(30, 50, 100), l.wave, { Moments.metres(it / 100.0) }) { onChange(l.copy(wave = it)) }
    }
}

@Composable
private fun MomentRow(m: Moment, day: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$day, ${m.hours()}", color = Palette.text, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(m.facts, color = Palette.dim, fontSize = 13.sp)
            if (m.cons.isNotEmpty()) Text(
                m.cons.take(2).joinToString(", ").replaceFirstChar { it.uppercase() },
                color = when (m.grade) { Grade.BAD -> Palette.danger; Grade.FAIR -> Palette.warn; else -> Palette.dim }, fontSize = 13.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        GradeChip(m.grade)
    }
}

@Composable
private fun Emoji(a: Activity) {
    // Solo decorazione: il nome dell'attività è scritto accanto.
    Text(a.icon, fontSize = 20.sp, modifier = Modifier.width(36.dp).clearAndSetSemantics {})
}

@Composable
private fun GradeChip(g: Grade) {
    val c = g.level.color()
    Text(
        g.label, color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.background(c.copy(alpha = 0.15f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
