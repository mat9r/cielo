package it.cielo.meteo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.RadioButton
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Sources
import it.cielo.meteo.ui.DetailScreen
import it.cielo.meteo.ui.DetailTarget
import it.cielo.meteo.ui.Metric
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import it.cielo.meteo.background.Background
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.TempUnit
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.WindUnit
import it.cielo.meteo.ui.AlertsSheet
import it.cielo.meteo.ui.LocalUnits
import it.cielo.meteo.ui.Palette
import it.cielo.meteo.ui.ProScreen
import it.cielo.meteo.ui.SimpleScreen
import it.cielo.meteo.ui.WeatherViewModel
import it.cielo.meteo.ui.appColors
import it.cielo.meteo.ui.appTypography
import it.cielo.meteo.ui.skyGradient
import it.cielo.meteo.ui.where

class MainActivity : ComponentActivity() {
    private val vm: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Va creato qui, prima di disegnare. Se nascesse dentro la prima composizione, il suo stato non esisterebbe
        // ancora per gli altri thread, e un controllo aggiornamenti troppo veloce farebbe chiudere l'app.
        vm
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = appColors, typography = appTypography) {
                App(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: WeatherViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var showPlaces by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAlerts by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<DetailTarget?>(null) }
    BackHandler(enabled = detail != null) { detail = null }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.onLocationPermission(res.values.any { it })
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(Unit) {
        SelfUpdate.scheduleDailyCheck(ctx)
        Background.sync(ctx)
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.onLocationPermission(true)
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        else if (vm.useGps) permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        else vm.onLocationPermission(false)
    }

    val f = vm.forecast
    val sky = WeatherCodes.sky(f?.cur("weather_code")?.toInt())
    val isDay = (f?.cur("is_day") ?: 1.0) > 0.5

    androidx.compose.runtime.CompositionLocalProvider(LocalUnits provides vm.units) {
        Box(Modifier.fillMaxSize().background(skyGradient(sky, isDay, vm.proMode))) {
            val d = detail
            if (d != null && f != null) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        DetailScreen(d, f, vm.ensemble, vm.air, vm.climate, onChange = { detail = it }, onBack = { detail = null })
                    }
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                }
            } else Column(Modifier.fillMaxSize()) {
                // ------------------------------------------------ barra superiore
                Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { showPlaces = true }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (vm.selected?.isGps == true) {
                                Icon(Icons.Filled.MyLocation, null, tint = Palette.text, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Column(Modifier.weight(1f, fill = false)) {
                                Text(
                                    vm.selected?.name ?: if (vm.locating) "Cerco la posizione…" else "Scegli una città",
                                    color = Palette.text, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                vm.selected?.subtitle?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = Palette.dim, fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            Icon(Icons.Filled.ExpandMore, null, tint = Palette.dim)
                        }
                        IconButton(onClick = { vm.refresh() }) {
                            if (vm.loading) CircularProgressIndicator(Modifier.size(20.dp), color = Palette.text, strokeWidth = 2.dp)
                            else Icon(Icons.Filled.Refresh, "Aggiorna", tint = Palette.text)
                        }
                        IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, "Impostazioni", tint = Palette.text) }
                    }
                    Spacer(Modifier.height(6.dp))
                    ModeSwitch(vm.proMode, onChange = vm::setPro)
                    Spacer(Modifier.height(6.dp))
                    SourceChip(f?.sourceLabel ?: "", vm.ensembleLoading) { showSources = true }
                }

                UpdateBanner(vm)

                vm.error?.let {
                    Text(
                        it, color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .background(Palette.danger.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).padding(10.dp),
                    )
                }

                val bottom = PaddingValues(top = 8.dp, bottom = 32.dp)
                Box(Modifier.weight(1f)) {
                    if (f == null) {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            if (vm.error == null) {
                                CircularProgressIndicator(color = Palette.text)
                                Spacer(Modifier.height(12.dp))
                                Text(if (vm.locating) "Cerco la tua posizione…" else "Carico le previsioni…", color = Palette.dim)
                            } else {
                                TextButton(onClick = { vm.refresh() }) { Text("Riprova") }
                            }
                        }
                    } else {
                        Crossfade(vm.proMode, label = "mode") { pro ->
                            val open: (Metric, Int) -> Unit = { m, day -> detail = DetailTarget(m, day) }
                            if (pro) ProScreen(f, vm.air, vm.ensemble, vm.climate, vm.skill, bottom, open)
                            else SimpleScreen(f, vm.air, vm.climate, bottom, open)
                        }
                    }
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }

        if (showPlaces) PlacesSheet(vm, onDismiss = { showPlaces = false; vm.clearSearch() }, onRequestGps = {
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        })
        if (showSettings) SettingsDialog(
            vm, onSources = { showSettings = false; showSources = true }, onAlerts = { showSettings = false; showAlerts = true },
        ) { showSettings = false }
        if (showAlerts) AlertsSheet(vm) { showAlerts = false }
        if (showSources) SourcesSheet(vm) { showSources = false }
    }
}

