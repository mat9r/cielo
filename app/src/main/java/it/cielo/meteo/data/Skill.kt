package it.cielo.meteo.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Stazione meteo di un aeroporto: misura il tempo che ha fatto davvero. */
data class Station(val id: String, val lat: Double, val lon: Double, val elevation: Double, val name: String)

/** Quanto ci ha azzeccato una fonte vicino a qui. I pesi valgono 1 in media. */
data class SourceScore(
    val id: String,
    /** Errore medio della temperatura, in °C, con previsione fatta il giorno prima. */
    val tempError: Double,
    val tempWeight: Double,
    val windWeight: Double,
    val hours: Int,
)

/** Pagella delle fonti per una località, calcolata sulle ultime settimane. */
data class Skill(
    val station: Station,
    val distanceKm: Double,
    val scores: List<SourceScore>,
    /** Errore medio della media semplice e di quella pesata sullo stesso periodo. */
    val plainError: Double,
    val weightedError: Double,
    val from: LocalDate,
    val to: LocalDate,
) {
    private val byId = scores.associateBy { it.id }
    fun score(id: String) = byId[id]
    /** Una fonte senza pagella (MET Norway non ha un archivio) vale quanto la media delle altre. */
    fun tempWeight(id: String) = byId[id]?.tempWeight ?: 1.0
    fun windWeight(id: String) = byId[id]?.windWeight ?: 1.0

    fun toJson(): JSONObject = JSONObject()
        .put("st", JSONArray(listOf(station.id, station.lat, station.lon, station.elevation, station.name)))
        .put("km", distanceKm).put("plain", plainError).put("weighted", weightedError)
        .put("from", from.toString()).put("to", to.toString())
        .put("src", JSONArray(scores.map { JSONArray(listOf(it.id, it.tempError, it.tempWeight, it.windWeight, it.hours)) }))

    companion object {
        fun fromJson(o: JSONObject): Skill {
            val s = o.getJSONArray("st")
            val src = o.getJSONArray("src")
            return Skill(
                Station(s.getString(0), s.getDouble(1), s.getDouble(2), s.getDouble(3), s.getString(4)),
                o.getDouble("km"),
                (0 until src.length()).map { i ->
                    src.getJSONArray(i).let { SourceScore(it.getString(0), it.getDouble(1), it.getDouble(2), it.getDouble(3), it.getInt(4)) }
                },
                o.getDouble("plain"), o.getDouble("weighted"),
                LocalDate.parse(o.getString("from")), LocalDate.parse(o.getString("to")),
            )
        }
    }
}

/** Confronta le previsioni fatte nei giorni scorsi con le misure degli aeroporti. */
object SkillStats {
    const val DAYS = 45
    private const val MAX_KM = 60.0
    private const val MAX_DZ = 300.0
    /** Sotto questo numero di ore il confronto non dice niente. */
    private const val MIN_HOURS = 300

    /** Una misura oraria: temperatura (°C) e vento (km/h). */
    class Observed(val temp: Double?, val wind: Double?)

    fun parseStations(text: String): List<Station> = text.lineSequence().mapNotNull { l ->
        val p = l.split(';')
        if (p.size < 5) null else Station(p[0], p[1].toDouble(), p[2].toDouble(), p[3].toDouble(), p[4])
    }.toList()

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val a = sin(Math.toRadians(lat2 - lat1) / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(Math.toRadians(lon2 - lon1) / 2).pow(2)
        return 2 * 6371 * asin(sqrt(a))
    }

