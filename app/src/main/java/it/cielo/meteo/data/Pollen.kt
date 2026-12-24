package it.cielo.meteo.data

import java.time.LocalDate

/**
 * Pollini previsti da CAMS. Le classi (in granuli/m³, media del giorno) sono quelle della rete italiana POLLnet:
 * dicono quanto polline c'è nell'aria, non quanto darà fastidio a una persona.
 */
enum class Pollen(val label: String, val key: String, private val low: Double, private val mid: Double, private val high: Double) {
    GRASS("Graminacee", "grass_pollen", 0.5, 10.0, 30.0),
    OLIVE("Olivo", "olive_pollen", 0.5, 5.0, 25.0),
    BIRCH("Betulla", "birch_pollen", 0.5, 16.0, 50.0),
    ALDER("Ontano", "alder_pollen", 0.5, 16.0, 50.0),
    MUGWORT("Artemisia", "mugwort_pollen", 0.1, 5.0, 25.0),
    RAGWEED("Ambrosia", "ragweed_pollen", 0.1, 5.0, 25.0);

    enum class Amount(val label: String, val level: Level) { NONE("Assente", Level.GOOD), LOW("Bassa", Level.GOOD), MID("Media", Level.WARN), HIGH("Alta", Level.DANGER) }

    fun amount(v: Double): Amount = when { v >= high -> Amount.HIGH; v >= mid -> Amount.MID; v >= low -> Amount.LOW; else -> Amount.NONE }

    /** La classe di un giorno, dalla media delle ore previste (almeno mezza giornata). */
    fun on(air: AirQuality, day: LocalDate): Amount? {
        val h = air.hourly ?: return null
        val v = h.time.indices.filter { h.time[it].toLocalDate() == day }.mapNotNull { h.at(key, it) }
        return if (v.size < 12) null else amount(v.average())
    }

    companion object {
        fun of(names: Set<String>): List<Pollen> = values().filter { it.name in names }

        /** Testo della notifica per chi è allergico; null se oggi non c'è niente da segnalare. */
        fun warning(air: AirQuality, day: LocalDate, mine: List<Pollen>): String? = mine.mapNotNull { p -> p.on(air, day)?.let { p to it } }
            .filter { it.second >= Amount.MID }.sortedByDescending { it.second }.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { (p, a) -> "${p.label.lowercase()} (${a.label.lowercase()})" }
    }
}
