package it.cielo.meteo.data

import java.time.LocalDate
import java.time.LocalDateTime

/** Una località salvata o trovata con la ricerca. */
data class Place(
    val name: String,
    val region: String?,
    val country: String?,
    val lat: Double,
    val lon: Double,
    val isGps: Boolean = false,
) {
    val key: String get() = if (isGps) "gps" else "%.3f,%.3f".format(lat, lon)

    /** Distanza in km, approssimata: basta per sapere se ci si è spostati. */
    fun km(la: Double, lo: Double): Double = Math.hypot((la - lat) * 111.2, (lo - lon) * 111.2 * Math.cos(Math.toRadians(lat)))
    fun km(o: Place): Double = km(o.lat, o.lon)
    val subtitle: String get() = listOfNotNull(region, country).filter { it.isNotBlank() }.joinToString(", ")
}

/** Un risultato della ricerca: [detail] distingue i comuni con lo stesso nome. */
data class SearchHit(val place: Place, val detail: String)

/** Il tempo in due parole, per l'elenco delle località. */
data class Brief(val temp: Double?, val code: Int?, val isDay: Boolean, val max: Double?, val min: Double?, val wind: Double? = null, val gust: Double? = null)

/** Serie oraria: tempi + valori per nome di variabile Open-Meteo (es. "temperature_2m"). */
class HourlySeries(
    val time: List<LocalDateTime>,
    private val data: Map<String, List<Double?>>,
) {
    operator fun get(name: String): List<Double?> = data[name] ?: List(time.size) { null }
    fun has(name: String) = data[name]?.any { it != null } == true
    fun withData(overrides: Map<String, List<Double?>>) = HourlySeries(time, data + overrides)
    fun at(name: String, index: Int): Double? = data[name]?.getOrNull(index)
    private val places by lazy { time.withIndex().associate { it.value to it.index } }
    /** Il valore a un'ora precisa: per le serie che non cominciano insieme alla previsione. */
    fun value(name: String, t: LocalDateTime): Double? = places[t]?.let { at(name, it) }

    /** Indice dell'ora corrente (o la più vicina precedente). */
    fun indexOf(now: LocalDateTime): Int {
        val i = time.indexOfLast { !it.isAfter(now) }
        return if (i < 0) 0 else i
    }
}

class DailySeries(
    val date: List<LocalDate>,
    val sunrise: List<LocalDateTime?>,
    val sunset: List<LocalDateTime?>,
    private val data: Map<String, List<Double?>>,
) {
    operator fun get(name: String): List<Double?> = data[name] ?: List(date.size) { null }
    fun at(name: String, index: Int): Double? = data[name]?.getOrNull(index)
    fun withData(overrides: Map<String, List<Double?>>) = DailySeries(date, sunrise, sunset, data + overrides)
    /** Senza i primi [k] giorni. */
    fun drop(k: Int) = DailySeries(date.drop(k), sunrise.drop(k), sunset.drop(k), data.mapValues { it.value.drop(k) })
}

data class Forecast(
    val place: Place,
    val currentTime: LocalDateTime,
    val current: Map<String, Double?>,
    val hourly: HourlySeries,
    val daily: DailySeries,
    val elevation: Double?,
    val timezone: String,
    val fetchedAtMillis: Long,
    val fromCache: Boolean = false,
    /** Da dove vengono le previsioni orarie e giornaliere mostrate. */
    val sourceLabel: String = "Open-Meteo (miglior modello)",
    val sourceCount: Int = 1,
    /** Quanto fidarsi, giorno per giorno (stesso ordine di [daily]); vuota se le fonti non sono arrivate. */
    val trust: List<Trust?> = emptyList(),
    /** Ora dell'immagine radar che ha visto piovere qui, se la previsione ne tiene conto: vedi [seenBy]. */
    val seenAt: Long? = null,
) {
    fun cur(name: String): Double? = current[name]
    val nowIndex: Int get() = hourly.indexOf(currentTime)
}

data class AirQuality(
    val current: Map<String, Double?>,
    val hourly: HourlySeries?,
)

/** Una fonte di previsione: un modello numerico (via Open-Meteo) o un servizio indipendente. */
data class Source(
    val id: String,
    val label: String,
    val origin: String,
    val color: Long,
    /** Ore massime da usare: oltre, alcuni modelli "seamless" ripetono ECMWF e lo conterebbero due volte. */
    val maxHours: Int? = null,
)

