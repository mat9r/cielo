package it.cielo.meteo.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.cielo.meteo.data.RadarApi
import it.cielo.meteo.data.RadarFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Immagini del radar in memoria: solo mentre la schermata è aperta (ogni immagine occupa quasi 2 MB). */
class RadarState(private val ctx: Context, private val scope: CoroutineScope) {
    private val api = RadarApi(ctx)
    private var job: Job? = null

    /** Dalla più vecchia alla più recente. */
    var frames by mutableStateOf<List<RadarFrame>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var history by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    /** Con la connessione a consumo l'ultima ora si scarica solo se richiesta. */
    private val metered get() = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    fun load() {
        job?.cancel()
        job = scope.launch {
            loading = true
            error = null
            try {
                val t = api.latest()
                if (frames.none { it.time == t }) {
                    val f = api.frame(t)
                    frames = (frames.filter { t - it.time <= HISTORY_MIN * 60_000L } + f).sortedBy { it.time }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (e is java.net.UnknownHostException) "Nessuna connessione a Internet." else "Il radar della Protezione Civile non risponde. Riprova tra poco."
            }
            loading = false
            if (error == null && (history || !metered)) past()
            runCatching { api.clean() }
        }
    }

    fun loadHistory() {
        if (history) return
        history = true
        load()
    }

    private suspend fun past() {
        history = true
        val t = frames.lastOrNull()?.time ?: return
        for (m in STEP_MIN..HISTORY_MIN step STEP_MIN) {
            val at = t - m * 60_000L
            // Un'immagine può mancare: si va avanti con le altre.
            if (frames.any { it.time == at }) continue
            val f = try { api.frame(at) } catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
            frames = (frames + f).sortedBy { it.time }
        }
    }

    fun close() {
        job?.cancel()
        frames = emptyList()
        loading = false
        history = false
        error = null
    }

    companion object {
        const val STEP_MIN = 10
        const val HISTORY_MIN = 60
    }
}
