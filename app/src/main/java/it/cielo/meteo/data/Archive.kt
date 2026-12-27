package it.cielo.meteo.data

import java.nio.ByteBuffer
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Massima e minima di un giorno (°C). */
data class DayTemp(val max: Double, val min: Double) {
    val mean: Double get() = (max + min) / 2
}

/** Medie di un periodo (un mese o un anno). */
class Span(
    val max: Double, val min: Double,
    /** Di quanto il periodo si discosta dalla media [Archive.NORM] degli stessi giorni; null se la media non c'è. */
    val anomaly: Double?,
    /** Il giorno con la massima più alta e quello con la minima più bassa. */
    val hottest: LocalDate, val coldest: LocalDate,
    /** Ci sono tutti i giorni, o tutti meno uno (il primo del 1940 manca sempre): solo allora si può fare la classifica con gli altri anni. */
    val whole: Boolean,
    val hot: Int, val tropical: Int, val frost: Int,
) {
    val mean: Double get() = (max + min) / 2
}

/** Un posto in classifica: "3º più caldo" oppure "5º più freddo" su [of]. */
data class Rank(val place: Int, val warm: Boolean, val of: Int)

/**
 * Archivio delle temperature giorno per giorno dal 1940, in decimi di grado per tenerlo piccolo (circa 130 KB a località).
 * I dati sono le rianalisi ERA5 e i modelli ECMWF di Open-Meteo: ricostruzioni, non misure di una stazione.
 */
class Archive(val start: LocalDate, private val max: ShortArray, private val min: ShortArray) {
    val end: LocalDate = start.plusDays(max.size - 1L)
    val years: IntRange get() = start.year..end.year

    private fun index(d: LocalDate): Int = ChronoUnit.DAYS.between(start, d).toInt().let { if (it in max.indices && max[it] != NONE && min[it] != NONE) it else -1 }

    fun at(d: LocalDate): DayTemp? = index(d).let { if (it < 0) null else DayTemp(max[it] / 10.0, min[it] / 10.0) }

    /** Lo stesso giorno in tutti gli anni (il 29 febbraio solo nei bisestili). */
    fun sameDay(month: Int, day: Int): List<Pair<Int, DayTemp>> = years.mapNotNull { y ->
        if (day > YearMonth.of(y, month).lengthOfMonth()) null else at(LocalDate.of(y, month, day))?.let { y to it }
    }

    /** Media [NORM] di ogni giorno dell'anno, su una settimana intorno: un giorno solo sarebbe troppo ballerino. */
    private val norms: List<DayTemp?> by lazy {
        val hi = DoubleArray(366); val lo = DoubleArray(366); val n = IntArray(366)
        var d = LocalDate.of(NORM.first, 1, 1)
        while (d.year <= NORM.last) {
            at(d)?.let { t -> val i = Climate.dayIndex(d); hi[i] += t.max; lo[i] += t.min; n[i]++ }
            d = d.plusDays(1)
        }
        List(366) { i ->
            val w = (-3..3).map { (i + it + 366) % 366 }
            val c = w.sumOf { n[it] }
            if (c < 100) null else DayTemp(w.sumOf { hi[it] } / c, w.sumOf { lo[it] } / c)
        }
    }

    fun norm(d: LocalDate): DayTemp? = norms[Climate.dayIndex(d)]

    private fun span(from: LocalDate, to: LocalDate): Span? {
        var hi = 0.0; var lo = 0.0; var diff = 0.0; var n = 0; var k = 0; var hot = 0; var trop = 0; var frost = 0
        var top = -1; var low = -1
        var d = from
        while (d <= to) {
            val i = index(d)
            if (i >= 0) {
                val t = DayTemp(max[i] / 10.0, min[i] / 10.0)
                hi += t.max; lo += t.min; n++
                norm(d)?.let { diff += t.mean - it.mean; k++ }
                if (top < 0 || max[i] > max[top]) top = i
                if (low < 0 || min[i] < min[low]) low = i
                if (t.max >= HOT) hot++
                if (t.min >= TROPICAL) trop++
                if (t.min < 0) frost++
            }
            d = d.plusDays(1)
        }
        if (n == 0) return null
        val all = ChronoUnit.DAYS.between(from, to) + 1
        return Span(hi / n, lo / n, if (k == n) diff / n else null, start.plusDays(top.toLong()), start.plusDays(low.toLong()), n >= all - 1, hot, trop, frost)
    }

