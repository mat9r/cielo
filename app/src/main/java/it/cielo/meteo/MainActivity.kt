package it.cielo.meteo

import it.cielo.meteo.ui.deafWhen
import androidx.compose.animation.EnterExitState
import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.cielo.meteo.background.Background
import it.cielo.meteo.background.Notifications
import it.cielo.meteo.background.Shortcuts
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.MapLayer
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.radarCovers
import it.cielo.meteo.ui.ArchiveScreen
import it.cielo.meteo.ui.Arranging
import it.cielo.meteo.ui.Centered
import it.cielo.meteo.ui.CompareScreen
import it.cielo.meteo.ui.DetailScreen
import it.cielo.meteo.ui.DetailTarget
import it.cielo.meteo.ui.GroundScreen
import it.cielo.meteo.ui.HomeActions
import it.cielo.meteo.ui.HomeScreen
import it.cielo.meteo.ui.IntroScreen
import it.cielo.meteo.ui.LocalScenes
import it.cielo.meteo.ui.LocalUnits
import it.cielo.meteo.ui.MapScreen
import it.cielo.meteo.ui.Metric
import it.cielo.meteo.ui.MomentsScreen
import it.cielo.meteo.ui.Motion
import it.cielo.meteo.ui.Palette
import it.cielo.meteo.ui.PlacePicker
import it.cielo.meteo.ui.PlacesScreen
import it.cielo.meteo.ui.Section
import it.cielo.meteo.ui.SectionBar
import it.cielo.meteo.ui.SectionRail
import it.cielo.meteo.ui.SettingsPage
import it.cielo.meteo.ui.SettingsScreen
import it.cielo.meteo.ui.SourcesSheet
import it.cielo.meteo.ui.UpdateBanner
import it.cielo.meteo.ui.WeatherViewModel
import it.cielo.meteo.ui.appColors
import it.cielo.meteo.ui.appTypography
import it.cielo.meteo.ui.isWide
import it.cielo.meteo.ui.skyColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Va creato qui, prima di disegnare. Se nascesse dentro la prima composizione, il suo stato non esisterebbe
        // ancora per gli altri thread, e un controllo aggiornamenti troppo veloce farebbe chiudere l'app.
        vm
        if (savedInstanceState == null) fromOutside(intent)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = appColors, typography = appTypography) {
                App(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromOutside(intent)
    }

    /** Toccando un widget, una notifica o una scorciatoia si apre la sua località o la sua sezione. */
    private fun fromOutside(i: Intent?) {
        val id = i?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0) ?: 0
        if (id != 0) vm.openWidget(id)
        i?.getStringExtra(Notifications.EXTRA_PLACE)?.let(vm::openKey)
        if (i?.getBooleanExtra(Notifications.EXTRA_GROUND, false) == true) vm.openGround()
        if (i?.getBooleanExtra(Shortcuts.EXTRA_MAP, false) == true) vm.openMap()
    }
}

