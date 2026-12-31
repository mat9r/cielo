package it.cielo.meteo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.Sources
import it.cielo.meteo.data.Yesterday
import java.time.format.DateTimeFormatter

private val dayMonth = DateTimeFormatter.ofPattern("d/M")

fun Skill.where(): String = "aeroporto di ${station.name}, a ${"%.0f".format(distanceKm)} km"

/** Classifica delle fonti: chi ha sbagliato meno la temperatura vicino a qui. */
@Composable
fun SkillCard(s: Skill) {
    val u = LocalUnits.current
    GlassCard {
        SectionTitle("Chi ci azzecca di più qui", Icons.Filled.EmojiEvents)
        Text(
            "Previsioni del giorno prima confrontate con le misure vere (${s.where()}) dal ${s.from.format(dayMonth)} al ${s.to.format(dayMonth)}.",
            color = Palette.dim, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("Fonte", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1.6f))
            Text("errore medio", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            Text("peso", color = Palette.dim, fontSize = 11.sp, modifier = Modifier.weight(0.7f), textAlign = TextAlign.End)
        }
        s.scores.forEach { x ->
            val src = Sources.byId(x.id) ?: return@forEach
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1.6f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(Color(src.color), RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(6.dp))
                    Text(src.label, color = Palette.text, fontSize = 13.sp, maxLines = 1)
                }
                Text("%.1f°".format(u.deltaT(x.tempError)), color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End, style = Tabular)
                Text("×%.1f".format(x.tempWeight), color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(0.7f), textAlign = TextAlign.End, style = Tabular)
            }
        }
        Spacer(Modifier.height(6.dp))
        KeyValue("Media semplice", "%.2f°".format(u.deltaT(s.plainError)))
        KeyValue("Media pesata", "%.2f°".format(u.deltaT(s.weightedError)))
        Text(
            "I due errori qui sopra sono calcolati sugli stessi giorni usati per i pesi. MET Norway non ha un archivio delle previsioni passate: conta come una fonte media. I pesi si aggiornano ogni settimana.",
            color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Com'è andata la previsione di ieri: prima il giudizio, poi i numeri. */
@Composable
fun YesterdayCard(y: Yesterday, small: Boolean = false) {
    val u = LocalUnits.current
    if (small) {
        SmallText("Ieri", Icons.Filled.History, null, y.grade.title, "Max prevista ${u.t(y.said.max)}, misurata ${u.t(y.real.max)}")
        return
    }
    GlassCard {
        SectionTitle("Com'è andata ieri", Icons.Filled.History)
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelDot(y.grade.level)
            Spacer(Modifier.width(8.dp))
            Text(y.grade.title, color = Palette.text, style = MaterialTheme.typography.titleMedium)
        }
        Text(y.words(u), color = Palette.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        @Composable
        fun line(name: String, a: String, b: String, head: Boolean = false) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 3.dp)) {
            val c = if (head) Palette.dim else Palette.text; val s = if (head) 12.sp else 14.sp
            Text(name, color = Palette.dim, fontSize = s, modifier = Modifier.weight(1f).alignByBaseline())
            Text(a, color = c, fontSize = s, textAlign = TextAlign.End, style = Tabular, modifier = Modifier.weight(1f).alignByBaseline())
            Text(b, color = c, fontSize = s, textAlign = TextAlign.End, style = Tabular, modifier = Modifier.weight(1f).alignByBaseline())
        }
        line("", "Previsto", "Misurato", head = true)
        line("Massima", u.t(y.said.max), u.t(y.real.max))
        line("Minima", u.t(y.said.min), u.t(y.real.min))
        line("Ore di pioggia", Yesterday.hours(y.said.wet), Yesterday.hours(y.real.wet))
        Text(
            "La previsione è quella di 24 ore prima; le misure sono dell'aeroporto di ${y.station}, a ${"%.0f".format(y.km)} km: da te può essere andata un po' diversamente.",
            color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
        )
    }
}
