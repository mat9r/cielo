package it.cielo.meteo

import it.cielo.meteo.data.DailySeries
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Hours
import it.cielo.meteo.data.NextRain
import it.cielo.meteo.data.Nowcast
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.RadarView
import it.cielo.meteo.data.RainLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** La pioggia delle prossime ore, tra radar e previsione. */
class NextRainTest {
    private val now = LocalDateTime.of(2026, 12, 26, 15, 12)
    private val shot = now.minusMinutes(7).atZone(ZoneId.of("Europe/Rome")).toInstant().toEpochMilli() // immagine delle 15:05

    private fun forecast(wet: Set<Int>, code: Double = 61.0): Forecast {
        val t = List(48) { LocalDate.of(2026, 12, 26).atStartOfDay().plusHours(it.toLong()) }
        fun s(yes: Double, no: Double) = List(48) { if (it in wet) yes else no }
        return Forecast(
            Place("Bologna", null, null, 44.5, 11.3), now.withMinute(0), emptyMap(),
            HourlySeries(t, mapOf("precipitation" to s(1.2, 0.0), "precipitation_probability" to s(60.0, 5.0), "weather_code" to s(code, 3.0))),
            DailySeries(emptyList(), emptyList(), emptyList(), emptyMap()), 50.0, "Europe/Rome", 0,
        )
    }
    private fun radar(raining: Boolean, ends: Int? = null, a: Nowcast.Arrival? = null) = RadarView(shot, Nowcast.Outlook(DoubleArray(12) { if (raining && (ends == null || it * 5 < ends)) 2.0 else 0.0 }, raining, ends), a)
    private fun say(f: Forecast, r: RadarView?) = NextRain.of(f, r, now)?.text

    @Test fun whileItRains() {
        assertEquals("Smette verso le 15:35, riprende verso le 18.", say(forecast(setOf(15, 18, 19)), radar(true, 30)))
        assertEquals("Smette verso le 15:30, poi niente pioggia almeno fino alle 21.", say(forecast(setOf(15)), radar(true, 25)))
        assertEquals("Smette verso le 15:30, ma dovrebbe essere solo una pausa.", say(forecast(setOf(15, 16, 17)), radar(true, 25)))
        assertEquals("Potrebbe smettere verso le 15:45, poi niente pioggia almeno fino alle 21.", say(forecast(setOf(15)), radar(true, 40)))
        assertEquals("Sta smettendo di piovere, riprende verso le 18.", say(forecast(setOf(15, 18)), radar(true, 5)))
        assertEquals("Piove ancora, fin verso le 18.", say(forecast(setOf(15, 16, 17)), radar(true)))
        assertEquals("Piove, e continua per molte ore.", say(forecast((15..40).toSet()), radar(true)))
        assertEquals("Piove, e per ora non sembra smettere.", say(forecast(emptySet()), radar(true)))
        assertEquals("Nevica ancora, fin verso le 18.", say(forecast(setOf(15, 16, 17), 73.0), radar(true)))
    }

    @Test fun beforeItRains() {
        assertEquals("Pioggia moderata in arrivo verso le 15:25, fin verso le 18.", say(forecast(setOf(15, 16, 17)), radar(false, a = Nowcast.Arrival(20, RainLevel.MODERATE, 0.8))))
        assertEquals("Possibile pioggia debole verso le 15:45.", say(forecast(emptySet()), radar(false, a = Nowcast.Arrival(40, RainLevel.LIGHT, 0.4))))
        assertEquals("Pioggia dalle 18 alle 20, probabilità 60%.", say(forecast(setOf(18, 19)), radar(false)))
        assertEquals("Pioggia dalle 18 alle 20, probabilità 60%.", say(forecast(setOf(18, 19)), null))
        assertEquals("il radar vede asciutto fino alle 15:50", "Possibile pioggia tra meno di un'ora, probabilità 60%.", say(forecast(setOf(15)), radar(false)))
        assertEquals("Possibile pioggia in quest'ora, probabilità 60%.", NextRain.of(forecast(setOf(15)).copy(current = mapOf("precipitation" to 0.0)), null, now)!!.text)
        assertNull(say(forecast(setOf(22)), radar(false))); assertNull(say(forecast(emptySet()), null))
    }

    @Test fun hoursGoForward() {
        assertEquals(listOf(1.0, 2.0, null), Hours.forward("precipitation_icon_eu", listOf(0.0, 1.0, 2.0)))
        assertEquals(listOf(61.0, 3.0, 3.0), Hours.forward("weather_code", listOf(0.0, 61.0, 3.0)))
        assertEquals(listOf(5.0, 6.0), Hours.forward("temperature_2m", listOf(5.0, 6.0))); assertEquals(listOf(5.0, 6.0), Hours.forward("rainbow", listOf(5.0, 6.0)))
    }

    @Test fun barsDoNotOverlap() {
        val r = NextRain.of(forecast(setOf(15, 16, 20)), radar(true), now)!!
        assertEquals(LocalDateTime.of(2026, 12, 26, 15, 10), r.from); assertEquals(r.from, r.bars.first().start)
        assertTrue(r.bars.zipWithNext().all { (a, b) -> a.end <= b.start && (a.radar || !b.radar) })
        assertEquals(LocalDateTime.of(2026, 12, 26, 15, 50), r.bars.first { !it.radar }.start)
        val old = NextRain.of(forecast(setOf(15, 16)), RadarView(shot - 40 * 60_000L, radar(false).outlook, null), now)!!
        assertTrue("un'immagine vecchia non conta", old.bars.none { it.radar }); assertEquals("Piove ancora, fin verso le 17.", old.text)
        listOf(0.05 to 0.0, 0.1 to 1.0, 1.25 to 2.5, 80.0 to 7.0).forEach { (mm, l) -> assertEquals(l, NextRain.level(mm), 0.01) }
    }
}
