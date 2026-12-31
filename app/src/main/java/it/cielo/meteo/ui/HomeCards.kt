package it.cielo.meteo.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.background.localNow
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.CivilApi
import it.cielo.meteo.data.CivilInfo
import it.cielo.meteo.data.CivilLevel
import it.cielo.meteo.data.CivilText
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Ground
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.NextRain
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.RadarView
import it.cielo.meteo.data.RainLevel
import it.cielo.meteo.data.Yesterday
import it.cielo.meteo.data.radarCovers
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Ciò che le due schermate principali mostrano oltre alla previsione. */
class HomeExtra(
    val civil: CivilInfo? = null,
    val civilFailed: Boolean = false,
    val radar: RadarView? = null,
    val yesterday: Yesterday? = null,
    val activities: Set<Activity> = Activity.DEFAULT,
    val limits: Map<Activity, Limits> = emptyMap(),
    val allergies: Set<String> = emptySet(),
    val onAllergy: (Pollen) -> Unit = {},
    val ground: Ground = Ground(),
    val shore: GroundState? = null,
    val onGround: () -> Unit = {},
    /** Le schede scelte, in ordine; null = tutte. */
    val cards: List<HomeCard>? = null,
    /** Per sistemare le schede, a partire da quella tenuta premuta. */
    val onCards: ((HomeCard?) -> Unit)? = null,
    /** La grandezza scelta per ognuna. */
    val size: (HomeCard) -> CardSize = { it.start },
)

/** Scelte multiple che vanno a capo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipRow(all: List<T>, label: (T) -> String, on: (T) -> Boolean, onToggle: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { x ->
            val sel = on(x)
            FilterChip(
                selected = sel, onClick = { onToggle(x) }, label = { Text(label(x), fontSize = 13.sp, maxLines = 1) },
                shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, if (sel) Palette.info else Palette.cardBorder),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent, labelColor = Palette.dim,
                    selectedContainerColor = Palette.info.copy(alpha = 0.28f), selectedLabelColor = Palette.text,
                ),
            )
        }
    }
}

fun CivilLevel.color(): Color = when (this) {
    CivilLevel.NONE -> Palette.good
    CivilLevel.YELLOW -> Color(0xFFFFD84D)
    CivilLevel.ORANGE -> Color(0xFFFF9D42)
    CivilLevel.RED -> Color(0xFFFF6B6B)
}

/** Allerta della Protezione Civile: in evidenza se c'è, una riga sola se non c'è. Fuori dall'Italia non compare. */
fun CardScope.civilItem(x: HomeExtra) {
    if (x.civil != null || x.civilFailed) item(key = "allerta") { CivilCard(x.civil) }
}

@Composable
fun CivilCard(i: CivilInfo?) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    val level = i?.worst ?: CivilLevel.NONE
    val c = if (i == null) Palette.dim else level.color()
    val big = level > CivilLevel.NONE
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (big) Modifier.background(Color(0x59000000), shape).border(1.5.dp, c, shape) else Modifier.background(Palette.card, shape))
            .clickable(onClickLabel = "Apri il bollettino ufficiale") {
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CivilApi.PAGE))) } catch (e: ActivityNotFoundException) { /* nessun browser */ }
            }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = if (big) 13.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (big) Icons.Filled.Warning else Icons.Filled.Shield, null, tint = c, modifier = Modifier.size(if (big) 28.dp else 18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (i == null) Text("Allerte della Protezione Civile non disponibili adesso", color = Palette.dim, fontSize = 13.sp)
            else if (!big) Text("${CivilText.title(i)} · Protezione Civile", color = Palette.dim, fontSize = 13.sp)
            else {
                Text(CivilText.title(i), color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text(CivilText.risks(i), color = Palette.text, fontSize = 14.sp)
                Text("Zona ${i.zone} · Protezione Civile, bollettino del ${i.issued.dayOfMonth}/${i.issued.monthValue}", color = Palette.dim, fontSize = 12.sp)
            }
        }
        Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim, modifier = Modifier.size(18.dp))
    }
}

/** La pioggia delle prossime ore, se ce n'è; toccandola si apre la mappa. */
fun CardScope.rainItem(f: Forecast, x: HomeExtra, size: CardSize, onMap: () -> Unit) {
    val r = NextRain.of(f, x.radar, f.localNow())
    if (r != null) item(key = "pioggia") {
        val open = onMap.takeIf { radarCovers(f.place) }
        if (size == CardSize.SMALL) SmallText("Pioggia", Icons.Filled.WaterDrop, open, r.text) else RainCard(r, open)
    }
}

