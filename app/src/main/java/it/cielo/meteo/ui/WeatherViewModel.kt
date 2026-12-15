package it.cielo.meteo.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.cielo.meteo.data.AirQuality
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.ModelComparison
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class WeatherViewModel(app: Application) : AndroidViewModel(app) {
    private val api = WeatherApi(app)
    private val prefs = Prefs(app)
    private val location = LocationHelper(app)

    var places by mutableStateOf(prefs.places); private set
    var gpsPlace by mutableStateOf(prefs.lastGps); private set
    var useGps by mutableStateOf(prefs.useGps); private set
    var selected by mutableStateOf<Place?>(null); private set

    var forecast by mutableStateOf<Forecast?>(null); private set
    var air by mutableStateOf<AirQuality?>(null); private set
    var models by mutableStateOf<ModelComparison?>(null); private set
    var loading by mutableStateOf(false); private set
    var locating by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    var proMode by mutableStateOf(prefs.proMode); private set
    var units by mutableStateOf(prefs.units); private set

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
    }

    /** Chiamato quando l'utente concede (o nega) il permesso di posizione. */
    fun onLocationPermission(granted: Boolean) {
        if (!granted) {
            if (selected == null) {
                // Nessuna posizione: parti da Roma finché l'utente non sceglie una città.
                select(places.firstOrNull() ?: Place("Roma", "Lazio", "Italia", 41.8933, 12.4829))
            }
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
                select(places.firstOrNull() ?: Place("Roma", "Lazio", "Italia", 41.8933, 12.4829))
            }
        }
    }

    fun select(place: Place) {
        selected = place
        prefs.selectedKey = place.key
        error = null
        if (forecast?.place?.key != place.key) {
            forecast = api.cachedForecast(place)
            air = null
            models = null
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
                forecast = api.forecast(place)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = friendly(e)
            }
            loading = false
            // Dati secondari: non bloccano la schermata principale.
            runCatching { air = api.airQuality(place) }
            if (proMode) loadModels()
        }
    }

    fun loadModels() {
        val place = selected ?: return
        if (models != null) return
        viewModelScope.launch { runCatching { models = api.models(place) } }
    }

    fun setPro(on: Boolean) {
        proMode = on
        prefs.proMode = on
        if (on) loadModels()
    }

    fun changeUnits(u: Units) {
        units = u
        prefs.units = u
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

    private fun friendly(e: Exception): String {
        val m = e.message ?: ""
        return when {
            m.contains("overloaded", true) -> "Il servizio meteo è momentaneamente sovraccarico. Riprova tra poco."
            e is java.net.UnknownHostException -> "Nessuna connessione a Internet."
            e is java.net.SocketTimeoutException -> "Il server non risponde. Riprova."
            else -> "Impossibile aggiornare: $m"
        }
    }
}
