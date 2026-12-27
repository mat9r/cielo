package it.cielo.meteo.data

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Crasi" delle fonti: unisce le previsioni di più modelli in una sola, ora per ora.
 *
 * - temperatura, umidità, vento: media pesata, chi ha sbagliato meno vicino a qui conta di più (vedi [Skill]);
 * - nuvole, pressione: media semplice;
 * - direzione del vento: media vettoriale (la media di 350° e 10° è 0°, non 180°);
 * - probabilità di pioggia: da quante fonti la vedono e quanta ne vedono, tarata sui dati reali (vedi [RainChance]);
 * - tempo (sereno, pioggia…): ricavato dai valori medi e dal "voto" delle fonti per temporali e nebbia (vedi [fogScore]);
 * - valori giornalieri: ricalcolati dalle ore mediate.
 */
object Blend {
    /** Il codice di "adesso" prima che la media ci mettesse la pioggia: torna se il radar vede asciutto. */
    const val DRY_CODE = "weather_code_dry"
    /** Quota (0-1) delle fonti che vedono pioggia in un'ora, contate con il loro peso. */
    const val RAIN_SHARE = "rain_share"
    const val CONSENSUS = "consensus"
    const val BEST = "best"

    private val MEAN_VARS = listOf(
        "dew_point_2m", "relative_humidity_2m", "wind_speed_10m", "wind_gusts_10m", "cloud_cover", "pressure_msl",
    )

    /**
     * Quanto conta ogni fonte quando dice "nebbia". Le altre non la prevedono o quasi mai la vedono, quindi il loro silenzio non è un voto.
     * Pesi e soglie provati su 12 aeroporti italiani (dicembre 2025 - febbraio 2026 e ottobre - dicembre 2026): vedi README.
     */
    private val FOG_POINTS = mapOf("ukmo_seamless" to 2.0, "dmi_seamless" to 2.0, "knmi_seamless" to 1.0, "icon_seamless" to 1.0, "italia_meteo_arpae_icon_2i" to 1.0)
    private const val FOG = 2.5
    private const val MIST = 1.5

    /** Punti per la nebbia, ora per ora, lisciati con l'ora prima e quella dopo; null dove non c'è nessuna delle fonti che la prevedono. */
    fun fogScore(members: List<Member>, hours: List<Int?>): List<Double?> {
        val able = members.filter { it.source.id in FOG_POINTS }
        val raw = hours.map { j ->
            val said = if (j == null) emptyList() else able.mapNotNull { m -> m.at("weather_code", j)?.let { m.source.id to (it == 45.0 || it == 48.0) } }
            if (said.isEmpty()) null else said.sumOf { (id, fog) -> if (fog) FOG_POINTS.getValue(id) else 0.0 }
        }
        return raw.indices.map { i ->
            val here = raw[i] ?: return@map null
            val near = listOfNotNull(raw.getOrNull(i - 1), raw.getOrNull(i + 1))
            (here * 2 + near.sum()) / (2 + near.size)
        }
    }

