package it.cielo.meteo.data

import org.json.JSONObject
import java.time.LocalDateTime

/** Onde e acqua del punto di mare più vicino, a [km] di distanza. */
class Sea(val km: Double, private val h: HourlySeries) {
    /** Altezza delle onde in metri. */
    fun wave(t: LocalDateTime) = h.value("wave_height", t)
    fun water(t: LocalDateTime) = h.value("sea_surface_temperature", t)

    companion object {
        /** null = in quel punto non c'è mare vicino. */
        fun parse(p: Place, o: JSONObject): Sea? {
            val h = ForecastParser.hourly(o.getJSONObject("hourly"))
            if (!h.has("wave_height") && !h.has("sea_surface_temperature")) return null
            return Sea(p.km(o.getDouble("latitude"), o.getDouble("longitude")), h)
        }
    }
}

/**
 * Il tempo sulla neve. Temperatura, pioggia e neve fresca sono portate alla quota [altitude]; la neve a terra invece è
 * quella media della zona per ogni modello, perché i modelli non la calcolano quota per quota.
 */
class Snow(val altitude: Int, val chosen: Boolean, private val h: HourlySeries) {
    fun temp(t: LocalDateTime) = first("temperature_2m", t)
    fun feels(t: LocalDateTime) = first("apparent_temperature", t)

    private fun first(name: String, t: LocalDateTime) = MODELS.firstNotNullOfOrNull { h.value("${name}_$it", t) }
    private fun all(name: String, t: LocalDateTime) = MODELS.mapNotNull { h.value("${name}_$it", t) }

    /** Centimetri a terra, dal modello che ne vede meno a quello che ne vede di più. */
    fun depth(t: LocalDateTime): Pair<Int, Int>? = all("snow_depth", t).map { Math.round(it * 100).toInt() }.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }

    /** Centimetri caduti nelle 48 ore prima di [t]: media dei modelli. */
    fun fresh(t: LocalDateTime): Double? = MODELS.mapNotNull { m ->
        (0..47).mapNotNull { h.value("snowfall_$m", t.minusHours(it.toLong())) }.takeIf { it.size >= 40 }?.sum()
    }.takeIf { it.isNotEmpty() }?.average()

    /** In quell'ora cade neve (true), pioggia (false) o niente (null)? */
    fun falling(t: LocalDateTime): Boolean? = when {
        all("snowfall", t).any { it >= 0.1 } -> true
        all("precipitation", t).any { it >= 0.2 } -> false
        else -> null
    }

    companion object {
        /** Quelli che danno anche la neve a terra; il primo vale per la temperatura. */
        val MODELS = listOf("best_match", "ecmwf_ifs025", "italia_meteo_arpae_icon_2i")
        val VARS = listOf("temperature_2m", "apparent_temperature", "precipitation", "snowfall", "snow_depth")

        fun parse(altitude: Int?, o: JSONObject): Snow =
            Snow(altitude ?: Math.round(o.optDouble("elevation", 0.0)).toInt(), altitude != null, ForecastParser.hourly(o.getJSONObject("hourly")))
    }
}

/** Mare e neve della località aperta, per "Quando mi conviene?". */
class Ground(val sea: Sea? = null, val noSea: Boolean = false, val snow: Snow? = null)
