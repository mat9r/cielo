package it.cielo.meteo.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.cielo.meteo.data.Errors
import it.cielo.meteo.data.ItalyMap
import it.cielo.meteo.data.MapHour
import it.cielo.meteo.data.MapLayer
import it.cielo.meteo.data.MapPaint
import it.cielo.meteo.data.MapText
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.PointDays
import it.cielo.meteo.data.RadarFrame
import it.cielo.meteo.data.RadarGrid
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.Units
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val hm = DateTimeFormatter.ofPattern("HH:mm")

/** Riga che apre la mappa, nella schermata principale. */
@Composable
fun MapCard(onOpen: () -> Unit) {
    GlassCard(padding = 14.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Radar, null, tint = Palette.rain, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Radar e mappe", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text("Pioggia, vento, nuvole, temperatura, neve, onde", color = Palette.dim, fontSize = 13.sp)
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

/** Che cosa si vede adesso: può restare indietro di un attimo rispetto al cursore, mentre si scarica. */
private class Shown(val layer: MapLayer, val time: Long, val image: ImageBitmap, val frame: RadarFrame?, val hour: MapHour?, val flow: MapPaint.Flow?, val lines: List<MapPaint.Contour>)

/** Quello che si disegna sopra il livello scelto. */
private class Over(val flow: MapPaint.Flow? = null, val lines: List<MapPaint.Contour> = emptyList())

/** L'inquadratura: centro in km sulla griglia del radar, ingrandimento in dp per km. */
private class Camera(val home: Offset, private val density: Float) {
    var zoom by mutableStateOf(START_ZOOM)
    private var raw by mutableStateOf(home)
    var area by mutableStateOf(IntSize.Zero)
    /** Pixel per km. */
    val scale get() = zoom * density
    val center get() = clamp(raw)

    /** Tiene l'inquadratura sulla zona disegnata: quando ci sta tutta, resta al centro. */
    private fun clamp(o: Offset): Offset {
        fun one(v: Float, view: Int, from: Int, to: Int): Float {
            val half = view / 2f / scale - 60
            return if (half * 2 >= to - from) (from + to) / 2f else v.coerceIn(from + half, to - half)
        }
        return Offset(one(o.x, area.width, MapPaint.X0, MapPaint.X1), one(o.y, area.height, MapPaint.Y0, MapPaint.Y1))
    }

    fun zoomBy(k: Float) { raw = center; zoom = (zoom * k).coerceIn(MIN_ZOOM, MAX_ZOOM) }
    fun reset() { put(START_ZOOM, home) }
    fun put(z: Float, at: Offset) { raw = at; zoom = z }
    private val mid get() = Offset(area.width / 2f, area.height / 2f)
    fun toScreen(x: Float, y: Float): Offset { val c = center; val s = scale; return Offset((x - c.x) * s + mid.x, (y - c.y) * s + mid.y) }
    fun toMap(p: Offset): Offset = center + (p - mid) / scale

    fun gesture(centroid: Offset, pan: Offset, z: Float) {
        val under = toMap(centroid) // il punto sotto le dita resta fermo
        zoomBy(z)
        raw = clamp(under - (centroid + pan - mid) / scale)
    }
}

/** Mappa meteo a livelli: la pioggia misurata dai radar e, per i giorni dopo, le previsioni dei modelli. */
@Composable
fun MapScreen(st: MapState, place: Place, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val u = LocalUnits.current
    val layer = st.layer
    // Solo con la schermata visibile: con l'app in secondo piano non si scarica niente.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, layer) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { st.load(); delay(5 * 60_000L) } } }
    DisposableEffect(Unit) { onDispose { st.close() } }

    val frames = st.radar.frames
    val slots = remember(layer, frames, st.runs) { st.slots(layer, System.currentTimeMillis()) }
    var time by rememberSaveable { mutableStateOf<Long?>(null) } // null = adesso
    var playing by remember { mutableStateOf(false) }
    val current = remember(slots) { nowIndex(slots, System.currentTimeMillis()) }
    val index = time?.let { t -> slots.indices.minByOrNull { abs(slots[it].time - t) } } ?: current
    val slot = slots.getOrNull(index)

    var shown by remember { mutableStateOf<Shown?>(null) }
    // Due immagini per tipo, riusate a turno: una si vede mentre l'altra si prepara.
    val buffers = remember { Buffers() }
    val wanted by rememberUpdatedState(slot)
    LaunchedEffect(layer) {
        // Una alla volta: scorrendo in fretta si saltano quelle di mezzo, ma non se ne preparano mai due insieme.
        snapshotFlow { wanted to st.runs[layer.model] }.conflate().collect { (s, _) ->
            if (s == null || (shown?.layer == layer && shown?.time == s.time)) return@collect
            val h = if (s.frame == null) st.hour(layer, s.time) ?: return@collect else null
            shown = withContext(Dispatchers.Default) {
                if (h == null) Shown(layer, s.time, buffers.radar(s.frame!!), s.frame, null, null, emptyList())
                else Shown(layer, s.time, buffers.forecast(h), null, h, MapPaint.flow(h), if (layer == MapLayer.PRESSURE) MapPaint.contours(h) else emptyList())
            }
        }
    }

    val latest by rememberUpdatedState(slots)
    LaunchedEffect(playing, layer) {
        while (playing) {
            val l = latest
            if (l.size > 1) {
                val i = l.indexOfFirst { it.time == time }.let { if (it < 0) nowIndex(l, System.currentTimeMillis()) else it }
                fun after(k: Int): Int { var n = k + 1; if (l[k].frame == null && st.metered) n = k + 3; return if (n > l.lastIndex) 0 else n }
                val next = after(i)
                time = l[next].time
                l[after(next)].takeIf { it.frame == null }?.let { st.prepare(layer, it.time) }
                // Aspetta che l'immagine ci sia davvero, ma non per sempre.
                withTimeoutOrNull(15_000) { snapshotFlow { shown?.time == l[next].time || st.error != null }.first { it } }
                if (st.error != null) playing = false
                delay(if (next == l.lastIndex) 1200 else 450)
            } else delay(500)
        }
    }

    val radarPhrase by produceState("", frames, place) { value = withContext(Dispatchers.Default) { RadarText.now(frames, place.lat, place.lon) } }
    val shapes by produceState<Shapes?>(null) {
        value = withContext(Dispatchers.IO) { Shapes(ItalyMap.parse(ctx.assets.open("italia.txt").bufferedReader().use { it.readText() })) }
    }
    val view = shown?.takeIf { it.layer == layer }
    val phrase = when {
        slot?.frame != null -> radarPhrase
        view?.hour != null -> MapText.phrase(view.hour, place, u)
        else -> ""
    }
    var probe by rememberSaveable(stateSaver = listSaver<Offset?, Float>({ o -> o?.let { listOf(it.x, it.y) }.orEmpty() }, { l -> if (l.isEmpty()) null else Offset(l[0], l[1]) })) { mutableStateOf(null) }

    // Vento e linee della pressione sopra gli altri livelli.
    val overWind = st.wind && layer.canWind; val overLines = st.lines && layer.canLines
    var over by remember { mutableStateOf(Over()) }
    LaunchedEffect(overWind, overLines) {
        if (!overWind && !overLines) { over = Over(); return@LaunchedEffect }
        snapshotFlow { wanted?.time }.conflate().collect { t ->
            if (t == null) return@collect
            val w = if (overWind) st.over(MapLayer.WIND, t) else null
            val p = if (overLines) st.over(MapLayer.PRESSURE, t) else null
            over = withContext(Dispatchers.Default) { Over(w?.let(MapPaint::flow), p?.let { MapPaint.contours(it) }.orEmpty()) }
        }
    }

    var full by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = full) { full = false }
    FullScreen(full)
    val here = remember(place.key) { RadarGrid.project(place.lat, place.lon).let { Offset(it.first.toFloat(), it.second.toFloat()) } }
    val density = LocalDensity.current.density
    val cam = rememberSaveable(here.x, here.y, saver = listSaver({ c -> listOf(c.zoom, c.center.x, c.center.y) }, { l -> Camera(here, density).apply { put(l[0], Offset(l[1], l[2])) } })) { Camera(here, density) } // qui, così resta com'è passando a tutto schermo o girando il telefono
    var days by remember { mutableStateOf(false) }

    val map = @Composable { m: Modifier, pad: PaddingValues ->
        WeatherMap(shapes, view, over, cam, place, phrase, probe, { probe = it }, m) {
            Column(Modifier.align(Alignment.TopStart).padding(pad).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (layer.canWind) Overlay("Vento", st.wind) { st.wind = !st.wind }
                if (layer.canLines) Overlay("Pressione", st.lines) { st.lines = !st.lines }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(pad).padding(10.dp)) {
                MapButton(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (full) "Esci da tutto schermo" else "Tutto schermo") { full = !full }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(pad).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MapButton(Icons.Filled.Add, "Ingrandisci") { cam.zoomBy(1.6f) }
                MapButton(Icons.Filled.Remove, "Rimpicciolisci") { cam.zoomBy(1 / 1.6f) }
                MapButton(Icons.Filled.CenterFocusStrong, "Torna a ${place.name}") { cam.reset(); probe = null }
            }
        }
    }
    val controls = @Composable {
        if (slot != null) {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(whenText(slot.time), color = Palette.text, fontSize = 18.sp, style = Tabular, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text(if (slot.frame != null) "misurata" else "previsione", color = if (slot.frame != null) Palette.good else Palette.info, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                // Sempre al suo posto, così il cursore non salta.
                TextButton(onClick = { time = null; playing = false }, enabled = index != current) { Text(if (index != current) "Adesso" else "") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { playing = !playing; if (playing && layer == MapLayer.RAIN) st.radar.loadHistory() }) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Ferma" else "Avvia l'animazione", tint = Palette.text)
                }
                if (slots.size > 1) Slider(
                    value = index.toFloat(), valueRange = 0f..slots.lastIndex.toFloat(),
                    onValueChange = { playing = false; time = slots[it.roundToInt().coerceIn(0, slots.lastIndex)].time },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Ora della mappa"; stateDescription = whenText(slot.time) },
                    colors = SliderDefaults.colors(inactiveTrackColor = Palette.faint.copy(alpha = 0.3f), inactiveTickColor = Color.Transparent),
                )
            }
        } else Spacer(Modifier.height(96.dp))
    }
    val problem = (if (layer == MapLayer.RAIN && slot?.frame != null) null else st.error) ?: st.radar.error.takeIf { layer == MapLayer.RAIN }
    val busy = st.radar.loading || st.loading
    val title = @Composable {
        ScreenTitle("Radar e mappe", onBack) {
            if (busy) CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), color = Palette.text, strokeWidth = 2.dp)
            else IconButton(onClick = { time = null; playing = false; st.load() }) { Icon(Icons.Filled.Refresh, "Aggiorna", tint = Palette.text) }
        }
    }
    val bar = @Composable { LayerBar(layer, full) { st.layer = it; playing = false } }
    val panel = @Composable {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)) {
            Text(
                problem ?: phrase.ifEmpty { if (layer == MapLayer.RAIN && frames.isEmpty()) "Scarico l'immagine del radar…" else "Scarico la mappa…" },
                color = Palette.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                minLines = 2, // così la mappa non cambia altezza da un livello all'altro
            )
            Text(
                if (probe != null) "Prossimi giorni nel punto toccato" else "Prossimi giorni a ${place.name}", color = Palette.info, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { days = true }.padding(vertical = 8.dp),
            )
            controls()
            val old = frames.lastOrNull()?.let { (System.currentTimeMillis() - it.time) / 60_000 } ?: 0
            if (slot != null && layer == MapLayer.RAIN && old >= 30) Text("Ultima immagine del radar: $old minuti fa.", color = Palette.warn, fontSize = 13.sp)
            Legend(layer)
            // Una riga sola, per lasciare spazio alla mappa; toccandola si legge tutto.
            var more by rememberSaveable { mutableStateOf(false) }
            Text(
                if (more) credits(layer) else (if (layer == MapLayer.RAIN) "Dati: Radar-DPC, Open-Meteo" else "Dati: Open-Meteo") + " · Spiegazione",
                color = Palette.dim, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().clickable(onClickLabel = if (more) "Chiudi" else "Spiegazione e fonti") { more = !more }.padding(vertical = 8.dp),
            )
        }
    }

    if (full) Box(Modifier.fillMaxSize()) {
        // I pulsanti stanno tra la barra dei livelli e il cursore; se c'è larghezza, di fianco al cursore.
        var low by remember { mutableStateOf(132.dp) }
        map(Modifier.fillMaxSize(), PaddingValues(top = 56.dp, bottom = if (isWide()) 0.dp else low))
        Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp)) { bar() }
        Column(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { low = (it.height / density).dp }.navigationBarsPadding().padding(10.dp).widthIn(max = 560.dp)
                .background(Color(0xD9162133), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            controls()
            if (problem != null) Text(problem, color = Palette.warn, fontSize = 13.sp)
            Legend(layer)
        }
    }
    else if (isWide()) Row(Modifier.fillMaxSize()) {
        map(Modifier.weight(1f).fillMaxHeight(), PaddingValues())
        Column(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState())) { title(); bar(); panel(); Spacer(Modifier.navigationBarsPadding()) }
    }
    else Column(Modifier.fillMaxSize()) {
        title()
        bar()
        map(Modifier.weight(1f).fillMaxWidth(), PaddingValues())
        panel()
        Spacer(Modifier.navigationBarsPadding())
    }

    if (days) {
        val at = probe
        val spot = remember(at, place.key) {
            if (at == null) Triple(place.name, place.lat, place.lon)
            else RadarGrid.unproject(at.x.toDouble(), at.y.toDouble()).let { (la, lo) -> Triple(near(shapes?.cities.orEmpty(), at), la, lo) }
        }
        DaysSheet(st, layer, spot.first, spot.second, spot.third) { days = false }
    }
}

