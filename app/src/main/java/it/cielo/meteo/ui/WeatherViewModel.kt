package it.cielo.meteo.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.cielo.meteo.background.Background
import it.cielo.meteo.background.MorningWorker
import it.cielo.meteo.background.Shortcuts
import it.cielo.meteo.background.WeatherWidget
import it.cielo.meteo.background.localNow
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.AlertPreset
import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.Brief
import it.cielo.meteo.data.CivilApi
import it.cielo.meteo.data.CivilInfo
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Errors
import it.cielo.meteo.data.Fix
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Ground
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import it.cielo.meteo.data.Limits
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.Nowcast
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.RadarApi
import it.cielo.meteo.data.RadarView
import it.cielo.meteo.data.SearchHit
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.Yesterday
import it.cielo.meteo.data.radarCovers
import it.cielo.meteo.data.asOf
import it.cielo.meteo.data.rainPossible
import it.cielo.meteo.data.seenBy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tutto quello che una pagina della schermata principale mostra di una località. */
class PageData(
    val base: Forecast,
    val ensemble: Ensemble? = null,
    /** Quella che si vede: [base] oppure la media o la fonte scelta. */
    val forecast: Forecast = base,
    val skill: Skill? = null,
    val yesterday: Yesterday? = null,
    val air: AirQuality? = null,
    val climate: Climate? = null,
    val civil: CivilInfo? = null,
    val civilFailed: Boolean = false,
    val radar: RadarView? = null,
    val rainAt: Long = 0L,
    val ground: Ground = Ground(),
    /** Scaricata per intero: finché è recente, tornandoci non serve rifarlo. */
    val complete: Boolean = false,
)

class WeatherViewModel(app: Application) : AndroidViewModel(app) {
    private val api = WeatherApi(app)
    private val prefs = Prefs(app)
    private val location = LocationHelper(app)
    val updater = SelfUpdate.get(app)
    val map = MapState(app, viewModelScope)
    val archive = ArchiveState(api, viewModelScope)
    val shore = GroundState(api, prefs, viewModelScope) { if (WeatherWidget.hasGround(getApplication())) redrawWidget() }
    private val rainApi = RadarApi(app)

    var places by mutableStateOf(prefs.places); private set
    var recents by mutableStateOf(prefs.recents); private set
    var gpsPlace by mutableStateOf(prefs.lastGps); private set
    var useGps by mutableStateOf(prefs.useGps); private set
    var selected by mutableStateOf<Place?>(null); private set

    /** Previsione "miglior modello" di Open-Meteo: arriva per prima. */
    private var base by mutableStateOf<Forecast?>(null)
    /** Tutte le fonti: servono per la media e per i confronti. */
    var ensemble by mutableStateOf<Ensemble?>(null); private set
    /** Quello che si vede: [base] oppure la media/la fonte scelta. */
    var forecast by mutableStateOf<Forecast?>(null); private set
    var air by mutableStateOf<AirQuality?>(null); private set
    var climate by mutableStateOf<Climate?>(null); private set
    /** Pagella locale delle fonti: dà i pesi alla media. */
    var skill by mutableStateOf<Skill?>(null); private set
    /** La previsione di ieri contro le misure. */
    var yesterday by mutableStateOf<Yesterday?>(null); private set
    var loading by mutableStateOf(false); private set
    var ensembleLoading by mutableStateOf(false); private set
    var locating by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    var proMode by mutableStateOf(prefs.proMode); private set
    var units by mutableStateOf(prefs.units); private set
    var source by mutableStateOf(prefs.source); private set

    var searchResults by mutableStateOf<List<SearchHit>>(emptyList()); private set
    var searchError by mutableStateOf(false); private set
    var searching by mutableStateOf(false); private set
    private var searchJob: Job? = null
    private var loadJob: Job? = null

    // Tutto ciò che usa select() va dichiarato prima di init, che la chiama: più in basso non esisterebbe ancora.