@Composable
fun App(vm: WeatherViewModel) {
    val ctx = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    // Girando il telefono si resta dove si era.
    var detail by rememberSaveable(stateSaver = listSaver<DetailTarget?, Any>({ d -> listOfNotNull(d?.metric?.name, d?.day) }, { l -> if (l.isEmpty()) null else DetailTarget(Metric.valueOf(l[0] as String), l[1] as Int) })) { mutableStateOf(null) }
    // La mappa si può aprire anche da "Mare e neve": tornando indietro si finisce lì, centrati sul posto che si guardava.
    var mapFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
    var mapFull by remember { mutableStateOf(false) }
    val openRadar = { mapFrom = Screen.HOME; detail = null; vm.map.open(MapLayer.RAIN); screen = Screen.RADAR }
    LaunchedEffect(vm.widgetTaps) { if (vm.widgetTaps > 0) { screen = Screen.HOME; detail = null; vm.arranged() } }
    LaunchedEffect(vm.groundTaps) { if (vm.groundTaps > 0) { screen = Screen.GROUND; detail = null } }
    LaunchedEffect(vm.mapTaps) { if (vm.mapTaps > 0) openRadar() }
    val back = { screen = when (screen) { Screen.COMPARE -> Screen.PLACES; Screen.RADAR -> mapFrom; else -> Screen.HOME } }
    BackHandler(enabled = screen != Screen.HOME) { back() }
    BackHandler(enabled = screen == Screen.HOME && detail != null) { detail = null }
    BackHandler(enabled = screen == Screen.HOME && detail == null && vm.arranging) { vm.arranged() }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (vm.intro) vm.endIntro() }
    fun canNotify() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    // Chi ha scelto di non avere notifiche non si vede chiedere il permesso.
    fun askNotify() { if (!canNotify() && (vm.rules.anyAlert || vm.rules.morning)) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.onLocationPermission(res.values.any { it })
        if (!vm.intro) askNotify()
    }
    val askLocation = { permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }
    // Ciò che manca si chiede sul momento: il permesso, oppure l'interruttore della posizione del telefono.
    val findMe = {
        if (!LocationHelper.allowed(ctx)) { vm.askGps(); askLocation() }
        else if (vm.gpsOff) try { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (e: ActivityNotFoundException) { vm.locateNow() }
        else vm.locateNow()
    }
    LaunchedEffect(Unit) {
        SelfUpdate.scheduleDailyCheck(ctx)
        if (vm.intro) return@LaunchedEffect // i permessi li chiede la guida, spiegando a cosa servono
        Background.sync(ctx)
        if (LocationHelper.allowed(ctx)) {
            vm.onLocationPermission(true)
            askNotify()
        }
        else if (vm.useGps) askLocation()
        else vm.onLocationPermission(false)
    }

    // Finché l'app si vede, e ogni volta che si riapre: i dati vecchi si aggiornano da soli.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var opening = true
            while (true) {
                vm.freshen(LocationHelper.allowed(ctx), opening)
                opening = false
                delay(60_000)
            }
        }
    }

    val f = vm.forecast
    val scenes = remember(vm.proMode) { Scenes(simple = !vm.proMode) }
    val sky = f?.let { scenes.now(it).sky } ?: Sky.CLOUDY
    val isDay = (f?.cur("is_day") ?: 1.0) > 0.5
    // Da una località all'altra il cielo sfuma, non salta.
    val colors = skyColors(sky, isDay, vm.proMode || screen != Screen.HOME || vm.intro).map { animateColorAsState(it, tween(500), label = "cielo").value }

    val motion = remember { Opening() }
    CompositionLocalProvider(LocalUnits provides vm.units, LocalScenes provides scenes) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colors))
            // In orizzontale la fotocamera e la barra del telefono stanno di lato.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            // Le pagine si aprono da dove si tocca.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) motion.touched(e.changes.first().position, size) } } }) {
            if (vm.intro) {
                Centered { IntroScreen(vm, onLocate = { vm.askGps(); askLocation() }, onEnd = { if (canNotify() || !(vm.rules.anyAlert || vm.rules.morning)) vm.endIntro() else askNotify() }) }
                return@Box
            }
            val place = vm.selected
            val section = screen.section.takeIf { detail == null || screen != Screen.HOME }
            // La barra, mentre se ne va, resta sulla sezione in cui era.
            val last = remember { arrayOf(Section.TODAY) }.also { l -> section?.let { l[0] = it } }[0]
            val wide = isWide()
            // Con la mappa a tutto schermo la barra sparisce; con la tastiera aperta ruberebbe posto alla ricerca.
            val bar = section != null && !mapFull && !(screen == Screen.HOME && vm.arranging) && (wide || WindowInsets.ime.getBottom(LocalDensity.current) == 0)
            val pick: (Section) -> Unit = { s -> mapFrom = Screen.HOME; screen = Screen.values().first { it.section == s } }
            val view = View(screen, detail.takeIf { screen == Screen.HOME && f != null }, screen == Screen.HOME && vm.arranging)
            Row(Modifier.fillMaxSize()) {
                if (bar && wide) SectionRail(section!!, pick)
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).then(if (bar && !wide) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                        // Ogni sezione si ritrova com'era: punto della pagina, livello e zoom della mappa.
                        val states = rememberSaveableStateHolder()
                        // Chi sistema le schede partendo dal pulsante in fondo le rivede dall'alto; chi ne ha tenuta premuta una resta lì.
                        LaunchedEffect(vm.arranging) { if (vm.arranging && vm.arrangeFrom == null) states.removeState("oggi") }
                        fun picker() = PlacePicker((vm.places + vm.recents).distinctBy { it.key }, vm.searchResults.map { it.place }, vm.searchResults.associate { it.place.key to it.detail }, vm.searching, vm.searchError, vm::search, vm::clearSearch)
                        AnimatedContent(view, transitionSpec = { motion.of(initialState, targetState) }, contentKey = { it.key }, label = "schermata") { v ->
                            Box(Modifier.fillMaxSize().deafWhen(transition.targetState == EnterExitState.PostExit)) { when (v.screen) {
                                Screen.PLACES -> Centered { PlacesScreen(vm, onBack = back, onCompare = { screen = Screen.COMPARE }, onRequestGps = askLocation) }
                                Screen.COMPARE -> Centered { CompareScreen(vm, back) }
                                Screen.SETTINGS -> Centered { SettingsScreen(vm, settingsPage, onSources = { showSources = true }, onCards = { screen = Screen.HOME; detail = null; vm.arrange() }, onBack = back) }
                                Screen.HOME -> if (v.detail != null && f != null) Centered { Column(Modifier.fillMaxSize()) {
                                    Box(Modifier.weight(1f)) { DetailScreen(v.detail, f, vm.ensemble, vm.air, vm.climate, onChange = { detail = it }, onBack = { detail = null }) }
                                    Spacer(Modifier.navigationBarsPadding())
                                } }
                                else if (v.arranging) Arranging(vm)
                                // Tornando dai dettagli si ritrova il punto in cui si era.
                                else states.SaveableStateProvider("oggi") {
                                    HomeScreen(vm, HomeActions(
                                        places = { screen = Screen.PLACES }, settings = { settingsPage = SettingsPage.MAIN; screen = Screen.SETTINGS }, sources = { showSources = true },
                                        locate = findMe, detail = { m, day -> detail = DetailTarget(m, day) },
                                        radar = openRadar, moments = { screen = Screen.MOMENTS }, ground = { screen = Screen.GROUND },
                                    )) { UpdateBanner(vm) }
                                }
                                else -> if (place == null) NoPlace { screen = Screen.PLACES } else states.SaveableStateProvider(v.screen.name) {
                                    when (v.screen) {
                                        Screen.RADAR -> {
                                            val here = when { mapFrom != Screen.GROUND -> place; vm.map.start.sea -> vm.shore.seaPlace ?: place; else -> vm.shore.snowPlace ?: place }
                                            // Fuori dall'Italia le mappe non arrivano: meglio una località coperta che un foglio vuoto.
                                            val spot = here.takeIf(::radarCovers) ?: vm.pages.firstOrNull(::radarCovers) ?: WeatherViewModel.ROMA
                                            MapScreen(
                                                vm.map, spot, back.takeIf { mapFrom == Screen.GROUND },
                                                if (spot.key != here.key) "${here.name} è fuori dalle mappe: ecco ${spot.name}" else spot.name,
                                            ) { mapFull = it }
                                        }
                                        Screen.GROUND -> Centered { GroundScreen(
                                            vm.shore, place, vm.limits,
                                            picker(),
                                            onAltitude = { vm.changeLimits(Activity.SNOW, (vm.limits[Activity.SNOW] ?: Limits()).copy(alt = it)) },
                                            onMap = { mapFrom = Screen.GROUND; vm.map.open(it); screen = Screen.RADAR },
                                        ) }
                                        Screen.ARCHIVE -> Centered { ArchiveScreen(vm.archive, place, picker()) }
                                        else -> if (f != null) Centered { MomentsScreen(f, vm.activities, vm.limits, vm.ground, vm::toggleActivity, vm::changeLimits) }
                                        else NoPlace(vm.error ?: "Carico le previsioni…", null)
                                    }
                                }
                            } }
                        }
                    }
                    if (!wide) AnimatedVisibility(bar, enter = expandVertically(tween(if (screen == Screen.RADAR) 0 else 200)) + fadeIn(), exit = shrinkVertically(tween(if (screen == Screen.RADAR) 0 else 160)) + fadeOut(tween(100))) { SectionBar(section ?: last, pick) }
                }
            }
        }
        if (showSources) SourcesSheet(vm) { showSources = false }
    }
}

