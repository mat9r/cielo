package it.cielo.meteo

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.cielo.meteo.background.Background
import it.cielo.meteo.background.Notifications
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.MapLayer
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Sources
import it.cielo.meteo.data.TempUnit
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.WindUnit
import it.cielo.meteo.ui.AlertsSheet
import it.cielo.meteo.ui.Centered
import it.cielo.meteo.ui.CompareScreen
import it.cielo.meteo.ui.DetailScreen
import it.cielo.meteo.ui.DetailTarget
import it.cielo.meteo.ui.GroundScreen
import it.cielo.meteo.ui.HomeExtra
import it.cielo.meteo.ui.LocalUnits
import it.cielo.meteo.ui.MapScreen
import it.cielo.meteo.ui.Metric
import it.cielo.meteo.ui.MomentsScreen
import it.cielo.meteo.ui.Palette
import it.cielo.meteo.ui.PlacePicker
import it.cielo.meteo.ui.PlacesScreen
import it.cielo.meteo.ui.ProScreen
import it.cielo.meteo.ui.SimpleScreen
import it.cielo.meteo.ui.WeatherViewModel
import it.cielo.meteo.ui.appColors
import it.cielo.meteo.ui.appTypography
import it.cielo.meteo.ui.isWide
import it.cielo.meteo.ui.skyGradient
import it.cielo.meteo.ui.where
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Va creato qui, prima di disegnare. Se nascesse dentro la prima composizione, il suo stato non esisterebbe
        // ancora per gli altri thread, e un controllo aggiornamenti troppo veloce farebbe chiudere l'app.
        vm
        if (savedInstanceState == null) fromWidget(intent)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = appColors, typography = appTypography) {
                App(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromWidget(intent)
    }

    /** Toccando un widget o una notifica si apre la sua località. */
    private fun fromWidget(i: Intent?) {
        val id = i?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0) ?: 0
        if (id != 0) vm.openWidget(id)
        i?.getStringExtra(Notifications.EXTRA_PLACE)?.let(vm::openKey)
        if (i?.getBooleanExtra(Notifications.EXTRA_GROUND, false) == true) vm.openGround()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: WeatherViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAlerts by rememberSaveable { mutableStateOf(false) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    // Girando il telefono si resta dove si era.
    var detail by rememberSaveable(stateSaver = listSaver<DetailTarget?, Any>({ d -> listOfNotNull(d?.metric?.name, d?.day) }, { l -> if (l.isEmpty()) null else DetailTarget(Metric.valueOf(l[0] as String), l[1] as Int) })) { mutableStateOf(null) }
    LaunchedEffect(vm.widgetTaps) { if (vm.widgetTaps > 0) { screen = Screen.HOME; detail = null } }
    LaunchedEffect(vm.groundTaps) { if (vm.groundTaps > 0) { screen = Screen.GROUND; detail = null } }
    BackHandler(enabled = detail != null) { detail = null }
    // La mappa si può aprire anche da "Mare e neve": tornando indietro si finisce lì, centrati sul posto che si guardava.
    var mapFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
    val back = { screen = when (screen) { Screen.COMPARE -> Screen.PLACES; Screen.RADAR -> mapFrom; else -> Screen.HOME } }
    BackHandler(enabled = screen != Screen.HOME) { back() }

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

    // Finché l'app si vede, e ogni volta che si riapre: i dati vecchi si aggiornano da soli.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                vm.freshen(ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                delay(60_000)
            }
        }
    }

    val f = vm.forecast
    val sky = WeatherCodes.sky(f?.cur("weather_code")?.toInt())
    val isDay = (f?.cur("is_day") ?: 1.0) > 0.5

    androidx.compose.runtime.CompositionLocalProvider(LocalUnits provides vm.units) {
        Box(Modifier.fillMaxSize().background(skyGradient(sky, isDay, vm.proMode || screen != Screen.HOME))
            // In orizzontale la fotocamera e la barra del telefono stanno di lato.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            val d = detail
            val place = vm.selected
            if (screen == Screen.PLACES) Centered { PlacesScreen(vm, onBack = { screen = Screen.HOME }, onCompare = { screen = Screen.COMPARE }, onRequestGps = {
                permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }) }
            else if (screen == Screen.RADAR && place != null) {
                val spot = when { mapFrom != Screen.GROUND -> place; vm.map.start.sea -> vm.shore.seaPlace ?: place; else -> vm.shore.snowPlace ?: place }
                MapScreen(vm.map, spot, back)
            }
            else if (screen == Screen.GROUND && place != null) Centered { GroundScreen(
                vm.shore, place, vm.limits,
                PlacePicker((vm.places + vm.recents).distinctBy { it.key }, vm.searchResults.map { it.place }, vm.searchResults.associate { it.place.key to it.detail }, vm.searching, vm.searchError, vm::search, vm::clearSearch),
                onAltitude = { vm.changeLimits(Activity.SNOW, (vm.limits[Activity.SNOW] ?: Limits()).copy(alt = it)) },
                onMap = { mapFrom = Screen.GROUND; vm.map.open(it); screen = Screen.RADAR },
            ) { screen = Screen.HOME } }
            else if (screen == Screen.MOMENTS && f != null) Centered { MomentsScreen(f, vm.activities, vm.limits, vm.ground, vm::toggleActivity, vm::changeLimits) { screen = Screen.HOME } }
            else if (screen == Screen.COMPARE) Centered { CompareScreen(vm) { screen = Screen.PLACES } }
            else if (d != null && f != null) {
                Centered { Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        DetailScreen(d, f, vm.ensemble, vm.air, vm.climate, onChange = { detail = it }, onBack = { detail = null })
                    }
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                } }
            } else Column(Modifier.fillMaxSize()) {
                // ------------------------------------------------ barra superiore
                val wide = isWide()
                val sources = @Composable { SourceChip(f?.sourceLabel ?: "", vm.ensembleLoading) { showSources = true } }
                Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Cambia località") { screen = Screen.PLACES }.padding(6.dp),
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
                        // Dove c'è larghezza sta tutto su una riga: in orizzontale l'altezza è poca.
                        if (wide) {
                            sources()
                            Spacer(Modifier.width(12.dp))
                            ModeSwitch(vm.proMode, Modifier.width(220.dp), onChange = vm::setPro)
                        }
                        vm.selected?.takeIf { !it.isGps }?.let { p ->
                            val fav = vm.isFavorite(p)
                            IconButton(onClick = { vm.toggleFavorite(p) }) {
                                Icon(
                                    if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, if (fav) "Togli dai preferiti" else "Aggiungi ai preferiti",
                                    tint = if (fav) Palette.sun else Palette.text,
                                )
                            }
                        }
                        IconButton(onClick = { vm.refresh() }) {
                            if (vm.loading) CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "Aggiornamento in corso" }, color = Palette.text, strokeWidth = 2.dp)
                            else Icon(Icons.Filled.Refresh, "Aggiorna", tint = Palette.text)
                        }
                        IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, "Impostazioni", tint = Palette.text) }
                    }
                    if (!wide) {
                        Spacer(Modifier.height(6.dp))
                        ModeSwitch(vm.proMode, onChange = vm::setPro)
                        Spacer(Modifier.height(6.dp))
                        sources()
                    }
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
                            val extra = HomeExtra(vm.civil, vm.civilFailed, vm.radar, vm.yesterday, vm.activities, vm.limits, vm.allergies, vm::toggleAllergy, vm.ground, vm.shore) { screen = Screen.GROUND }
                            val openMap = { mapFrom = Screen.HOME; vm.map.open(MapLayer.RAIN); screen = Screen.RADAR }
                            if (pro) ProScreen(f, vm.air, vm.ensemble, vm.climate, vm.skill, bottom, open, openMap, { screen = Screen.MOMENTS }, extra)
                            else SimpleScreen(f, vm.air, vm.climate, bottom, open, openMap, { screen = Screen.MOMENTS }, extra)
                        }
                    }
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }

        if (showSettings) SettingsDialog(
            vm, onSources = { showSettings = false; showSources = true }, onAlerts = { showSettings = false; showAlerts = true },
        ) { showSettings = false }
        if (showAlerts) AlertsSheet(vm) { showAlerts = false }
        if (showSources) SourcesSheet(vm) { showSources = false }
    }
}

