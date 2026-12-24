package it.cielo.meteo.data

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** Due località a confronto, giorno per giorno. */
object Compare {
    data class Row(val date: LocalDate, val a: Int, val b: Int)

    /** I giorni presenti in tutte e due, con la loro posizione. */
    fun rows(a: Forecast, b: Forecast): List<Row> = a.daily.date.mapIndexedNotNull { i, d -> b.daily.date.indexOf(d).takeIf { it >= 0 }?.let { Row(d, i, it) } }

    /** Il prossimo fine settimana (o quello in corso), se le previsioni ci arrivano. */
    fun weekend(rows: List<Row>): List<Row> {
        val s = rows.firstOrNull { it.date.dayOfWeek == DayOfWeek.SATURDAY || it.date.dayOfWeek == DayOfWeek.SUNDAY } ?: return emptyList()
        return rows.filter { it.date == s.date || (s.date.dayOfWeek == DayOfWeek.SATURDAY && it.date == s.date.plusDays(1)) }
    }

    /** Le differenze che contano, a parole. Non dice "meglio": c'è chi cerca il caldo e chi la neve. */
    fun words(a: Forecast, b: Forecast, rows: List<Row>, u: Units): String {
        if (rows.isEmpty()) return ""
        fun avg(f: Forecast, key: String, at: (Row) -> Int) = rows.mapNotNull { f.daily.at(key, at(it)) }.takeIf { it.size == rows.size }?.average()
        val out = ArrayList<String>()
        val pa = avg(a, "precipitation_probability_max") { it.a }; val pb = avg(b, "precipitation_probability_max") { it.b }
        if (pa != null && pb != null) out += when {
            abs(pa - pb) < 15 -> if (maxOf(pa, pb) < 20) "pioggia poco probabile in entrambe" else "rischio di pioggia simile"
            else -> "pioggia meno probabile a ${(if (pa < pb) a else b).place.name} (%.0f%% contro %.0f%%)".format(minOf(pa, pb), maxOf(pa, pb))
        }
        val ta = avg(a, "temperature_2m_max") { it.a }; val tb = avg(b, "temperature_2m_max") { it.b }
        if (ta != null && tb != null) {
            val d = u.deltaT(abs(ta - tb)).roundToInt()
            out += if (d < 2) "temperature simili" else "più caldo a ${(if (ta > tb) a else b).place.name} di $d°"
        }
        val wa = avg(a, "wind_gusts_10m_max") { it.a }; val wb = avg(b, "wind_gusts_10m_max") { it.b }
        if (wa != null && wb != null && abs(wa - wb) >= 15 && maxOf(wa, wb) >= 40) out += "più vento a ${(if (wa > wb) a else b).place.name}"
        return out.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }
}