/** Le sezioni non hanno niente da mostrare finché non c'è una località. */
@Composable
private fun NoPlace(text: String = "Scegli prima una località.", onPick: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(text, color = Palette.text, textAlign = TextAlign.Center)
        if (onPick != null) TextButton(onClick = onPick) { Text("Scegli") }
    }
}

/** Schermate intere: le sezioni della barra e quelle che si aprono da lì. */
private enum class Screen(val section: Section? = null) { HOME(Section.TODAY), RADAR(Section.MAPS), GROUND(Section.GROUND), MOMENTS(Section.MOMENTS), ARCHIVE(Section.ARCHIVE), PLACES, COMPARE, SETTINGS }

/** Quello che si vede: una sezione o una schermata e, su "Oggi", i dettagli o le schede da sistemare. */
private data class View(val screen: Screen, val detail: DetailTarget?, val arranging: Boolean) {
    val key get() = if (detail != null) "DETAIL" else if (arranging) "ARRANGE" else screen.name
    /** Quante volte si è entrati da qualche parte: tornando indietro diminuisce. */
    val depth get() = when { detail != null || arranging -> 1; screen.section != null -> 0; screen == Screen.COMPARE -> 2; else -> 1 }
}

/** Ricorda il punto toccato: una pagina si apre da lì e, tornando indietro, ci rientra. */
private class Opening {
    private var touch = TransformOrigin.Center
    private val from = ArrayList<TransformOrigin>()

    fun touched(p: Offset, size: IntSize) { if (size.width > 0 && size.height > 0) touch = TransformOrigin((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f)) }

    fun of(a: View, b: View): ContentTransform = when {
        b.arranging || a.arranging -> Motion.open(TransformOrigin.Center, back = b.arranging)
        b.depth > a.depth -> { while (from.size > a.depth) from.removeAt(from.size - 1); from += touch; Motion.open(touch, back = false) }
        b.depth < a.depth -> Motion.open(from.getOrNull(b.depth) ?: TransformOrigin.Center, back = true)
        else -> Motion.side((b.screen.section?.ordinal ?: 0) - (a.screen.section?.ordinal ?: 0))
    }
}
