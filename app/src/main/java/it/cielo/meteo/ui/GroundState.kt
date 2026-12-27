package it.cielo.meteo.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.cielo.meteo.data.Errors
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Sea
import it.cielo.meteo.data.Shore
import it.cielo.meteo.data.Snow
import it.cielo.meteo.data.WeatherApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** I dati di "Mare e neve": la spiaggia e la montagna si scelgono a parte, senza cambiare la località aperta. */
class GroundState(private val api: WeatherApi, private val prefs: Prefs, private val scope: CoroutineScope, private val changed: () -> Unit = {}) {
    /** null = la località aperta. */
    var seaPlace by mutableStateOf(prefs.seaPlace); private set
    var snowPlace by mutableStateOf(prefs.snowPlace); private set
    val chosen: Boolean get() = seaPlace != null || snowPlace != null

    class SeaData(val place: Place, val sea: Sea?)
    class SnowData(val place: Place, val snow: Snow)

    var sea by mutableStateOf<SeaData?>(null); private set
    var wind by mutableStateOf<Shore?>(null); private set
    var snow by mutableStateOf<SnowData?>(null); private set
    var seaError by mutableStateOf<String?>(null); private set
    var snowError by mutableStateOf<String?>(null); private set
    private var seaJob: Job? = null
    private var snowJob: Job? = null

    /** All'apertura dell'app si scarica solo quello che interessa di sicuro: i posti scelti apposta. */
    fun home(open: Place, alt: Int?) {
        if (seaPlace != null) loadSea(open) else if (sea?.place?.key != open.key) sea = null
        if (snowPlace != null) loadSnow(open, alt) else if (snow?.place?.key != open.key) snow = null
    }

    fun loadSea(open: Place) {
        val p = seaPlace ?: open
        if (moved(sea?.place, p)) { sea = null; wind = null }
        seaError = null
        seaJob?.cancel()
        seaJob = scope.launch {
            launch { try { wind = api.shore(p) } catch (e: CancellationException) { throw e } catch (e: Exception) { wind = null } }
            try { sea = SeaData(p, api.sea(p)); changed() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (sea == null) seaError = Errors.friendly(e) }
        }
    }

    fun loadSnow(open: Place, alt: Int?) {
        val p = snowPlace ?: open
        // La neve di un altro posto o di un'altra quota non vale: meglio niente che un numero sbagliato.
        if (moved(snow?.place, p) || snow?.snow?.let { it.chosen != (alt != null) || (alt != null && it.altitude != alt) } == true) snow = null
        snowError = null
        snowJob?.cancel()
        snowJob = scope.launch {
            try { snow = SnowData(p, api.snow(p, alt)); changed() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (snow == null) snowError = Errors.friendly(e) }
        }
    }

    /** "Posizione attuale" ha sempre la stessa chiave, ma può essere un altro posto. */
    private fun moved(a: Place?, b: Place) = a == null || a.key != b.key || a.km(b) > 3

    fun pickSea(p: Place?, open: Place) {
        seaPlace = p?.fixed()
        prefs.seaPlace = seaPlace
        loadSea(open)
    }

    fun pickSnow(p: Place?, open: Place, alt: Int?) {
        snowPlace = p?.fixed()
        prefs.snowPlace = snowPlace
        loadSnow(open, alt)
    }

    /** La posizione attuale scelta come spiaggia resta quel posto, anche se poi ci si sposta. */
    private fun Place.fixed() = if (isGps) copy(isGps = false) else this
}
