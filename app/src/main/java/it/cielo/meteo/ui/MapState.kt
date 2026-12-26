package it.cielo.meteo.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.cielo.meteo.data.MapApi
import it.cielo.meteo.data.MapHour
import it.cielo.meteo.data.MapLayer
import it.cielo.meteo.data.MapModel
import it.cielo.meteo.data.MapRun
import it.cielo.meteo.data.PointDays
import it.cielo.meteo.data.RadarFrame
import it.cielo.meteo.data.WeatherApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/** Un momento del cursore: un'immagine del radar, già misurata, oppure un'ora prevista. */
class Slot(val time: Long, val frame: RadarFrame? = null)

/** Quello che serve alla mappa meteo; i dati pesanti restano in memoria solo mentre è aperta. */
class MapState(private val ctx: Context, private val scope: CoroutineScope, private val api: MapApi = MapApi(ctx)) {
    val radar = RadarState(ctx, scope)
    var layer by mutableStateOf(MapLayer.RAIN)
    /** Vento e linee della pressione disegnati sopra agli altri livelli. */
    var wind by mutableStateOf(false)
    var lines by mutableStateOf(false)
    /** Il livello con cui è stata aperta. */
    var start = MapLayer.RAIN; private set

    fun open(l: MapLayer) { start = l; layer = l }

    var runs by mutableStateOf<Map<MapModel, MapRun>>(emptyMap()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var job: Job? = null
    private var ahead: Job? = null

    private val memory = object : LinkedHashMap<Pair<MapLayer, Long>, MapHour>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<MapLayer, Long>, MapHour>) = size > 9
    }

    /** Con la connessione a consumo la riproduzione salta alcune ore. */
    val metered get() = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    fun load() {
        if (layer == MapLayer.RAIN) radar.load()
        val model = layer.model
        job?.cancel()
        job = scope.launch {
            error = null
            try {
                runs = runs + (model to api.run(model))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (model !in runs) error = friendly(e)
            }
            runCatching { api.clean() }
        }
    }

    /** I momenti che si possono scegliere, dal più vecchio. */
    fun slots(l: MapLayer, now: Long): List<Slot> {
        val measured = if (l == MapLayer.RAIN) radar.frames.map { Slot(it.time, it) } else emptyList()
        val times = runs[l.model]?.times.orEmpty()
        // La prima ora prevista è quella in corso; per la pioggia, la prima dopo l'ultima immagine del radar.
        val from = measured.lastOrNull()?.time ?: ((times.lastOrNull { it <= now } ?: 0L) - 1)
        return measured + times.filter { it > from && it <= now + l.model.hours * 3600_000L }.map { Slot(it) }
    }

    /** La mappa di quell'ora, o null se non si riesce ad averla. */
    suspend fun hour(l: MapLayer, t: Long): MapHour? {
        memory[l to t]?.let { error = null; return it }
        val run = runs[l.model] ?: return null
        loading = true
        return try {
            api.hour(run, l, t).also { memory[l to t] = it; error = null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = friendly(e)
            null
        } finally {
            loading = false
        }
    }

    /** Vento o pressione all'ora più vicina a [t], da disegnare sopra; se non ci sono si vede la mappa senza. */
    suspend fun over(l: MapLayer, t: Long): MapHour? = try {
        val run = runs[l.model] ?: api.run(l.model).also { runs = runs + (l.model to it) }
        val at = run.times.minByOrNull { kotlin.math.abs(it - t) }?.takeIf { kotlin.math.abs(it - t) <= 90 * 60_000L }
        at?.let { memory[l to it] ?: api.hour(run, l, it).also { h -> memory[l to it] = h } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private val days by lazy { WeatherApi(ctx) }
    suspend fun point(lat: Double, lon: Double, l: MapLayer): PointDays = days.point(lat, lon, l)

    /** Durante la riproduzione l'ora dopo si scarica in anticipo. */
    fun prepare(l: MapLayer, t: Long) {
        val run = runs[l.model] ?: return
        if (memory.containsKey(l to t) || ahead?.isActive == true) return
        ahead = scope.launch {
            try { memory[l to t] = api.hour(run, l, t) } catch (e: CancellationException) { throw e } catch (e: Exception) { /* ci riprova la schermata */ }
        }
    }

    private fun friendly(e: Exception) = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException -> "Nessuna connessione a Internet."
        is IOException -> "Questa mappa non è disponibile adesso. Riprova tra poco."
        else -> "Questa mappa ha un problema. Riprova tra poco."
    }

    fun close() {
        job?.cancel()
        ahead?.cancel()
        radar.close()
        memory.clear()
        loading = false
        error = null
    }
}