    /** Quando si è provato l'ultima volta ad aggiornare la località aperta. */
    private var triedAt = 0L

    /** Allerta della Protezione Civile per la località aperta; null fuori dall'Italia o se non ancora letta. */
    var civil by mutableStateOf<CivilInfo?>(null); private set
    var civilFailed by mutableStateOf(false); private set
    private val civilApi = CivilApi(app)

    /** Quello che vede il radar sulla località aperta: con la previsione fa "Pioggia nelle prossime ore". */
    var radar by mutableStateOf<RadarView?>(null); private set
    private var rainAt = 0L
    private var rainJob: Job? = null

    // Le altre località tra cui si scorre: già pronte quando ci si arriva col dito.
    var kept by mutableStateOf<Map<String, PageData>>(emptyMap()); private set
    private var complete = false
    private var prepareJob: Job? = null
    var pulling by mutableStateOf(false); private set

    /** Onde e neve a terra della località aperta. */
    var ground by mutableStateOf(Ground()); private set
    private var groundJob: Job? = null

    init {
        val key = prefs.selectedKey
        val initial = when {
            key == "gps" && useGps -> gpsPlace
            key != null -> (places + recents).firstOrNull { it.key == key }
            else -> null
        } ?: gpsPlace ?: places.firstOrNull()
        initial?.let { select(it) }
        Shortcuts.update(app, places)
        viewModelScope.launch { updater.check() }
    }

    /** L'utente ha chiesto lui la posizione: appena c'è si apre, e se non si può si spiega perché. */
    private var gpsAsked = false
    var gpsNote by mutableStateOf<String?>(null); private set

    fun askGps() {
        gpsAsked = true
        gpsNote = null
        setGpsEnabled(true)
    }

    fun onLocationPermission(granted: Boolean) {
        val asked = gpsAsked
        gpsAsked = false
        if (!granted) {
            if (asked) gpsNote = NO_PERMISSION
            if (useGps && gpsPlace != null) gpsProblem = NO_PERMISSION
            if (selected == null && !intro) select(places.firstOrNull() ?: ROMA)
            return
        }
        if (!useGps) return
        viewModelScope.launch {
            val p = locate()
            if (p != null) {
                if ((asked || selected == null) && selected?.isGps != true) select(p)
            } else {
                if (asked) gpsNote = if (location.on) "Posizione non trovata. Riprova all'aperto o vicino a una finestra." else OFF
                if (selected == null && !intro) {
                    error = "Posizione non disponibile: cerca una città."
                    select(places.firstOrNull() ?: ROMA)
                }
            }
        }
    }

    /** Quando il telefono ha preso la posizione che si vede, e quando si è provato l'ultima volta. */
    var gpsAt by mutableStateOf(prefs.lastGpsAt); private set
    private var gpsTriedAt = 0L

    /** Perché la posizione attuale potrebbe non essere quella giusta; null se va tutto bene. */
    var gpsProblem by mutableStateOf<String?>(null); private set
    private var locateJob: Deferred<Place?>? = null

    /** Cerca la posizione; se la sta già cercando aspetta quella risposta. */
    private suspend fun locate(): Place? {
        val job = locateJob?.takeIf { it.isActive } ?: viewModelScope.async {
            locating = true
            gpsTriedAt = System.currentTimeMillis()
            try {
                val fix = location.current(gpsPlace) { moveTo(it) }
                fix?.let(::moveTo)
                val old = fix == null || System.currentTimeMillis() - fix.at > GPS_OLD_MS
                gpsProblem = when {
                    !old -> null
                    !location.on -> OFF
                    fix != null || gpsAt > 0 -> "Posizione non trovata: è quella ${savedAt(fix?.at ?: gpsAt)}"
                    else -> "Posizione non trovata"
                }
                fix?.place
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null } finally { locating = false }
        }.also { locateJob = it }
        return job.await()
    }