    private val monthly: Map<YearMonth, Span> by lazy {
        generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(end) }
            .mapNotNull { m -> span(m.atDay(1), m.atEndOfMonth())?.let { m to it } }.toMap()
    }
    private val yearly: Map<Int, Span> by lazy { years.mapNotNull { y -> span(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31))?.let { y to it } }.toMap() }

    fun month(m: YearMonth): Span? = monthly[m]
    fun year(y: Int): Span? = yearly[y]

    /** La media [NORM] di un mese intero. */
    fun monthNorm(month: Int): DayTemp? = NORM.mapNotNull { monthly[YearMonth.of(it, month)] }.takeIf { it.size >= 20 }?.let { l -> DayTemp(l.map { it.max }.average(), l.map { it.min }.average()) }
    fun yearNorm(): Double? = NORM.mapNotNull { yearly[it] }.takeIf { it.size >= 20 }?.map { it.mean }?.average()

    fun rankDay(d: LocalDate): Rank? = rank(at(d)?.mean, sameDay(d.monthValue, d.dayOfMonth).map { it.second.mean })
    fun rankMonth(m: YearMonth): Rank? = rank(month(m)?.takeIf { it.whole }?.mean, years.mapNotNull { y -> monthly[YearMonth.of(y, m.monthValue)]?.takeIf { it.whole }?.mean })
    fun rankYear(y: Int): Rank? = rank(year(y)?.takeIf { it.whole }?.mean, yearly.values.filter { it.whole }.map { it.mean })

    /** Gli anni completi, dal più caldo. */
    fun yearsByHeat(): List<Pair<Int, Double>> = yearly.filterValues { it.whole }.map { it.key to it.value.mean }.sortedByDescending { it.second }

    val hottestDays: List<LocalDate> by lazy { extremes(true, 5) }
    val coldestNights: List<LocalDate> by lazy { extremes(false, 5) }

    /** Fa subito i conti lunghi, da chiamare fuori dal thread dello schermo: sono 87 anni di giorni. */
    fun warm(): Archive = apply { monthly; yearly; hottestDays; coldestNights }

    /** I [n] giorni più caldi (o le notti più fredde), al massimo uno ogni dieci giorni: altrimenti sarebbe tutta la stessa ondata. */
    private fun extremes(warm: Boolean, n: Int): List<LocalDate> {
        val v = if (warm) max else min
        val out = ArrayList<Int>()
        for (i in v.indices.filter { v[it] != NONE }.sortedBy { if (warm) -v[it].toInt() else v[it].toInt() }) {
            if (out.none { kotlin.math.abs(it - i) < 10 }) out += i
            if (out.size == n) break
        }
        return out.map { start.plusDays(it.toLong()) }
    }

    /** Media dei decenni; quello in corso vale per gli anni completi che ha. */
    fun decades(): List<Pair<Int, Double>> = yearly.filterValues { it.whole }.entries.groupBy { it.key / 10 * 10 }.filterValues { it.size >= 3 }
        .map { (d, l) -> d to l.map { it.value.mean }.average() }.sortedBy { it.first }

    /** Aggiunge (o corregge) i giorni di [newer]. */
    fun merge(newer: Archive): Archive {
        if (newer.start < start || newer.start > end.plusDays(1)) return this
        val at = ChronoUnit.DAYS.between(start, newer.start).toInt()
        val size = maxOf(max.size, at + newer.max.size)
        fun mix(a: ShortArray, b: ShortArray) = ShortArray(size) { i -> b.getOrNull(i - at)?.takeIf { it != NONE } ?: a.getOrNull(i) ?: NONE }
        return Archive(start, mix(max, newer.max), mix(min, newer.min))
    }

    fun toBytes(): ByteArray = ByteBuffer.allocate(16 + max.size * 4).apply {
        putInt(MAGIC); putLong(start.toEpochDay()); putInt(max.size)
        max.forEach { putShort(it) }; min.forEach { putShort(it) }
    }.array()

    companion object {
        private const val NONE = Short.MIN_VALUE
        private const val MAGIC = 0x43415231
        const val FROM = 1940
        /** Il trentennio di riferimento dell'Organizzazione meteorologica mondiale. */
        val NORM = 1991..2020
        const val HOT = 30.0
        const val TROPICAL = 20.0

        fun of(start: LocalDate, max: List<Double?>, min: List<Double?>): Archive? {
            // In coda possono esserci giorni non ancora arrivati.
            val n = max.indices.lastOrNull { max[it] != null && min.getOrNull(it) != null }?.plus(1) ?: return null
            fun pack(l: List<Double?>) = ShortArray(n) { i -> l[i]?.let { (it * 10).roundToInt().toShort() } ?: NONE }
            return Archive(start, pack(max), pack(min))
        }

        fun fromBytes(b: ByteArray): Archive? {
            val buf = ByteBuffer.wrap(b)
            if (b.size < 16 || buf.getInt() != MAGIC) return null
            val start = LocalDate.ofEpochDay(buf.getLong())
            val n = buf.getInt()
            if (n <= 0 || b.size != 16 + n * 4) return null
            return Archive(start, ShortArray(n) { buf.getShort() }, ShortArray(n) { buf.getShort() })
        }

        fun rank(v: Double?, all: List<Double>): Rank? {
            if (v == null || all.size < 10) return null
            val warm = all.count { it > v } + 1
            val cold = all.count { it < v } + 1
            return if (warm <= cold) Rank(warm, true, all.size) else Rank(cold, false, all.size)
        }
    }
}
