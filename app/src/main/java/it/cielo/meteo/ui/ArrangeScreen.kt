package it.cielo.meteo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import it.cielo.meteo.data.CardGrid
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import it.cielo.meteo.data.ProTab
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.abs

/** Quanto sono rimpicciolite le schede vere dentro le miniature. */
private const val MINI = 0.6f
private const val SMALL = 0.8f

/** Una scheda sollevata: dov'era il dito quando l'ha presa, dentro la scheda, e dov'è adesso nella griglia. */
private class Lifted(val card: HomeCard, val grab: Offset, at: Offset) { var finger by mutableStateOf(at) }

/**
 * La schermata principale mentre la si sistema: le stesse schede in miniatura, con i dati veri, su due colonne.
 * Si trascinano in ogni direzione, tirandone l'angolo cambiano grandezza, la ✕ le toglie, quelle tolte aspettano in fondo. [parts] disegna una scheda;
 * vuota se adesso non ha niente da mostrare. [focus]: quella da cui si è partiti, da avere subito sott'occhio.
 */
@Composable
fun ArrangeScreen(
    layout: HomeLayout, pro: Boolean, tab: ProTab, onTab: (ProTab) -> Unit, parts: (HomeCard, CardSize) -> List<CardPart>,
    onChange: (HomeLayout) -> Unit, onDone: () -> Unit, focus: HomeCard? = null,
) {
    fun mine(c: HomeCard) = !pro || c.tab == tab
    val shown = layout.shown.filter(::mine)
    val hidden = layout.order.filter { it in layout.hidden && mine(it) }
    val scroll = key(tab) { rememberScrollState() }
    var window by remember { mutableIntStateOf(1) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Sistema le schede", null) { Button(onClick = onDone, modifier = Modifier.padding(end = 12.dp)) { Text("Fine") } }
        if (pro) ProTabs(tab, onTab)
        Text(
            if (shown.isEmpty()) "Qui non c'è nessuna scheda: aggiungile da sotto." else "Tieni premuta una scheda per spostarla. Tira l'angolo azzurro, o toccalo, per farla più piccola o più grande.",
            color = Palette.dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp).padding(top = if (pro) 12.dp else 0.dp, bottom = 10.dp),
        )
        Column(Modifier.weight(1f).onSizeChanged { window = it.height }.verticalScroll(scroll).padding(horizontal = 16.dp)) {
            key(tab) { Grid(shown, layout::size, scroll, { window }, focus, parts, onOrder = { onChange(layout.arrange(it)) }, onSize = { c, s -> onChange(layout.resize(c, s)) }, onRemove = { onChange(layout.toggle(it)) }) }
            if (hidden.isNotEmpty()) {
                Text("Da aggiungere", color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp).asHeading())
                hidden.chunked(2).forEach { row ->
                    Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { c -> Spare(c, Modifier.weight(1f)) { onChange(layout.showLast(c, shown)) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            TextButton(onClick = { onChange(HomeLayout.default(pro)) }, enabled = layout != HomeLayout.default(pro), modifier = Modifier.padding(top = 12.dp)) { Text("Torna alle schede di partenza") }
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
}

/** Una scheda tolta, pronta a tornare. */
@Composable
private fun Spare(c: HomeCard, modifier: Modifier, onAdd: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.clip(shape).border(1.dp, Palette.cardBorder, shape).clickable(onClickLabel = "Aggiungi", onClick = onAdd).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.label, color = Palette.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(c.about, color = Palette.dim, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.Add, null, tint = Palette.info, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Grid(
    cards: List<HomeCard>, size: (HomeCard) -> CardSize, scroll: ScrollState, window: () -> Int, focus: HomeCard?, parts: (HomeCard, CardSize) -> List<CardPart>,
    onOrder: (List<HomeCard>) -> Unit, onSize: (HomeCard, CardSize) -> Unit, onRemove: (HomeCard) -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val gap = with(density) { 10.dp.roundToPx() }
        val grip = with(density) { 44.dp.toPx() }
        // Con caratteri più grandi cresce il titolo, non la miniatura.
        val low = with(density) { 62.dp.roundToPx() + 22.sp.roundToPx() + 14.dp.roundToPx() }
        val high = low + with(density) { 62.dp.roundToPx() }
        val tall = { s: CardSize -> if (s == CardSize.LARGE) high else low }
        // L'ordine mentre si trascina: si salva solo quando si lascia la scheda.
        var live by remember { mutableStateOf(cards) }
        var from by remember { mutableStateOf(cards) }
        if (from != cards) { from = cards; live = cards }
        var lifted by remember { mutableStateOf<Lifted?>(null) }
        // La scheda a cui si sta tirando l'angolo, con la grandezza che prenderebbe lasciandola adesso.
        var pulled by remember { mutableStateOf<Pair<HomeCard, CardSize>?>(null) }
        // Appena cambiata, dice per un attimo come si chiama la sua grandezza.
        var named by remember { mutableStateOf<HomeCard?>(null) }
        LaunchedEffect(named) { if (named != null) { delay(900); named = null } }
        val saved by rememberUpdatedState(size)
        val sizeOf = { c: HomeCard -> pulled?.takeIf { it.first == c }?.second ?: saved(c) }
        val half = { c: HomeCard -> sizeOf(c) == CardSize.SMALL }
        val height = { c: HomeCard -> tall(sizeOf(c)) }
        val (cells, total) = remember(live, live.map(sizeOf), width, gap, low) { CardGrid.cells(live, half, width, gap, height) }
        val slots by rememberUpdatedState(cells)
        val save by rememberUpdatedState(onOrder)
        val grow by rememberUpdatedState(onSize)

        // Le schede vere pesano: entrano una per fotogramma, da quelle in vista, e quelle lontane solo scorrendo fin lì.
        val ready = remember { mutableStateMapOf<HomeCard, Unit>() }
        fun next(): HomeCard? {
            val top = scroll.value
            val tallness = window()
            return slots.entries.filter { (c, at) -> c !in ready && at.y < top + tallness * 1.3f && at.y + at.h > top - tallness * 0.3f }
                .minByOrNull { (_, at) -> abs(at.y + at.h / 2 - top - tallness / 2) }?.key
        }
        LaunchedEffect(Unit) {
            focus?.let { slots[it] }?.let { scroll.scrollTo((it.y - window() / 3).coerceAtLeast(0)) }
            while (true) {
                val c = snapshotFlow { next() }.filterNotNull().first()
                withFrameNanos { }
                ready[c] = Unit
            }
        }

        fun follow(l: Lifted, finger: Offset) {
            l.finger = finger
            val cell = slots[l.card] ?: return
            val next = CardGrid.drop(live, l.card, finger.x - l.grab.x + cell.w / 2f, finger.y - l.grab.y + cell.h / 2f, half, width, gap, height)
            if (next != live) { live = next; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        }

        // Vicino ai bordi l'elenco scorre da solo, tanto più in fretta quanto più ci si avvicina.
        lifted?.let { l ->
            LaunchedEffect(l) {
                val edge = with(density) { 76.dp.toPx() }
                val first = l.finger.y - scroll.value
                // Chi prende una scheda già vicina al bordo non vuole per forza scorrere: conta dove porta il dito.
                fun push(): Float {
                    val y = l.finger.y - scroll.value
                    return when { y < minOf(edge, first - 12) -> (y - edge) / edge; y > maxOf(window() - edge, first + 12) -> (y - window() + edge) / edge; else -> 0f }.coerceIn(-1f, 1f)
                }
                snapshotFlow { push() != 0f }.collectLatest { near ->
                    while (near) {
                        withFrameNanos { }
                        val moved = scroll.scrollBy(push() * edge * 0.16f)
                        if (moved == 0f) break // si è in cima o in fondo
                        follow(l, l.finger + Offset(0f, moved))
                    }
                }
            }
        }

        Box(
            Modifier.fillMaxWidth().height(with(density) { total.toDp() }).pointerInput(width, low) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val (card, cell) = slots.entries.firstOrNull { (_, c) -> down.position.x.toInt() in c.x until c.x + c.w && down.position.y.toInt() in c.y until c.y + c.h } ?: return@awaitEachGesture
                    val inside = down.position - Offset(cell.x.toFloat(), cell.y.toFloat())
                    // L'angolo sta verso il centro della schermata: a destra in basso, o a sinistra per chi è già a destra.
                    val mirrored = cell.x > 0
                    if (card.resizable && inside.y > cell.h - grip && (if (mirrored) inside.x < grip else inside.x > cell.w - grip)) {
                        down.consume()
                        val before = sizeOf(card)
                        var moved = false
                        fun set(s: CardSize) { if (s != sizeOf(card)) { pulled = card to s; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                        var kept = false
                        try {
                            kept = drag(down.id) {
                                it.consume()
                                val d = it.position - down.position
                                if (d.getDistance() > viewConfiguration.touchSlop) moved = true
                                if (moved) set(CardGrid.nearest(card.sizes, cell.w + if (mirrored) -d.x else d.x, cell.h + d.y, width, gap, tall))
                            }
                            // Solo toccato: passa alla grandezza dopo.
                            if (kept && !moved) set(card.sizes[(card.sizes.indexOf(before) + 1) % card.sizes.size])
                        } finally {
                            val s = sizeOf(card)
                            if (kept && s != before) { grow(card, s); named = card }
                            pulled = null
                        }
                        return@awaitEachGesture
                    }
                    // Dai puntini si parte subito; dal resto tenendo premuto, così si può anche scorrere.
                    val start = if (inside.x < grip && inside.y < grip) down.also { it.consume() } else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val l = Lifted(card, inside, start.position)
                    lifted = l
                    try {
                        drag(start.id) { it.consume(); follow(l, it.position) }
                    } finally {
                        lifted = null
                        save(live)
                    }
                }
            },
        ) {
            live.forEachIndexed { i, c ->
                key(c) {
                    val cell = cells.getValue(c)
                    val held = lifted?.takeIf { it.card == c }
                    val to = Offset(cell.x.toFloat(), cell.y.toFloat())
                    val at = remember { Animatable(to, Offset.VectorConverter) }
                    LaunchedEffect(to, held) {
                        if (held != null) snapshotFlow { held.finger - held.grab }.collect { at.snapTo(it) }
                        else at.animateTo(to, spring(stiffness = Spring.StiffnessMediumLow))
                    }
                    val up by animateFloatAsState(if (held != null) 1f else 0f, label = "sollevata")
                    val now = sizeOf(c)
                    val area = Size(cell.w.toFloat(), cell.h.toFloat())
                    val dim = remember { Animatable(area, Size.VectorConverter) }
                    LaunchedEffect(area) { dim.animateTo(area, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) }
                    fun move(by: Int): Boolean = (i + by in live.indices).also { if (it) save(live.toMutableList().apply { add(i + by, removeAt(i)) }) }
                    val content = remember(parts) { { s: CardSize -> parts(c, s) } }
                    Mini(
                        c, now, content, c in ready, up, cell.x > 0, pulled?.first == c || named == c, { onRemove(c) },
                        Modifier.zIndex(if (held != null) 2f else if (pulled?.first == c) 1f else up).offset { IntOffset(at.value.x.toInt(), at.value.y.toInt()) }
                            .layout { m, _ ->
                                val p = m.measure(Constraints.fixed(dim.value.width.toInt().coerceAtLeast(0), dim.value.height.toInt().coerceAtLeast(0)))
                                layout(p.width, p.height) { p.place(0, 0) }
                            }
                            .graphicsLayer { scaleX = 1f + 0.04f * up; scaleY = 1f + 0.04f * up }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${c.label}, ${i + 1} di ${live.size}"
                                if (c.resizable) stateDescription = now.label
                                customActions = c.sizes.filter { it != now }.map { s -> CustomAccessibilityAction("Falla ${s.label.lowercase()}") { grow(c, s); true } } + listOf(CustomAccessibilityAction("Sposta prima") { move(-1) }, CustomAccessibilityAction("Sposta dopo") { move(1) }, CustomAccessibilityAction("Togli") { onRemove(c); true })
                            },
                    )
                }
            }
        }
    }
}

/** Nome, puntini per prenderla, ✕ per toglierla, l'angolo per ridimensionarla e, sotto, l'inizio della scheda vera rimpicciolito. */
@Composable
private fun Mini(c: HomeCard, size: CardSize, parts: (CardSize) -> List<CardPart>, ready: Boolean, up: Float, mirrored: Boolean, naming: Boolean, onRemove: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(modifier) {
        // Cambiando grandezza cambia anche quello che c'è dentro: sfuma.
        Face(c, size, parts, ready, up, onRemove)
        if (c.resizable) Corner(mirrored, Modifier.align(if (mirrored) Alignment.BottomStart else Alignment.BottomEnd))
        AnimatedVisibility(naming, Modifier.align(Alignment.Center), enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
            Text(size.label, color = Color(0xFF0B1220), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.background(Palette.info, shape).padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}

/** L'angolo da tirare. Il dito lo legge la griglia: qui si disegna soltanto. */
@Composable
private fun Corner(mirrored: Boolean, modifier: Modifier) {
    Canvas(modifier.size(30.dp)) {
        val pad = 5.dp.toPx()
        val r = 14.dp.toPx()
        val w = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
        val left = if (mirrored) pad else size.width - pad - 2 * r
        drawArc(Palette.info, if (mirrored) 90f else 0f, 90f, false, Offset(left, size.height - pad - 2 * r), Size(2 * r, 2 * r), style = w)
    }
}

@Composable
private fun Face(c: HomeCard, size: CardSize, all: (CardSize) -> List<CardPart>, ready: Boolean, up: Float, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    // Sollevata copre quello che ha sotto; ferma lascia vedere il cielo.
    Column(Modifier.fillMaxSize().clip(shape).background(Color(0xFF2A3D5C).copy(alpha = up)).background(Palette.card).border(if (up > 0.5f) 1.5.dp else 1.dp, if (up > 0.5f) Palette.info else Palette.cardBorder, shape)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DragIndicator, null, tint = Palette.dim, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            Text(c.label, color = Palette.text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).clickable(onClickLabel = "Togli ${c.label}", onClick = onRemove).size(36.dp).semantics { contentDescription = "Togli ${c.label}" },
                Alignment.Center,
            ) { Box(Modifier.size(22.dp).background(Color(0x33FFFFFF), RoundedCornerShape(50)), Alignment.Center) { Icon(Icons.Filled.Close, null, tint = Palette.text, modifier = Modifier.size(14.dp)) } }
        }
        Crossfade(size.takeIf { ready }, Modifier.fillMaxWidth().weight(1f), label = "grandezza") { now ->
            if (now == null) return@Crossfade
            val parts = remember(all, now) { all(now) }
            if (parts.isEmpty()) Text(c.about, color = Palette.dim, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
            else Box(
                Modifier.fillMaxSize().clipToBounds().clearAndSetSemantics { }
                    // Il fondo sfuma: si capisce che la scheda continua.
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) },
            ) {
                CompositionLocalProvider(LocalBare provides true) {
                    Box(Modifier.layout { m, k ->
                        val z = if (now == CardSize.SMALL) SMALL else MINI
                        val p = m.measure(Constraints.fixedWidth((k.maxWidth / z).toInt()))
                        layout(k.maxWidth, minOf((p.height * z).toInt(), k.maxHeight)) { p.placeWithLayer(0, 0) { scaleX = z; scaleY = z; transformOrigin = TransformOrigin(0f, 0f) } }
                    }) { parts.first().content() }
                }
                // Le miniature non si toccano: i loro pulsanti non devono scattare e il dito serve alla griglia.
                Box(Modifier.fillMaxSize().pointerInput(Unit) { })
            }
        }
    }
}