/** "vicino a Cesena": la città più vicina al punto toccato. */
private fun near(cities: List<ItalyMap.City>, at: Offset): String {
    val c = cities.minByOrNull { hypot(it.x - at.x, it.y - at.y) } ?: return "Punto toccato"
    val km = hypot(c.x - at.x, c.y - at.y)
    return if (km < 5) c.name else "${km.roundToInt()} km da ${c.name}"
}

/** Come cambia il livello scelto in un punto, nei prossimi giorni. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaysSheet(st: MapState, layer: MapLayer, name: String, lat: Double, lon: Double, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF162133)) {
        val got by produceState<Result<PointDays>?>(null, layer, lat, lon) {
            value = try { Result.success(st.point(lat, lon, layer)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        }
        DaysContent(layer, name, got)
    }
}

@Composable
internal fun DaysContent(layer: MapLayer, name: String, got: Result<PointDays>?) {
    val u = LocalUnits.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
        Text(layer.label, color = Palette.text, style = MaterialTheme.typography.titleLarge)
        Text(name, color = Palette.dim, fontSize = 14.sp, modifier = Modifier.padding(bottom = 14.dp))
        val d = got?.getOrNull()
        when {
            got == null -> Box(Modifier.fillMaxWidth().height(190.dp), Alignment.Center) { CircularProgressIndicator(color = Palette.text) }
            d == null -> Text(Errors.friendly(got.exceptionOrNull() as? Exception ?: Exception()), color = Palette.text)
            d.times.size < 2 -> Text(if (layer.sea) "In questo punto non c'è mare." else "In questo punto non ci sono dati.", color = Palette.text)
            else -> {
                fun shownValue(v: Double) = when (layer) { MapLayer.WIND, MapLayer.GUST -> u.windValue(v); MapLayer.TEMP, MapLayer.WATER -> u.tc(v); else -> v }
                val bars = layer == MapLayer.RAIN
                TimeChart(
                    d.times, listOf(ChartSeries("${layer.label}, ${MapText.unit(layer, u)}", d.values.map { it?.let(::shownValue) }, Palette.info, kind = if (bars) SeriesKind.BAR else SeriesKind.LINE, fill = !bars, format = { (if (layer == MapLayer.RAIN || layer == MapLayer.WAVES || layer == MapLayer.WATER) "%.1f " else "%.0f ").format(it) + MapText.unit(layer, u) })),
                    height = 190.dp, leftMin = if (layer == MapLayer.TEMP || layer == MapLayer.WATER || layer == MapLayer.PRESSURE) null else 0.0, leftMax = if (layer == MapLayer.CLOUDS) 100.0 else null,
                    leftFormat = { if (layer == MapLayer.WAVES || layer == MapLayer.RAIN) "%.1f".format(it) else "%.0f".format(it) },
                )
                Text("Tocca il grafico per leggere un'ora. Previsione: ${layer.model.credit}, via Open-Meteo.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** A tutto schermo spariscono anche le barre del telefono; tornano strisciando dal bordo. */
