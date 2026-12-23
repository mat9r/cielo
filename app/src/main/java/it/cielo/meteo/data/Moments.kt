package it.cielo.meteo.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.exp
import kotlin.math.roundToInt

enum class Activity(val label: String, val icon: String, val minHours: Int, val maxHours: Int) {
    RUN("Correre", "🏃", 1, 3),
    LAUNDRY("Stendere i panni", "🧺", 3, 7),
    MOTO("Andare in moto", "🏍️", 2, 6),
    STARS("Guardare le stelle", "✨", 1, 5),
}

enum class Grade(val label: String, val level: Level) {
    GREAT("Ottimo", Level.GOOD),
    GOOD("Buono", Level.GOOD),
    FAIR("Così così", Level.WARN),
    BAD("Meglio di no", Level.DANGER);

    companion object {
        fun of(score: Int) = when { score >= 80 -> GREAT; score >= 60 -> GOOD; score >= 40 -> FAIR; else -> BAD }
    }
}

/** La finestra migliore di un giorno per un'attività; [to] è escluso. Per le stelle [day] è la sera in cui inizia la notte. */
data class Moment(
    val activity: Activity,
    val day: LocalDate,
    val from: LocalDateTime,
    val to: LocalDateTime,
    val score: Int,
    /** Cosa disturba di più, dal più pesante. */
    val cons: List<String>,
    val facts: String,
    val now: Boolean,
) {
    val grade get() = Grade.of(score)

    fun dayLabel(today: LocalDate): String =
        if (activity == Activity.STARS) when (day) {
            today.minusDays(1), today -> "Stanotte"
            today.plusDays(1) -> "Domani notte"
            else -> "Notte tra ${short(day)} e ${short(day.plusDays(1))}"
        } else dayName(day, today)

    private fun short(d: LocalDate) = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ITALIAN)

    fun hours(): String = if (now) "fino alle ${to.hour}" else "${from.hour}–${to.hour}"
}

/**
 * "Quando mi conviene?": dà un voto da 0 a 100 a ogni ora (100 meno quello che disturba) e cerca, giorno per giorno,
 * le ore di fila migliori.
 */
object Moments {
    private class Hour(val i: Int, val score: Double, val cons: Map<String, Double>)

    /** I momenti dei prossimi [days] giorni; un giorno senza ore utili non compare. */
    fun plan(f: Forecast, a: Activity, u: Units, days: Int = 4): List<Moment> {
        val h = f.hourly
        val zone = runCatching { ZoneId.of(f.timezone) }.getOrDefault(ZoneId.systemDefault())
        val i0 = f.nowIndex.takeIf { it >= 0 } ?: h.indexOf(f.currentTime)
        val hours = (i0 until h.time.size - 1).mapNotNull { hour(f, a, it, zone) }
        return hours.groupBy { day(a, h.time[it.i]) }.toSortedMap().values.take(days).mapNotNull { best(f, a, it, u, i0) }
    }

    /** Il consiglio breve: il primo giorno buono, altrimenti il meno peggio. */
    fun pick(all: List<Moment>): Moment? = all.firstOrNull { it.score >= 60 } ?: all.maxByOrNull { it.score }

    /** La notte dopo mezzanotte appartiene alla sera prima. */
    private fun day(a: Activity, t: LocalDateTime): LocalDate =
        if (a == Activity.STARS && t.hour < 12) t.toLocalDate().minusDays(1) else t.toLocalDate()

    private fun best(f: Forecast, a: Activity, hrs: List<Hour>, u: Units, i0: Int): Moment? {
        var top: Triple<Int, Int, Double>? = null // inizio, fine esclusa, voto
        for (s in 0..hrs.size - a.minHours) {
            val e = s + a.minHours
            if (hrs[e - 1].i - hrs[s].i != a.minHours - 1) continue // ore non di fila
            val v = value(hrs.subList(s, e))
            if (top == null || v > top.third + 0.5) top = Triple(s, e, v)
        }
        var (s, e, v) = top ?: return null
        while (e - s < a.maxHours) {
            val before = hrs.getOrNull(s - 1)?.takeIf { it.i == hrs[s].i - 1 && it.score >= v - 8 }
            val after = hrs.getOrNull(e)?.takeIf { it.i == hrs[e - 1].i + 1 && it.score >= v - 8 }
            if (before == null && after == null) break
            if (after == null || (before != null && before.score > after.score)) s-- else e++
        }
        val w = hrs.subList(s, e)
        val cons = w.flatMap { it.cons.entries }.groupBy({ it.key }, { it.value })
            .mapValues { it.value.sum() / w.size }.filter { it.value >= 8 }.entries.sortedByDescending { it.value }.map { it.key }
        val t = f.hourly.time
        val score = value(w).roundToInt()
        return Moment(
            // Un momento "Ottimo" non ha bisogno di avvertenze.
            a, day(a, t[w[0].i]), t[w[0].i], t[w.last().i].plusHours(1), score, if (Grade.of(score) == Grade.GREAT) emptyList() else cons,
            facts(f, a, w.map { it.i }, u), now = w[0].i == i0,
        )
    }

