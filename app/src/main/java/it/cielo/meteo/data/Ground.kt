package it.cielo.meteo.data

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** L'ora di adesso nel posto della previsione. */
private fun here(o: JSONObject): () -> LocalDateTime {
    val zone = runCatching { ZoneId.of(o.getString("timezone")) }.getOrDefault(ZoneId.systemDefault())
    return { LocalDateTime.now(zone).truncatedTo(ChronoUnit.HOURS) }
}

/** Il mare in un giorno: onda più alta e quando, acqua media. */
class SeaDay(val date: LocalDate, val wave: Double?, val at: LocalDateTime?, val period: Double?, val from: Double?, val water: Double?)

/** La neve in un giorno: centimetri previsti (dal modello che ne vede meno a quello che ne vede di più), temperature e zero termico. */
class SnowDay(val date: LocalDate, val fall: Pair<Double, Double>?, val min: Double?, val max: Double?, val freezing: Pair<Double, Double>?, val gust: Double?)

/** Vento a riva: il servizio del mare non lo dà. */
class Shore(private val h: HourlySeries) {
    fun wind(t: LocalDateTime) = h.value("wind_speed_10m", t)
    fun gust(t: LocalDateTime) = h.value("wind_gusts_10m", t)
    fun from(t: LocalDateTime) = h.value("wind_direction_10m", t)

    companion object {
        val VARS = listOf("wind_speed_10m", "wind_gusts_10m", "wind_direction_10m")
        fun parse(o: JSONObject) = Shore(ForecastParser.hourly(o.getJSONObject("hourly")))
    }
}

/** Onde e acqua del punto di mare più vicino, a [km] di distanza. */
class Sea(val km: Double, private val h: HourlySeries, val now: () -> LocalDateTime = { LocalDateTime.now().truncatedTo(ChronoUnit.HOURS) }) {
    val times get() = h.time
    /** Altezza delle onde in metri. */
    fun wave(t: LocalDateTime) = h.value("wave_height", t)
    fun water(t: LocalDateTime) = h.value("sea_surface_temperature", t)
    /** Secondi tra un'onda e l'altra. */
    fun period(t: LocalDateTime) = h.value("wave_period", t)
    /** Da dove vengono le onde, in gradi. */
    fun from(t: LocalDateTime) = h.value("wave_direction", t)
    /** L'onda lunga, nata lontano: resta anche quando il vento è calato. */
    fun swell(t: LocalDateTime) = h.value("swell_wave_height", t)

    /** Un giorno per riga; di oggi si contano solo le ore che restano. */
    fun days(now: LocalDateTime): List<SeaDay> = h.time.filter { it >= now }.groupBy { it.toLocalDate() }.map { (d, l) ->
        val top = l.filter { wave(it) != null }.maxByOrNull { wave(it)!! }
        SeaDay(d, top?.let(::wave), top, top?.let(::period), top?.let(::from), l.mapNotNull(::water).takeIf { it.isNotEmpty() }?.average())
    }.filter { it.wave != null || it.water != null }

    companion object {
        val VARS = listOf("wave_height", "wave_direction", "wave_period", "swell_wave_height", "sea_surface_temperature")

        /** Lo stato del mare secondo la scala Douglas, quella dei bollettini. */
        fun words(m: Double): String = when {
            m < 0.1 -> "calmo"; m < 0.5 -> "poco mosso"; m < 1.25 -> "mosso"; m < 2.5 -> "molto mosso"
            m < 4 -> "agitato"; m < 6 -> "molto agitato"; else -> "grosso"
        }

        fun level(m: Double): Level = when { m < 0.5 -> Level.GOOD; m < 1.25 -> Level.INFO; m < 2.5 -> Level.WARN; else -> Level.DANGER }

        /** null = in quel punto non c'è mare vicino. */
        fun parse(p: Place, o: JSONObject): Sea? {
            val h = ForecastParser.hourly(o.getJSONObject("hourly"))
            if (!h.has("wave_height") && !h.has("sea_surface_temperature")) return null
            return Sea(p.km(o.getDouble("latitude"), o.getDouble("longitude")), h, here(o))
        }
    }
}

