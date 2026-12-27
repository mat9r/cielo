package it.cielo.meteo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import it.cielo.meteo.background.Notifications
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Sources
import it.cielo.meteo.data.TempUnit
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.WindUnit
import kotlin.math.abs

/** Le pagine delle impostazioni. */
enum class SettingsPage(val title: String) { MAIN("Impostazioni"), ALERTS("Avvisi"), WIDGETS("Widget"), CARDS("Schede della schermata") }

/** Impostazioni a schermo intero: un argomento per scheda, il resto in pagine a parte. */
@Composable
fun SettingsScreen(vm: WeatherViewModel, start: SettingsPage = SettingsPage.MAIN, onSources: () -> Unit, onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(start) }
    // Chi arriva direttamente a una pagina torna da dove era partito.
    val back = { if (page == start) onBack() else page = SettingsPage.MAIN }
    BackHandler(enabled = page != start) { page = SettingsPage.MAIN }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(page.title, back)
        // Ogni pagina ha il suo scorrimento.
        key(page) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (page) {
                    SettingsPage.MAIN -> Main(vm, onSources) { page = it }
                    SettingsPage.ALERTS -> AlertsPage(vm)
                    SettingsPage.WIDGETS -> WidgetsPage(vm)
                    SettingsPage.CARDS -> CardsPage(vm)
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Main(vm: WeatherViewModel, onSources: () -> Unit, open: (SettingsPage) -> Unit) {
    GlassCard {
        SectionTitle("Avvisi e widget", Icons.Filled.Notifications)
        Entry("Avvisi", vm.preset.label + if (vm.rules.morning) " · riepilogo alle %d:%02d".format(vm.rules.morningMinutes / 60, vm.rules.morningMinutes % 60) else "") { open(SettingsPage.ALERTS) }
        Entry("Widget", "Aggiungerli e cambiarne l'aspetto") { open(SettingsPage.WIDGETS) }
    }
    GlassCard {
        SectionTitle("Schermata", Icons.Filled.Tune)
        Entry("Schede", "Quali vedere e in che ordine") { open(SettingsPage.CARDS) }
        Text("Temperatura", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        Choice(TempUnit.values().toList(), vm.units.temp, { it.label }) { vm.changeUnits(vm.units.copy(temp = it)) }
        Text("Vento", color = Palette.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Choice(WindUnit.values().toList(), vm.units.wind, { it.label }) { vm.changeUnits(vm.units.copy(wind = it)) }
    }
    GlassCard {
        SectionTitle("Posizione", Icons.Filled.MyLocation)
        Toggle("Usa la posizione", "Mostra il meteo dove ti trovi", vm.useGps, vm::setGpsEnabled)
        if (vm.useGps) { Spacer(Modifier.height(12.dp)); FollowGps(vm) }
    }
    GlassCard {
        SectionTitle("Previsioni", Icons.Filled.Hub)
        Entry("Fonte", vm.forecast?.sourceLabel ?: "Media di tutte le fonti", onSources)
    }
    GlassCard {
        SectionTitle("Aggiornamenti", Icons.Filled.SystemUpdate)
        UpdateSection(vm)
    }
    Text(
        "Dati meteo, mare e neve: Open-Meteo.com (CC BY 4.0) con 13 modelli (ECMWF, DWD, ItaliaMeteo, MeteoSwiss, Météo-France, UK Met Office, KNMI, DMI, NOAA, GEM, JMA, CMA) e MET Norway (CC BY 4.0). Clima: ERA5/Copernicus. Misure degli aeroporti: Iowa Environmental Mesonet. Qualità dell'aria: CAMS Europa. Radar: Dipartimento della Protezione Civile, Radar-DPC (CC BY-SA 4.0). Allerte: Bollettino di criticità del Dipartimento della Protezione Civile (CC BY 4.0). Mappe previste: archivio aperto di Open-Meteo su AWS (CC BY 4.0) con ICON-2I di ItaliaMeteo e ARPAE e i dati del mare di Copernicus Marine. Mappa: Natural Earth.",
        color = Palette.dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun Entry(title: String, about: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text)
            Text(about, color = Palette.dim, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
    }
}

/** Quali schede mostrare e in che ordine: si trascinano dalla maniglia. */
@Composable
internal fun CardsPage(vm: WeatherViewModel) {
    var pro by rememberSaveable { mutableStateOf(vm.proMode) }
    Choice(listOf(false, true), pro, { if (it) "Pro" else "Semplice" }) { pro = it }
    Text(
        "Spegni quelle che non ti servono e trascinale dalla maniglia per cambiare l'ordine. " + (if (pro) "Le allerte ufficiali restano" else "La temperatura e le allerte ufficiali restano") + " sempre in alto.",
        color = Palette.dim, fontSize = 13.sp,
    )
    val layout by rememberUpdatedState(vm.layout(pro))
    var held by remember { mutableStateOf<HomeCard?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    Column(Modifier.clip(RoundedCornerShape(22.dp)).background(Palette.card)) {
        layout.order.forEachIndexed { i, c ->
            key(c) {
                val on = c !in layout.hidden
                fun move(by: Int): Boolean = (i + by in layout.order.indices).also { if (it) vm.changeLayout(pro, layout.move(c, by)) }
                Row(
                    Modifier.fillMaxWidth().zIndex(if (held == c) 1f else 0f).graphicsLayer { translationY = if (held == c) shift else 0f }
                        .background(if (held == c) Color(0xFF2A3A55) else Color.Transparent).onSizeChanged { rowHeight = it.height },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.width(52.dp).heightIn(min = 64.dp).clearAndSetSemantics {}.pointerInput(c, pro) {
                            detectVerticalDragGestures(onDragStart = { held = c; shift = 0f }, onDragEnd = { held = null; shift = 0f }, onDragCancel = { held = null; shift = 0f }) { change, dy ->
                                change.consume()
                                shift += dy
                                // Superata metà della riga vicina, si scambiano.
                                while (kotlin.math.abs(shift) > rowHeight / 2f) {
                                    val by = if (shift > 0) 1 else -1
                                    if (layout.order.indexOf(c) + by !in layout.order.indices) { shift = 0f; break }
                                    vm.changeLayout(pro, vm.layout(pro).move(c, by))
                                    shift -= by * rowHeight
                                }
                            }
                        },
                        Alignment.Center,
                    ) { Icon(Icons.Filled.DragHandle, null, tint = Palette.dim) }
                    Row(
                        Modifier.weight(1f).toggleable(on, role = Role.Switch) { vm.changeLayout(pro, layout.toggle(c)) }
                            .semantics { customActions = listOf(CustomAccessibilityAction("Sposta su") { move(-1) }, CustomAccessibilityAction("Sposta giù") { move(1) }) }
                            .heightIn(min = 64.dp).padding(top = 8.dp, bottom = 8.dp, end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(c.label, color = if (on) Palette.text else Palette.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.about, color = Palette.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(checked = on, onCheckedChange = null)
                    }
                }
            }
        }
    }
    TextButton(onClick = { vm.changeLayout(pro, HomeLayout.default(pro)) }, enabled = layout != HomeLayout.default(pro)) { Text("Torna alle schede di partenza") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesSheet(vm: WeatherViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF162133)) {
        val ens = vm.ensemble
        val glances by produceState(emptyMap<String, WeatherViewModel.Glance>(), ens, vm.forecast) { value = vm.glances() }
        val wet = glances.count { (id, g) -> g.wet && Sources.byId(id) != null }
        LazyColumn(Modifier.padding(horizontal = 16.dp).height(520.dp)) {
            item {
                Text("Fonte delle previsioni", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text(
                    "La media sbaglia meno delle singole fonti. Se però fuori vedi altro, scegli quella che ci prende: accanto a ognuna c'è il tempo di adesso.",
                    color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp),
                )
                val radar = vm.forecast?.seenAt != null
                if (ens != null && glances.isNotEmpty() && (radar || wet > 0)) Text(
                    (if (radar) "Il radar vede piovere qui adesso. " else "") + "In quest'ora ${if (wet == 0) "nessuna fonte" else if (wet == 1) "una fonte" else "$wet fonti"} su ${ens.members.size} ${if (wet > 1) "prevedono" else "prevede"} pioggia o neve.",
                    color = Palette.text, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            item {
                SourceOption("Media di tutte le fonti (consigliata)", ens?.let { "${it.members.size} fonti" + (vm.skill?.let { s -> ", pesate con le misure di: ${s.where()}" } ?: " disponibili") } ?: "Caricamento fonti…",
                    vm.source == Blend.CONSENSUS, glance = glances[Blend.CONSENSUS]) { vm.changeSource(Blend.CONSENSUS); onDismiss() }
                SourceOption("Open-Meteo · miglior modello", "Sceglie da solo il modello migliore per la zona",
                    vm.source == Blend.BEST, glance = glances[Blend.BEST]) { vm.changeSource(Blend.BEST); onDismiss() }
                HorizontalDivider(color = Palette.faint.copy(alpha = 0.2f), modifier = Modifier.padding(vertical = 6.dp))
                Text("Una sola fonte", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
            items(Sources.ALL) { src ->
                val m = ens?.member(src.id)
                // ore future coperte dalla fonte (la griglia comprende anche le 24 ore passate)
                val now = vm.forecast?.currentTime
                val ahead = m?.data?.get("temperature_2m")?.let { v -> ens.time.indices.count { v[it] != null && (now == null || ens.time[it].isAfter(now)) } }
                SourceOption(
                    src.label, src.origin + (ahead?.let { a -> " · " + if (a >= 216) "10 giorni" else if (a >= 48) "${a / 24} giorni" else "$a ore" } ?: if (ens != null) " · non disponibile qui" else "") +
                        (vm.skill?.score(src.id)?.let { " · errore %.1f°".format(vm.units.deltaT(it.tempError)) } ?: ""),
                    vm.source == src.id, color = Color(src.color), enabled = m != null, glance = glances[src.id],
                ) { vm.changeSource(src.id); onDismiss() }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SourceOption(title: String, subtitle: String, selected: Boolean, color: Color? = null, enabled: Boolean = true, glance: WeatherViewModel.Glance? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x1F8EC5FF) else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(end = 10.dp))
        if (color != null) {
            Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Palette.text else Palette.dim, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Palette.dim, fontSize = 12.sp)
            if (glance != null) Text(
                if (glance.wet) "Pioggia o neve in quest'ora" else glance.rain?.let { "Pioggia o neve dalle ${it.hour}" } ?: "Asciutto per 12 ore",
                color = if (glance.rain != null) Color(0xFF8EC5FF) else Palette.dim, fontSize = 12.sp,
            )
        }
        if (glance != null) {
            Spacer(Modifier.width(8.dp))
            WeatherIcon(WeatherCodes.sky(glance.code), glance.isDay, size = 26.dp, description = "adesso " + WeatherCodes.describe(glance.code).lowercase())
            Text(LocalUnits.current.t(glance.temp), color = Palette.text, fontSize = 15.sp, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 38.dp))
        }
    }
}

/** Avviso in alto quando su GitHub c'è una versione nuova. */
@Composable
fun UpdateBanner(vm: WeatherViewModel) {
    val up = vm.updater
    val st = up.state
    if (up.dismissed) return
    val (text, action) = when (st) {
        is SelfUpdate.State.Available -> "Nuova versione ${st.r.name} disponibile" to "Aggiorna"
        is SelfUpdate.State.Downloading -> "Download ${st.pct}%…" to null
        is SelfUpdate.State.Ready -> "Versione ${st.r.name} pronta" to "Installa"
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .background(Palette.info.copy(alpha = 0.22f), RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.SystemUpdate, null, tint = Palette.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (st is SelfUpdate.State.Downloading) {
            LinearProgressIndicator(progress = st.pct / 100f, modifier = Modifier.width(70.dp).padding(end = 8.dp))
        }
        if (action != null) TextButton(onClick = { if (st is SelfUpdate.State.Ready) up.install() else vm.downloadUpdate() }) { Text(action) }
        if (st is SelfUpdate.State.Available) IconButton(onClick = { up.dismissed = true }) { Icon(Icons.Filled.Close, "Più tardi", tint = Palette.dim, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun UpdateSection(vm: WeatherViewModel) {
    val up = vm.updater
    val st = up.state
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Versione ${up.currentVersion}", color = Palette.text)
        Text(
            when (st) {
                SelfUpdate.State.Checking -> "Controllo in corso…"
                SelfUpdate.State.UpToDate -> "Hai l'ultima versione."
                is SelfUpdate.State.Available -> "Disponibile la versione ${st.r.name}" + (st.r.size.takeIf { it > 0 }?.let { " (%.1f MB)".format(it / 1e6) } ?: "")
                is SelfUpdate.State.Downloading -> "Download ${st.pct}%…"
                is SelfUpdate.State.Ready -> "Versione ${st.r.name} scaricata: tocca Installa."
                is SelfUpdate.State.Error -> st.msg
                SelfUpdate.State.Idle -> "Gli aggiornamenti arrivano dalla pagina GitHub dell'app."
            },
            color = Palette.dim, fontSize = 12.sp,
        )
        if (st is SelfUpdate.State.Downloading) LinearProgressIndicator(progress = st.pct / 100f, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (st) {
                is SelfUpdate.State.Available -> TextButton(onClick = { vm.downloadUpdate() }) { Text("Scarica e aggiorna") }
                is SelfUpdate.State.Ready -> TextButton(onClick = { up.install() }) { Text("Installa") }
                is SelfUpdate.State.Downloading, SelfUpdate.State.Checking -> {}
                else -> TextButton(onClick = { vm.checkUpdate() }) { Text("Controlla aggiornamenti") }
            }
        }
        if (st is SelfUpdate.State.Available && st.r.notes.isNotBlank()) {
            Text(st.r.notes.substringBefore("\n---").trim().take(2000), color = Palette.dim, fontSize = 13.sp)
        }
    }
}