    /** Stazioni utili, dalla più vicina: non troppo lontane né a una quota troppo diversa. */
    fun nearest(all: List<Station>, lat: Double, lon: Double, elevation: Double?): List<Pair<Station, Double>> = all
        .filter { abs(it.lat - lat) < 1 }
        .map { it to distanceKm(lat, lon, it.lat, it.lon) }
        .filter { (s, km) -> km <= MAX_KM && (elevation == null || abs(s.elevation - elevation) <= MAX_DZ) }
        .sortedBy { it.second }

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** Bollettini aeroportuali (colonne station,valid,tmpf,sknt; ore UTC) → la misura più vicina a ogni ora esatta. */
    fun parseObservations(csv: String): Map<LocalDateTime, Observed> {
        val best = HashMap<LocalDateTime, Pair<Int, Observed>>()
        csv.lineSequence().drop(1).forEach { line ->
            val c = line.split(',')
            if (c.size < 4) return@forEach
            val at = runCatching { LocalDateTime.parse(c[1], stamp) }.getOrNull() ?: return@forEach
            val f = c[2].toDoubleOrNull() ?: return@forEach
            val hour = if (at.minute < 30) at.withMinute(0) else at.withMinute(0).plusHours(1)
            val off = if (at.minute < 30) at.minute else 60 - at.minute
            if (off < (best[hour]?.first ?: 99)) best[hour] = off to Observed((f - 32) * 5 / 9, c[3].toDoubleOrNull()?.times(1.852))
        }
        return best.mapValues { it.value.second }
    }

    /** Previsioni "del giorno prima" di una fonte, allineate a [time]. */
    class Past(val id: String, val temp: List<Double?>, val wind: List<Double?>)

    /** Risposta dell'archivio per una sola fonte. */
    fun parsePast(text: String, id: String): Pair<List<LocalDateTime>, Past> {
        val h = JSONObject(text).getJSONObject("hourly")
        val time = h.getJSONArray("time").let { a -> (0 until a.length()).map { LocalDateTime.parse(a.getString(it)) } }
        fun col(v: String) = h.optJSONArray("${v}_previous_day1")
            ?.let { a -> (0 until a.length()).map { if (a.isNull(it)) null else a.getDouble(it) } } ?: List(time.size) { null }
        return time to Past(id, col("temperature_2m"), col("wind_speed_10m"))
    }

    /**
     * Peso dall'errore quadratico: chi sbaglia meno conta di più, senza mai far sparire o dominare una fonte.
     * Il quadrato e [floor] sono stati scelti provando i pesi di un periodo su quello successivo, su aeroporti italiani.
     */
    fun weights(mse: Map<String, Double>, floor: Double): Map<String, Double> {
        if (mse.isEmpty()) return emptyMap()
        val raw = mse.mapValues { (it.value + floor).pow(-2) }
        val mean = raw.values.average()
        return raw.mapValues { (it.value / mean).coerceIn(0.2, 3.0) }
    }

    fun compute(station: Station, km: Double, obs: Map<LocalDateTime, Observed>, time: List<LocalDateTime>, past: List<Past>): Skill? {
        val now = LocalDateTime.now(ZoneOffset.UTC)
        val idx = time.indices.filter { time[it] < now && obs[time[it]]?.temp != null }
        if (idx.size < MIN_HOURS) return null
        // Tutte le fonti si confrontano sulle stesse ore: basta che ne abbiano quasi tutte.
        val good = past.filter { p -> idx.count { p.temp[it] != null } >= idx.size * 0.8 }
        if (good.size < 3) return null
        val hours = idx.filter { i -> good.all { it.temp[i] != null } }
        if (hours.size < MIN_HOURS) return null

        val mse = good.associate { p -> p.id to hours.map { (p.temp[it]!! - obs[time[it]]!!.temp!!).pow(2) }.average() }
        val tw = weights(mse, TEMP_FLOOR)
        val windMse = good.mapNotNull { p ->
            val e = hours.mapNotNull { i -> p.wind[i]?.let { w -> obs[time[i]]!!.wind?.let { o -> (w - o).pow(2) } } }
            if (e.size < MIN_HOURS) null else p.id to e.average()
        }.toMap()
        val ww = weights(windMse, WIND_FLOOR)

        fun error(w: Map<String, Double>) = hours.map { i ->
            abs(good.sumOf { it.temp[i]!! * w.getValue(it.id) } / good.sumOf { w.getValue(it.id) } - obs[time[i]]!!.temp!!)
        }.average()

        return Skill(
            station, km,
            good.map { p ->
                SourceScore(p.id, hours.map { abs(p.temp[it]!! - obs[time[it]]!!.temp!!) }.average(), tw.getValue(p.id), ww[p.id] ?: 1.0, hours.size)
            }.sortedBy { it.tempError },
            error(good.associate { it.id to 1.0 }), error(tw),
            time[hours.first()].toLocalDate(), time[hours.last()].toLocalDate(),
        )
    }

