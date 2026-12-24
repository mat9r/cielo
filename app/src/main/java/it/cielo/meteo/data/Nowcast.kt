package it.cielo.meteo.data

import kotlin.math.hypot
import kotlin.math.min

/**
 * "Sta per piovere": misura come si è spostata la pioggia tra due immagini radar e la fa proseguire in linea retta.
 *
 * Provato su 16 episodi veri (17-23 dicembre 2026, punti asciutti entro 40 km dalla pioggia), con queste soglie: su 4
 * avvisi 3 sono giusti e uno no o porta solo qualche goccia; si prende circa metà delle piogge in arrivo; quando arriva,
 * 8 volte su 10 l'orario è giusto entro 10 minuti. La pioggia che nasce sul posto non si può prevedere così.
 */
object Nowcast {
    const val MAX_MIN = 45

    /** Tra quanti minuti dall'ultima immagine arriva la pioggia e quanto è forte. */
    data class Arrival(val minutes: Int, val level: RainLevel)

    /** null = piove già, non arriva niente o non si capisce. [before] deve essere di 10-30 minuti prima di [last]. */
    fun arrival(before: RadarFrame, last: RadarFrame, lat: Double, lon: Double): Arrival? {
        val dt = (last.time - before.time) / 60_000.0
        if (dt < 9 || dt > 31) return null
        val (x, y) = RadarGrid.project(lat, lon)
        val cx = x.toInt(); val cy = y.toInt()
        if (!last.covered(cx, cy)) return null
        for (dy in -1..1) for (dx in -1..1) if (last.level(cx + dx, cy + dy) != null) return null // piove già, anche poco
        val (mx, my) = motion(before, last, cx / 2, cy / 2, dt) ?: return null
        val vx = mx * 2 / dt; val vy = my * 2 / dt // km al minuto

        var run = 0
        for (m in 5..MAX_MIN + 5 step 5) {
            val ux = (x - vx * m).toInt(); val uy = (y - vy * m).toInt()
            val r = 1 + m / 20 // più si va avanti, meno si è precisi: si guarda una zona più larga
            var wet = 0
            for (j in -r..r) for (i in -r..r) if ((last.level(ux + i, uy + j)?.ordinal ?: -1) >= RainLevel.LIGHT.ordinal) wet++
            if (wet * 2 >= (2 * r + 1) * (2 * r + 1)) { if (++run == 2) return Arrival(m - 5, strength(last, x, y, vx, vy, m - 5)) } else run = 0
        }
        return null
    }

    /** L'intensità tipica dei primi minuti di pioggia. */
    private fun strength(f: RadarFrame, x: Double, y: Double, vx: Double, vy: Double, from: Int): RainLevel {
        val l = (from..from + 15 step 5).mapNotNull { m -> f.level((x - vx * m).toInt(), (y - vy * m).toInt()) }.sorted()
        return l.getOrNull(l.size / 2)?.takeIf { it >= RainLevel.LIGHT } ?: RainLevel.LIGHT
    }

    private const val HALF = 50 // celle da 2 km: finestra di 200 km

    /** Lo spostamento, in celle da 2 km, che fa combaciare meglio le due immagini attorno al punto. */
    private fun motion(a: RadarFrame, b: RadarFrame, cx: Int, cy: Int, dt: Double): Pair<Int, Int>? {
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
        return if (best >= 0.5f) bx to by else null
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
