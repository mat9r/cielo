package it.cielo.meteo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.CardGrid
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.Level
import it.cielo.meteo.data.Scene
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.Trust
import it.cielo.meteo.data.Units
import kotlin.math.cos
import kotlin.math.sin

val LocalUnits = staticCompositionLocalOf { Units() }

/** Nelle miniature di "Sistema le schede": niente riquadro né titolo, ci sono già attorno. */
val LocalBare = staticCompositionLocalOf { false }

/** Come si racconta il tempo: con nebbia, vento e afa in Semplice, con i codici WMO in Pro. */
val LocalScenes = staticCompositionLocalOf { Scenes(simple = false) }

object Palette {
    val text = Color(0xFFF4F7FB)
    val dim = Color(0xFFC6D3E3)
    val faint = Color(0x33FFFFFF)
    val card = Color(0x1FFFFFFF)
    val cardBorder = Color(0x26FFFFFF)
    val sun = Color(0xFFFFC93C)
    val moon = Color(0xFFE6E9F2)
    val cloud = Color(0xFFF2F5FA)
    val darkCloud = Color(0xFF9AA7B8)
    val rain = Color(0xFF5DB2FF)
    /** Percentuali di pioggia: più chiaro di [rain], per leggersi anche in piccolo. */
    val rainText = Color(0xFF9BD0FF)
    val snow = Color(0xFFDDEEFF)
    val bolt = Color(0xFFFFE066)
    val good = Color(0xFF6FD39B)
    val warn = Color(0xFFFFB547)
    val danger = Color(0xFFFF6B6B)
    val info = Color(0xFF8EC5FF)

    // serie dei grafici
    val temp = Color(0xFFFF8A65)
    val dew = Color(0xFF4DD0E1)
    val feels = Color(0xFFFFD54F)
    val pressure = Color(0xFFB39DDB)
    val wind = Color(0xFF80CBC4)
    val gust = Color(0xFFFF8A80)
    val low = Color(0xFFE0E0E0)
    val mid = Color(0xFF90A4AE)
    val high = Color(0xFF64B5F6)
}

/** Sensazione di umidità: con il freddo conta l'umidità relativa, con il caldo il punto di rugiada. */
fun humidityFeel(t: Double?, rh: Double?, td: Double?): String = when {
    t != null && t < 12 && rh != null -> when { rh >= 85 -> "Umido"; rh <= 40 -> "Secco"; else -> "Normale" }
    td != null -> when { td >= 20 -> "Molto afoso"; td >= 16 -> "Afoso"; td >= 10 -> "Confortevole"; else -> "Secco" }
    else -> "–"
}

fun Level.color(): Color = when (this) {
    Level.GOOD -> Palette.good
    Level.INFO -> Palette.info
    Level.WARN -> Palette.warn
    Level.DANGER -> Palette.danger
}

fun Trust.color(): Color = when (this) {
    Trust.HIGH -> Palette.good
    Trust.MEDIUM -> Palette.dim
    Trust.LOW -> Palette.warn
}

/** Sfondo che cambia con il tempo e con il giorno/notte. Resta abbastanza scuro da leggere bene il testo chiaro. */
fun skyColors(sky: Sky, isDay: Boolean, pro: Boolean): List<Color> {
    if (pro) return listOf(Color(0xFF0B1220), Color(0xFF111A2C), Color(0xFF0B1220))
    return if (!isDay) when (sky) {
        Sky.CLEAR, Sky.PARTLY -> listOf(Color(0xFF0B1630), Color(0xFF1B2B55), Color(0xFF2A3A6B))
        Sky.STORM -> listOf(Color(0xFF0D0F17), Color(0xFF1E2230), Color(0xFF2B2F40))
        else -> listOf(Color(0xFF111827), Color(0xFF1F2937), Color(0xFF2D3748))
    } else when (sky) {
        Sky.CLEAR -> listOf(Color(0xFF1450A3), Color(0xFF1B5DB3), Color(0xFF2A6CC0))
        Sky.PARTLY -> listOf(Color(0xFF1F4E8A), Color(0xFF2B5D9B), Color(0xFF3D6EA8))
        Sky.MIST -> listOf(Color(0xFF3B5470), Color(0xFF4A6480), Color(0xFF5B7590))
        Sky.CLOUDY, Sky.FOG -> listOf(Color(0xFF3A485B), Color(0xFF47566A), Color(0xFF556579))
        Sky.DRIZZLE, Sky.RAIN -> listOf(Color(0xFF2B394C), Color(0xFF384A60), Color(0xFF475A72))
        Sky.SNOW -> listOf(Color(0xFF3F566F), Color(0xFF4D6580), Color(0xFF5D7691))
        Sky.STORM -> listOf(Color(0xFF1F2533), Color(0xFF34394A), Color(0xFF4A4F63))
    }
}

val appColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF8EC5FF),
    onPrimary = Color(0xFF0B1220),
    secondary = Color(0xFFFFC93C),
    surface = Color(0xFF162133),
    onSurface = Palette.text,
    surfaceVariant = Color(0xFF223047),
    onSurfaceVariant = Palette.dim,
    background = Color(0xFF0E1A2B),
    onBackground = Palette.text,
)

val appTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.Thin, fontSize = 96.sp, letterSpacing = (-4).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Numeri a larghezza fissa: le tabelle restano allineate. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalBare.current) {
        Column(modifier.fillMaxWidth().padding(horizontal = padding), content = content)
        return
    }
    val shape = RoundedCornerShape(22.dp)
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressed(touch) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.card, shape)
            .border(1.dp, Palette.cardBorder, shape)
            .then(if (onClick != null) Modifier.clickable(touch, LocalIndication.current, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Titolo per il lettore di schermo: si può saltare da un titolo all'altro. */
fun Modifier.asHeading(): Modifier = semantics { heading() }

/** Telefono in orizzontale, tablet o pieghevole aperto: c'è posto per due colonne. */
@Composable
fun isWide(): Boolean = LocalConfiguration.current.let { it.screenWidthDp >= 840 || (it.screenWidthDp >= 560 && it.screenWidthDp > it.screenHeightDp) }

/** Le schede delle schermate principali. */
interface CardScope { fun item(key: Any? = null, full: Boolean = false, content: @Composable () -> Unit) }

/** Un pezzo di scheda pronto da disegnare. */
class CardPart(val key: Any?, val full: Boolean, val content: @Composable () -> Unit)

/** Le raccoglie senza metterle in un elenco: vuota se la scheda adesso non ha niente da dire. */
fun partsOf(block: CardScope.() -> Unit): List<CardPart> = ArrayList<CardPart>().also { l ->
    object : CardScope { override fun item(key: Any?, full: Boolean, content: @Composable () -> Unit) { l += CardPart(key, full, content) } }.block()
}

/** Come si disegna una scheda nella grandezza che ha. */
typealias DrawCard = CardScope.(HomeCard, CardSize) -> Unit

/** Le schede di [list] nell'ordine e nella grandezza scelti: due piccole vicine stanno affiancate, una rimasta sola resta piccola. */
fun CardScope.cards(list: List<HomeCard>, size: (HomeCard) -> CardSize, onHold: ((HomeCard) -> Unit)?, draw: DrawCard) {
    val full = list.map { it to partsOf { draw(it, size(it)) } }.filter { it.second.isNotEmpty() }
    CardGrid.rows(full) { size(it.first) == CardSize.SMALL }.forEach { row ->
        if (size(row.first().first) == CardSize.SMALL) item(row.first().first.name) {
            TileRow {
                row.forEach { (c, parts) -> Held(c, onHold, Modifier.weight(1f).fillMaxHeight()) { parts.first().content() } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        else row.first().let { (c, parts) -> parts.forEachIndexed { i, p -> item("${c.name}$i", p.full) { Held(c, onHold) { p.content() } } } }
    }
}

/** Tenendo premuta una scheda si passa a sistemarle. Non toglie niente ai tocchi normali e allo scorrimento. */
@Composable
private fun Held(c: HomeCard, onHold: ((HomeCard) -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val hold by rememberUpdatedState(onHold)
    val haptic = LocalHapticFeedback.current
    // I grafici si leggono tenendoci sopra il dito.
    Box(if (onHold == null || c.chart) modifier else modifier.pointerInput(c) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis + 100L) {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Final)
                    if (e.changes.size > 1 || e.changes.any { !it.pressed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) break
                }
            }
            if (moved == null) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress); hold?.invoke(c)
                // Alzando il dito non deve scattare anche il tocco, che aprirebbe i dettagli.
                do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
            }
        }
    }) { content() }
}