    /** Ci si è spostati: la pagina della posizione attuale passa subito al posto nuovo, anche se se ne sta guardando un'altra. */
    private fun moveTo(fix: Fix) {
        val p = fix.place
        val old = gpsPlace
        gpsAt = fix.at
        prefs.lastGpsAt = fix.at
        if (p == old) return
        gpsPlace = p
        prefs.lastGps = p
        if (selected?.isGps == true) select(p)
        else if (selected != null && (old == null || far(old, p))) {
            kept = kept - p.key
            viewModelScope.launch { runCatching { api.forecast(p) }; prepare(listOf(p)) }
        }
        redrawWidget()
    }

    /** Il pulsante accanto al nome del posto. */
    fun locateNow() { viewModelScope.launch { locate() } }

    /** L'interruttore "Posizione" del telefono è spento: si può solo aprire le sue impostazioni. */
    val gpsOff get() = !location.on

    /**
     * Chiamata ogni minuto finché l'app si vede, e ogni volta che si riapre ([opening]): se i dati hanno più di un
     * quarto d'ora si aggiornano, e se va male non insiste prima di cinque minuti. La posizione ha i suoi tempi.
     */
    fun freshen(canLocate: Boolean, opening: Boolean = false) {
        val now = System.currentTimeMillis()
        if (selected == null) return
        val since = now - gpsTriedAt
        if (canLocate && useGps && !locating && (since > GPS_EVERY_MS || (gpsProblem != null && since > 60_000L) || (opening && (gpsProblem != null || now - gpsAt > 2 * 60_000L)))) locateNow()
        if (loading || now - triedAt < 5 * 60_000L) return
        if (now - (base?.fetchedAtMillis ?: 0L) < STALE_MS) {
            // Il meteo è fresco, ma la stima della pioggia invecchia prima.
            if (now - rainAt > 10 * 60_000L) loadRain()
            return
        }
        refresh()
    }

    /** Le località tra cui si scorre: posizione attuale, preferiti e, se è un'altra, quella aperta. */
    val pages: List<Place>
        get() {
            val l = listOfNotNull(gpsPlace.takeIf { useGps }) + places
            val s = selected
            return if (s != null && l.none { it.key == s.key }) l + s else l
        }

    /** I dati di una pagina: quelli aperti adesso oppure gli ultimi conosciuti. */
    fun page(p: Place): PageData? = if (p.key == selected?.key) current() else kept[p.key]?.takeIf { !far(it.base.place, p) }

    private fun current(): PageData? = base?.let {
        PageData(it, ensemble, forecast ?: it, skill, yesterday, air, climate, civil, civilFailed, radar, rainAt, ground, complete)
    }