/** Schermate intere; i dettagli di un giorno e i pannelli si aprono sopra la principale. */
private enum class Screen { HOME, PLACES, RADAR, MOMENTS, COMPARE, GROUND }

@Composable
private fun ModeSwitch(pro: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().background(Color(0x26000000), RoundedCornerShape(50)).padding(4.dp),
    ) {
        listOf(false to "Semplice", true to "Pro").forEach { (v, label) ->
            val sel = v == pro
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (sel) Color(0x40FFFFFF) else Color.Transparent)
                    .selectable(selected = sel, role = Role.Tab) { onChange(v) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (sel) Palette.text else Palette.dim, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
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
                        Text("Allerte, pioggia, pollini, aspetto dei widget", color = Palette.dim, fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
                }
                Text("Temperatura", color = Palette.dim, fontSize = 12.sp)
                Choice(TempUnit.values().toList(), vm.units.temp, { it.label }) { vm.changeUnits(vm.units.copy(temp = it)) }
                Text("Vento", color = Palette.dim, fontSize = 12.sp)
                Choice(WindUnit.values().toList(), vm.units.wind, { it.label }) { vm.changeUnits(vm.units.copy(wind = it)) }
                Row(Modifier.toggleable(vm.useGps, role = Role.Switch, onValueChange = vm::setGpsEnabled), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Usa la posizione GPS", color = Palette.text)
                        Text("Mostra il meteo dove ti trovi", color = Palette.dim, fontSize = 12.sp)
                    }
                    Switch(checked = vm.useGps, onCheckedChange = null)
                }
                HorizontalDivider(color = Palette.faint.copy(alpha = 0.2f))
                UpdateSection(vm)
                Text(
                    "Dati meteo, mare e neve: Open-Meteo.com (CC BY 4.0) con 13 modelli (ECMWF, DWD, ItaliaMeteo, MeteoSwiss, Météo-France, UK Met Office, KNMI, DMI, NOAA, GEM, JMA, CMA) e MET Norway (CC BY 4.0). Clima: ERA5/Copernicus. Misure degli aeroporti: Iowa Environmental Mesonet. Qualità dell'aria: CAMS Europa. Radar: Dipartimento della Protezione Civile, Radar-DPC (CC BY-SA 4.0). Allerte: Bollettino di criticità del Dipartimento della Protezione Civile (CC BY 4.0). Mappe previste: archivio aperto di Open-Meteo su AWS (CC BY 4.0) con ICON-2I di ItaliaMeteo e ARPAE e i dati del mare di Copernicus Marine. Mappa: Natural Earth.",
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
                    .selectable(selected = sel, role = Role.RadioButton) { onSelect(o) }.padding(vertical = 8.dp),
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
            Text(st.r.notes.substringBefore("\n---").trim().take(2000), color = Palette.dim, fontSize = 13.sp)
        }
    }
}