/** Una sotto l'altra sul telefono; su due colonne dove c'è posto ([full] = larga quanto lo schermo). */
@Composable
fun Cards(gap: Dp, side: Dp, padding: PaddingValues, content: CardScope.() -> Unit) {
    if (!isWide()) LazyColumn(Modifier.padding(horizontal = side), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(gap)) {
        val list = this
        object : CardScope { override fun item(key: Any?, full: Boolean, content: @Composable () -> Unit) { list.item(key) { content() } } }.content()
    }
    else LazyVerticalStaggeredGrid(
        StaggeredGridCells.Fixed(2), Modifier.padding(horizontal = side), contentPadding = padding, verticalItemSpacing = gap, horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        val grid = this
        object : CardScope {
            override fun item(key: Any?, full: Boolean, content: @Composable () -> Unit) {
                grid.item(key, span = if (full) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane) { content() }
            }
        }.content()
    }
}

/** Le schermate fatte di un elenco solo, sugli schermi larghi, restano al centro e non si allungano. */
@Composable
fun Centered(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 720.dp).fillMaxHeight()) { content() } }

/** Barra in alto. [onBack] manca nelle sezioni della barra in basso; [place] dice di quale località si parla. */
@Composable
fun ScreenTitle(title: String, onBack: (() -> Unit)?, place: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro", tint = Palette.text) }
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.asHeading())
            if (place != null) Text(place, color = Palette.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
fun SectionTitle(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    more: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    if (LocalBare.current) return
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = Palette.dim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text.uppercase(), color = Palette.dim, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            // Il maiuscolo è solo grafico: il lettore di schermo legge il testo normale.
            modifier = Modifier.weight(1f).semantics { heading(); contentDescription = text },
        )
        trailing()
        if (more) Icon(Icons.Filled.ChevronRight, "Dettagli", tint = Palette.dim, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun LevelDot(level: Level, modifier: Modifier = Modifier) {
    val meaning = when (level) { Level.GOOD -> "va bene"; Level.INFO -> null; Level.WARN -> "attenzione"; Level.DANGER -> "allerta" }
    Box(
        modifier.size(8.dp).background(level.color(), RoundedCornerShape(50))
            .then(if (meaning != null) Modifier.semantics { contentDescription = meaning } else Modifier)
    )
}

/** Etichetta a sinistra, valore a destra: il valore resta intero, è l'etichetta ad andare a capo se manca spazio. */
@Composable
fun KeyValue(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Palette.text) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, color = Palette.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            value, color = valueColor, style = MaterialTheme.typography.bodyMedium.merge(Tabular), fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End, softWrap = false,
        )
    }
}

// ------------------------------------------------------------------ icone meteo disegnate

@Composable
fun WeatherIcon(
    sky: Sky, isDay: Boolean, modifier: Modifier = Modifier, size: Dp = 32.dp,
    /** Letta dal lettore di schermo; null se il tempo è già scritto accanto. */
    description: String? = sky.label,
    wind: Boolean = false,
) {
    Canvas(modifier.size(size).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) { weatherIcon(sky, isDay, wind) }
}

@Composable
fun WeatherIcon(scene: Scene, isDay: Boolean, size: Dp, description: String? = scene.text.lowercase()) =
    WeatherIcon(scene.sky, isDay, size = size, description = description, wind = scene.wind)

/** La stessa icona come bitmap, per il widget (che non può usare Compose). */
fun weatherBitmap(sky: Sky, isDay: Boolean, px: Int): android.graphics.Bitmap {
    val img = ImageBitmap(px, px)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img), Size(px.toFloat(), px.toFloat())) {
        weatherIcon(sky, isDay)
    }
    return img.asAndroidBitmap()
}