@Composable
fun RainCard(r: NextRain, onMap: (() -> Unit)?) {
    val measurer = rememberTextMeasurer()
    val small = TextStyle(color = Palette.dim, fontSize = 11.sp)
    GlassCard(onClick = onMap) {
        SectionTitle("Pioggia nelle prossime ore", Icons.Filled.WaterDrop, more = onMap != null)
        Text(r.text, color = Palette.text, style = MaterialTheme.typography.titleMedium)
        val radarEnd = r.bars.lastOrNull { it.radar }?.end
        Canvas(Modifier.fillMaxWidth().height(96.dp).padding(top = 12.dp).clearAndSetSemantics { }) {
            val total = NextRain.HOURS * 60f
            val base = size.height - 16.dp.toPx()
            fun x(t: LocalDateTime) = ChronoUnit.MINUTES.between(r.from, t) / total * size.width
            // Le tre altezze di riferimento: debole, forte, nubifragio.
            for (l in listOf(0f, 1 / 3f, 2 / 3f, 1f)) drawLine(Palette.faint.copy(alpha = if (l == 0f) 0.5f else 0.15f), Offset(0f, base * (1 - l)), Offset(size.width, base * (1 - l)), 1.dp.toPx())
            r.bars.forEach { b ->
                if (b.level < 0.3) return@forEach
                val h = (base * (b.level / 6).coerceIn(0.06, 1.0)).toFloat(); val gap = (if (b.radar) 0.5.dp else 1.dp).toPx()
                val c = Color(RainLevel.values()[(b.level.toInt() - 1).coerceIn(0, 6)].argb).copy(alpha = if (b.radar) 1f else 0.35f + 0.5f * b.sure.toFloat())
                drawRoundRect(c, Offset(x(b.start) + gap, base - h), Size((x(b.end) - x(b.start) - 2 * gap).coerceAtLeast(1f), h), CornerRadius(2.dp.toPx()))
            }
            if (radarEnd != null) drawLine(Palette.dim, Offset(x(radarEnd), 0f), Offset(x(radarEnd), base), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            var last = -1f
            var t = r.from.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            fun label(s: String, at: Float) {
                val m = measurer.measure(s, small, maxLines = 1); val left = (at - m.size.width / 2f).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f))
                if (left <= last) return
                drawText(m, topLeft = Offset(left, base + 3.dp.toPx())); last = left + m.size.width + 6.dp.toPx()
            }
            label("Ora", 0f)
            while (t < r.from.plusHours(NextRain.HOURS)) { label("${t.hour}", x(t)); t = t.plusHours(1) }
        }
        Text(
            (r.note?.let { "$it " } ?: "") + if (radarEnd != null) "Prima della linea parla il radar della Protezione Civile, dopo la previsione." else "Dalla previsione ora per ora: più la barra è chiara, meno è sicura.",
            color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Pollini di oggi e domani; se si sono scelti i propri, solo quelli. */
@Composable
fun PollenCard(air: AirQuality, today: LocalDate, mine: Set<String>, small: Boolean, onToggle: (Pollen) -> Unit) {
    if (small) {
        val top = Pollen.of(mine).ifEmpty { Pollen.values().toList() }.mapNotNull { p -> p.on(air, today)?.takeIf { it > Pollen.Amount.NONE }?.let { p to it } }.sortedByDescending { it.second }
        Tile("Pollini", Icons.Filled.LocalFlorist, null) {
            if (top.isEmpty()) Text("Quasi assenti oggi", color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            top.take(3).forEach { (p, a) ->
                Row(Modifier.padding(vertical = 2.dp).semantics(mergeDescendants = true) {}) {
                    Text(p.label, color = Palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(a.label, color = a.level.color(), fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        return
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    GlassCard(Modifier.animateContentSize()) {
        SectionTitle("Pollini", Icons.Filled.LocalFlorist) {
            TextButton(onClick = { choosing = !choosing }) { Text(if (choosing) "Fatto" else "Scegli i tuoi", fontSize = 13.sp) }
        }
        if (choosing) {
            Text("Quali ti danno fastidio? La scelta resta solo sul telefono.", color = Palette.dim, fontSize = 13.sp)
            ChipRow(Pollen.values().toList(), { it.label }, { it.name in mine }, onToggle)
        }
        val shown = Pollen.of(mine).ifEmpty { Pollen.values().toList() }
            .map { Triple(it, it.on(air, today), it.on(air, today.plusDays(1))) }.filter { it.second != null || it.third != null }
        val any = shown.filter { (_, a, b) -> (a ?: Pollen.Amount.NONE) > Pollen.Amount.NONE || (b ?: Pollen.Amount.NONE) > Pollen.Amount.NONE }
        if (any.isEmpty()) Text(if (mine.isEmpty()) "Quasi assenti oggi e domani." else "I tuoi sono quasi assenti oggi e domani.", color = Palette.text, style = MaterialTheme.typography.bodyMedium)
        else {
            Row(Modifier.padding(bottom = 2.dp)) {
                Spacer(Modifier.weight(1.4f))
                listOf("Oggi", "Domani").forEach { Text(it, color = Palette.dim, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1f)) }
            }
            (if (mine.isEmpty()) any else shown).forEach { (p, a, b) ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 4.dp)) {
                    Text(p.label, color = Palette.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.4f))
                    listOf(a, b).forEach {
                        Text(it?.label ?: "–", color = it?.level?.color() ?: Palette.dim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Text("Quantità nell'aria prevista da CAMS, con le classi della rete POLLnet. Non è un parere medico.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Manda la previsione come immagine. */
@Composable
fun ShareButton(f: Forecast) {
    val scenes = LocalScenes.current
    val ctx = LocalContext.current
    val u = LocalUnits.current
    IconButton(onClick = { ShareImage.send(ctx, f, u, scenes) }, modifier = Modifier.size(40.dp)) {
        Icon(Icons.Filled.Share, "Condividi la previsione come immagine", tint = Palette.dim, modifier = Modifier.size(20.dp))
    }
}
