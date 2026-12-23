package it.cielo.meteo

import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Astro
import it.cielo.meteo.data.DailySeries
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.GeoParser
import it.cielo.meteo.data.Grade
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Moments
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class MomentsTest {
    private val d0 = LocalDate.of(2026, 5, 16) // novilunio
    private val u = Units()

    private fun forecast(nowHour: Int = 8, vars: Map<String, (LocalDateTime) -> Double> = emptyMap()): Forecast {
        val t = List(96) { d0.atStartOfDay().plusHours(it.toLong()) }
        val def = mapOf<String, (LocalDateTime) -> Double>(
            "temperature_2m" to { 14.0 }, "apparent_temperature" to { 14.0 }, "relative_humidity_2m" to { 50.0 }, "precipitation_probability" to { 0.0 },
            "precipitation" to { 0.0 }, "wind_speed_10m" to { 8.0 }, "wind_gusts_10m" to { 15.0 }, "cloud_cover" to { 10.0 }, "uv_index" to { 2.0 },
            "weather_code" to { 0.0 }, "is_day" to { if (it.hour in 6..19) 1.0 else 0.0 }, "visibility" to { 20000.0 },
        ) + vars
        return Forecast(
            Place("Roma", null, null, 41.89, 12.48), t[nowHour], emptyMap(), HourlySeries(t, def.mapValues { (_, f) -> t.map(f) }),
            DailySeries(listOf(d0), listOf(null), listOf(null), emptyMap()), 20.0, "Europe/Rome", 0,
        )
    }

    @Test fun avoidsRainyHours() {
        val f = forecast(vars = mapOf("precipitation_probability" to { if (it.toLocalDate() == d0 && it.hour in 8..15) 80.0 else 0.0 }))
        val m = Moments.plan(f, Activity.RUN, u).first()
        assertEquals(d0, m.day)
        assertTrue("${m.from}", m.from.hour >= 16)
        assertEquals(Grade.GREAT, m.grade)
        assertTrue(m.to.hour - m.from.hour in 1..3)
    }

    @Test fun rainyDaysAreNotRecommended() {
        val f = forecast(vars = mapOf("precipitation_probability" to { if (it.toLocalDate() == d0.plusDays(1)) 0.0 else 90.0 }))
        val all = Moments.plan(f, Activity.MOTO, u)
        assertEquals(Grade.BAD, all.first().grade)
        assertTrue(all.first().cons.contains("possibile pioggia"))
        assertEquals(d0.plusDays(1), Moments.pick(all)!!.day)
    }

    @Test fun laundryNeedsDryAirAndDaylight() {
        val good = Moments.plan(forecast(), Activity.LAUNDRY, u).first()
        assertTrue(good.score >= 80 && good.from.hour >= 6 && good.to.hour <= 20)
        val damp = Moments.plan(forecast(vars = mapOf("relative_humidity_2m" to { 95.0 }, "cloud_cover" to { 100.0 }, "temperature_2m" to { 8.0 })), Activity.LAUNDRY, u).first()
        assertTrue(damp.score < 40 && "asciugano piano" in damp.cons)
    }

    @Test fun starsOnlyInTheDark() {
        val all = Moments.plan(forecast(), Activity.STARS, u)
        val m = all.first()
        // A metà maggio a Roma il cielo è buio più o meno dalle 22 alle 4; la notte dopo mezzanotte vale per la sera prima.
        assertEquals(d0, m.day)
        assertTrue("${m.from}", m.from.hour >= 21 || m.from.hour <= 4)
        assertEquals("Stanotte", m.dayLabel(d0))
        assertEquals("Stanotte", m.dayLabel(d0.plusDays(1))) // se si guarda l'app dopo mezzanotte
        assertTrue(m.score >= 80)
        assertTrue(Moments.plan(forecast(vars = mapOf("cloud_cover" to { 100.0 })), Activity.STARS, u).all { it.grade == Grade.BAD })
    }

    @Test fun lateInTheDaySkipsToday() {
        val all = Moments.plan(forecast(nowHour = 23), Activity.RUN, u)
        assertEquals(d0.plusDays(1), all.first().day)
        assertNull(Moments.pick(emptyList()))
    }

    @Test fun sunAndMoon() {
        // Solstizio d'estate a mezzogiorno solare a Roma: 90 - 41,9 + 23,4.
        assertEquals(71.5, Astro.sunAltitude(LocalDateTime.of(2026, 6, 21, 11, 12), 41.9, 12.5), 0.3)
        assertTrue(Astro.moonLight(LocalDateTime.of(2026, 12, 24, 1, 28)) > 0.99) // luna piena
        assertTrue(Astro.moonLight(LocalDateTime.of(2026, 8, 12, 17, 37)) < 0.01) // luna nuova (eclissi di sole)
        // Durante l'eclissi, a La Coruña, Sole e Luna sono nello stesso punto del cielo.
        val t = LocalDateTime.of(2026, 8, 12, 18, 28)
        assertEquals(Astro.sunAltitude(t, 43.37, -8.4), Astro.moonAltitude(t, 43.37, -8.4), 1.5)
    }

    @Test fun searchPutsLikelyPlacesFirst() {
        val json = """{"results":[
            {"name":"Reggio","latitude":44.74,"longitude":7.976,"country_code":"IT","population":19,"country":"Italia","admin1":"Piemonte","admin2":"Provincia di Cuneo","admin3":"Comune di Piobesi d'Alba"},
            {"name":"Reggio","latitude":29.83,"longitude":-89.75,"country_code":"US","country":"Stati Uniti","admin1":"Louisiana"},
            {"name":"Reggio Calabria","latitude":38.11,"longitude":15.66,"country_code":"IT","population":182455,"country":"Italia","admin1":"Calabria","admin2":"Provincia di Reggio Calabria","admin3":"Comune di Reggio Calabria"}]}"""
        val r = GeoParser.parse(json, "reggio")
        assertEquals(listOf("Reggio Calabria", "Reggio", "Reggio"), r.map { it.place.name })
        assertEquals("nel comune di Piobesi d'Alba, Provincia di Cuneo, Piemonte", r[1].detail)
        assertEquals("Louisiana, Stati Uniti", r[2].detail)
        assertEquals(listOf("Louisiana, Stati Uniti"), GeoParser.parse(json, "reggio louisiana", listOf("louisiana")).map { it.detail })
        assertTrue(GeoParser.parse("""{"generationtime_ms":0.1}""", "zzz").isEmpty())
    }

    @Test fun briefsForOneOrMorePlaces() {
        val one = """{"current":{"temperature_2m":7.4,"weather_code":3,"is_day":0},"daily":{"temperature_2m_max":[9.1],"temperature_2m_min":[null]}}"""
        val a = Place("A", null, null, 1.0, 1.0); val b = Place("B", null, null, 2.0, 2.0)
        assertEquals(7.4, GeoParser.briefs(listOf(a), one)[a.key]!!.temp!!, 0.0)
        val two = GeoParser.briefs(listOf(a, b), "[$one,$one]")
        assertEquals(2, two.size)
        assertEquals(false, two[b.key]!!.isDay); assertNull(two[b.key]!!.min)
    }
}
