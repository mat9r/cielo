package it.cielo.meteo.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Il tempo di adesso, mettendo insieme radar e fonti. Provato su 5231 osservazioni di una settantina di aeroporti italiani
 * (17-24 dicembre 2026): il punteggio F1 passa da 0,63 con le sole fonti a 0,73.
 * - Il radar vede piovere: piove. Se le fonti dicono asciutto servono almeno [SURE_RATE] mm/h; se non la vede proprio nessuna è quasi
 *   sempre un falso eco.
 * - Il radar è asciutto: non piove, a meno che sia d'accordo su pioggia più del 70% delle fonti (pioggerella e neve sfuggono al radar).
 */
fun Forecast.seenBy(radar: RadarView?, now: LocalDateTime): Forecast {
    val view = radar ?: return this
    val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(view.time), zone)
    val i0 = hourly.time.indexOfLast { it <= now }
    if (i0 < 0) return this
    val share = hourly.at(Blend.RAIN_SHARE, i0)
    val age = ChronoUnit.MINUTES.between(at, now)
    val out = view.outlook
    if (age !in -5..25) return this
    if (!out.raining || out.ends?.let { it <= age } == true) {
        val code = cur("weather_code") ?: return this
        // Senza la media non si sa quanto sono d'accordo le fonti; neve e temporali restano quelli previsti.
        if (share == null || share >= AGREE || code !in 51.0..67.0 && code !in 80.0..82.0 || (cur("temperature_2m") ?: 9.0) <= 1) return this
        val cloud = hourly.at("cloud_cover", i0) ?: 100.0
        val dry = cur(Blend.DRY_CODE) ?: if (cloud < 20) 0.0 else if (cloud < 45) 1.0 else if (cloud < 75) 2.0 else 3.0
        return copy(current = current + mapOf("weather_code" to dry, "precipitation" to 0.0))
    }

    /** L'intensità (mm/h) in ogni passo da 5 minuti che cade tra [a] e [b]. */
    fun steps(a: LocalDateTime, b: LocalDateTime) = out.steps.indices.filter { k -> k < Nowcast.MAX_MIN / 5 && at.plusMinutes(5L * (k + 1)).let { it > a && it <= b } }.map { RainLevel.mm(out.steps[it]) }

    val data = listOf("weather_code", "precipitation", "precipitation_probability").associateWith { hourly[it].toMutableList() }
    val code = data.getValue("weather_code"); val mm = data.getValue("precipitation"); val prob = data.getValue("precipitation_probability")
    val here = maxOf(RainLevel.mm(out.steps.getOrNull((age / 5).toInt().coerceAtLeast(0)) ?: 1.0), RainLevel.TRACE.from.toDouble())
    if ((share ?: 0.0) < 0.4 && (hourly.at("weather_code", i0) ?: 0.0) < 51) {
        if (here < SURE_RATE - 0.01) return this
        if (share != null && (i0 - 1..i0 + 1).none { (hourly.at("precipitation_models_max", it) ?: 0.0) >= 0.1 }) return this
    }
    fun rainy(i: Int, rate: Double, chance: Double, least: Double) {
        code[i] = rainCode(code[i]?.toInt(), rate, hourly.at("temperature_2m", i)).toDouble()
        mm[i] = maxOf(mm[i] ?: 0.0, least)
        prob[i] = maxOf(prob[i] ?: 0.0, chance)
    }
    rainy(i0, here, 95.0, 0.2)
    if (i0 + 1 < hourly.time.size) {
        val s = steps(hourly.time[i0 + 1], hourly.time[i0 + 1].plusHours(1)).filter { it >= RainLevel.TRACE.from }
        if (s.size >= 3) rainy(i0 + 1, s.average(), 70.0, maxOf(0.2, s.sum() / 12))
    }

    val day = daily.date.indexOf(now.toLocalDate())
    val days = if (day < 0) daily else {
        val c = daily["weather_code"].toMutableList(); val sum = daily["precipitation_sum"].toMutableList(); val p = daily["precipitation_probability_max"].toMutableList()
        if ((c[day] ?: 0.0) < 51) c[day] = code[i0]
        sum[day] = (sum[day] ?: 0.0) + (i0..minOf(i0 + 1, mm.size - 1)).sumOf { (mm[it] ?: 0.0) - (hourly.at("precipitation", it) ?: 0.0) }
        p[day] = maxOf(p[day] ?: 0.0, 95.0)
        daily.withData(mapOf("weather_code" to c, "precipitation_sum" to sum, "precipitation_probability_max" to p))
    }
    val cur = current + mapOf(
        "weather_code" to rainCode(cur("weather_code")?.toInt(), here, cur("temperature_2m")).toDouble(),
        "precipitation" to maxOf(cur("precipitation") ?: 0.0, 0.1),
    )
    return copy(current = cur, hourly = hourly.withData(data), daily = days, seenAt = view.time)
}

/** Quota delle fonti che basta a dire pioggia anche con il radar asciutto. */
private const val AGREE = 0.7
/** mm/h che il radar deve vedere quando le fonti dicono asciutto. */
private const val SURE_RATE = 0.3

/** Il codice WMO per una pioggia di [rate] mm/h; se la previsione parlava già di pioggia, neve o temporale resta il suo. */
private fun rainCode(code: Int?, rate: Double, temp: Double?): Int = when {
    code != null && code >= 51 -> code
    temp != null && temp <= 0.5 -> if (rate < 1) 71 else if (rate < 3) 73 else 75
    rate < 2.5 -> 61
    rate < 7.5 -> 63
    else -> 65
}

/**
 * Vale la pena guardare il radar con l'app aperta? Basta che una fonte qualsiasi veda pioggia da un'ora fa a due ore da adesso.
 * Su 14 aeroporti italiani in un anno così si copre il 98% delle ore di pioggia; chiedendolo alla media era l'88%.
 */
fun Forecast.rainPossible(now: LocalDateTime, ens: Ensemble?): Boolean {
    if (ens == null || (cur("precipitation") ?: 0.0) > 0 || (cur("weather_code") ?: 0.0) >= 51) return true
    val hours = hourly.indexOf(now).let { i -> (i - 1..i + 2).mapNotNull { hourly.time.getOrNull(it) } }
    return hours.any { t ->
        val j = ens.indexOf(t)
        j < 0 || ens.values("precipitation", j).any { it >= 0.1 } || (hourly.value("precipitation", t) ?: 0.0) >= 0.1
    }
}
