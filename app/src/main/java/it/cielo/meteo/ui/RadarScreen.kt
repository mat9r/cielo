package it.cielo.meteo.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.cielo.meteo.data.ItalyMap
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.RadarFrame
import it.cielo.meteo.data.RadarGrid
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.RainLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val hm = DateTimeFormatter.ofPattern("HH:mm")
private fun clock(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(hm)

/** Il radar italiano vede solo l'Italia e dintorni: altrove il pulsante non serve. */
fun radarCovers(p: Place): Boolean = p.lat in 34.0..49.0 && p.lon in 3.0..22.0 && RadarGrid.project(p.lat, p.lon).let { RadarGrid.inside(it.first, it.second) }

/** Riga che apre il radar, nella schermata principale. */
@Composable
fun RadarCard(onOpen: () -> Unit) {
    GlassCard(padding = 14.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Radar, null, tint = Palette.rain, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Radar pioggia", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text("Dove sta piovendo adesso in Italia", color = Palette.dim, fontSize = 13.sp)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
        }
    }
}

private class Shapes(m: ItalyMap) {
    val abroad = path(m.abroad, true)
    val italy = path(m.italy, true)
    val regions = path(m.regions, false)
    val cities = m.cities

    private fun path(l: List<FloatArray>, close: Boolean) = Path().apply {
        l.forEach { p ->
            moveTo(p[0], p[1])
            for (k in 2 until p.size step 2) lineTo(p[k], p[k + 1])
            if (close) close()
        }
    }
}

/** Mappa con la pioggia misurata dai radar della Protezione Civile. */
@Composable
fun RadarScreen(st: RadarState, place: Place, onBack: () -> Unit) {
    val ctx = LocalContext.current
    // Solo con la schermata visibile: con l'app in secondo piano non si scarica niente.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { st.load(); delay(5 * 60_000L) } } }
    DisposableEffect(Unit) { onDispose { st.close() } }

    val frames = st.frames
    var time by remember { mutableStateOf<Long?>(null) } // null = l'ultima
    var playing by remember { mutableStateOf(false) }
    val index = frames.indexOfFirst { it.time == time }.takeIf { it >= 0 } ?: frames.lastIndex
    val latest by rememberUpdatedState(frames)
    LaunchedEffect(playing) {
        while (playing) {
            val l = latest
            val i = l.indexOfFirst { it.time == time }.let { if (it < 0) l.lastIndex else it }
            // Aspetta di avere almeno due immagini, poi scorre e si ferma un attimo sull'ultima.
            if (l.size > 1) time = l[(i + 1) % l.size].time
            delay(if (l.isNotEmpty() && time == l.last().time) 1400 else 550)
        }
    }

    val phrase by produceState("", frames, place) { value = withContext(Dispatchers.Default) { RadarText.now(frames, place.lat, place.lon) } }
    val shapes by produceState<Shapes?>(null) {
        value = withContext(Dispatchers.IO) { Shapes(ItalyMap.parse(ctx.assets.open("italia.txt").bufferedReader().use { it.readText() })) }
    }
    // Due immagini riusate a turno: una si vede mentre l'altra si prepara.
    val buffers = remember { arrayOfNulls<Bitmap>(2) }
    val frame = frames.getOrNull(index)
    val wanted by rememberUpdatedState(frame)
    val image by produceState<ImageBitmap?>(null) {
        var k = 0
        // Una alla volta: scorrendo in fretta si saltano quelle di mezzo, ma non se ne disegnano mai due insieme.
        snapshotFlow { wanted }.filterNotNull().conflate().collect { f ->
            k = 1 - k
            value = withContext(Dispatchers.Default) { f.bitmap(buffers[k]).also { buffers[k] = it } }.asImageBitmap()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Radar pioggia", onBack) {
            if (st.loading) CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), color = Palette.text, strokeWidth = 2.dp)
            else IconButton(onClick = { time = null; st.load() }) { Icon(Icons.Filled.Refresh, "Aggiorna", tint = Palette.text) }
        }
        RadarMap(shapes, image, place, phrase, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                st.error ?: phrase.ifEmpty { "Scarico l'immagine del radar…" },
                color = Palette.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
            )
            if (frame != null) {
                val old = (System.currentTimeMillis() - frames.last().time) / 60_000
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { playing = !playing; if (playing) st.loadHistory() }) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Ferma" else "Mostra l'ultima ora", tint = Palette.text)
                    }
                    if (frames.size > 1) Slider(
                        value = index.toFloat(), valueRange = 0f..frames.lastIndex.toFloat(), steps = (frames.size - 2).coerceAtLeast(0),
                        onValueChange = { playing = false; time = frames[it.roundToInt().coerceIn(0, frames.lastIndex)].time },
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Ora dell'immagine"; stateDescription = clock(frame.time) },
                    ) else Text(
                        if (st.history) "Scarico l'ultima ora…" else "Tocca per vedere l'ultima ora (circa 3 MB)",
                        color = Palette.dim, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(clock(frame.time), color = Palette.text, fontSize = 18.sp, style = Tabular)
                }
                if (old >= 30) Text("Ultima immagine disponibile: $old minuti fa.", color = Palette.warn, fontSize = 13.sp)
            } else Spacer(Modifier.height(48.dp))
            Legend()
            Text(
                "Pioggia misurata, non prevista. Dati: Dipartimento della Protezione Civile, Radar-DPC (CC BY-SA 4.0). Mappa: Natural Earth.",
                color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun Legend() {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Colori: dal celeste, qualche goccia, al viola, più di 50 millimetri all'ora" },
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom,
    ) {
        RainLevel.values().forEach { l ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(8.dp).background(Color(l.argb).copy(alpha = 1f), RoundedCornerShape(2.dp)))
                Text(l.label, color = Palette.dim, fontSize = 11.sp, maxLines = 1)
            }
        }
        Text("mm/h", color = Palette.dim, fontSize = 11.sp, maxLines = 1)
    }
}