@Composable
private fun FullScreen(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(on) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (on) c.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun Overlay(label: String, on: Boolean, onClick: () -> Unit) = Text(
    label, color = if (on) Color(0xFF10192A) else Palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Palette.text else Color(0xCC162133))
        .toggleable(on, role = Role.Switch) { onClick() }.semantics { contentDescription = "$label sopra la mappa" }.padding(horizontal = 14.dp, vertical = 10.dp),
)

/** Il momento da mostrare all'inizio: l'ultima immagine del radar o, senza radar, l'ora prevista più vicina. */
private fun nowIndex(slots: List<Slot>, now: Long): Int =
    slots.indexOfLast { it.frame != null }.takeIf { it >= 0 } ?: slots.indices.minByOrNull { abs(slots[it].time - now) } ?: 0

private val dayTime = DateTimeFormatter.ofPattern("EEE d, HH:mm", Locale.ITALIAN)

private fun whenText(t: Long): String {
    val z = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    return when (z.toLocalDate()) {
        LocalDate.now() -> "Oggi, " + z.format(hm)
        LocalDate.now().plusDays(1) -> "Domani, " + z.format(hm)
        else -> z.format(dayTime).replaceFirstChar { it.uppercase() }
    }
}

private fun credits(l: MapLayer): String = l.about + when (l) {
    MapLayer.RAIN -> " L'arrivo è una stima: quando dice \"in arrivo\" piove circa 4 volte su 5, quando dice \"è possibile\" circa 1 su 2. Radar: Dipartimento della Protezione Civile, Radar-DPC (CC BY-SA 4.0). Previsione: ${l.model.credit}, via Open-Meteo (CC BY 4.0)."
    else -> " Previsione: ${l.model.credit}, via Open-Meteo (CC BY 4.0)."
} + " Mappa: Natural Earth."