    private fun value(w: List<Hour>) = 0.6 * w.sumOf { it.score } / w.size + 0.4 * w.minOf { it.score }

    private fun hour(f: Forecast, a: Activity, i: Int, zone: ZoneId): Hour? {
        val h = f.hourly
        val t = h.time[i]
        val temp = h.at("temperature_2m", i) ?: return null
        val feels = h.at("apparent_temperature", i) ?: temp
        // La pioggia di un'ora è quella caduta nell'ora prima: per l'ora che inizia adesso conta anche il valore successivo.
        val pp = maxOf(h.at("precipitation_probability", i) ?: 0.0, h.at("precipitation_probability", i + 1) ?: 0.0)
        val gust = h.at("wind_gusts_10m", i) ?: h.at("wind_speed_10m", i) ?: 0.0
        val code = h.at("weather_code", i)?.toInt() ?: 0
        val light = (h.at("is_day", i) ?: 1.0) > 0.5
        val cons = HashMap<String, Double>()
        fun minus(why: String, points: Double) { if (points > 0) cons.merge(why, points, Double::plus) }
        val rain = if (code in 71..77 || code in 85..86) "possibile neve" else "possibile pioggia"

        when (a) {
            Activity.RUN -> {
                if (t.hour !in 6..21) return null
                minus("caldo", (feels - 16) * 4)
                minus("freddo", minOf(50.0, (4 - feels) * 4))
                if (pp >= 10) minus(rain, pp * 0.9)
                minus("vento", (gust - 35) * 1.5)
                minus("sole forte", ((h.at("uv_index", i) ?: 0.0) - 5) * 8)
                if (temp <= 0) minus("possibile ghiaccio", 20.0)
                if (!light) minus("buio", 8.0)
            }
            Activity.LAUNDRY -> {
                if (!light) return null
                val rh = h.at("relative_humidity_2m", i) ?: return null
                val wind = (h.at("wind_speed_10m", i) ?: 0.0) / 3.6
                // Quanto asciuga l'aria: quanta umidità può ancora prendere, il vento che la ricambia e il sole.
                val dry = 0.6108 * exp(17.27 * temp / (temp + 237.3)) * (1 - rh / 100)
                val sun = 1 - (h.at("cloud_cover", i) ?: 50.0) / 100
                minus("asciugano piano", 100 * exp(-(dry * (1 + 0.54 * wind) + 0.5 * sun) / 0.6))
                if (pp >= 10) minus(rain, pp * 1.2)
                minus("vento forte", (gust - 45) * 2)
            }
            Activity.MOTO -> {
                if (t.hour !in 7..21) return null
                minus("freddo", (8 - temp) * 5)
                if (temp <= 2) minus("possibile ghiaccio", 40.0)
                minus("caldo", (temp - 32) * 5)
                if (pp >= 10) minus(rain, pp * 1.1)
                minus("raffiche", (gust - 35) * 2)
                if ((h.at("visibility", i) ?: 1e5) < 2000 || code == 45 || code == 48) minus("nebbia", 50.0)
                if ((maxOf(0, i - 2)..i).sumOf { h.at("precipitation", it) ?: 0.0 } >= 0.3) minus("strada bagnata", 20.0)
                if (!light) minus("buio", 15.0)
            }
            Activity.STARS -> {
                val utc = t.plusMinutes(30).atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()
                val sun = Astro.sunAltitude(utc, f.place.lat, f.place.lon)
                if (sun > -12) return null
                if (sun > -18) minus("un po' di chiarore", 6.0)
                minus("nuvole", (h.at("cloud_cover", i) ?: return null) * 0.95)
                if (pp >= 10) minus(rain, pp * 0.3)
                if (Astro.moonAltitude(utc, f.place.lat, f.place.lon) > 0) minus("Luna luminosa", 35 * Astro.moonLight(utc))
                if (code == 45 || code == 48) minus("nebbia", 60.0)
            }
        }
        if (code >= 95) minus("temporali", 100.0)
        return Hour(i, (100 - cons.values.sum()).coerceIn(0.0, 100.0), cons)
    }

    private fun facts(f: Forecast, a: Activity, w: List<Int>, u: Units): String {
        val h = f.hourly
        fun avg(n: String) = w.mapNotNull { h.at(n, it) }.takeIf { it.isNotEmpty() }?.average()
        val pp = "pioggia %.0f%%".format(w.maxOf { maxOf(h.at("precipitation_probability", it) ?: 0.0, h.at("precipitation_probability", it + 1) ?: 0.0) })
        val wind = "vento ${u.w(avg("wind_speed_10m"))}"
        return when (a) {
            Activity.RUN, Activity.MOTO -> "${u.t(avg("temperature_2m"))}, $pp, $wind"
            Activity.LAUNDRY -> "umidità %.0f%%, ".format(avg("relative_humidity_2m") ?: 0.0) + "$pp, $wind"
            Activity.STARS -> "nuvole %.0f%%, ".format(avg("cloud_cover") ?: 0.0) + "${u.t(avg("temperature_2m"))}, Luna illuminata al %.0f%%".format(
                Astro.moonLight(h.time[w[w.size / 2]]) * 100
            )
        }
    }
}