/** Mappa in coordinate del radar (1 unità = 1 km): si sposta e si ingrandisce con le dita o con i pulsanti. */
@Composable
private fun RadarMap(shapes: Shapes?, image: ImageBitmap?, place: Place, phrase: String, modifier: Modifier) {
    val density = LocalDensity.current.density
    val here = remember(place.key) { RadarGrid.project(place.lat, place.lon).let { Offset(it.first.toFloat(), it.second.toFloat()) } }
    var zoom by remember { mutableStateOf(START_ZOOM) } // dp per km
    var center by remember(here) { mutableStateOf(here) }
    val measurer = rememberTextMeasurer(cacheSize = 128)

    var area by remember { mutableStateOf(IntSize.Zero) }
    /** Tiene l'inquadratura sulla zona vista dal radar: quando ci sta tutta, resta al centro. */
    fun clamp(o: Offset): Offset {
        fun one(v: Float, view: Int, len: Int): Float {
            val half = view / 2f / (zoom * density) - 60
            return if (half * 2 >= len) len / 2f else v.coerceIn(half, len - half)
        }
        return Offset(one(o.x, area.width, RadarGrid.W), one(o.y, area.height, RadarGrid.H))
    }
    fun scaleBy(k: Float) { center = clamp(center); zoom = (zoom * k).coerceIn(MIN_ZOOM, MAX_ZOOM) }

    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { area = it }
                .semantics { contentDescription = "Mappa del radar centrata su ${place.name}. $phrase" }
                .pointerInput(here) {
                    detectTransformGestures { centroid, pan, z, _ ->
                        val before = zoom * density
                        val mid = Offset(size.width / 2f, size.height / 2f)
                        val under = clamp(center) + (centroid - mid) / before // il punto sotto le dita resta fermo
                        scaleBy(z)
                        center = clamp(under - (centroid + pan - mid) / (zoom * density))
                    }
                }
        ) {
            drawRect(SEA)
            val center = clamp(center)
            val s = zoom * density
            val mid = Offset(size.width / 2, size.height / 2)
            fun toScreen(x: Float, y: Float) = Offset((x - center.x) * s + mid.x, (y - center.y) * s + mid.y)
            withTransform({
                translate(mid.x - center.x * s, mid.y - center.y * s)
                scale(s, s, Offset.Zero)
            }) {
                shapes?.let {
                    drawPath(it.abroad, ABROAD)
                    drawPath(it.italy, LAND)
                }
                image?.let {
                    drawImage(it, dstOffset = IntOffset.Zero, dstSize = IntSize(RadarGrid.W, RadarGrid.H), filterQuality = if (s > 1.5f) FilterQuality.None else FilterQuality.Low)
                }
                // Fuori dalla griglia il radar non vede: stesso velo delle zone non coperte.
                if (image != null) {
                    val veil = Color(RadarFrame.NO_DATA); val gw = RadarGrid.W.toFloat(); val gh = RadarGrid.H.toFloat(); val far = 3000f
                    drawRect(veil, Offset(-far, -far), Size(gw + 2 * far, far))
                    drawRect(veil, Offset(-far, gh), Size(gw + 2 * far, far))
                    drawRect(veil, Offset(-far, 0f), Size(far, gh))
                    drawRect(veil, Offset(gw, 0f), Size(far, gh))
                }
                shapes?.let {
                    drawPath(it.abroad, LINE.copy(alpha = 0.25f), style = Stroke(density / s, join = StrokeJoin.Round))
                    drawPath(it.regions, LINE.copy(alpha = 0.35f), style = Stroke(density / s, join = StrokeJoin.Round))
                    drawPath(it.italy, LINE.copy(alpha = 0.7f), style = Stroke(1.2f * density / s, join = StrokeJoin.Round))
                }
            }

            // Nomi: prima il segnaposto, poi le città più importanti; chi si sovrappone non si scrive.
            val taken = ArrayList<Rect>()
            val pin = toScreen(here.x, here.y)
            fun label(name: String, at: Offset, style: TextStyle, dot: Boolean) {
                val t = measurer.measure(name, style)
                val pos = Offset(at.x + 7 * density, at.y - t.size.height / 2f)
                val box = Rect(pos, Size(t.size.width.toFloat(), t.size.height.toFloat())).inflate(3 * density)
                if (taken.any { it.overlaps(box) }) return
                taken += box
                if (dot) drawCircle(Color.White, 2 * density, at)
                drawText(t, topLeft = pos)
            }
            label(place.name, pin + Offset(5 * density, 0f), CITY.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), dot = false)
            taken += Rect(pin, 12f * density)
            val rank = if (zoom < 0.55f) 1 else if (zoom < 1.3f) 2 else 3
            shapes?.cities?.forEach { c ->
                if (c.rank > rank) return@forEach
                val at = toScreen(c.x, c.y)
                if (at.x < 0 || at.y < 0 || at.x > size.width || at.y > size.height || c.name.equals(place.name, ignoreCase = true)) return@forEach
                label(c.name, at, CITY, dot = true)
            }
            drawCircle(Color.Black.copy(alpha = 0.5f), 8 * density, pin)
            drawCircle(Color.White, 6.5f * density, pin)
            drawCircle(PIN, 4.5f * density, pin)
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MapButton(Icons.Filled.Add, "Ingrandisci") { scaleBy(1.6f) }
            MapButton(Icons.Filled.Remove, "Rimpicciolisci") { scaleBy(1 / 1.6f) }
            MapButton(Icons.Filled.CenterFocusStrong, "Torna a ${place.name}") { center = here; zoom = START_ZOOM }
        }
    }
}

@Composable
private fun MapButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.background(Color(0xCC162133), RoundedCornerShape(14.dp))) { Icon(icon, label, tint = Palette.text) }
}

private const val START_ZOOM = 1.1f
private const val MIN_ZOOM = 0.28f
private const val MAX_ZOOM = 6f
private val SEA = Color(0xFF0C1626)
private val ABROAD = Color(0xFF1A2536)
private val LAND = Color(0xFF2A3A50)
private val LINE = Color(0xFFC9D6E8)
private val PIN = Color(0xFFFF5A5A)
private val CITY = TextStyle(color = Color.White, fontSize = 12.sp, shadow = Shadow(Color.Black, blurRadius = 6f))