    fun apply(base: Forecast, ens: Ensemble, choice: String, skill: Skill? = null): Forecast {
        if (choice == BEST) return base
        val members = if (choice == CONSENSUS) ens.members else ens.members.filter { it.source.id == choice }
        if (members.isEmpty()) return base
        val minMembers = if (choice == CONSENSUS) 2 else 1

        val h = base.hourly
        val n = h.time.size
        val idx = HashMap<java.time.LocalDateTime, Int>(ens.time.size * 2).apply { ens.time.forEachIndexed { i, t -> put(t, i) } }
        fun copy(name: String) = h[name].toMutableList()
        val out = linkedMapOf<String, MutableList<Double?>>()
        (listOf("temperature_2m", "apparent_temperature", "precipitation", "precipitation_probability", "wind_direction_10m", "weather_code") + MEAN_VARS)
            .forEach { out[it] = copy(it) }
        val tMin = MutableList<Double?>(n) { null }
        val tMax = MutableList<Double?>(n) { null }
        val pMax = MutableList<Double?>(n) { null }
        val count = MutableList<Double?>(n) { null }
        val used = HashSet<String>()
        val share = MutableList<Double?>(n) { null }
        val fog = if (choice == CONSENSUS) fogScore(members, h.time.map { idx[it] }) else List(n) { null }

        for (i in 0 until n) {
            val j = idx[h.time[i]] ?: continue
            val withT = members.filter { it.at("temperature_2m", j) != null }
            if (withT.size < minMembers) continue
            used += withT.map { it.source.id }
            fun vals(name: String) = members.mapNotNull { it.at(name, j) }
            /** Media con i pesi della pagella locale; senza pagella i pesi sono tutti 1. */
            fun mean(name: String): Double? {
                var sum = 0.0; var tot = 0.0
                for (m in members) {
                    val v = m.at(name, j) ?: continue
                    val w = when (name) {
                        "temperature_2m", "dew_point_2m", "relative_humidity_2m" -> skill?.tempWeight(m.source.id)
                        "wind_speed_10m", "wind_gusts_10m" -> skill?.windWeight(m.source.id)
                        else -> null
                    } ?: 1.0
                    sum += v * w; tot += w
                }
                return if (tot > 0) sum / tot else null
            }

            val t = withT.map { it.at("temperature_2m", j)!! }
            val tm = mean("temperature_2m")!!
            val baseT = h.at("temperature_2m", i)
            out["temperature_2m"]!![i] = tm
            tMin[i] = t.min(); tMax[i] = t.max(); count[i] = t.size.toDouble()
            h.at("apparent_temperature", i)?.let { a -> out["apparent_temperature"]!![i] = if (baseT != null) a + (tm - baseT) else a }

            for (name in MEAN_VARS) mean(name)?.let { out[name]!![i] = it }
            circularMean(vals("wind_direction_10m"))?.let { out["wind_direction_10m"]!![i] = it }

            val (p, pw) = members.mapNotNull { m -> m.at("precipitation", j)?.let { it to RainChance.weight(m.source.id) } }.unzip()
            var wet: Double? = null
            if (p.isNotEmpty()) {
                out["precipitation"]!![i] = RainChance.mean(p, pw)
                pMax[i] = p.max()
                wet = RainChance.share(p, pw)
                if (choice == CONSENSUS && p.size >= 6) share[i] = wet
                if (p.size >= 3) out["precipitation_probability"]!![i] = Math.round(RainChance.hour(p, pw)).toDouble()
            }
            if (out["relative_humidity_2m"]!![i] == null) out["relative_humidity_2m"]!![i] = h.at("relative_humidity_2m", i)
            out["weather_code"]!![i] = weatherCode(
                vals("weather_code").map { it.toInt() }, out["precipitation"]!![i], tm, out["cloud_cover"]!![i], wet, if (choice == CONSENSUS) (fog[i] ?: 0.0) >= FOG else null,
            ).toDouble()
        }

        val hourly = h.withData(
            out + mapOf(
                "temperature_2m_models_min" to tMin, "temperature_2m_models_max" to tMax,
                "precipitation_models_max" to pMax, RAIN_SHARE to share, "models_count" to count,
                "mist" to fog.map { s -> s?.let { if (it >= MIST) 1.0 else 0.0 } },
            )
        )
        val daily = recomputeDaily(base.daily, hourly, ens, members)
        val label = if (choice == CONSENSUS) "Media ${if (skill != null) "pesata " else ""}di ${used.size} fonti" else Sources.byId(choice)?.label ?: choice
        // Le condizioni attuali arrivano da un modello solo: se la media vede pioggia in quest'ora, conta anche per adesso.
        val i0 = base.nowIndex
        val own = base.cur("weather_code")
        val current = if (choice != CONSENSUS || (own ?: 0.0) >= 51 || !hourly.isWet(i0) || (hourly.at("weather_code", i0) ?: 0.0) < 51) base.current
        else base.current + mapOf("weather_code" to hourly.at("weather_code", i0), DRY_CODE to own)
        return base.copy(current = current, hourly = hourly, daily = daily, sourceLabel = label, sourceCount = used.size, trust = base.daily.date.map { Trusts.ofDay(ens, it) })
    }

    private fun recomputeDaily(d: DailySeries, h: HourlySeries, ens: Ensemble, members: List<Member>): DailySeries {
        val keys = listOf(
            "temperature_2m_max", "temperature_2m_min", "apparent_temperature_max", "apparent_temperature_min",
            "precipitation_sum", "precipitation_hours", "precipitation_probability_max", "wind_speed_10m_max",
            "wind_gusts_10m_max", "wind_direction_10m_dominant", "weather_code",
        )
        val out = keys.associateWith { d[it].toMutableList() }
        d.date.forEachIndexed { k, date ->
            val hrs = h.time.indices.filter { h.time[it].toLocalDate() == date }
            if (hrs.size < 20) return@forEachIndexed // giorno incompleto: restano i valori originali
            fun col(name: String) = hrs.mapNotNull { h.at(name, it) }
            col("temperature_2m").takeIf { it.isNotEmpty() }?.let { out["temperature_2m_max"]!![k] = it.max(); out["temperature_2m_min"]!![k] = it.min() }
            col("apparent_temperature").takeIf { it.isNotEmpty() }?.let { out["apparent_temperature_max"]!![k] = it.max(); out["apparent_temperature_min"]!![k] = it.min() }
            val p = col("precipitation")
            if (p.isNotEmpty()) {
                out["precipitation_sum"]!![k] = p.sum()
                out["precipitation_hours"]!![k] = p.count { it >= 0.1 }.toDouble()
            }
            col("precipitation_probability").maxOrNull()?.let { top ->
                val day = ens.time.indices.filter { ens.time[it].toLocalDate() == date }
                val totals = members.mapNotNull { m -> day.mapNotNull { m.at("precipitation", it) }.takeIf { it.size >= 18 }?.sum() }
                out["precipitation_probability_max"]!![k] = if (totals.size >= 3) maxOf(top, Math.round(RainChance.day(top, totals)).toDouble()) else top
            }
            col("wind_speed_10m").maxOrNull()?.let { out["wind_speed_10m_max"]!![k] = it }
            col("wind_gusts_10m").maxOrNull()?.let { out["wind_gusts_10m_max"]!![k] = it }
            circularMean(col("wind_direction_10m"))?.let { out["wind_direction_10m_dominant"]!![k] = it }
            // Se è improbabile che piova, l'icona del giorno non deve mostrare pioggia.
            val likely = (out["precipitation_probability_max"]!![k] ?: 100.0) >= RainChance.LIKELY
            val dayClouds = hrs.filter { h.time[it].hour in 8..18 }.mapNotNull { h.at("cloud_cover", it) }
            out["weather_code"]!![k] = dailyCode(col("weather_code").map { it.toInt() }, if (likely) p.sum() else 0.0, dayClouds).toDouble()
        }
        return d.withData(out)
    }

