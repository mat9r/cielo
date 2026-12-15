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
    val subtitle: String get() = listOfNotNull(region, country).filter { it.isNotBlank() }.joinToString(", ")
}

/** Serie oraria: tempi + valori per nome di variabile Open-Meteo (es. "temperature_2m"). */
class HourlySeries(
    val time: List<LocalDateTime>,
    private val data: Map<String, List<Double?>>,
) {
    operator fun get(name: String): List<Double?> = data[name] ?: List(time.size) { null }
    fun has(name: String) = data[name]?.any { it != null } == true
    fun at(name: String, index: Int): Double? = data[name]?.getOrNull(index)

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
) {
    fun cur(name: String): Double? = current[name]
    val nowIndex: Int get() = hourly.indexOf(currentTime)
}

data class AirQuality(
    val current: Map<String, Double?>,
    val hourly: HourlySeries?,
)

/** Confronto tra modelli numerici: per ogni modello, temperatura e precipitazione orarie. */
data class ModelComparison(
    val time: List<LocalDateTime>,
    val temperature: Map<WeatherModel, List<Double?>>,
    val precipitation: Map<WeatherModel, List<Double?>>,
)

enum class WeatherModel(val apiName: String, val label: String, val origin: String, val color: Long) {
    ECMWF("ecmwf_ifs025", "ECMWF IFS", "Centro europeo, 25 km", 0xFF4FC3F7),
    ICON("icon_seamless", "DWD ICON", "Germania, 2-11 km", 0xFFFFB74D),
    ICON2I("italia_meteo_arpae_icon_2i", "ICON-2I", "ItaliaMeteo/ARPAE, 2 km", 0xFF81C784),
    GFS("gfs_seamless", "NOAA GFS", "USA, 13-25 km", 0xFFE57373),
    ARPEGE("meteofrance_seamless", "Météo-France", "AROME/ARPEGE", 0xFFBA68C8),
    UKMO("ukmo_seamless", "UK Met Office", "UKV/Global", 0xFFFFF176),
}

enum class TempUnit(val label: String) { C("°C"), F("°F") }
enum class WindUnit(val label: String) { KMH("km/h"), MS("m/s"), KN("nodi"), BFT("Beaufort") }

data class Units(val temp: TempUnit = TempUnit.C, val wind: WindUnit = WindUnit.KMH) {
    fun t(c: Double?): String = if (c == null) "–" else "%.0f°".format(tc(c))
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
