package it.cielo.meteo.data

import org.json.JSONException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Traduce gli errori di rete e dei servizi in frasi per chi usa l'app: mai testo tecnico o in inglese. */
object Errors {
    fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("limit exceeded", true) -> when {
                m.contains("daily", true) || m.contains("monthly", true) ->
                    "Il servizio meteo gratuito ha raggiunto il limite di richieste di oggi. Riproverò da solo; al più tardi domani torna tutto normale."
                else -> "Troppe richieste in poco tempo al servizio meteo. Riprova tra qualche minuto."
            }
            m.contains("overloaded", true) -> "Il servizio meteo è momentaneamente sovraccarico. Riprova tra poco."
            e is UnknownHostException || e is ConnectException -> "Nessuna connessione a Internet."
            e is SocketTimeoutException || m.contains("timeout", true) -> "Il servizio meteo non risponde. Riprova tra poco."
            e is SSLException -> "Connessione sicura non riuscita. Controlla data e ora del telefono e la rete Wi-Fi."
            e is SocketException -> "La connessione si è interrotta. Riprova."
            e is JSONException || Regex("\\((5\\d\\d)\\)").containsMatchIn(m) -> "Il servizio meteo ha un problema temporaneo. Riprova tra poco."
            else -> "Non riesco ad aggiornare le previsioni. Riprova tra poco."
        }
    }
}