    /** Tempo orario dal consenso delle fonti. */
    fun weatherCode(codes: List<Int>, precip: Double?, temp: Double?, cloud: Double?, wetFraction: Double?, fog: Boolean? = null): Int {
        val n = codes.size
        if (n > 0 && codes.count { it >= 95 } >= max(1.0, ceil(n * 0.3)).toInt()) return 95
        val p = precip ?: 0.0
        val wet = wetFraction ?: if (p >= 0.1) 1.0 else 0.0
        if (p >= 0.05 && wet >= 0.4) {
            val snowVotes = codes.count { it in 71..77 || it in 85..86 }
            val snow = (temp != null && temp <= 0.5) || (n > 0 && snowVotes * 2 > n)
            val showers = codes.count { it in 80..82 } > codes.count { it in 51..67 }
            return when {
                snow -> if (p < 1) 71 else if (p < 3) 73 else 75
                showers -> if (p < 1) 80 else if (p < 4) 81 else 82
                p < 0.3 -> 51
                p < 2.5 -> 61
                p < 7.5 -> 63
                else -> 65
            }
        }
        if (fog ?: (n > 0 && codes.count { it == 45 || it == 48 } * 2 > n)) return 45
        val c = cloud ?: return codes.sorted().getOrNull(n / 2) ?: 3
        return when {
            c < 20 -> 0
            c < 45 -> 1
            c < 75 -> 2
            else -> 3
        }
    }

    /** Tempo della giornata dalle ore già mediate. */
    fun dailyCode(hourCodes: List<Int>, precipSum: Double, dayClouds: List<Double>): Int {
        if (hourCodes.any { it >= 95 }) return 95
        if (precipSum >= 1.0) {
            val wetCodes = hourCodes.filter { it in 51..86 }
            val snow = wetCodes.count { it in 71..77 || it in 85..86 } * 2 > wetCodes.size
            val showers = wetCodes.count { it in 80..82 } * 2 > wetCodes.size
            return when {
                snow -> if (precipSum < 2) 71 else if (precipSum < 8) 73 else 75
                showers -> if (precipSum < 4) 80 else if (precipSum < 15) 81 else 82
                else -> if (precipSum < 4) 61 else if (precipSum < 15) 63 else 65
            }
        }
        if (precipSum >= 0.2) return 51
        if (hourCodes.count { it == 45 || it == 48 } >= 6) return 45
        val c = if (dayClouds.isEmpty()) 50.0 else dayClouds.average()
        return when {
            c < 20 -> 0
            c < 45 -> 1
            c < 75 -> 2
            else -> 3
        }
    }

    fun circularMean(degs: List<Double>): Double? {
        if (degs.isEmpty()) return null
        val s = degs.sumOf { sin(Math.toRadians(it)) }
        val c = degs.sumOf { cos(Math.toRadians(it)) }
        if (sqrt(s * s + c * c) < 1e-9) return null
        return (Math.toDegrees(atan2(s, c)) + 360) % 360
    }

    /** Punto di rugiada (formula di Magnus) da temperatura °C e umidità relativa %. */
    fun dewPoint(t: Double, rh: Double): Double {
        val a = 17.62; val b = 243.12
        val g = ln(rh.coerceIn(1.0, 100.0) / 100) + a * t / (b + t)
        return b * g / (a - g)
    }

    /** Simboli di MET Norway (yr.no) → codici WMO usati nel resto dell'app. */
    fun metnoCode(symbol: String?): Int? {
        val s = symbol?.substringBefore('_') ?: return null
        return when {
            "thunder" in s -> 95
            s == "clearsky" -> 0
            s == "fair" -> 1
            s == "partlycloudy" -> 2
            s == "cloudy" -> 3
            s == "fog" -> 45
            "snowshowers" in s -> 85
            "sleetshowers" in s || "rainshowers" in s -> if (s.startsWith("heavy")) 82 else if (s.startsWith("light")) 80 else 81
            "snow" in s -> if (s.startsWith("heavy")) 75 else if (s.startsWith("light")) 71 else 73
            "sleet" in s || "rain" in s -> if (s.startsWith("heavy")) 65 else if (s.startsWith("light")) 61 else 63
            else -> null
        }
    }

    /** Deviazione standard (per l'affidabilità). */
    fun stdDev(v: List<Double>): Double? {
        if (v.size < 2) return null
        val m = v.average()
        return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
    }

}
