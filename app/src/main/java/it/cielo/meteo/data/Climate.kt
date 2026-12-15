package it.cielo.meteo.data

import java.time.LocalDate
import kotlin.math.roundToInt

/** Statistiche climatiche di un giorno dell'anno (finestra di ±3 giorni sugli anni dell'archivio). */
data class ClimateDay(
    val tmaxMean: Double,
    val tminMean: Double,
    val tmaxP10: Double,
    val tmaxP90: Double,
    val tminP10: Double,
    val tminP90: Double,
    val recordMax: Double,
    val recordMaxYear: Int,
    val recordMin: Double,
    val recordMinYear: Int,
    /** Pioggia media al giorno (mm). */
    val precipMean: Double,
    /** Percentuale di giorni con almeno 1 mm. */
    val wetPct: Double,
)

/** Clima di una località: 366 giorni (29 febbraio compreso) calcolati sugli anni [fromYear]..[toYear]. */
class Climate(val fromYear: Int, val toYear: Int, val days: List<ClimateDay?>) {
    fun forDate(d: LocalDate): ClimateDay? = days.getOrNull(dayIndex(d))

    companion object {
        /** Indice 0..365 in un anno bisestile, così il 29 febbraio ha il suo posto. */
        fun dayIndex(d: LocalDate): Int = LocalDate.of(2000, d.monthValue, d.dayOfMonth).dayOfYear - 1
    }
}

object ClimateStats {
    /**
     * Calcola il clima dai dati giornalieri dell'archivio (ERA5).
     * Per ogni giorno dell'anno usa i giorni da -[window] a +[window] di tutti gli anni,
     * così la media è più stabile di quella di un solo giorno.
     */
    fun compute(
        dates: List<LocalDate>,
        tmax: List<Double?>,
        tmin: List<Double?>,
        precip: List<Double?>,
        window: Int = 3,
    ): Climate {
        data class Rec(val year: Int, val tmax: Double?, val tmin: Double?, val p: Double?)
        val buckets = Array(366) { ArrayList<Rec>() }
        dates.forEachIndexed { i, d -> buckets[Climate.dayIndex(d)] += Rec(d.year, tmax.getOrNull(i), tmin.getOrNull(i), precip.getOrNull(i)) }

        val days = (0 until 366).map { t ->
            val recs = (-window..window).flatMap { off -> buckets[((t + off) % 366 + 366) % 366] }
            val mx = recs.filter { it.tmax != null }
            val mn = recs.filter { it.tmin != null }
            if (mx.size < 10 || mn.size < 10) return@map null
            val ps = recs.mapNotNull { it.p }
            val maxRec = mx.maxBy { it.tmax!! }
            val minRec = mn.minBy { it.tmin!! }
            ClimateDay(
                tmaxMean = mx.map { it.tmax!! }.average(),
                tminMean = mn.map { it.tmin!! }.average(),
                tmaxP10 = percentile(mx.map { it.tmax!! }, 10.0),
                tmaxP90 = percentile(mx.map { it.tmax!! }, 90.0),
                tminP10 = percentile(mn.map { it.tmin!! }, 10.0),
                tminP90 = percentile(mn.map { it.tmin!! }, 90.0),
                recordMax = maxRec.tmax!!, recordMaxYear = maxRec.year,
                recordMin = minRec.tmin!!, recordMinYear = minRec.year,
                precipMean = if (ps.isEmpty()) 0.0 else ps.average(),
                wetPct = if (ps.isEmpty()) 0.0 else ps.count { it >= 1.0 } * 100.0 / ps.size,
            )
        }
        val years = dates.map { it.year }
        return Climate(years.minOrNull() ?: 0, years.maxOrNull() ?: 0, days)
    }

    fun percentile(values: List<Double>, p: Double): Double {
        val s = values.sorted()
        if (s.isEmpty()) return Double.NaN
        val pos = (p / 100) * (s.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)
    }

    /** Frase semplice: di quanto la previsione si discosta dalla norma. */
    fun anomalyText(deltaC: Double, u: Units): String {
        val d = u.deltaT(deltaC)
        val a = kotlin.math.abs(d).roundToInt()
        return when {
            a == 0 -> "nella norma"
            d > 0 -> "$a° sopra la media"
            else -> "$a° sotto la media"
        }
    }
}
