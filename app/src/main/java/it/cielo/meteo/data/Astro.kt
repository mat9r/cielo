package it.cielo.meteo.data

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Sole e Luna con formule semplificate (errore sotto un grado): bastano per sapere quando il cielo è buio. */
object Astro {
    private fun rad(d: Double) = Math.toRadians(d)

    private fun days(utc: LocalDateTime) = utc.toEpochSecond(ZoneOffset.UTC) / 86400.0 - 10957.5 // da J2000

    private fun altitude(d: Double, lon: Double, lat: Double, siteLat: Double, siteLon: Double): Double {
        val eps = rad(23.4393 - 0.0000004 * d)
        val ra = atan2(sin(lon) * cos(eps) - Math.tan(lat) * sin(eps), cos(lon))
        val dec = asin(sin(lat) * cos(eps) + cos(lat) * sin(eps) * sin(lon))
        val sidereal = rad(280.46062 + 360.98564737 * d + siteLon)
        val ha = sidereal - ra
        val p = rad(siteLat)
        return Math.toDegrees(asin(sin(p) * sin(dec) + cos(p) * cos(dec) * cos(ha)))
    }

    private fun sunLon(d: Double): Double {
        val g = rad(357.529 + 0.98560028 * d)
        return rad(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
    }

    private fun moon(d: Double): Pair<Double, Double> {
        val l = 218.316 + 13.176396 * d
        val m = rad(134.963 + 13.064993 * d)
        val f = rad(93.272 + 13.229350 * d)
        val el = rad(297.850 + 12.190749 * d) // elongazione media
        val ms = rad(357.529 + 0.98560028 * d)
        val lon = l + 6.289 * sin(m) + 1.274 * sin(2 * el - m) + 0.658 * sin(2 * el) + 0.214 * sin(2 * m) - 0.186 * sin(ms) - 0.114 * sin(2 * f)
        val lat = 5.128 * sin(f) + 0.281 * sin(m + f) + 0.278 * sin(m - f) + 0.173 * sin(2 * el - f)
        return rad(lon) to rad(lat)
    }

    fun sunAltitude(utc: LocalDateTime, lat: Double, lon: Double): Double = days(utc).let { altitude(it, sunLon(it), 0.0, lat, lon) }

    fun moonAltitude(utc: LocalDateTime, lat: Double, lon: Double): Double = days(utc).let { d -> moon(d).let { altitude(d, it.first, it.second, lat, lon) } }

    /** Parte illuminata della Luna, 0..1. */
    fun moonLight(utc: LocalDateTime): Double {
        val d = days(utc)
        val (lon, lat) = moon(d)
        return (1 - cos(lat) * cos(lon - sunLon(d))) / 2
    }
}