private fun DrawScope.weatherIcon(sky: Sky, isDay: Boolean, wind: Boolean = false) {
    val s = this.size.minDimension
    if (wind) {
        // Il cielo in alto, più piccolo; sotto, due soffi di vento.
        when (sky) {
            Sky.CLEAR -> if (isDay) sun(Offset(s * 0.39f, s * 0.3f), s * 0.16f, rays = true) else moon(Offset(s * 0.43f, s * 0.32f), s * 0.22f)
            Sky.PARTLY -> {
                if (isDay) sun(Offset(s * 0.36f, s * 0.25f), s * 0.13f, rays = true) else moon(Offset(s * 0.36f, s * 0.24f), s * 0.17f)
                cloud(Offset(s * 0.56f, s * 0.4f), s * 0.52f, Palette.cloud)
            }
            else -> {
                cloud(Offset(s * 0.62f, s * 0.29f), s * 0.42f, Palette.darkCloud)
                cloud(Offset(s * 0.46f, s * 0.38f), s * 0.58f, Palette.cloud)
            }
        }
        gust(s * 0.12f, s * 0.7f, s * 0.6f, s * 0.085f, up = true)
        gust(s * 0.24f, s * 0.84f, s * 0.44f, s * 0.07f, up = false)
        return
    }
    when (sky) {
        Sky.CLEAR -> if (isDay) sun(Offset(s / 2, s / 2), s * 0.22f, rays = true) else moon(Offset(s / 2, s / 2), s * 0.3f)
        Sky.PARTLY -> {
            if (isDay) sun(Offset(s * 0.36f, s * 0.36f), s * 0.17f, rays = true) else moon(Offset(s * 0.38f, s * 0.36f), s * 0.22f)
            cloud(Offset(s * 0.58f, s * 0.66f), s * 0.62f, Palette.cloud)
        }
        Sky.CLOUDY -> {
            cloud(Offset(s * 0.62f, s * 0.48f), s * 0.5f, Palette.darkCloud)
            cloud(Offset(s * 0.46f, s * 0.62f), s * 0.7f, Palette.cloud)
        }
        Sky.MIST -> {
            if (isDay) sun(Offset(s * 0.5f, s * 0.36f), s * 0.18f, rays = true) else moon(Offset(s * 0.5f, s * 0.34f), s * 0.24f)
            for (k in 0..1) {
                val y = s * (0.74f + k * 0.14f)
                drawLine(Palette.cloud, Offset(s * (0.16f + k * 0.12f), y), Offset(s * (0.84f - k * 0.12f), y), s * 0.06f, StrokeCap.Round)
            }
        }
        Sky.FOG -> {
            cloud(Offset(s * 0.5f, s * 0.42f), s * 0.62f, Palette.darkCloud)
            for (k in 0..2) {
                val y = s * (0.68f + k * 0.1f)
                drawLine(Palette.cloud, Offset(s * (0.18f + k * 0.04f), y), Offset(s * (0.82f - k * 0.04f), y), s * 0.045f, StrokeCap.Round)
            }
        }
        Sky.DRIZZLE, Sky.RAIN -> {
            cloud(Offset(s * 0.5f, s * 0.42f), s * 0.72f, if (sky == Sky.RAIN) Palette.darkCloud else Palette.cloud)
            val n = if (sky == Sky.RAIN) 3 else 2
            for (k in 0 until n) {
                val x = s * (0.34f + k * (0.32f / (n - 1).coerceAtLeast(1)))
                drawLine(Palette.rain, Offset(x, s * 0.68f), Offset(x - s * 0.06f, s * 0.86f), s * 0.055f, StrokeCap.Round)
            }
        }
        Sky.SNOW -> {
            cloud(Offset(s * 0.5f, s * 0.42f), s * 0.72f, Palette.cloud)
            for (k in 0..2) flake(Offset(s * (0.32f + k * 0.18f), s * (0.78f + (k % 2) * 0.06f)), s * 0.06f)
        }
        Sky.STORM -> {
            cloud(Offset(s * 0.5f, s * 0.4f), s * 0.74f, Palette.darkCloud)
            val p = Path().apply {
                moveTo(s * 0.54f, s * 0.56f); lineTo(s * 0.4f, s * 0.76f); lineTo(s * 0.5f, s * 0.76f)
                lineTo(s * 0.44f, s * 0.94f); lineTo(s * 0.62f, s * 0.7f); lineTo(s * 0.52f, s * 0.7f); close()
            }
            drawPath(p, Palette.bolt)
        }
    }
}

