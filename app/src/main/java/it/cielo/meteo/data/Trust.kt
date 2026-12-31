package it.cielo.meteo.data

import java.time.LocalDate

/** Affidabilità della previsione di un giorno, detta in parole semplici. */
enum class Trust(val label: String, val explanation: String) {
    HIGH("Sicura", "Le fonti sono d'accordo: puoi farci affidamento."),
    MEDIUM("Probabile", "Le fonti sono abbastanza d'accordo: qualche dettaglio può cambiare."),
    LOW("Incerta", "Le fonti non sono d'accordo: ricontrolla più avanti."),
}

/**
 * Più le fonti sono d'accordo, più la previsione è affidabile. Soglie scelte su aeroporti italiani nel 2026:
 * conta soprattutto l'accordo sulla pioggia. Con "Sicura" pioggia/asciutto è giusto il 99% delle volte per
 * domani e il 96% a 5 giorni, con "Incerta" il 72% e il 62%. La distanza tra le temperature dice meno,
 * perciò pesa solo quando è grande.
 */
object Trusts {
    fun ofDay(ens: Ensemble, date: LocalDate): Trust? {
        val idx = ens.time.indices.filter { ens.time[it].toLocalDate() == date }
        val highs = ArrayList<Double>()
        val rains = ArrayList<Double>()
        for (m in ens.members) {
            val t = idx.mapNotNull { m.at("temperature_2m", it) }
            if (t.size >= 18) highs += t.max()
            val p = idx.mapNotNull { m.at("precipitation", it) }
            if (p.size >= 18) rains += p.sum()
        }
        if (highs.size < 4) return null
        return of(Blend.stdDev(highs)!!, if (rains.size < 4) null else rains.count { it >= 1.0 }.toDouble() / rains.size)
    }

    /** [spread] = quanto differiscono le massime; [wetShare] = quota di fonti che vedono almeno 1 mm. */
    fun of(spread: Double, wetShare: Double?): Trust {
        // 0 = tutte asciutte o tutte bagnate, 0.5 = divise a metà
        val split = wetShare?.let { minOf(it, 1 - it) } ?: 0.0
        return when {
            split > 0.30 || spread > 3.0 -> Trust.LOW
            split > 0.05 || spread > 2.2 -> Trust.MEDIUM
            else -> Trust.HIGH
        }
    }
}

/** Quanto si allargano le fonti sulla massima di un giorno. */
object DaySpread {
    /** La massima più bassa e la più alta; null con meno di due fonti che coprono tutto il giorno. */
    fun max(e: Ensemble?, day: java.time.LocalDate): Pair<Double, Double>? {
        val at = e?.time?.indices?.filter { e.time[it].toLocalDate() == day }.orEmpty()
        if (e == null || at.size < 23) return null
        val tops = e.members.mapNotNull { m -> at.mapNotNull { m.at("temperature_2m", it) }.takeIf { it.size >= at.size - 1 }?.max() }
        return if (tops.size < 2) null else tops.min() to tops.max()
    }
}
