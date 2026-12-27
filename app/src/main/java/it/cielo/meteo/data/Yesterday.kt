package it.cielo.meteo.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Com'è andata ieri: la previsione del giorno prima contro quello che ha misurato l'aeroporto più vicino.
 * [Side.wet] sono le ore del giorno, da 0 a 23, in cui era prevista o è caduta pioggia (o neve).
 */
data class Yesterday(val date: LocalDate, val station: String, val km: Double, val said: Side, val real: Side) {
    data class Side(val min: Double, val max: Double, val wet: Set<Int>)
    enum class Grade(val title: String, val level: Level) { GOOD("Ci abbiamo preso", Level.GOOD), CLOSE("Quasi giusta", Level.INFO), BAD("Abbiamo sbagliato", Level.WARN) }

    /** Di quanti gradi si è sbagliata la peggiore tra massima e minima. */
    val off get() = maxOf(abs(said.max - real.max), abs(said.min - real.min))

    /** Pioggia: 0 = giusta, 1 = c'è stata ma a un'altra ora o per poco, 2 = sbagliata. */
    val rain: Int get() {
        val s = said.wet; val r = real.wet
        return when {
            s.isEmpty() && r.isEmpty() -> 0
            s.isEmpty() || r.isEmpty() -> if ((s + r).size <= 2) 1 else 2
            // Le ore bagnate, con un'ora di tolleranza prima e dopo.
            else -> {
                fun hit(a: Set<Int>, b: Set<Int>) = a.count { x -> (x - 1..x + 1).any { it in b } }.toDouble() / a.size
                if (hit(s, r) >= 0.6 && hit(r, s) >= 0.6) 0 else 1
            }
        }
    }

    val grade get() = when { rain == 2 || off > 4 -> Grade.BAD; rain == 0 && off <= 2 -> Grade.GOOD; else -> Grade.CLOSE }

    /** Una frase sola, senza gergo. */
    fun words(u: Units): String {
        val t = when {
            off <= 1.5 -> "Le temperature erano giuste"
            else -> {
                val hot = abs(said.max - real.max) >= abs(said.min - real.min)
                val d = if (hot) real.max - said.max else real.min - said.min
                "La ${if (hot) "massima" else "minima"} è stata ${u.t(real.let { if (hot) it.max else it.min })}, ${"%.0f".format(u.deltaT(abs(d)))}° ${if (d > 0) "più alta" else "più bassa"} del previsto"
            }
        }
        val r = when {
            said.wet.isEmpty() && real.wet.isEmpty() -> "e non ha piovuto, come previsto"
            said.wet.isEmpty() -> "e ha piovuto senza che fosse previsto"
            real.wet.isEmpty() -> "ma la pioggia prevista non è arrivata"
            rain == 0 -> "e la pioggia è arrivata quando previsto"
            else -> "e ha piovuto, ma non nelle ore previste"
        }
        return "$t, $r."
    }

    fun toJson(): JSONObject = JSONObject().put("date", date.toString()).put("st", station).put("km", km).put("said", side(said)).put("real", side(real))

    companion object {
        private fun side(s: Side) = JSONObject().put("min", s.min).put("max", s.max).put("wet", JSONArray(s.wet.sorted()))

        fun fromJson(o: JSONObject): Yesterday {
            fun side(k: String) = o.getJSONObject(k).let { s -> Side(s.getDouble("min"), s.getDouble("max"), s.getJSONArray("wet").let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }) }
            return Yesterday(LocalDate.parse(o.getString("date")), o.getString("st"), o.getDouble("km"), side("said"), side("real"))
        }

        /** "14–18", "a tratti, 9–20" o "no". */
        fun hours(wet: Set<Int>): String {
            if (wet.isEmpty()) return "no"
            val a = wet.min(); val b = wet.max() + 1
            return if (b - a > wet.size + 1) "a tratti, $a–$b" else "$a–$b"
        }

        private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        /** Pioggia, pioviggine, neve, grandine, ghiaccio; "VC" vuol dire "nei dintorni" e non conta. */
        private val FALLS = Regex("(DZ|RA|SN|SG|PL|GR|GS|UP)")

        /** Bollettini con anche il tempo in corso (station,valid,tmpf,sknt,wxcodes; ore UTC); null se ne mancano troppi. */
        fun real(csv: String, date: LocalDate, zone: ZoneId): Side? {
            val temps = SkillStats.parseObservations(csv).mapNotNull { (t, o) -> local(t, zone).takeIf { it.toLocalDate() == date }?.let { h -> o.temp?.let { h.hour to it } } }
            if (temps.map { it.first }.distinct().size < 20) return null
            val wet = csv.lineSequence().drop(1).mapNotNull { line ->
                val c = line.split(',')
                if (c.size < 5 || c[4].split(' ').none { !it.startsWith("VC") && FALLS.containsMatchIn(it) }) return@mapNotNull null
                runCatching { local(LocalDateTime.parse(c[1], stamp), zone) }.getOrNull()?.takeIf { it.toLocalDate() == date }?.hour
            }.toSet()
            return Side(temps.minOf { it.second }, temps.maxOf { it.second }, wet)
        }

        private fun local(t: LocalDateTime, zone: ZoneId) = t.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()

        /** Quello che diceva Cielo il giorno prima: la media delle fonti con i pesi della pagella e la probabilità tarata. */
        fun said(text: String, date: LocalDate, zone: ZoneId, skill: Skill?): Side? {
            val h = JSONObject(text).getJSONObject("hourly")
            val time = h.getJSONArray("time").let { a -> (0 until a.length()).map { local(LocalDateTime.parse(a.getString(it)), zone) } }
            fun cols(v: String) = Sources.MODELS.mapNotNull { m ->
                h.optJSONArray("${v}_previous_day1_${m.id}")?.let { a -> m.id to Hours.forward(v, (0 until a.length()).map { if (a.isNull(it)) null else a.getDouble(it) }) }
            }
            val t = cols("temperature_2m"); val p = cols("precipitation")
            val day = time.indices.filter { time[it].toLocalDate() == date }
            val temps = day.mapNotNull { i ->
                val v = t.mapNotNull { (id, l) -> l[i]?.let { it to (skill?.tempWeight(id) ?: 1.0) } }
                if (v.size < 3) null else v.sumOf { it.first * it.second } / v.sumOf { it.second }
            }
            if (temps.size < 20) return null
            val wet = day.filter { i -> p.mapNotNull { (id, l) -> l[i]?.let { it to RainChance.weight(id) } }.unzip().let { (mm, w) -> mm.size >= 3 && RainChance.hour(mm, w) >= RainChance.LIKELY && RainChance.mean(mm, w) >= 0.2 } }
            return Side(temps.min(), temps.max(), wet.map { time[it].hour }.toSet())
        }
    }
}