private class Buffers {
    private val radar = arrayOfNulls<Bitmap>(2)
    private val forecast = arrayOfNulls<Bitmap>(2)
    private var colors = IntArray(0)
    private var k = 0
    fun radar(f: RadarFrame): ImageBitmap { k = 1 - k; return f.bitmap(radar[k]).also { radar[k] = it }.asImageBitmap() }
    fun forecast(h: MapHour): ImageBitmap {
        k = 1 - k
        if (colors.isEmpty()) colors = IntArray(MapPaint.W * MapPaint.H)
        MapPaint.colors(h, colors)
        val b = forecast[k] ?: Bitmap.createBitmap(MapPaint.W, MapPaint.H, Bitmap.Config.ARGB_8888).also { forecast[k] = it }
        b.setPixels(colors, 0, MapPaint.W, 0, 0, MapPaint.W, MapPaint.H)
        return b.asImageBitmap()
    }
}

@Composable
private fun LayerBar(now: MapLayer, onMap: Boolean, onPick: (MapLayer) -> Unit) {
    val all = MapLayer.values()
    val list = rememberLazyListState(all.indexOf(now).coerceAtLeast(0))
    // Il livello scelto deve vedersi, anche se la mappa è stata aperta da "Mare e neve"; resta un po' di quello prima.
    LaunchedEffect(now) {
        val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == all.indexOf(now) }
        val end = list.layoutInfo.viewportEndOffset
        if (seen == null || seen.offset < 0 || seen.offset + seen.size > end) list.animateScrollToItem(all.indexOf(now), -end / 4)
    }
    LazyRow(Modifier.fillMaxWidth().testTag("livelli").padding(bottom = 8.dp), state = list, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(all.toList(), key = { it.name }) { l ->
            val sel = l == now
            Text(
                l.label, color = if (sel) Color(0xFF10192A) else Palette.text, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Palette.text else if (onMap) Color(0xCC162133) else Palette.card)
                    .selectable(selected = sel, role = Role.Tab) { onPick(l) }.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}

/** La scala dei colori: a spazi uguali, con i valori sotto. */
@Composable
private fun Legend(l: MapLayer) {
    val u = LocalUnits.current
    val marks = MapText.scale(l, u)
    val unit = MapText.unit(l, u)
    Column(Modifier.fillMaxWidth().padding(top = 2.dp).clearAndSetSemantics { contentDescription = "Colori: da ${marks.first()} a ${marks.last()} $unit" }) {
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            drawRoundRect(LAND, cornerRadius = CornerRadius(4 * this.density))
            drawRoundRect(Brush.horizontalGradient(l.stops.map { Color(it.second.toInt()) }), cornerRadius = CornerRadius(4 * this.density))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            marks.forEachIndexed { i, m -> Text(if (i == marks.lastIndex) "$m $unit" else m, color = Palette.dim, fontSize = 11.sp, maxLines = 1) }
        }
    }
}