    /** Legge dal telefono le località vicine a quella aperta, senza scaricare niente. */
    fun prepare(list: List<Place>) {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            for (p in list) {
                if (p.key == selected?.key || kept[p.key]?.let { !far(it.base.place, p) } == true) continue
                val d = withContext(Dispatchers.IO) { fromDisk(p) } ?: continue
                if (p.key != selected?.key) keep(p.key, d)
            }
        }
    }

    private fun fromDisk(p: Place): PageData? {
        val b = api.cachedForecast(p) ?: return null
        val e = api.cachedEnsemble(p, b.timezone); val s = api.cachedSkill(p)
        return PageData(b, e, blended(b, e, s).run { asOf(localNow()) }, s)
    }

    private fun keep(key: String, d: PageData) { kept = (kept - key + (key to d)).entries.toList().takeLast(MAX_KEPT).associate { it.toPair() } }

    /** Arrivando col dito: chi ne passa tre di fila scarica solo l'ultima. */
    fun swipeTo(place: Place) = select(place, SWIPE_WAIT)

    /** L'utente ha tirato giù la schermata. */
    fun pull() {
        if (selected == null) return
        pulling = true
        refresh()
        if (selected?.isGps == true && useGps && LocationHelper.allowed(getApplication())) locateNow()
    }

    fun select(place: Place, wait: Long = 0L) {
        val moved = base?.place?.let { it.key != place.key || far(it, place) } ?: true
        if (moved) selected?.let { old -> current()?.takeIf { it.base.place.key == old.key }?.let { keep(old.key, it) } }
        if (selected?.key != place.key || moved) { rainJob?.cancel(); radar = null; rainAt = 0L; civil = null; civilFailed = false; groundJob?.cancel(); ground = Ground() }
        selected = place
        prefs.selectedKey = place.key
        error = null
        if (moved) {
            val d = kept[place.key]?.takeIf { !far(it.base.place, place) } ?: fromDisk(place)
            base = d?.base
            ensemble = d?.ensemble
            skill = d?.skill
            yesterday = d?.yesterday
            air = d?.air
            climate = d?.climate
            civil = d?.civil?.takeIf { it.today?.date == java.time.LocalDate.now() }
            civilFailed = d?.civilFailed ?: false
            radar = d?.radar
            rainAt = d?.rainAt ?: 0L
            ground = d?.ground ?: Ground()
            complete = d?.complete ?: false
            recompute()
            val now = System.currentTimeMillis()
            if (complete && now - (base?.fetchedAtMillis ?: 0L) < STALE_MS) {
                loadJob?.cancel()
                loading = false; ensembleLoading = false; pulling = false
                if (now - rainAt > 10 * 60_000L) loadRain()
                loadGround()
                shore.home(place, limits[Activity.SNOW]?.alt)
                redrawWidget()
                return
            }
        }
        refresh(wait)
    }

    /** La posizione attuale ha sempre la stessa chiave, ma può essere un altro posto. */
    private fun far(a: Place, b: Place) = Math.abs(a.lat - b.lat) > 0.05 || Math.abs(a.lon - b.lon) > 0.07

    private suspend fun loadCivil(place: Place) {
        try {
            if (civilApi.zone(place) == null) { civil = null; civilFailed = false; return }
            civil = civilApi.info(place)
            civilFailed = civil == null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Senza rete resta quella già letta, ma non oltre la mezzanotte: "oggi" sarebbe il giorno sbagliato.
            civil = civil?.takeIf { it.today?.date == java.time.LocalDate.now() }
            civilFailed = civil == null
        }
    }

    private fun loadRain() {
        val f = forecast ?: return
        val place = f.place
        if (place.key != selected?.key || !radarCovers(place)) return
        rainAt = System.currentTimeMillis()
        rainJob?.cancel()
        if (!f.rainPossible(f.localNow(), ensemble)) { if (radar != null) { radar = null; recompute() }; return }
        rainJob = viewModelScope.launch {
            radar = try {
                rainApi.pair()?.let { (before, last) ->
                    withContext(Dispatchers.Default) {
                        Nowcast.outlook(before, last, place.lat, place.lon)?.let { RadarView(last.time, it, Nowcast.arrival(before, last, place.lat, place.lon)) }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            val seen = forecast?.seenAt
            recompute()
            if ((forecast?.seenAt == null) != (seen == null)) redrawWidget()
        }
    }

    fun refresh(wait: Long = 0L) {
        val place = selected ?: return
        triedAt = System.currentTimeMillis()
        loadJob?.cancel()
        ensembleLoading = false
        complete = false
        loadJob = viewModelScope.launch {
            loading = true
            error = null
            delay(wait)
            val alerts = launch { loadCivil(place) }
            try {
                base = api.forecast(place)
                recompute()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (base?.let { "Stai vedendo i dati ${savedAt(it.fetchedAtMillis)}. " } ?: "") + Errors.friendly(e)
            }
            loading = false
            pulling = false
            loadRain()
            loadGround()
            shore.home(place, limits[Activity.SNOW]?.alt)
            val b = base ?: return@launch
            // Fonti multiple, aria e clima: arrivano dopo e non bloccano la schermata.
            var all = true
            coroutineScope {
                launch {
                    ensembleLoading = true
                    runCatching { api.ensemble(place, b.timezone) }.onSuccess { ensemble = it; recompute() }.onFailure { all = false }
                    ensembleLoading = false
                    redrawWidget()
                }
                launch {
                    runCatching { api.skill(place, b.elevation) }.onSuccess { if (it != skill) { skill = it; recompute(); redrawWidget() } }
                    runCatching { api.yesterday(place, b.elevation, b.timezone, skill) }.onSuccess { yesterday = it }
                }
                launch { runCatching { air = api.airQuality(place) }.onFailure { all = false } }
                launch { runCatching { climate = api.climate(place) } }
            }
            alerts.join()
            complete = all && error == null && !civilFailed
        }
    }

    private fun savedAt(t: Long): String {
        val d = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())
        val hour = "%d:%02d".format(d.hour, d.minute)
        return when (d.toLocalDate()) { java.time.LocalDate.now() -> "delle $hour"; java.time.LocalDate.now().minusDays(1) -> "di ieri alle $hour"; else -> "del ${d.dayOfMonth}/${d.monthValue}" }
    }

    private fun recompute() {
        val b = base
        forecast = b?.let { blended(it, ensemble, skill).run { val now = localNow(); asOf(now).seenBy(radar, now) } }
    }

    private fun blended(b: Forecast, e: Ensemble?, s: Skill?): Forecast = if (e == null) b else runCatching { Blend.apply(b, e, source, s) }.getOrDefault(b)

    /** Che tempo dà una fonte adesso e quando vede pioggia nelle prossime 12 ore. */
    class Glance(val code: Int?, val isDay: Boolean, val temp: Double?, val rain: java.time.LocalDateTime?, val wet: Boolean)

    /** Un'occhiata a tutte le scelte possibili, per confrontarle prima di decidere. */
    suspend fun glances(): Map<String, Glance> {
        val b = base ?: return emptyMap(); val e = ensemble; val s = skill; val now = b.localNow()
        return withContext(Dispatchers.Default) {
            (listOf(Blend.CONSENSUS, Blend.BEST) + e?.members.orEmpty().map { it.source.id }).associateWith { id ->
                val h = (if (e == null) b else runCatching { Blend.apply(b, e, id, s) }.getOrDefault(b)).hourly
                val i = h.indexOf(now)
                fun wet(k: Int) = (h.at("weather_code", k) ?: 0.0) >= 51
                Glance(h.at("weather_code", i)?.toInt(), (h.at("is_day", i) ?: 1.0) > 0.5, h.at("temperature_2m", i), (i until minOf(i + 12, h.time.size)).firstOrNull(::wet)?.let { h.time[it] }, wet(i))
            }
        }
    }

    fun changeSource(s: String) {
        source = s
        prefs.source = s
        recompute()
        // Le altre pagine erano calcolate con la fonte di prima: si rifanno da quello che c'è sul telefono.
        val again = pages.filter { it.key in kept }
        kept = emptyMap()
        prepare(again)
        redrawWidget()
    }

    /** Le schede scelte per la modalità semplice e per quella Pro. */
    var layouts by mutableStateOf(listOf(prefs.layout(false), prefs.layout(true))); private set
    fun layout(pro: Boolean) = layouts[if (pro) 1 else 0]
    fun changeLayout(pro: Boolean, l: HomeLayout) {
        layouts = layouts.mapIndexed { i, x -> if (i == (if (pro) 1 else 0)) l else x }
        prefs.saveLayout(pro, l)
    }

    /** Si stanno sistemando le schede sulla schermata principale, partendo da quella tenuta premuta. */
    var arranging by mutableStateOf(false); private set
    var arrangeFrom: HomeCard? = null; private set
    fun arrange(from: HomeCard? = null) { arrangeFrom = from; arranging = true }
    fun arranged() { arranging = false }

    /** Pagina, ore e grandezze scelte nella Pro. */
    val pro = ProState()

    /** Primo avvio guidato. */
    var intro by mutableStateOf(!prefs.introDone); private set
    /** La località scelta nella guida diventa il primo preferito. */
    fun firstPlace(p: Place) {
        setGpsEnabled(false)
        if (!isFavorite(p)) savePlaces(places + p)
        select(p)
    }

    fun endIntro() {
        intro = false
        prefs.introDone = true
        if (selected == null) select(gpsPlace?.takeIf { useGps } ?: places.firstOrNull() ?: ROMA)
        Background.sync(getApplication())
    }

    fun setPro(on: Boolean) {
        proMode = on
        prefs.proMode = on
        redrawWidget() // Semplice e Pro raccontano il tempo in modo diverso
    }

    fun changeUnits(u: Units) {
        units = u
        prefs.units = u
        redrawWidget()
    }

    // ---------------------------------------------------------------- widget e avvisi

    var rules by mutableStateOf(prefs.rules); private set
    var homeKey by mutableStateOf(prefs.homeKey); private set
    var testing by mutableStateOf(false); private set
    val home: Place? get() = prefs.home

    /** Quante volte si è entrati da un widget: la schermata torna alla principale. */
    var widgetTaps by mutableStateOf(0); private set

    fun openWidget(id: Int) {
        val p = WeatherWidget.placeOf(prefs, WeatherWidget.config(getApplication(), id)) ?: return
        widgetTaps++
        if (p.key != selected?.key) open(p)
    }

    /** Toccando una notifica si apre la sua località. */
    fun openKey(key: String) {
        val p = (if (key == "gps") gpsPlace else (places + recents).firstOrNull { it.key == key }) ?: return
        widgetTaps++
        if (p.key != selected?.key) open(p)
    }

    /** Quante volte si è chiesto da fuori di aprire "Mare e neve". */
    var groundTaps by mutableStateOf(0); private set
    fun openGround() { groundTaps++ }

    /** Lo stesso per il radar, dalla scorciatoia dell'icona. */
    var mapTaps by mutableStateOf(0); private set
    fun openMap() { mapTaps++ }

    /** Altre località che ricevono gli avvisi. */
    var alertKeys by mutableStateOf(prefs.alertKeys); private set

    fun toggleAlertPlace(p: Place) {
        val saved = places.map { it.key }.toSet()
        val now = alertKeys.filter { it in saved && it != prefs.home?.key }.toSet()
        alertKeys = if (p.key in now) now - p.key else if (now.size < Prefs.MAX_EXTRA) now + p.key else return
        prefs.alertKeys = alertKeys
        Background.refreshNow(getApplication())
    }

    var allergies by mutableStateOf(prefs.allergies); private set

    fun toggleAllergy(p: Pollen) {
        allergies = if (p.name in allergies) allergies - p.name else allergies + p.name
        prefs.allergies = allergies
    }

    // ---------------------------------------------------------------- "Quando mi conviene?"

    var activities by mutableStateOf(prefs.activities); private set
    var limits by mutableStateOf(prefs.limits); private set

    fun toggleActivity(a: Activity) {
        activities = if (a in activities) activities - a else activities + a
        prefs.activities = activities
        loadGround()
    }

    fun changeLimits(a: Activity, l: Limits) {
        val moved = a == Activity.SNOW && l.alt != limits[a]?.alt
        limits = limits + (a to l)
        prefs.limits = limits
        if (moved) { loadGround(); selected?.let { shore.loadSnow(it, l.alt) } }
    }

    /** Mare e neve si scaricano solo per chi ha scelto quelle attività. */
    private fun loadGround() {
        groundJob?.cancel()
        val b = base ?: return
        val wantSea = Activity.SEA in activities; val wantSnow = Activity.SNOW in activities
        val alt = limits[Activity.SNOW]?.alt
        // La neve di un'altra quota non vale: meglio niente che un numero sbagliato.
        ground = Ground(ground.sea.takeIf { wantSea }, ground.noSea && wantSea, ground.snow?.takeIf { wantSnow && it.altitude == (alt ?: it.altitude) && it.chosen == (alt != null) })
        if (!wantSea && !wantSnow) return
        groundJob = viewModelScope.launch {
            if (wantSea) launch {
                runCatching { api.sea(b.place) }.onSuccess { ground = Ground(it, it == null, ground.snow) }
            }
            if (wantSnow) launch {
                runCatching { api.snow(b.place, alt) }.onSuccess { ground = Ground(ground.sea, ground.noSea, it) }
            }
        }
    }

    // ---------------------------------------------------------------- confronto tra due località

    var pair by mutableStateOf<Pair<Place, Place>?>(null); private set
    var compared by mutableStateOf<Map<String, Forecast>>(emptyMap()); private set
    var compareError by mutableStateOf<String?>(null); private set
    var comparing by mutableStateOf(false); private set
    private var compareJob: Job? = null

    /** Le località tra cui scegliere: posizione attuale, preferiti e ultime aperte. */
    val comparable: List<Place> get() = listOfNotNull(gpsPlace.takeIf { useGps }) + places + recents

    fun compare(a: Place, b: Place) {
        pair = a to b
        compareJob?.cancel()
        compareJob = viewModelScope.launch {
            comparing = true
            compareError = null
            for (p in listOf(a, b)) try {
                val f = withContext(Dispatchers.IO) { api.full(p, source) }
                compared = compared + (p.key to f)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                compareError = Errors.friendly(e)
            }
            comparing = false
        }
    }

    /** Posizione aggiornata anche ad app chiusa. */
    var followGps by mutableStateOf(prefs.followGps); private set

    fun changeFollow(on: Boolean) {
        followGps = on
        prefs.followGps = on
        if (on) Background.refreshNow(getApplication())
    }

    private fun redrawWidget() {
        val f = forecast // quella che si vede, con la pioggia vista dal radar
        viewModelScope.launch(Dispatchers.IO) { WeatherWidget.updateAll(getApplication(), f) }
    }

    var customAlerts by mutableStateOf(prefs.customAlerts); private set
    val preset: AlertPreset get() = if (customAlerts) AlertPreset.CUSTOM else AlertPreset.of(rules)

    fun choosePreset(p: AlertPreset) {
        customAlerts = p == AlertPreset.CUSTOM
        prefs.customAlerts = customAlerts
        changeRules(p.apply(rules))
    }

    fun changeRules(r: AlertRules) {
        rules = r
        prefs.rules = r
        Background.sync(getApplication())
    }

    fun changeHome(key: String?) {
        homeKey = key
        prefs.homeKey = key
        redrawWidget()
        Background.refreshNow(getApplication())
    }

    /** Manda subito il riepilogo, per vedere come arriva. */
    fun testNotification(onResult: (Boolean) -> Unit) {
        if (testing) return
        testing = true
        viewModelScope.launch {
            val ok = runCatching { withContext(Dispatchers.IO) { MorningWorker.send(getApplication()) } }.getOrDefault(false)
            testing = false
            onResult(ok)
        }
    }

    fun setGpsEnabled(on: Boolean) {
        useGps = on
        prefs.useGps = on
        if (!on && selected?.isGps == true) (places.firstOrNull() ?: recents.firstOrNull())?.let { select(it) }
    }

    // ---------------------------------------------------------------- località: preferiti e recenti

    fun isFavorite(p: Place) = !p.isGps && places.any { it.key == p.key }

    /** Apre una località; se non è tra i preferiti finisce tra le recenti. */
    fun open(p: Place) {
        if (!p.isGps && !isFavorite(p)) saveRecents(listOf(p) + recents)
        select(p)
    }

    /** L'ultimo preferito tolto, per poterlo rimettere dov'era. */
    class Removed(val place: Place, val index: Int, val wasHome: Boolean)
    var removed by mutableStateOf<Removed?>(null); private set

    fun toggleFavorite(p: Place) {
        if (p.isGps) return
        val i = places.indexOfFirst { it.key == p.key }
        if (i < 0) {
            savePlaces(places + p)
            saveRecents(recents)
            if (removed?.place?.key == p.key) removed = null
        } else {
            val wasHome = homeKey == p.key
            savePlaces(places.filterIndexed { k, _ -> k != i })
            saveRecents(listOf(p) + recents) // resta a portata di mano
            if (wasHome) changeHome(null)
            removed = Removed(p, i, wasHome)
        }
    }

    fun undoRemove() {
        val r = removed ?: return
        removed = null
        if (!isFavorite(r.place)) savePlaces(places.toMutableList().apply { add(r.index.coerceIn(0, size), r.place) })
        saveRecents(recents)
        if (r.wasHome) changeHome(r.place.key)
    }

    fun forgetRemoved() { removed = null }

    fun moveFavorite(p: Place, by: Int) {
        val i = places.indexOfFirst { it.key == p.key }
        if (i < 0 || i + by !in places.indices) return
        savePlaces(places.toMutableList().apply { add(i + by, removeAt(i)) })
    }

    fun clearRecents() = saveRecents(emptyList())

    private fun savePlaces(list: List<Place>) {
        places = list
        prefs.places = list
        Shortcuts.update(getApplication(), list)
    }

    private fun saveRecents(list: List<Place>) {
        recents = list.distinctBy { it.key }.filter { !isFavorite(it) }.take(5)
        prefs.recents = recents
    }

    /** Tempo attuale per l'elenco delle località; si riscarica al massimo ogni 15 minuti. */
    var briefs by mutableStateOf<Map<String, Brief>>(emptyMap()); private set
    private var briefsAt = 0L
    private var briefJob: Job? = null

    fun loadBriefs() {
        val want = (listOfNotNull(gpsPlace.takeIf { useGps }) + places + recents).take(30)
        if (System.currentTimeMillis() - briefsAt < 15 * 60_000L && want.all { it.key in briefs }) return
        if (briefJob?.isActive == true) return
        briefJob = viewModelScope.launch {
            runCatching { api.briefs(want) }.onSuccess { briefs = it; briefsAt = System.currentTimeMillis() }
        }
    }

    fun search(q: String) {
        searchJob?.cancel()
        searchError = false
        if (q.trim().length < 2) {
            searchResults = emptyList(); searching = false; return
        }
        searching = true
        searchJob = viewModelScope.launch {
            delay(350)
            try {
                searchResults = api.search(q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchResults = emptyList()
                searchError = true
            }
            searching = false
        }
    }

    fun clearSearch() {
        searchJob?.cancel(); searchResults = emptyList(); searching = false; searchError = false
    }

    fun checkUpdate() = viewModelScope.launch { updater.check(force = true) }
    fun downloadUpdate() = viewModelScope.launch { updater.download() }

    companion object {
        /** Oltre questa età i dati si aggiornano da soli. */
        private const val STALE_MS = 15 * 60_000L
        /** Ogni quanto si ricontrolla dove si è, con l'app aperta, e da quando una posizione non è più "attuale". */
        private const val GPS_EVERY_MS = 5 * 60_000L
        private const val GPS_OLD_MS = 15 * 60_000L
        const val NO_PERMISSION = "Permesso della posizione non concesso. Puoi darlo da Impostazioni del telefono → App → Cielo."
        const val OFF = "La posizione del telefono è spenta"
        private const val SWIPE_WAIT = 500L
        private const val MAX_KEPT = 8
        val ROMA = Place("Roma", "Lazio", "Italia", 41.8933, 12.4829)
    }
}
