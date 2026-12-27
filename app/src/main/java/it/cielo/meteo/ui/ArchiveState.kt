package it.cielo.meteo.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.cielo.meteo.data.Archive
import it.cielo.meteo.data.Errors
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.WeatherApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** I dati della sezione "Archivio". Si scaricano solo quando la si apre: sono tanti e pesano sul limite del servizio gratuito. */
class ArchiveState(private val api: WeatherApi, private val scope: CoroutineScope) {
    /** Una località guardata solo qui; null = quella aperta. */
    var picked by mutableStateOf<Place?>(null); private set
    var data by mutableStateOf<Archive?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    /** Il servizio ha chiesto di aspettare: si riprova da soli. */
    var waiting by mutableStateOf(false); private set
    private var shown: Place? = null
    private var job: Job? = null

    fun load(open: Place) {
        val p = picked ?: open
        val same = shown?.let { it.key == p.key && it.km(p) <= 3 } == true
        if (same && job?.isActive == true) return
        if (!same) data = null
        shown = p
        error = null
        waiting = false
        job?.cancel()
        job = scope.launch {
            repeat(2) { attempt ->
                try {
                    // Prima quello salvato, che si vede subito; poi eventualmente i giorni nuovi.
                    if (data == null) data = api.cachedArchive(p)?.let { calc(it) }
                    data = calc(api.archive(p, data))
                    waiting = false
                    return@launch
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (attempt == 0 && e.message.orEmpty().contains("minutely", true)) { waiting = data == null; delay(65_000) }
                    else { waiting = false; if (data == null) error = friendly(e); return@launch }
                }
            }
        }
    }

    private suspend fun calc(a: Archive) = withContext(Dispatchers.Default) { a.warm() }

    private fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        return if (m.contains("daily", true) && m.contains("limit exceeded", true)) "Il servizio meteo gratuito ha raggiunto il limite di richieste di oggi. L'archivio si potrà scaricare domani."
        else Errors.friendly(e).replace("ad aggiornare le previsioni", "a scaricare l'archivio")
    }

    fun pick(p: Place?, open: Place) { picked = p; load(open) }
}
