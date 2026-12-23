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
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Prefs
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

    var places by mutableStateOf(prefs.places); private set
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

    var searchResults by mutableStateOf<List<Place>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    private var searchJob: Job? = null
    private var loadJob: Job? = null

    init {
        val key = prefs.selectedKey
        val initial = when {
            key == "gps" && useGps -> gpsPlace
            key != null -> places.firstOrNull { it.key == key }
            else -> null
        } ?: gpsPlace ?: places.firstOrNull()
        initial?.let { select(it) }
        viewModelScope.launch { updater.check() }
    }

    fun onLocationPermission(granted: Boolean) {
        if (!granted) {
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
                if (selected == null || selected?.isGps == true) select(p)
            } else if (selected == null) {
                error = "Posizione non disponibile: cerca una città."
                select(places.firstOrNull() ?: ROMA)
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
        if (!on && selected?.isGps == true) places.firstOrNull()?.let { select(it) }
    }

    fun addPlace(p: Place) {
        if (places.none { it.key == p.key }) {
            places = places + p
            prefs.places = places
        }
        select(p)
    }

    fun removePlace(p: Place) {
        places = places.filter { it.key != p.key }
        prefs.places = places
        if (homeKey == p.key) changeHome(null)
        if (selected?.key == p.key) (gpsPlace ?: places.firstOrNull())?.let { select(it) }
    }

    fun search(q: String) {
        searchJob?.cancel()
        if (q.length < 2) {
            searchResults = emptyList(); searching = false; return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            searching = true
            searchResults = runCatching { api.search(q) }.getOrDefault(emptyList())
            searching = false
        }
    }

    fun clearSearch() {
        searchJob?.cancel(); searchResults = emptyList(); searching = false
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