@Composable
private fun ModeSwitch(pro: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0x26000000), RoundedCornerShape(50)).padding(4.dp),
    ) {
        listOf(false to "Semplice", true to "Pro").forEach { (v, label) ->
            val sel = v == pro
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (sel) Color(0x40FFFFFF) else Color.Transparent)
                    .clickable { onChange(v) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (sel) Palette.text else Palette.dim, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlacesSheet(vm: WeatherViewModel, onDismiss: () -> Unit, onRequestGps: () -> Unit) {
    var q by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF162133),
    ) {
        Column(Modifier.padding(horizontal = 16.dp).imePadding()) {
            OutlinedTextField(
                value = q, onValueChange = { q = it; vm.search(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Cerca una città…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = ""; vm.clearSearch() }) { Icon(Icons.Filled.Close, null) } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Palette.text, unfocusedTextColor = Palette.text),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth().height(460.dp)) {
                if (q.length >= 2) {
                    if (vm.searching) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
                    items(vm.searchResults) { p ->
                        PlaceRow(p, selected = false, onClick = { vm.addPlace(p); onDismiss() })
                    }
                    if (!vm.searching && vm.searchResults.isEmpty()) item {
                        Text("Nessun risultato", color = Palette.dim, modifier = Modifier.padding(12.dp))
                    }
                } else {
                    item {
                        val gps = vm.gpsPlace
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                if (gps != null) { vm.select(gps); onDismiss() } else onRequestGps()
                            }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.MyLocation, null, tint = Palette.info)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Posizione attuale", color = Palette.text, fontWeight = FontWeight.Medium)
                                Text(gps?.name ?: if (vm.locating) "Ricerca in corso…" else "Tocca per attivare", color = Palette.dim, fontSize = 12.sp)
                            }
                        }
                        Divider(color = Palette.faint.copy(alpha = 0.2f))
                        if (vm.places.isEmpty()) Text(
                            "Cerca una città per aggiungerla ai preferiti.", color = Palette.dim, fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    items(vm.places) { p ->
                        PlaceRow(p, selected = vm.selected?.key == p.key, onClick = { vm.select(p); onDismiss() }, onDelete = { vm.removePlace(p) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PlaceRow(p: Place, selected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x1F8EC5FF) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.StarBorder, null, tint = if (selected) Palette.sun else Palette.dim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, color = Palette.text, fontWeight = FontWeight.Medium)
            if (p.subtitle.isNotBlank()) Text(p.subtitle, color = Palette.dim, fontSize = 12.sp)
        }
        if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Rimuovi", tint = Palette.dim) }
    }
}

@Composable
private fun SettingsDialog(vm: WeatherViewModel, onSources: () -> Unit, onAlerts: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fatto") } },
        title = { Text("Impostazioni") },
        containerColor = Color(0xFF162133),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onSources).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Fonte delle previsioni", color = Palette.text)
                        Text(vm.forecast?.sourceLabel ?: "", color = Palette.dim, fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onAlerts).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Avvisi e widget", color = Palette.text)
                        Text("Riepilogo del mattino, pioggia, vento, gelo", color = Palette.dim, fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
                }
                Text("Temperatura", color = Palette.dim, fontSize = 12.sp)
                Choice(TempUnit.values().toList(), vm.units.temp, { it.label }) { vm.changeUnits(vm.units.copy(temp = it)) }
                Text("Vento", color = Palette.dim, fontSize = 12.sp)
                Choice(WindUnit.values().toList(), vm.units.wind, { it.label }) { vm.changeUnits(vm.units.copy(wind = it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Usa la posizione GPS", color = Palette.text)
                        Text("Mostra il meteo dove ti trovi", color = Palette.dim, fontSize = 12.sp)
                    }
                    Switch(checked = vm.useGps, onCheckedChange = vm::setGpsEnabled)
                }
                Divider(color = Palette.faint.copy(alpha = 0.2f))
                UpdateSection(vm)
                Text(
                    "Dati meteo: Open-Meteo.com (CC BY 4.0) con 13 modelli (ECMWF, DWD, ItaliaMeteo, MeteoSwiss, Météo-France, UK Met Office, KNMI, DMI, NOAA, GEM, JMA, CMA) e MET Norway (CC BY 4.0). Clima: ERA5/Copernicus. Misure degli aeroporti: Iowa Environmental Mesonet. Qualità dell'aria: CAMS Europa.",
                    color = Palette.dim, fontSize = 11.sp,
                )
            }
        },
    )
}

