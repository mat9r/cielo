package it.cielo.meteo

import it.cielo.meteo.background.Background
import it.cielo.meteo.background.WeatherWidget
import it.cielo.meteo.data.AlertKind
import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.Alerts
import it.cielo.meteo.data.DailySeries
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.movedTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlertsTest {
    private val t0 = LocalDateTime.of(2026, 12, 22, 0, 0)
    private val rules = AlertRules()
    private val u = Units()

    /** Due giorni sereni a 10°, con le ore di pioggia, temporale ecc. indicate. */
    private fun forecast(
        now: LocalDateTime, rain: IntRange = IntRange.EMPTY, prob: Double = 80.0, code: Double = 61.0,
        gust: Map<Int, Double> = emptyMap(), temp: Map<Int, Double> = emptyMap(),
    ): Forecast {
        val idx = 0 until 48
        val time = idx.map { t0.plusHours(it.toLong()) }
        val h = HourlySeries(
            time, mapOf(
                "temperature_2m" to idx.map { temp[it] ?: 10.0 }, "apparent_temperature" to idx.map { 8.0 },
                "precipitation" to idx.map { if (it in rain) 1.0 else 0.0 },
                "precipitation_probability" to idx.map { if (it in rain) prob else 0.0 },
                "weather_code" to idx.map { if (it in rain) code else 0.0 },
                "wind_gusts_10m" to idx.map { gust[it] ?: 10.0 }, "is_day" to idx.map { 1.0 },
            )
        )
        val days = listOf(t0.toLocalDate(), t0.toLocalDate().plusDays(1))
        val d = DailySeries(days, emptyList(), emptyList(), mapOf(
            "temperature_2m_max" to listOf(12.0, 13.0), "temperature_2m_min" to listOf(4.0, 5.0), "weather_code" to listOf(61.0, 0.0)))
        return Forecast(Place("Roma", null, null, 0.0, 0.0), now, mapOf("temperature_2m" to 3.0), h, d, 0.0, "Europe/Rome", 0)
    }

    private fun kinds(f: Forecast, now: LocalDateTime, r: AlertRules = rules) = Alerts.evaluate(f, now, r, u).map { it.kind }

    @Test fun rainOnlyWhenApproachingAndLikely() {
        val at = t0.plusHours(12).plusMinutes(20)
        val a = Alerts.evaluate(forecast(at, rain = 15..17), at, rules, u).single()
        assertEquals(AlertKind.RAIN, a.kind)
        assertEquals("☔ Pioggia in arrivo dalle 15:00", a.title)
        assertTrue(a.text, "fino alle 18:00" in a.text && "3 mm" in a.text)
        assertTrue(kinds(forecast(at, rain = 16..17), at).isEmpty()) // ancora lontana
        assertTrue(kinds(forecast(at, rain = 12..17), at).isEmpty()) // piove già
        assertTrue(kinds(forecast(at, rain = 15..17, prob = 35.0), at).isEmpty()) // poco probabile
        assertEquals(listOf(AlertKind.RAIN), kinds(forecast(at, rain = 15..17, prob = 35.0), at, rules.copy(rainProb = 30)))
        assertTrue(kinds(forecast(at, rain = 15..17), at, rules.copy(rain = false)).isEmpty())
        assertTrue("Neve" in Alerts.evaluate(forecast(at, rain = 15..17, code = 73.0), at, rules, u).single().title)
    }

    @Test fun stormReplacesRain() {
        val at = t0.plusHours(12)
        assertEquals(listOf(AlertKind.STORM), kinds(forecast(at, rain = 14..15, code = 95.0), at))
    }

    @Test fun windAndFrostThresholds() {
        val at = t0.plusHours(18)
        assertEquals(listOf(AlertKind.WIND), kinds(forecast(at, gust = mapOf(20 to 65.0)), at))
        assertTrue(kinds(forecast(at, gust = mapOf(20 to 55.0)), at).isEmpty())
        val cold = mapOf(29 to -2.0)
        assertEquals(listOf(AlertKind.FROST), kinds(forecast(at, temp = cold), at))
        assertTrue(kinds(forecast(at, temp = cold), at, rules.copy(frostC = -3)).isEmpty())
        assertTrue(kinds(forecast(at, temp = cold), t0.plusHours(15)).isEmpty()) // solo la sera
    }

    @Test fun sameEventIsNotRepeated() {
        val at = t0.plusHours(12)
        val a = Alerts.evaluate(forecast(at, rain = 14..15), at, rules, u)
        assertEquals(1, Alerts.onlyNew(a, emptyMap()).size)
        assertEquals(0, Alerts.onlyNew(a, mapOf(AlertKind.RAIN to t0.plusHours(15))).size) // slittata di un'ora
        assertEquals(1, Alerts.onlyNew(a, mapOf(AlertKind.RAIN to t0.plusHours(4))).size) // un'altra pioggia
        assertEquals(1, Alerts.onlyNew(a, mapOf(AlertKind.WIND to t0.plusHours(14))).size)
    }

    @Test fun quietHours() {
        assertTrue(Alerts.isQuiet(LocalTime.of(23, 0)))
        assertTrue(Alerts.isQuiet(LocalTime.of(6, 59)))
        assertFalse(Alerts.isQuiet(LocalTime.of(7, 0)))
        assertFalse(Alerts.isQuiet(LocalTime.of(22, 0)))
    }

    @Test fun morningSummary() {
        val at = t0.plusHours(7).plusMinutes(30)
        val (title, text) = Alerts.morning(forecast(at, rain = 15..17), at, u)!!
        assertEquals("Roma: 4° / 12°, pioggia debole", title)
        assertEquals("Pioggia dalle 15:00 fino alle 18:00: prendi l'ombrello. Fresco: serve una giacca.", text)
        assertTrue(Alerts.morning(forecast(at), at, u)!!.second.startsWith("Niente pioggia prevista."))
        assertTrue("fino a mezzanotte" in Alerts.morning(forecast(at, rain = 7..30), at, u)!!.second)
        // il giorno dopo si usa la colonna giusta
        assertTrue("5° / 13°, sereno" in Alerts.morning(forecast(at), at.plusDays(1), u)!!.first)
    }

    @Test fun staleCurrentValuesAreReplaced() {
        val f = forecast(t0.plusHours(6))
        assertEquals(3.0, f.movedTo(t0.plusHours(6).plusMinutes(40)).cur("temperature_2m")!!, 0.0)
        assertEquals(10.0, f.movedTo(t0.plusHours(9)).cur("temperature_2m")!!, 0.0)
        assertEquals(9, f.movedTo(t0.plusHours(9).plusMinutes(5)).nowIndex)
    }

    @Test fun widgetRainLine() {
        val at = t0.plusHours(12)
        assertEquals("12 ore senza pioggia", WeatherWidget.rainLine(forecast(at)))
        assertEquals("Pioggia dalle 15:00", WeatherWidget.rainLine(forecast(at, rain = 15..16)))
        assertEquals("Pioggia fino alle 14:00", WeatherWidget.rainLine(forecast(at, rain = 10..13)))
    }

    @Test fun nextMorningAlarm() {
        val z = ZoneId.of("Europe/Rome")
        val at = ZonedDateTime.of(t0.plusHours(6), z)
        assertEquals(ZonedDateTime.of(t0.withHour(7).withMinute(30), z), Background.nextMorning(at, 450))
        assertEquals(ZonedDateTime.of(t0.plusDays(1).withHour(7).withMinute(30), z), Background.nextMorning(at.plusHours(2), 450))
    }
}