/** Un soffio di vento: una linea lunga [w] che finisce in un ricciolo di raggio [r]. */
private fun DrawScope.gust(x: Float, y: Float, w: Float, r: Float, up: Boolean) {
    val d = if (up) -1 else 1
    val p = Path().apply {
        moveTo(x, y); lineTo(x + w, y)
        arcTo(androidx.compose.ui.geometry.Rect(Offset(x + w, y + d * r), r), if (up) 90f else -90f, if (up) -230f else 230f, false)
    }
    drawPath(p, Palette.cloud, style = androidx.compose.ui.graphics.drawscope.Stroke(size.minDimension * 0.055f, cap = StrokeCap.Round))
}

private fun DrawScope.sun(c: Offset, r: Float, rays: Boolean) {
    drawCircle(Palette.sun.copy(alpha = 0.25f), r * 1.5f, c)
    drawCircle(Palette.sun, r, c)
    if (rays) for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val r1 = r * 1.45f
        val r2 = r * 1.85f
        drawLine(
            Palette.sun, Offset(c.x + r1 * cos(a).toFloat(), c.y + r1 * sin(a).toFloat()),
            Offset(c.x + r2 * cos(a).toFloat(), c.y + r2 * sin(a).toFloat()), r * 0.22f, StrokeCap.Round,
        )
    }
}

private fun DrawScope.moon(c: Offset, r: Float) {
    val p = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(c, r))
    }
    val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.55f, c.y - r * 0.35f), r * 0.85f)) }
    val crescent = Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, p, cut)
    drawPath(crescent, Palette.moon)
}

/** Nuvola centrata in [c], larga [w]. */
private fun DrawScope.cloud(c: Offset, w: Float, color: Color) {
    val h = w * 0.36f
    val base = c.y + h * 0.5f
    drawRoundRect(color, Offset(c.x - w / 2, base - h * 0.62f), Size(w, h * 0.62f), androidx.compose.ui.geometry.CornerRadius(h * 0.31f))
    drawCircle(color, w * 0.22f, Offset(c.x - w * 0.14f, base - h * 0.62f))
    drawCircle(color, w * 0.28f, Offset(c.x + w * 0.12f, base - h * 0.78f))
}

private fun DrawScope.flake(c: Offset, r: Float) {
    for (i in 0 until 3) rotate(i * 60f, c) {
        drawLine(Palette.snow, Offset(c.x - r, c.y), Offset(c.x + r, c.y), r * 0.4f, StrokeCap.Round)
    }
}

/** Freccia del vento: punta verso dove soffia il vento (direzione di provenienza + 180°). */
@Composable
fun WindArrow(directionDeg: Double?, modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = Palette.text) {
    Canvas(modifier.size(size)) {
        if (directionDeg == null) return@Canvas
        rotate(directionDeg.toFloat() + 180f) {
            val s = this.size.minDimension
            val p = Path().apply {
                moveTo(s / 2, s * 0.08f); lineTo(s * 0.82f, s * 0.9f); lineTo(s / 2, s * 0.7f); lineTo(s * 0.18f, s * 0.9f); close()
            }
            drawPath(p, color)
        }
    }
}

/** Bussola per la scheda vento. */
@Composable
fun Compass(directionDeg: Double?, modifier: Modifier = Modifier, size: Dp = 84.dp) {
    // La direzione è scritta accanto: per il lettore di schermo la bussola non aggiunge niente.
    Box(modifier.size(size).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2
            drawCircle(Palette.faint, r, style = Stroke(r * 0.04f))
            for (i in 0 until 36) {
                val a = Math.toRadians(i * 10.0 - 90)
                val len = if (i % 9 == 0) r * 0.16f else r * 0.07f
                drawLine(
                    Palette.dim.copy(alpha = if (i % 9 == 0) 0.9f else 0.4f),
                    Offset(center.x + (r - len) * cos(a).toFloat(), center.y + (r - len) * sin(a).toFloat()),
                    Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()), r * 0.035f,
                )
            }
        }
        Text("N", color = Palette.dim, fontSize = 10.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        WindArrow(directionDeg, size = size * 0.42f)
    }
}

/** Una scelta tra poche, tutte in vista. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0x26000000), RoundedCornerShape(12.dp)).padding(3.dp).slider(options.indexOf(selected), options.size, Palette.info.copy(alpha = 0.3f))) {
        options.forEach { o ->
            val sel = o == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .selectable(selected = sel, role = Role.RadioButton) { onSelect(o) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), color = if (sel) Palette.text else Palette.dim, fontSize = 13.sp, maxLines = 1) }
        }
    }
}