object Sources {
    const val METNO = "metno"
    val ALL = listOf(
        Source("ecmwf_ifs025", "ECMWF IFS", "Centro europeo · 25 km", 0xFF4FC3F7),
        Source("ecmwf_aifs025_single", "ECMWF AIFS", "Centro europeo · IA", 0xFF26C6DA),
        Source("icon_seamless", "DWD ICON", "Germania · 2-11 km", 0xFFFFB74D),
        Source("italia_meteo_arpae_icon_2i", "ICON-2I", "ItaliaMeteo/ARPAE · 2 km", 0xFF81C784),
        Source("meteoswiss_icon_seamless", "MeteoSwiss", "Svizzera · ICON-CH 1-2 km", 0xFFDCE775),
        Source("meteofrance_seamless", "Météo-France", "AROME/ARPEGE", 0xFFBA68C8),
        Source("ukmo_seamless", "UK Met Office", "UKV/Global", 0xFFFFF176),
        Source("knmi_seamless", "KNMI Harmonie", "Paesi Bassi · 5 km", 0xFFFF8A65, maxHours = 60),
        Source("dmi_seamless", "DMI Harmonie", "Danimarca · 2 km", 0xFFA1887F, maxHours = 60),
        Source("gfs_seamless", "NOAA GFS", "USA · 13-25 km", 0xFFEF5350),
        Source("gem_seamless", "GEM", "Canada · 15 km", 0xFF9575CD),
        Source("jma_seamless", "JMA", "Giappone · 55 km", 0xFFF06292),
        Source("cma_grapes_global", "CMA GRAPES", "Cina · 15 km", 0xFFAED581),
        Source(METNO, "MET Norway", "yr.no · servizio indipendente", 0xFF4DB6AC),
    )
    val MODELS = ALL.filter { it.id != METNO }
    fun byId(id: String) = ALL.firstOrNull { it.id == id }
}

/** Valori orari di una fonte, allineati alla griglia temporale dell'[Ensemble]. */
data class Member(val source: Source, val data: Map<String, List<Double?>>) {
    fun at(name: String, i: Int): Double? = data[name]?.getOrNull(i)
    fun has(name: String) = data[name]?.any { it != null } == true
}

/** Tutte le fonti disponibili per una località. */
data class Ensemble(val time: List<LocalDateTime>, val members: List<Member>, val fetchedAtMillis: Long) {
    fun values(name: String, i: Int): List<Double> = members.mapNotNull { it.at(name, i) }
    fun member(id: String) = members.firstOrNull { it.source.id == id }
    fun indexOf(t: LocalDateTime): Int = time.indexOf(t)
}

enum class TempUnit(val label: String) { C("°C"), F("°F") }
enum class WindUnit(val label: String) { KMH("km/h"), MS("m/s"), KN("nodi"), BFT("Beaufort") }

data class Units(val temp: TempUnit = TempUnit.C, val wind: WindUnit = WindUnit.KMH) {
    fun t(c: Double?): String = if (c == null) "–" else "${Math.round(tc(c))}°" // niente "-0°"
    fun t1(c: Double?): String = if (c == null) "–" else "%.1f°".format(tc(c))
    fun tc(c: Double): Double = if (temp == TempUnit.F) c * 9 / 5 + 32 else c
    fun deltaT(c: Double): Double = if (temp == TempUnit.F) c * 9 / 5 else c

    fun windValue(kmh: Double): Double = when (wind) {
        WindUnit.KMH -> kmh
        WindUnit.MS -> kmh / 3.6
        WindUnit.KN -> kmh / 1.852
        WindUnit.BFT -> beaufort(kmh).toDouble()
    }

    fun w(kmh: Double?): String {
        if (kmh == null) return "–"
        return when (wind) {
            WindUnit.BFT -> "${beaufort(kmh)} Bft"
            WindUnit.MS -> "%.1f m/s".format(windValue(kmh))
            else -> "%.0f %s".format(windValue(kmh), wind.label)
        }
    }

    fun wNum(kmh: Double?): String = when {
        kmh == null -> "–"
        wind == WindUnit.MS -> "%.1f".format(windValue(kmh))
        else -> "%.0f".format(windValue(kmh))
    }

    companion object {
        fun beaufort(kmh: Double): Int {
            val limits = doubleArrayOf(1.0, 6.0, 12.0, 20.0, 29.0, 39.0, 50.0, 62.0, 75.0, 89.0, 103.0, 118.0)
            return limits.indexOfFirst { kmh < it }.let { if (it < 0) 12 else it }
        }
    }
}
