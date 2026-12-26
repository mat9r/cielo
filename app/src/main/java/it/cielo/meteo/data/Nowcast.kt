package it.cielo.meteo.data

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/**
 * "Sta per piovere": misura come si è spostata la pioggia tra due immagini radar, la fa proseguire in linea retta e da
 * quello che arriverebbe qui ricava una probabilità.
 */
object Nowcast {
    const val MAX_MIN = 45
    /** Da qui in su si dice "Sta per piovere". */
    const val SURE = 0.6
    /** Da qui in su si dice "Possibile pioggia"; sotto non si dice niente. */
    const val MAYBE = 0.35

    /** Tra quanti minuti dall'ultima immagine arriva la pioggia, quanto è forte e con che probabilità. */
    data class Arrival(val minutes: Int, val level: RainLevel, val chance: Double = 1.0) {
        val sure get() = chance >= SURE
    }

    /** null = piove già, non arriva niente o non si capisce. [before] deve essere di 10-30 minuti prima di [last]. */
    fun arrival(before: RadarFrame, last: RadarFrame, lat: Double, lon: Double): Arrival? {
        val (x, y) = RadarGrid.project(lat, lon)
        val s = signs(before, last, x, y) ?: return null
        val chance = chance(s.values)
        return if (chance < MAYBE) null else Arrival(s.minutes, s.level, chance)
    }

    /** Gli indizi da cui si calcola la probabilità, nell'ordine di [WEIGHTS]. */
    internal class Signs(val values: DoubleArray, val minutes: Int, val level: RainLevel)

    /** Quanto è bagnata, a ogni passo di 5 minuti, la zona che starebbe arrivando qui. */
    private class Track(f: RadarFrame, x: Double, y: Double, vx: Double, vy: Double, late: Double, r: Int) {
        val rain = DoubleArray(STEPS + 1); val any = DoubleArray(STEPS + 1); val force = DoubleArray(STEPS + 1)
        init {
            val n = (2 * r + 1) * (2 * r + 1)
            for (k in 0..STEPS) {
                val m = 5 * (k + 1) + late
                val ux = (x - vx * m).toInt(); val uy = (y - vy * m).toInt()
                for (j in -r..r) for (i in -r..r) { val v = f.step(ux + i, uy + j); if (v >= 2) rain[k]++; if (v >= 1) any[k]++; force[k] += v }
                rain[k] /= n; any[k] /= n; force[k] /= n
            }
        }
        /** Il valore più alto che dura almeno due passi. */
        val top get() = (0 until STEPS).maxOf { (rain[it] + rain[it + 1]) / 2 }
    }

    private const val STEPS = MAX_MIN / 5

    internal fun signs(before: RadarFrame, last: RadarFrame, x: Double, y: Double): Signs? {
        val dt = (last.time - before.time) / 60_000.0
        if (dt < 9 || dt > 31) return null
        val cx = x.toInt(); val cy = y.toInt()
        if (!last.covered(cx, cy)) return null
        for (dy in -1..1) for (dx in -1..1) if (last.level(cx + dx, cy + dy) != null) return null // piove già, anche poco
        val mo = motion(before, last, cx / 2, cy / 2, dt) ?: return null
        val vx = mo.x * 2 / dt; val vy = mo.y * 2 / dt // km al minuto

        val near = Track(last, x, y, vx, vy, 0.0, 2); val mid = Track(last, x, y, vx, vy, 0.0, 4); val wide = Track(last, x, y, vx, vy, 0.0, 7)
        if (near.top == 0.0 && wide.top == 0.0) return null
        // La stessa pioggia vista dall'immagine di prima: se c'era già dura, se è comparsa adesso è meno sicura.
        val nearOld = Track(before, x, y, vx, vy, dt, 2); val midOld = Track(before, x, y, vx, vy, dt, 4)
        fun mean(v: DoubleArray) = (0 until STEPS).sumOf { v[it] } / STEPS
        val first = (0 until STEPS).firstOrNull { near.rain[it] + near.rain[it + 1] >= 0.8 }
        val values = doubleArrayOf(
            near.top, mid.top, wide.top, nearOld.top, midOld.top, mean(mid.rain), mean(midOld.rain),
            (0 until STEPS).maxOf { mid.force[it] }, mean(mid.force) - mean(midOld.force), (0 until STEPS).maxOf { near.any[it] },
            mo.match, hypot(vx, vy), (first ?: STEPS).toDouble(),
        )
        // L'arrivo: due passi di fila bagnati almeno a metà; se non ci sono, quando la zona intorno si avvicina al massimo.
        val k = (0 until STEPS).firstOrNull { near.rain[it] >= 0.5 && near.rain[it + 1] >= 0.5 }
            ?: mid.rain.max().let { m -> mid.rain.indexOfFirst { it >= m * 0.6 } }
        val minutes = 5 * (k + 1)
        return Signs(values, minutes, strength(last, x, y, vx, vy, minutes))
    }

    /**
     * Che pioggia passa di qui nei prossimi [AHEAD] minuti: ogni 5 minuti, l'intensità da 0 a 7 (come [RadarFrame.step]).
     * [ends] = tra quanti minuti smette, se adesso piove e il radar lo vede; null altrimenti.
     */
    class Outlook(val steps: DoubleArray, val raining: Boolean, val ends: Int?)

