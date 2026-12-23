package it.cielo.meteo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Grade
import it.cielo.meteo.data.Moment
import it.cielo.meteo.data.Moments

/** Riassunto nella schermata principale: per ogni attività il prossimo momento buono. */
@Composable
fun MomentsCard(f: Forecast, onOpen: () -> Unit) {
    val u = LocalUnits.current
    val today = f.currentTime.toLocalDate()
    val picks = remember(f, u) { Activity.values().mapNotNull { a -> Moments.pick(Moments.plan(f, a, u)) } }
    if (picks.isEmpty()) return
    GlassCard(onClick = onOpen) {
        SectionTitle("Quando mi conviene?", Icons.Filled.EventAvailable, more = true)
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
fun MomentsScreen(f: Forecast, onBack: () -> Unit) {
    val u = LocalUnits.current
    val today = f.currentTime.toLocalDate()
    val plans = remember(f, u) { Activity.values().map { it to Moments.plan(f, it, u) } }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Quando mi conviene?", onBack)
        LazyColumn(
            Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(plans, key = { it.first }) { (a, list) ->
                GlassCard {
                    Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Emoji(a)
                        Text(a.label, color = Palette.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.asHeading())
                    }
                    if (list.isEmpty()) Text("Nessuna ora adatta nei prossimi giorni.", color = Palette.dim, fontSize = 13.sp)
                    list.forEachIndexed { i, m ->
                        if (i > 0) HorizontalDivider(color = Palette.faint.copy(alpha = 0.15f))
                        MomentRow(m, m.dayLabel(today))
                    }
                }
            }
            item {
                Text(
                    "Per ogni giorno sono indicate le ore di fila migliori, calcolate dalla previsione che stai guardando. " +
                        "Correre: temperatura percepita, pioggia, vento, sole. Panni: quanto asciuga l'aria (umidità, vento, sole) e rischio di pioggia. " +
                        "Moto: pioggia e strada bagnata, freddo e ghiaccio, raffiche, nebbia. Stelle: buio, nuvole e luce della Luna.",
                    color = Palette.dim, fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.navigationBarsPadding())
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
