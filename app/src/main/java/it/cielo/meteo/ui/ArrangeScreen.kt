package it.cielo.meteo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import it.cielo.meteo.data.CardGrid
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import it.cielo.meteo.data.ProTab
import kotlinx.coroutines.flow.collectLatest

/** Quanto sono rimpicciolite le schede vere dentro le miniature. */
private const val MINI = 0.6f

/** Una scheda sollevata: dov'era il dito quando l'ha presa, dentro la scheda, e dov'è adesso nella griglia. */
private class Lifted(val card: HomeCard, val grab: Offset, at: Offset) { var finger by mutableStateOf(at) }

/**
 * La schermata principale mentre la si sistema: le stesse schede in miniatura, con i dati veri, su due colonne.
 * Si trascinano in ogni direzione, la ✕ le toglie, quelle tolte aspettano in fondo. [parts] disegna una scheda;
 * vuota se adesso non ha niente da mostrare. [focus]: quella da cui si è partiti, da avere subito sott'occhio.
 */
@Composable
fun ArrangeScreen(
    layout: HomeLayout, pro: Boolean, tab: ProTab, onTab: (ProTab) -> Unit, parts: (HomeCard) -> List<CardPart>,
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
            if (shown.isEmpty()) "Qui non c'è nessuna scheda: aggiungile da sotto." else "Tieni premuta una scheda e portala dove vuoi, anche di fianco a un'altra stretta. Con la ✕ la togli.",
            color = Palette.dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp).padding(top = if (pro) 12.dp else 0.dp, bottom = 10.dp),
        )
        Column(Modifier.weight(1f).onSizeChanged { window = it.height }.verticalScroll(scroll).padding(horizontal = 16.dp)) {
            key(tab) { Grid(shown, scroll, { window }, focus, parts, onOrder = { onChange(layout.arrange(it)) }, onRemove = { onChange(layout.toggle(it)) }) }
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
    cards: List<HomeCard>, scroll: ScrollState, window: () -> Int, focus: HomeCard?, parts: (HomeCard) -> List<CardPart>,
    onOrder: (List<HomeCard>) -> Unit, onRemove: (HomeCard) -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val half = { c: HomeCard -> c.half }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val gap = with(density) { 10.dp.roundToPx() }
        val grip = with(density) { 44.dp.toPx() }
        // Con caratteri più grandi cresce il titolo, non la miniatura.
        val tall = with(density) { 62.dp.roundToPx() + 22.sp.roundToPx() + 14.dp.roundToPx() }
        // L'ordine mentre si trascina: si salva solo quando si lascia la scheda.
        var live by remember { mutableStateOf(cards) }
        var from by remember { mutableStateOf(cards) }
        if (from != cards) { from = cards; live = cards }
        var lifted by remember { mutableStateOf<Lifted?>(null) }
        val (cells, total) = remember(live, width, gap, tall) { CardGrid.cells(live, half, width, gap) { tall } }
        val slots by rememberUpdatedState(cells)
        val save by rememberUpdatedState(onOrder)

        LaunchedEffect(Unit) { focus?.let { slots[it] }?.let { scroll.scrollTo((it.y - window() / 3).coerceAtLeast(0)) } }

        fun follow(l: Lifted, finger: Offset) {
            l.finger = finger
            val size = slots[l.card] ?: return
            val next = CardGrid.drop(live, l.card, finger.x - l.grab.x + size.w / 2f, finger.y - l.grab.y + size.h / 2f, half, width, gap) { tall }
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
            Modifier.fillMaxWidth().height(with(density) { total.toDp() }).pointerInput(width, tall) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val (card, cell) = slots.entries.firstOrNull { (_, c) -> down.position.x.toInt() in c.x until c.x + c.w && down.position.y.toInt() in c.y until c.y + c.h } ?: return@awaitEachGesture
                    val inside = down.position - Offset(cell.x.toFloat(), cell.y.toFloat())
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
                    fun move(by: Int): Boolean = (i + by in live.indices).also { if (it) save(live.toMutableList().apply { add(i + by, removeAt(i)) }) }
                    val content = remember(parts, c) { parts(c) }
                    Mini(
                        c, content, up, { onRemove(c) },
                        Modifier.zIndex(if (held != null) 2f else up).offset { IntOffset(at.value.x.toInt(), at.value.y.toInt()) }
                            .size(with(density) { cell.w.toDp() }, with(density) { cell.h.toDp() })
                            .graphicsLayer { scaleX = 1f + 0.04f * up; scaleY = 1f + 0.04f * up }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${c.label}, ${i + 1} di ${live.size}"
                                customActions = listOf(CustomAccessibilityAction("Sposta prima") { move(-1) }, CustomAccessibilityAction("Sposta dopo") { move(1) }, CustomAccessibilityAction("Togli") { onRemove(c); true })
                            },
                    )
                }
            }
        }
    }
}

/** Nome, puntini per prenderla, ✕ per toglierla e, sotto, l'inizio della scheda vera rimpicciolito. */
@Composable
private fun Mini(c: HomeCard, parts: List<CardPart>, up: Float, onRemove: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    // Sollevata copre quello che ha sotto; ferma lascia vedere il cielo.
    Column(modifier.clip(shape).background(Color(0xFF2A3D5C).copy(alpha = up)).background(Palette.card).border(if (up > 0.5f) 1.5.dp else 1.dp, if (up > 0.5f) Palette.info else Palette.cardBorder, shape)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DragIndicator, null, tint = Palette.dim, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            Text(c.label, color = Palette.text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).clickable(onClickLabel = "Togli ${c.label}", onClick = onRemove).size(36.dp).semantics { contentDescription = "Togli ${c.label}" },
                Alignment.Center,
            ) { Box(Modifier.size(22.dp).background(Color(0x33FFFFFF), RoundedCornerShape(50)), Alignment.Center) { Icon(Icons.Filled.Close, null, tint = Palette.text, modifier = Modifier.size(14.dp)) } }
        }
        if (parts.isEmpty()) Text(c.about, color = Palette.dim, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
        else Box(
            Modifier.fillMaxWidth().weight(1f).clipToBounds().clearAndSetSemantics { }
                // Il fondo sfuma: si capisce che la scheda continua.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) },
        ) {
            CompositionLocalProvider(LocalBare provides true) {
                Box(Modifier.layout { m, k ->
                    val p = m.measure(Constraints.fixedWidth((k.maxWidth / MINI).toInt()))
                    layout(k.maxWidth, minOf((p.height * MINI).toInt(), k.maxHeight)) { p.placeWithLayer(0, 0) { scaleX = MINI; scaleY = MINI; transformOrigin = TransformOrigin(0f, 0f) } }
                }) { parts.first().content() }
            }
            // Le miniature non si toccano: i loro pulsanti non devono scattare e il dito serve alla griglia.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { })
        }
    }
}