/** La mappa: si sposta e si ingrandisce con le dita o con i pulsanti; toccando un punto se ne legge il valore. */
@Composable
private fun WeatherMap(
    shapes: Shapes?, shown: Shown?, over: Over, cam: Camera, place: Place, phrase: String, probe: Offset?, onProbe: (Offset?) -> Unit, modifier: Modifier,
    buttons: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current.density
    val u = LocalUnits.current
    val here = cam.home
    val measurer = rememberTextMeasurer(cacheSize = 128)
    // Chi ha spento le animazioni del telefono vede frecce ferme.
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    val pick by rememberUpdatedState(onProbe)
    val old by rememberUpdatedState(probe)

    Box(modifier.background(SEA)) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().graphicsLayer().onSizeChanged { cam.area = it }
                .semantics { contentDescription = "Mappa centrata su ${place.name}. $phrase" }
                .pointerInput(cam) { detectTransformGestures { centroid, pan, z, _ -> cam.gesture(centroid, pan, z) } }
                .pointerInput(cam) {
                    detectTapGestures(onDoubleTap = { cam.gesture(it, Offset.Zero, 1.8f) }) { p ->
                        // Un tocco vicino al segno lo toglie.
                        pick(if (old?.let { (cam.toScreen(it.x, it.y) - p).getDistance() < 24 * density } == true) null else cam.toMap(p))
                    }
                }
        ) {
            val center = cam.center
            val s = cam.scale
            val mid = Offset(size.width / 2, size.height / 2)
            withTransform({
                translate(mid.x - center.x * s, mid.y - center.y * s)
                scale(s, s, Offset.Zero)
            }) {
                fun land() = shapes?.let { drawPath(it.abroad, ABROAD); drawPath(it.italy, LAND) }
                land()
                if (shown?.frame != null) {
                    drawImage(shown.image, dstOffset = IntOffset.Zero, dstSize = IntSize(RadarGrid.W, RadarGrid.H), filterQuality = if (s > 1.5f) FilterQuality.None else FilterQuality.Low)
                    // Fuori dalla griglia il radar non vede: stesso velo delle zone non coperte.
                    val veil = Color(RadarFrame.NO_DATA); val gw = RadarGrid.W.toFloat(); val gh = RadarGrid.H.toFloat(); val far = 3000f
                    drawRect(veil, Offset(-far, -far), Size(gw + 2 * far, far))
                    drawRect(veil, Offset(-far, gh), Size(gw + 2 * far, far))
                    drawRect(veil, Offset(-far, 0f), Size(far, gh))
                    drawRect(veil, Offset(gw, 0f), Size(far, gh))
                } else if (shown != null) drawImage(
                    shown.image, dstOffset = IntOffset(MapPaint.X0, MapPaint.Y0), dstSize = IntSize(MapPaint.X1 - MapPaint.X0, MapPaint.Y1 - MapPaint.Y0), filterQuality = FilterQuality.Low,
                )
                val sea = shown?.layer?.sea == true
                if (sea) land() // la terra copre l'acqua: così la costa è netta
                shapes?.let {
                    val line = if (shown?.hour != null && !sea) Color(0xFF0B1422) else LINE // sui colori pieni i confini si leggono meglio scuri
                    drawPath(it.abroad, line.copy(alpha = if (line == LINE) 0.25f else 0.45f), style = Stroke(density / s, join = StrokeJoin.Round))
                    drawPath(it.regions, line.copy(alpha = 0.35f), style = Stroke(density / s, join = StrokeJoin.Round))
                    drawPath(it.italy, line.copy(alpha = 0.75f), style = Stroke(1.2f * density / s, join = StrokeJoin.Round))
                }
            }

            // Nomi: prima il segnaposto, poi le città più importanti; chi si sovrappone non si scrive.
            val taken = ArrayList<Rect>()
            val pin = cam.toScreen(here.x, here.y)
            fun label(name: String, at: Offset, style: TextStyle, dot: Boolean) {
                val t = measurer.measure(name, style)
                val pos = Offset(at.x + 7 * density, at.y - t.size.height / 2f)
                val box = Rect(pos, Size(t.size.width.toFloat(), t.size.height.toFloat())).inflate(3 * density)
                if (taken.any { it.overlaps(box) }) return
                taken += box
                if (dot) drawCircle(Color.White, 2 * density, at)
                drawText(t, topLeft = pos)
            }

            (over.lines + shown?.lines.orEmpty()).forEach { c ->
                val pts = c.segments
                val path = Path()
                var last = -1f
                for (k in pts.indices step 4) {
                    val a = cam.toScreen(pts[k], pts[k + 1]); val b = cam.toScreen(pts[k + 2], pts[k + 3])
                    path.moveTo(a.x, a.y); path.lineTo(b.x, b.y)
                }
                drawPath(path, Color.White.copy(alpha = 0.85f), style = Stroke((if (c.level % 20 == 0) 2f else 1.2f) * density))
                // Il numero su un tratto ben dentro lo schermo, non più di due per linea.
                for (k in pts.indices step 4) {
                    val a = cam.toScreen(pts[k], pts[k + 1])
                    if (a.x < size.width * 0.12f || a.x > size.width * 0.8f || a.y < 24 * density || a.y > size.height - 24 * density) continue
                    if (last >= 0 && abs(a.y - last) < size.height * 0.45f) continue
                    val t = measurer.measure("${c.level}", CITY)
                    val box = Rect(Offset(a.x - t.size.width / 2f, a.y - t.size.height / 2f), Size(t.size.width.toFloat(), t.size.height.toFloat())).inflate(3 * density)
                    if (taken.any { it.overlaps(box) }) continue
                    taken += box
                    drawRoundRect(Color(0xCC162133), box.topLeft, box.size, CornerRadius(4 * density))
                    drawText(t, topLeft = Offset(a.x - t.size.width / 2f, a.y - t.size.height / 2f))
                    last = a.y
                }
            }

            label(place.name, pin + Offset(5 * density, 0f), CITY.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), dot = false)
            taken += Rect(pin, 12f * density)
            val rank = if (cam.zoom < 0.55f) 1 else if (cam.zoom < 1.3f) 2 else 3
            shapes?.cities?.forEach { c ->
                if (c.rank > rank) return@forEach
                val at = cam.toScreen(c.x, c.y)
                if (at.x < 0 || at.y < 0 || at.x > size.width || at.y > size.height || c.name.equals(place.name, ignoreCase = true)) return@forEach
                label(c.name, at, CITY, dot = true)
            }
            drawCircle(Color.Black.copy(alpha = 0.5f), 8 * density, pin)
            drawCircle(Color.White, 6.5f * density, pin)
            drawCircle(PIN, 4.5f * density, pin)
        }

        val flow = over.flow ?: shown?.flow
        if (flow != null) FlowLayer(flow, if (over.flow != null) MapLayer.WIND else shown!!.layer, cam, moving)

        // Il valore nel punto toccato.
        if (probe != null && shown != null) {
            val text = remember(probe, shown, u) { read(shown, probe, u) }
            Canvas(Modifier.fillMaxSize().clipToBounds().graphicsLayer().semantics { contentDescription = "Punto toccato: $text"; liveRegion = LiveRegionMode.Polite }) {
                val p = cam.toScreen(probe.x, probe.y)
                val t = measurer.measure(text, CITY.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, shadow = null))
                val w = t.size.width + 20 * density; val h = t.size.height + 12 * density
                val x = (p.x - w / 2).coerceIn(6 * density, maxOf(6 * density, size.width - w - 6 * density))
                val y = if (p.y - h - 16 * density > 4 * density) p.y - h - 16 * density else p.y + 16 * density
                drawLine(Color.White, p, Offset(p.x, if (y < p.y) y + h else y), 2 * density)
                drawCircle(Color.White, 5 * density, p)
                drawCircle(Color(0xFF162133), 2.5f * density, p)
                drawRoundRect(Color(0xF0162133), Offset(x, y), Size(w, h), CornerRadius(10 * density))
                drawText(t, topLeft = Offset(x + 10 * density, y + 6 * density))
            }
        }

        buttons()
    }
}

