package it.cielo.meteo.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Quello che il radar dice per una località: l'immagine di [time] e dove sta andando la pioggia. */
class RadarView(val time: Long, val outlook: Nowcast.Outlook, val arrival: Nowcast.Arrival?)

/**
 * La pioggia delle prossime ore in una cosa sola: finché ci arriva parla il radar, poi la previsione.
 * [text] dice quando comincia, smette o riprende.
 */
class NextRain(val from: LocalDateTime, val bars: List<Bar>, val text: String, val note: String?) {
    /** [level] da 0 a 7 come [RainLevel]; [sure] da 0 a 1. */
    class Bar(val start: LocalDateTime, val end: LocalDateTime, val level: Double, val sure: Double, val radar: Boolean)

    companion object {
        const val HOURS = 6L
        /** Fin dove ci si fida del radar, in minuti dall'immagine. */
        private const val REACH = Nowcast.MAX_MIN
        private val hm = DateTimeFormatter.ofPattern("H:mm")

        /** Da mm in un'ora alla scala da 0 a 7. */
        fun level(mm: Double): Double {
            val l = RainLevel.values()
            val k = l.indexOfLast { mm.toFloat() >= it.from }
            if (k < 0) return 0.0
            val top = l.getOrNull(k + 1)?.from ?: return l.size.toDouble()
            return k + 1 + (mm - l[k].from) / (top - l[k].from)
        }

        /** null = nelle prossime ore non c'è pioggia di cui parlare. */
        fun of(f: Forecast, radar: RadarView?, now: LocalDateTime): NextRain? {
            val h = f.hourly
            val zone = runCatching { ZoneId.of(f.timezone) }.getOrDefault(ZoneId.systemDefault())
            fun at(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
            val view = radar?.takeIf { ChronoUnit.MINUTES.between(at(it.time), now) in -5..25 }
            val from = now.truncatedTo(ChronoUnit.HOURS).plusMinutes(now.minute / 5 * 5L)
            val end = from.plusHours(HOURS)
            val seen = view?.let { at(it.time).plusMinutes(REACH.toLong()) }?.takeIf { it > from } ?: from

            // Le ore della previsione dopo il punto in cui smette di parlare il radar.
            val i0 = h.time.indexOfLast { it <= now }
            if (i0 < 0) return null
            val later = (i0 until h.time.size).filter { h.time[it] < end && h.time[it].plusHours(1) > seen }
            fun wet(i: Int) = h.isWet(i)
            fun isSnow(i: Int) = WeatherCodes.sky(h.at("weather_code", i)?.toInt()) == Sky.SNOW
            fun clock(t: LocalDateTime) = t.plusSeconds(150).let { it.withMinute(it.minute / 5 * 5).withSecond(0) }.format(hm)

            val bars = ArrayList<Bar>()
            if (view != null) view.outlook.steps.forEachIndexed { k, v ->
                val e = at(view.time).plusMinutes(5L * (k + 1)); val s = e.minusMinutes(5)
                if (e > from && s < seen) bars += Bar(maxOf(s, from), e, v, 1.0, true)
            }
            for (i in later) {
                val p = (h.at("precipitation_probability", i) ?: 0.0) / 100
                val mm = h.at("precipitation", i) ?: 0.0
                if (p >= 0.15 && mm >= 0.1) bars += Bar(maxOf(h.time[i], seen), minOf(h.time[i].plusHours(1), end), level(mm), p.coerceAtMost(1.0), false)
            }

            val raining = view?.outlook?.raining ?: (wet(i0) && (f.cur("precipitation") ?: 1.0) >= 0.1)
            val first = later.firstOrNull(::wet)
            if (!raining && view?.arrival == null && first == null) return null
            val snow = isSnow(first ?: i0)
            val rain = if (snow) "neve" else "pioggia"; val rains = if (snow) "Nevica" else "Piove"
            /** L'ora in cui finisce una fila di ore bagnate che comincia da [i]; null = va oltre quello che si vede. */
            fun dryAfter(i: Int): LocalDateTime? = (i until minOf(i0 + 13, h.time.size)).firstOrNull { !wet(it) }?.let { h.time[it] }

            val text = if (raining) {
                val stop = view?.outlook?.ends?.let { at(view.time).plusMinutes(it.toLong()) }
                if (stop != null) {
                    // Fino a mezz'ora l'orario è giusto tre volte su quattro, dopo una su due (NewsTest.rainEndsOnRealRadar).
                    val said = if (stop <= now.plusMinutes(4)) "Sta smettendo di ${if (snow) "nevicare" else "piovere"}" else "${if (view.outlook.ends <= 30) "Smette" else "Potrebbe smettere"} verso le ${clock(stop)}"
                    val back = (i0 until h.time.size).firstOrNull { h.time[it] > now && h.time[it] >= stop.minusMinutes(20) && h.time[it] < end && wet(it) }?.let { h.time[it] }
                    said + when {
                        back == null -> ", poi niente $rain almeno fino alle ${end.hour}."
                        back < stop.plusMinutes(60) -> ", ma dovrebbe essere solo una pausa."
                        else -> ", riprende verso le ${back.hour}."
                    }
                } else {
                    val dry = later.firstOrNull()?.takeIf(::wet)?.let(::dryAfter)
                    when {
                        first == null || later.firstOrNull()?.let(::wet) != true -> "$rains, e per ora non sembra smettere."
                        dry == null -> "$rains, e continua per molte ore."
                        else -> "$rains ancora, fin verso le ${dry.hour}."
                    }
                }
            } else {
                val a = view?.arrival
                if (a != null) {
                    val t = at(view.time).plusMinutes(a.minutes.toLong())
                    val what = if (snow) "neve" else a.level.words
                    val said = (if (a.sure) "$what in arrivo" else "possibile $what").replaceFirstChar { it.uppercase() } + if (t <= now.plusMinutes(4)) " da un momento all'altro" else " verso le ${clock(t)}"
                    val dry = later.firstOrNull { h.time[it].plusHours(1) > t && wet(it) }?.let(::dryAfter)
                    said + if (dry != null && dry > t.plusMinutes(30)) ", fin verso le ${dry.hour}." else "."
                } else {
                    val s = maxOf(h.time[first!!], seen); val dry = dryAfter(first)
                    val p = "%.0f%%".format(h.at("precipitation_probability", first))
                    (if (s <= now.plusMinutes(5)) "Possibile $rain in quest'ora" else if (s == h.time[first]) "${rain.replaceFirstChar { it.uppercase() }} dalle ${s.hour}" else "Possibile $rain tra meno di un'ora") +
                        (if (dry != null) " alle ${dry.hour}" else " in poi").takeIf { s == h.time[first] && s > now }.orEmpty() + ", probabilità $p."
                }
            }
            val note = when {
                view == null -> null
                !raining && view.arrival?.sure == false -> "L'arrivo dal radar è incerto: succede circa una volta su due."
                raining && view.outlook.ends?.let { it > 30 } == true -> "Oltre la mezz'ora l'orario è incerto."
                else -> null
            }
            return NextRain(from, bars, text, note)
        }
    }
}