@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0x26000000), RoundedCornerShape(12.dp)).padding(3.dp)) {
        options.forEach { o ->
            val sel = o == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (sel) Palette.info.copy(alpha = 0.3f) else Color.Transparent)
                    .clickable { onSelect(o) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), color = if (sel) Palette.text else Palette.dim, fontSize = 13.sp, maxLines = 1) }
        }
    }
}

@Composable
private fun SourceChip(label: String, loading: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Hub, null, tint = Palette.dim, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (label.isBlank()) "Fonti" else label, color = Palette.text, fontSize = 12.sp, maxLines = 1)
        if (loading) {
            Spacer(Modifier.width(6.dp))
            CircularProgressIndicator(Modifier.size(10.dp), color = Palette.dim, strokeWidth = 1.5.dp)
        }
        Icon(Icons.Filled.ExpandMore, null, tint = Palette.dim, modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcesSheet(vm: WeatherViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF162133)) {
        val ens = vm.ensemble
        LazyColumn(Modifier.padding(horizontal = 16.dp).height(520.dp)) {
            item {
                Text("Fonte delle previsioni", color = Palette.text, style = MaterialTheme.typography.titleMedium)
                Text(
                    "La media unisce tutte le fonti disponibili ora per ora: è di solito la previsione più affidabile, perché gli errori dei singoli modelli si compensano.",
                    color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            item {
                SourceOption("Media di tutte le fonti (consigliata)", ens?.let { "${it.members.size} fonti" + (vm.skill?.let { s -> ", pesate con le misure di: ${s.where()}" } ?: " disponibili") } ?: "Caricamento fonti…",
                    vm.source == Blend.CONSENSUS) { vm.changeSource(Blend.CONSENSUS); onDismiss() }
                SourceOption("Open-Meteo · miglior modello", "Sceglie da solo il modello migliore per la zona",
                    vm.source == Blend.BEST) { vm.changeSource(Blend.BEST); onDismiss() }
                Divider(color = Palette.faint.copy(alpha = 0.2f), modifier = Modifier.padding(vertical = 6.dp))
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
                    vm.source == src.id, color = Color(src.color), enabled = m != null,
                ) { vm.changeSource(src.id); onDismiss() }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SourceOption(title: String, subtitle: String, selected: Boolean, color: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x1F8EC5FF) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = if (enabled) onClick else null, enabled = enabled)
        if (color != null) {
            Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Palette.text else Palette.dim, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Palette.dim, fontSize = 12.sp)
        }
    }
}

/** Avviso in alto quando su GitHub c'è una versione nuova. */
@Composable
private fun UpdateBanner(vm: WeatherViewModel) {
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
            Text(st.r.notes.take(400), color = Palette.dim, fontSize = 11.sp)
        }
    }
}