private fun read(s: Shown, at: Offset, u: Units): String {
    s.frame?.let { f ->
        val x = at.x.toInt(); val y = at.y.toInt()
        return if (!f.covered(x, y)) "zona non coperta dai radar" else f.level(x, y)?.words ?: "asciutto"
    }
    val h = s.hour ?: return ""
    val (la, lo) = RadarGrid.unproject(at.x.toDouble(), at.y.toDouble())
    return MapText.short(h.layer, h.value.at(la, lo), h.direction?.near(la, lo), u)
}

/** Vento e onde in movimento: scie che seguono la direzione, più veloci dove è più forte. */
@Composable
private fun FlowLayer(flow: MapPaint.Flow, layer: MapLayer, cam: Camera, moving: Boolean) {
    val density = LocalDensity.current.density
    val dots = remember { Particles() }
    val now by rememberUpdatedState(flow)
    // Un'onda di 2 metri si muove sullo schermo come un vento di 30 km/h.
    val gain = if (layer == MapLayer.WAVES) 15f else 1f
    var tick by remember { mutableStateOf(0L) }
    if (moving) LaunchedEffect(cam, gain) {
        var before = 0L
        while (true) withInfiniteAnimationFrameNanos { t ->
            val dt = if (before == 0L) 0f else ((t - before) / 1e9f).coerceAtMost(0.05f)
            before = t
            dots.step(now, cam.center, cam.area, cam.scale, density, gain, dt)
            tick = t
        }
    }
    Canvas(Modifier.fillMaxSize().clipToBounds().graphicsLayer()) {
        if (moving) { tick; dots.draw(this, cam, density) } else arrows(flow, cam, density)
    }
}