    private const val TEMP_FLOOR = 0.5
    private const val WIND_FLOOR = 8.0
}

/**
 * Probabilità di pioggia tarata: dalle previsioni delle fonti alla frequenza con cui, nelle stesse
 * condizioni, è piovuto davvero. I coefficienti vengono dal confronto tra le previsioni del giorno prima
 * e i bollettini di nove aeroporti italiani nel 2026. La semplice quota di fonti
 * esagerava: quando diceva 50% pioveva il 31% delle volte.
 */
object RainChance {
    /** Da questa probabilità in su si parla di pioggia: equivale a circa metà delle fonti. */
    const val LIKELY = 30.0

    private fun sigmoid(x: Double) = 1 / (1 + exp(-x))

    /**
     * Quanto conta ogni fonte per la pioggia; le altre 0,7. Dai pesi che indovinano di più la pioggia vista in 14 aeroporti
     * italiani (dicembre 2025 - dicembre 2026, 111.000 ore), provati su mesi non usati per il calcolo.
     */
    private val WEIGHTS = mapOf(
        "italia_meteo_arpae_icon_2i" to 2.2, "ecmwf_aifs025_single" to 1.5, "icon_seamless" to 1.2, "meteofrance_seamless" to 1.1, "ukmo_seamless" to 1.1,
        "knmi_seamless" to 1.0, "dmi_seamless" to 1.0, "meteoswiss_icon_seamless" to 0.9, "gem_seamless" to 0.6, "jma_seamless" to 0.5, "cma_grapes_global" to 0.5,
    )
    fun weight(source: String) = WEIGHTS[source] ?: 0.7

    /** Quota delle fonti (contate con il loro peso [w]) che vedono pioggia, da 0 a 1. */
    fun share(mm: List<Double>, w: List<Double>) = mm.indices.sumOf { if (mm[it] >= 0.1) w[it] else 0.0 } / w.sum()
    fun mean(mm: List<Double>, w: List<Double>) = mm.indices.sumOf { mm[it] * w[it] } / w.sum()

    /** Percentuale 0-100 per un'ora, dai mm previsti dalle varie fonti. */
    fun hour(mm: List<Double>, w: List<Double> = mm.map { 1.0 }): Double = if (mm.all { it < 0.05 }) 0.0 else
        100 * sigmoid(H0 + H1 * share(mm, w) + H2 * ln(1 + min(mean(mm, w), 5.0) / 0.1))

    /** Percentuale 0-100 che piova almeno un po' nel giorno: [maxHour] = ora più probabile, [mm] = totali delle fonti. */
    fun day(maxHour: Double, mm: List<Double>): Double = if (mm.all { it < 0.1 }) 0.0 else
        100 * sigmoid(D0 + D1 * maxHour / 100 + D2 * mm.count { it >= 0.3 } / mm.size)

    private const val H0 = -4.50
    private const val H1 = 6.00
    private const val H2 = 0.31
    private const val D0 = -3.38
    private const val D1 = 3.07
    private const val D2 = 5.14
}

/** In quest'ora si può parlare di pioggia? */
fun HourlySeries.isWet(i: Int, minProb: Double = RainChance.LIKELY): Boolean =
    (at("precipitation_probability", i) ?: 0.0) >= minProb && (at("precipitation", i) ?: 0.0) >= 0.2
