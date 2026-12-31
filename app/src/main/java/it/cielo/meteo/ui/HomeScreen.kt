package it.cielo.meteo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Scenes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Dove si può andare dalla schermata principale. */
class HomeActions(
    val places: () -> Unit = {}, val settings: () -> Unit = {}, val sources: () -> Unit = {},
    /** Cerca di nuovo la posizione, chiedendo ciò che manca. */
    val locate: () -> Unit = {},
    val detail: (Metric, Int) -> Unit = { _, _ -> }, val radar: () -> Unit = {}, val moments: () -> Unit = {}, val ground: () -> Unit = {},
)

/** La schermata principale: una pagina per località, da scorrere col dito. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: WeatherViewModel, go: HomeActions, banner: @Composable () -> Unit = {}) {
    // Le pagine cambiano solo insieme alla posizione dello scorrimento: così un preferito aggiunto o tolto non fa finire su un'altra località.
    var list by remember { mutableStateOf(vm.pages) }
    fun indexOf(p: Place?) = list.indexOfFirst { it.key == p?.key }.coerceAtLeast(0)
    val pager = remember { PagerState(indexOf(vm.selected)) { list.size } }
    var syncing by remember { mutableStateOf(false) }
    LaunchedEffect(vm.pages.map { it.key to it.name }, vm.selected?.key) {
        syncing = true
        try {
            val changed = list.map { it.key } != vm.pages.map { it.key }
            list = vm.pages
            val i = indexOf(vm.selected)
            if (list.isNotEmpty() && (changed || pager.currentPage != i)) {
                pager.requestScrollToPage(i)
                withTimeoutOrNull(2_000) { snapshotFlow { !pager.isScrollInProgress && pager.settledPage == i }.first { it } }
            }
        } finally { syncing = false }
        vm.prepare(listOfNotNull(list.getOrNull(pager.currentPage + 1), list.getOrNull(pager.currentPage - 1)))
    }
    LaunchedEffect(pager) {
        snapshotFlow { if (syncing || pager.isScrollInProgress) -1 else pager.settledPage }.collect { i ->
            val p = list.getOrNull(i) ?: return@collect
            if (p.key != vm.selected?.key) vm.swipeTo(p)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Il nome segue il dito, senza aspettare che la pagina si fermi.
        Header(vm, list.getOrNull(pager.currentPage) ?: vm.selected, list, pager.currentPage, go)
        banner()
        vm.error?.let {
            // Se i dati salvati ci sono, l'avviso resta corto: toccandolo si legge tutto.
            var whole by rememberSaveable(it) { mutableStateOf(false) }
            val short = vm.forecast != null && !whole
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).animateContentSize().clip(RoundedCornerShape(12.dp)).background(Palette.danger.copy(alpha = 0.35f))
                    .clickable(onClickLabel = if (short) "Leggi tutto" else "Riduci") { whole = !whole }.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(it, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, maxLines = if (short) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                TextButton(onClick = { vm.refresh() }, enabled = !vm.loading) { Text("Riprova") }
            }
        }
        Box(Modifier.weight(1f)) {
            if (list.isEmpty()) Waiting(vm, true)
            else HorizontalPager(pager, Modifier.fillMaxSize(), key = { list[it].key }) { i ->
                val p = list.getOrNull(i) ?: return@HorizontalPager
                val here = p.key == vm.selected?.key
                val d = vm.page(p)
                // I dati, quando arrivano, prendono il posto dell'attesa sfumando.
                AnimatedContent(d, transitionSpec = { Motion.swap() }, contentKey = { it == null }, label = "dati") { x ->
                    if (x == null) Waiting(vm, here)
                    else PullToRefreshBox(isRefreshing = vm.pulling && here, onRefresh = vm::pull, modifier = Modifier.fillMaxSize()) { Page(vm, x, go) }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

private fun extraOf(vm: WeatherViewModel, d: PageData, pro: Boolean, onGround: () -> Unit) = HomeExtra(
    d.civil, d.civilFailed, d.radar, d.yesterday, vm.activities, vm.limits, vm.allergies, vm::toggleAllergy, d.ground, vm.shore, onGround,
    vm.layout(pro).shown, vm::arrange, vm.layout(pro)::size,
)

@Composable
private fun Page(vm: WeatherViewModel, d: PageData, go: HomeActions) {
    val pad = PaddingValues(top = if (vm.proMode) 12.dp else 8.dp, bottom = 24.dp)
    val f = d.forecast
    AnimatedContent(vm.proMode, transitionSpec = { Motion.swap() }, label = "modalità") { pro -> CompositionLocalProvider(LocalScenes provides remember(pro) { Scenes(simple = !pro) }) {
        val extra = extraOf(vm, d, pro, go.ground)
        if (pro) ProScreen(f, d.air, d.ensemble, d.climate, d.skill, pad, go.detail, go.radar, go.moments, extra, vm.pro)
        else SimpleScreen(f, d.air, d.climate, pad, go.detail, go.radar, go.moments, extra)
    } }
}

/** Le schede di questa schermata, da spostare e ridimensionare: con i dati della località aperta, se ci sono già. */
@Composable
fun Arranging(vm: WeatherViewModel) {
    val pro = vm.proMode
    val d = vm.selected?.let { vm.page(it) }
    val draw = d?.let {
        val extra = extraOf(vm, it, pro) {}
        if (pro) proCards(it.forecast, it.air, it.ensemble, it.climate, it.skill, vm.pro, { _, _ -> }, {}, {}, extra)
        else simpleCards(it.forecast, it.air, it.climate, { _, _ -> }, {}, {}, extra)
    }
    Centered {
        ArrangeScreen(
            vm.layout(pro), pro, vm.pro.tab, { vm.pro.tab = it }, { c, s -> draw?.let { partsOf { it(c, s) } }.orEmpty() },
            onChange = { vm.changeLayout(pro, it) }, onDone = vm::arranged, focus = vm.arrangeFrom,
        )
    }
}