    fun outlook(before: RadarFrame, last: RadarFrame, lat: Double, lon: Double): Outlook? {
        val dt = (last.time - before.time) / 60_000.0
        if (dt < 9 || dt > 31) return null
        val (x, y) = RadarGrid.project(lat, lon)
        val cx = x.toInt(); val cy = y.toInt()
        if (!last.covered(cx, cy)) return null
        val mo = motion(before, last, cx / 2, cy / 2, dt)
        val vx = (mo?.x ?: 0) * 2 / dt; val vy = (mo?.y ?: 0) * 2 / dt
        fun around(m: Int, r: Int, from: Int): Double {
            val ux = (x - vx * m).toInt(); val uy = (y - vy * m).toInt()
            var n = 0
            for (j in -r..r) for (i in -r..r) if (last.step(ux + i, uy + j) >= from) n++
            return n.toDouble() / ((2 * r + 1) * (2 * r + 1))
        }
        val steps = DoubleArray(AHEAD / 5) { k ->
            val m = 5 * (k + 1); val ux = (x - vx * m).toInt(); val uy = (y - vy * m).toInt()
            (-1..1).sumOf { j -> (-1..1).sumOf { i -> last.step(ux + i, uy + j) } } / 9.0
        }
        val raining = around(0, 1, 1) >= 0.3
        val ends = if (!raining || mo == null) null else (1..AHEAD / 5 - 2).firstOrNull { k -> (k..k + 2).all { around(5 * it, 2, 1) < DRY } }?.let { it * 5 }
        return Outlook(steps, raining, ends)
    }

    const val AHEAD = 60
    private const val DRY = 0.2

    /** Regressione logistica sugli indizi: il primo numero è la costante. */
    internal fun chance(v: DoubleArray, w: DoubleArray = WEIGHTS): Double =
        1 / (1 + exp(-(w[0] + v.indices.sumOf { v[it] * w[it + 1] })))

    /**
     * Calcolati su 31 episodi di pioggia veri di dicembre 2026 (NewsTest.nowcastSigns scrive gli indizi). Provati su
     * episodi non usati per il calcolo: da [SURE] in su piove circa 4 volte su 5, tra [MAYBE] e [SURE] circa 1 su 2.
     */
    internal val WEIGHTS = doubleArrayOf(-1.871, -1.036, 0.255, 2.627, 0.591, -1.624, -0.397, 1.514, 0.225, 0.924, 0.538, 1.788, 0.295, -0.074)

    /** L'intensità tipica dei primi minuti di pioggia. */
    private fun strength(f: RadarFrame, x: Double, y: Double, vx: Double, vy: Double, from: Int): RainLevel {
        val l = (from..from + 15 step 5).mapNotNull { m -> f.level((x - vx * m).toInt(), (y - vy * m).toInt()) }.sorted()
        return l.getOrNull(l.size / 2)?.takeIf { it >= RainLevel.LIGHT } ?: RainLevel.LIGHT
    }

    private const val HALF = 50 // celle da 2 km: finestra di 200 km

    /** [match]: quanto combaciano, da 0 a 1. */
    private class Motion(val x: Int, val y: Int, val match: Double)

    /** Lo spostamento, in celle da 2 km, che fa combaciare meglio le due immagini attorno al punto. */
    private fun motion(a: RadarFrame, b: RadarFrame, cx: Int, cy: Int, dt: Double): Motion? {
        val reach = Math.ceil(0.85 * dt).toInt() // fino a circa 100 km/h
        val n = 2 * HALF
        val w = n + 2 * reach
        val now = grid(b, cx - HALF, cy - HALF, n)
        val old = grid(a, cx - HALF - reach, cy - HALF - reach, w)
        if (now.count { it > 0 } < 60) return null
        val sumNow = now.sum()
        var best = 0f; var bx = 0; var by = 0
        for (dy in -reach..reach) for (dx in -reach..reach) {
            var both = 0f; var sum = sumNow
            for (j in 0 until n) {
                var p = (j - dy + reach) * w + reach - dx
                var q = j * n
                repeat(n) { val u = old[p++]; both += min(u, now[q++]); sum += u }
            }
            val s = (if (sum > 0) 2 * both / sum else 0f) - 0.0004f * hypot(dx.toFloat(), dy.toFloat())
            if (s > best) { best = s; bx = dx; by = dy }
        }
        return Motion(bx, by, best.toDouble())
    }

    private fun grid(f: RadarFrame, x0: Int, y0: Int, n: Int) = FloatArray(n * n) { k ->
        val x = (x0 + k % n) * 2; val y = (y0 + k / n) * 2
        (f.step(x, y) + f.step(x + 1, y) + f.step(x, y + 1) + f.step(x + 1, y + 1)) / 4f
    }
}

/** Vale la pena scaricare il radar? Solo se la previsione vede pioggia possibile entro [hours] ore, o già in corso. */
fun Forecast.rainPlausible(now: java.time.LocalDateTime, hours: Int = 2): Boolean {
    val i = hourly.indexOf(now)
    return (i..min(i + hours, hourly.time.size - 1)).any {
        (hourly.at("precipitation_probability", it) ?: 0.0) >= 15 || (hourly.at("precipitation", it) ?: 0.0) >= 0.1
    }
}