/**
 * Il tempo sulla neve. Temperatura, pioggia e neve fresca sono portate alla quota [altitude]; la neve a terra invece è
 * quella media della zona per ogni modello, perché i modelli non la calcolano quota per quota.
 */
class Snow(
    val altitude: Int, val chosen: Boolean, private val h: HourlySeries,
    val now: () -> LocalDateTime = { LocalDateTime.now().truncatedTo(ChronoUnit.HOURS) },
) {
    val times get() = h.time
    fun temp(t: LocalDateTime) = first("temperature_2m", t)
    fun feels(t: LocalDateTime) = first("apparent_temperature", t)

    private fun first(name: String, t: LocalDateTime) = MODELS.firstNotNullOfOrNull { h.value("${name}_$it", t) }
    private fun all(name: String, t: LocalDateTime) = MODELS.mapNotNull { h.value("${name}_$it", t) }

    /** Centimetri a terra, dal modello che ne vede meno a quello che ne vede di più. */
    fun depth(t: LocalDateTime): Pair<Int, Int>? = all("snow_depth", t).map { Math.round(it * 100).toInt() }.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }

    /** Centimetri caduti nelle 48 ore prima di [t]: media dei modelli. */
    fun fresh(t: LocalDateTime): Double? = MODELS.mapNotNull { m ->
        (1..48).mapNotNull { h.value("snowfall_$m", t.minusHours(it.toLong())) }.takeIf { it.size >= 40 }?.sum()
    }.takeIf { it.isNotEmpty() }?.average()

    /** A che altezza si va sotto zero. */
    fun freezing(t: LocalDateTime) = first("freezing_level_height", t)
    fun gust(t: LocalDateTime) = first("wind_gusts_10m", t)
    /** Centimetri nell'ora: media dei modelli. */
    fun fall(t: LocalDateTime) = all("snowfall", t).takeIf { it.isNotEmpty() }?.average()

    /** Un giorno per riga; di oggi si contano solo le ore che restano. */
    fun days(now: LocalDateTime): List<SnowDay> = h.time.filter { it >= now }.groupBy { it.toLocalDate() }.map { (d, l) ->
        // Un modello che si ferma a metà giornata vedrebbe meno neve solo per quello: non conta (l'ultima ora di tutte manca sempre).
        val sums = MODELS.mapNotNull { m -> l.mapNotNull { h.value("snowfall_$m", it) }.takeIf { it.size >= l.size - 1 }?.sum() }
        val t = l.mapNotNull(::temp); val z = l.mapNotNull(::freezing)
        SnowDay(
            d, sums.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }, t.minOrNull(), t.maxOrNull(),
            z.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }, l.mapNotNull(::gust).maxOrNull(),
        )
    }.filter { it.max != null }

    /** In quell'ora cade neve (true), pioggia (false) o niente (null)? */
    fun falling(t: LocalDateTime): Boolean? = when {
        all("snowfall", t).any { it >= 0.1 } -> true
        all("precipitation", t).any { it >= 0.2 } -> false
        else -> null
    }

    companion object {
        /** Quelli che danno anche la neve a terra; il primo vale per la temperatura. */
        val MODELS = listOf("best_match", "ecmwf_ifs025", "italia_meteo_arpae_icon_2i")
        val VARS = listOf("temperature_2m", "apparent_temperature", "precipitation", "snowfall", "snow_depth", "freezing_level_height", "wind_gusts_10m")

        fun parse(altitude: Int?, o: JSONObject): Snow =
            Snow(altitude ?: Math.round(o.optDouble("elevation", 0.0)).toInt(), altitude != null, ForecastParser.hourly(o.getJSONObject("hourly")), here(o))
    }
}

/** Mare e neve della località aperta, per "Quando mi conviene?". */
class Ground(val sea: Sea? = null, val noSea: Boolean = false, val snow: Snow? = null)
