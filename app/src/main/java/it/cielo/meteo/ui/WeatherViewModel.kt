package it.cielo.meteo.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.cielo.meteo.background.Background
import it.cielo.meteo.background.MorningWorker
import it.cielo.meteo.background.WeatherWidget
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.Brief
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.SearchHit
import it.cielo.meteo.data.SelfUpdate
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WeatherViewModel(app: Application) : AndroidViewModel(app) {
    private val api = WeatherApi(app)
    private val prefs = Prefs(app)
    private val location = LocationHelper(app)
    val updater = SelfUpdate.get(app)
    val radar = RadarState(app, viewModelScope)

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

    init {
        val key = prefs.selectedKey
        val initial = when {
            key == "gps" && useGps -> gpsPlace
            key != null -> (places + recents).firstOrNull { it.key == key }
            else -> null
        } ?: gpsPlace ?: places.firstOrNull()
        initial?.let { select(it) }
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
            if (asked) gpsNote = "Permesso non concesso. Puoi darlo da Impostazioni del telefono → App → Cielo."
            if (selected == null) select(places.firstOrNull() ?: ROMA)
            return
        }
        if (!useGps) return
        locating = true
        viewModelScope.launch {
            val p = runCatching { location.currentPlace() }.getOrNull()
            locating = false
            if (p != null) {
                gpsPlace = p
                prefs.lastGps = p
                if (asked || selected == null || selected?.isGps == true) select(p)
            } else {
                if (asked) gpsNote = "Posizione non trovata. Controlla che il GPS sia acceso."
                if (selected == null) {
                    error = "Posizione non disponibile: cerca una città."
                    select(places.firstOrNull() ?: ROMA)
                }
            }
        }
    }

    fun select(place: Place) {
        selected = place
        prefs.selectedKey = place.key
        error = null
        if (base?.place?.key != place.key) {
            base = api.cachedForecast(place)
            ensemble = base?.let { api.cachedEnsemble(place, it.timezone) }
            skill = api.cachedSkill(place)
            air = null
            climate = null
            recompute()
        }
        refresh()
    }

    fun refresh() {
        val place = selected ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = true
            error = null
            try {
                base = api.forecast(place)
                recompute()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = friendly(e)
            }
            loading = false
            val b = base ?: return@launch
            // Fonti multiple, aria e clima: arrivano dopo e non bloccano la schermata.
            launch {
                ensembleLoading = true
                runCatching { api.ensemble(place, b.timezone) }.onSuccess { ensemble = it; recompute() }
                ensembleLoading = false
                redrawWidget()
            }
            launch { runCatching { api.skill(place, b.elevation) }.onSuccess { if (it != skill) { skill = it; recompute(); redrawWidget() } } }
            launch { runCatching { air = api.airQuality(place) } }
            launch { runCatching { climate = api.climate(place) } }
        }
    }

    private fun recompute() {
        val b = base
        val e = ensemble
        forecast = if (b != null && e != null) runCatching { Blend.apply(b, e, source, skill) }.getOrDefault(b) else b
    }

    fun changeSource(s: String) {
        source = s
        prefs.source = s
        recompute()
        redrawWidget()
    }

    fun setPro(on: Boolean) {
        proMode = on
        prefs.proMode = on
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

    private fun redrawWidget() {
        viewModelScope.launch(Dispatchers.IO) { WeatherWidget.updateAll(getApplication()) }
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

    private fun friendly(e: Exception): String {
        val m = e.message ?: ""
        return when {
            m.contains("overloaded", true) -> "Il servizio meteo è momentaneamente sovraccarico. Riprova tra poco."
            e is java.net.UnknownHostException -> "Nessuna connessione a Internet."
            e is java.net.SocketTimeoutException -> "Il server non risponde. Riprova."
            else -> "Impossibile aggiornare: $m"
        }
    }

    companion object {
        val ROMA = Place("Roma", "Lazio", "Italia", 41.8933, 12.4829)
    }
}