private fun DrawScope.arrows(flow: MapPaint.Flow, cam: Camera, density: Float) {
    val out = FloatArray(2)
    val gap = 44 * density
    var y = gap / 2
    while (y < size.height) {
        var x = gap / 2
        while (x < size.width) {
            val m = cam.toMap(Offset(x, y))
            if (flow.at(m.x, m.y, out)) {
                val n = hypot(out[0], out[1])
                if (n > 0.01f) {
                    val d = Offset(out[0] / n, out[1] / n); val side = Offset(-d.y, d.x)
                    val a = Offset(x, y) - d * (9 * density); val b = Offset(x, y) + d * (9 * density)
                    val c = Color.White.copy(alpha = 0.8f)
                    drawLine(c, a, b, 1.6f * density)
                    drawLine(c, b, b - d * (5 * density) + side * (4 * density), 1.6f * density)
                    drawLine(c, b, b - d * (5 * density) - side * (4 * density), 1.6f * density)
                }
            }
            x += gap
        }
        y += gap
    }
}

/** Le scie: ogni punto ricorda le ultime posizioni, in km, così restano al loro posto anche spostando la mappa. */
private class Particles {
    private val max = 700
    private var count = 0
    private val xs = FloatArray(max * TRAIL)
    private val ys = FloatArray(max * TRAIL)
    private val life = FloatArray(max)
    private val used = IntArray(max)
    private var clock = 0f
    private val v = FloatArray(2)
    private val lines = FloatArray(max * 4)
    private val paint = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; strokeCap = android.graphics.Paint.Cap.ROUND; isAntiAlias = true }

    fun step(flow: MapPaint.Flow, center: Offset, area: IntSize, s: Float, density: Float, gain: Float, dt: Float) {
        if (area.width == 0 || dt <= 0) return
        val w = area.width / s; val h = area.height / s // km che si vedono
        count = (area.width * area.height / (density * density) / 420).toInt().coerceIn(80, max)
        clock += dt
        val shift = clock >= 0.045f // una nuova posizione ogni tanto: la scia è lunga uguale su tutti i telefoni
        if (shift) clock = 0f
        for (k in 0 until count) {
            val o = k * TRAIL
            life[k] -= dt
            val out = abs(xs[o] - center.x) > w * 0.6f || abs(ys[o] - center.y) > h * 0.6f
            if (life[k] <= 0 || out || !flow.at(xs[o], ys[o], v)) {
                xs[o] = center.x + (Random.nextFloat() - 0.5f) * w * 1.1f
                ys[o] = center.y + (Random.nextFloat() - 0.5f) * h * 1.1f
                used[k] = 1
                life[k] = 1.2f + Random.nextFloat() * 2.5f
                continue
            }
            if (shift) {
                for (j in minOf(used[k], TRAIL - 1) downTo 1) { xs[o + j] = xs[o + j - 1]; ys[o + j] = ys[o + j - 1] }
                used[k] = minOf(used[k] + 1, TRAIL)
            }
            // Dp al secondo sullo schermo: cresce meno che in proporzione, o le raffiche schizzerebbero via.
            val speed = hypot(v[0], v[1]) * gain
            if (speed < 0.1f) continue
            val go = (12 + 14 * sqrt(speed)) * density / s * dt / (speed / gain)
            xs[o] += v[0] * go; ys[o] += v[1] * go
        }
    }

    fun draw(scope: DrawScope, cam: Camera, density: Float) = scope.drawIntoCanvas { c ->
        val center = cam.center; val s = cam.scale
        val mx = scope.size.width / 2 - center.x * s; val my = scope.size.height / 2 - center.y * s
        paint.strokeWidth = 1.5f * density
        for (j in 1 until TRAIL) {
            var n = 0
            for (k in 0 until count) {
                if (used[k] <= j) continue
                val o = k * TRAIL + j
                lines[n++] = xs[o] * s + mx; lines[n++] = ys[o] * s + my
                lines[n++] = xs[o - 1] * s + mx; lines[n++] = ys[o - 1] * s + my
            }
            paint.alpha = 200 * (TRAIL - j) / TRAIL
            c.nativeCanvas.drawLines(lines, 0, n, paint)
        }
    }

    private companion object { const val TRAIL = 9 }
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