/** Una località di cui non c'è ancora niente. */
@Composable
private fun Waiting(vm: WeatherViewModel, here: Boolean) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (!here || vm.error == null) {
            CircularProgressIndicator(color = Palette.text)
            Spacer(Modifier.height(12.dp))
            Text(if (vm.locating && vm.selected == null) "Cerco la tua posizione…" else "Carico le previsioni…", color = Palette.dim)
        }
    }
}

@Composable
private fun Header(vm: WeatherViewModel, place: Place?, list: List<Place>, index: Int, go: HomeActions) {
    val wide = isWide()
    val sources = @Composable { if (vm.forecast != null) SourceChip(vm.forecast?.sourceLabel ?: "", vm.ensembleLoading, go.sources) }
    Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp).padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Cambia località", onClick = go.places)
                    // Con il lettore di schermo tirare giù è scomodo: "Aggiorna" è anche tra le azioni.
                    .semantics { customActions = listOf(CustomAccessibilityAction("Aggiorna") { vm.pull(); true }) }.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        place?.name ?: if (vm.locating) "Cerco la posizione…" else "Scegli una città",
                        color = Palette.text, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    (if (place?.isGps == true) listOf("Dove ti trovi", place.subtitle).filter { it.isNotBlank() }.joinToString(" · ") else place?.subtitle)?.takeIf { it.isNotBlank() }?.let { Text(it, color = Palette.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Icon(Icons.Filled.ExpandMore, null, tint = Palette.dim)
                if (vm.loading && !vm.pulling) {
                    Spacer(Modifier.width(6.dp))
                    CircularProgressIndicator(Modifier.size(14.dp).semantics { contentDescription = "Aggiornamento in corso" }, color = Palette.dim, strokeWidth = 1.5.dp)
                }
            }
            // Dove c'è larghezza sta tutto su una riga: in orizzontale l'altezza è poca.
            if (wide) {
                PageDots(list, index)
                Spacer(Modifier.width(12.dp))
                sources()
                Spacer(Modifier.width(12.dp))
                if (vm.forecast != null) ProChip(vm.proMode, vm::setPro)
            }
            if (place?.isGps == true) IconButton(onClick = go.locate, enabled = !vm.locating) {
                if (vm.locating) CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "Cerco la posizione" }, color = Palette.text, strokeWidth = 2.dp)
                else Icon(Icons.Filled.MyLocation, "Aggiorna la posizione", tint = if (vm.gpsProblem != null) Palette.warn else Palette.text)
            }
            else place?.let { p ->
                val fav = vm.isFavorite(p)
                IconButton(onClick = { vm.toggleFavorite(p) }) {
                    Icon(
                        if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, if (fav) "Togli dai preferiti" else "Aggiungi ai preferiti",
                        tint = if (fav) Palette.sun else Palette.text,
                    )
                }
            }
            IconButton(onClick = go.settings) { Icon(Icons.Filled.Settings, "Impostazioni", tint = Palette.text) }
        }
        if (!wide) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f, fill = false)) { sources() }
                    if (vm.forecast != null) ProChip(vm.proMode, vm::setPro)
                }
                PageDots(list, index)
            }
        }
        if (place?.isGps == true && !vm.locating) vm.gpsProblem?.let {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (vm.gpsOff) "Accendi la posizione" else "Riprova", onClick = go.locate).padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.LocationOff, null, tint = Palette.warn, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(it, color = Palette.text, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(if (vm.gpsOff) "Accendi" else "Riprova", color = Palette.info, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Dove si è tra le località. Se sono tante bastano i numeri. */
@Composable
private fun PageDots(list: List<Place>, index: Int) {
    if (list.size < 2) return
    val words = "Località ${index + 1} di ${list.size}"
    if (list.size > 12) Text("${index + 1} di ${list.size}", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.clearAndSetSemantics { contentDescription = words })
    else Row(Modifier.clearAndSetSemantics { contentDescription = words }, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        list.forEachIndexed { i, p ->
            val c = if (i == index) Palette.text else Palette.text.copy(alpha = 0.35f)
            if (p.isGps) Icon(Icons.Filled.MyLocation, null, tint = c, modifier = Modifier.size(11.dp))
            else Box(Modifier.size(7.dp).background(c, RoundedCornerShape(50)))
        }
    }
}

/** Accende e spegne la Pro. Spento si nota appena: a chi va bene la Semplice non serve altro. */
@Composable
private fun ProChip(on: Boolean, onChange: (Boolean) -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val lit by animateFloatAsState(if (on) 1f else 0f, tween(220), label = "pro")
    Text(
        "Pro", color = lerp(Palette.dim, Palette.text, lit), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.pressed(touch, 0.92f).clip(RoundedCornerShape(50)).background(Palette.info.copy(alpha = 0.34f * lit))
            .border(1.dp, lerp(Color(0x40FFFFFF), Palette.info, lit), RoundedCornerShape(50))
            .toggleable(on, touch, LocalIndication.current, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = "Modalità Pro" }.padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun SourceChip(label: String, loading: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Row(
        Modifier.pressed(touch, 0.95f).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable(touch, LocalIndication.current, onClickLabel = "Cambia fonte", onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Hub, null, tint = Palette.dim, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (label.isBlank()) "Fonti" else label, color = Palette.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (loading) {
            Spacer(Modifier.width(6.dp))
            CircularProgressIndicator(Modifier.size(10.dp), color = Palette.dim, strokeWidth = 1.5.dp)
        }
        Icon(Icons.Filled.ExpandMore, null, tint = Palette.dim, modifier = Modifier.size(16.dp))
    }
}
