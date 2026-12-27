package it.cielo.meteo

import it.cielo.meteo.data.AppUpdate
import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.Climate
import it.cielo.meteo.data.ClimateStats
import it.cielo.meteo.data.DailySeries
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Member
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BlendTest {
    @Test fun circularMeanAcrossNorth() {
        assertEquals(0.0, Blend.circularMean(listOf(350.0, 10.0))!! % 360, 0.01)
        assertEquals(90.0, Blend.circularMean(listOf(80.0, 100.0))!!, 0.01)
        assertNull(Blend.circularMean(emptyList()))
        assertNull(Blend.circularMean(listOf(0.0, 180.0))) // direzioni opposte: nessuna media
    }

    @Test fun dewPointMagnus() {
        assertEquals(20.0, Blend.dewPoint(20.0, 100.0), 0.1)
        assertEquals(9.3, Blend.dewPoint(20.0, 50.0), 0.2)
    }

    @Test fun weatherCodeFromConsensus() {
        // 3 fonti su 10 vedono temporale → temporale
        assertEquals(95, Blend.weatherCode(List(7) { 3 } + List(3) { 95 }, 1.0, 15.0, 90.0, 0.8))
        // 2 su 10: non basta
        assertEquals(61, Blend.weatherCode(List(8) { 61 } + List(2) { 95 }, 1.0, 15.0, 90.0, 0.8))
        // pioggia prevista da poche fonti: resta nuvoloso
        assertEquals(3, Blend.weatherCode(List(10) { 3 }, 0.2, 15.0, 90.0, 0.2))
        // freddo → neve
        assertEquals(73, Blend.weatherCode(List(10) { 73 }, 2.0, -1.0, 100.0, 1.0))
        // sereno
        assertEquals(0, Blend.weatherCode(List(10) { 0 }, 0.0, 15.0, 5.0, 0.0))
        // nebbia a maggioranza
        assertEquals(45, Blend.weatherCode(List(6) { 45 } + List(4) { 3 }, 0.0, 5.0, 100.0, 0.0))
        // una sola fonte con temporale (scelta di una fonte singola)
        assertEquals(95, Blend.weatherCode(listOf(95), 3.0, 20.0, 80.0, 1.0))
    }

    @Test fun dailyCode() {
        assertEquals(63, Blend.dailyCode(List(24) { 61 }, 8.0, List(10) { 100.0 }))
        assertEquals(0, Blend.dailyCode(List(24) { 0 }, 0.0, List(10) { 5.0 }))
        assertEquals(95, Blend.dailyCode(List(23) { 3 } + 95, 2.0, List(10) { 80.0 }))
    }

    @Test fun metnoSymbols() {
        assertEquals(0, Blend.metnoCode("clearsky_day"))
        assertEquals(95, Blend.metnoCode("heavyrainandthunder"))
        assertEquals(80, Blend.metnoCode("lightrainshowers_night"))
        assertEquals(75, Blend.metnoCode("heavysnow"))
        assertEquals(61, Blend.metnoCode("lightrain"))
        assertEquals(45, Blend.metnoCode("fog"))
    }

    private fun forecast(hours: Int): Forecast {
        val t0 = LocalDateTime.of(2026, 12, 15, 0, 0)
        val time = (0 until hours).map { t0.plusHours(it.toLong()) }
        val h = HourlySeries(
            time, mapOf(
                "temperature_2m" to List(hours) { 10.0 },
                "apparent_temperature" to List(hours) { 8.0 },
                "precipitation" to List(hours) { 0.0 },
                "precipitation_probability" to List(hours) { 0.0 },
                "weather_code" to List(hours) { 0.0 },
                "cloud_cover" to List(hours) { 0.0 },
            )
        )
        val days = (0 until hours / 24).map { LocalDate.of(2026, 12, 15).plusDays(it.toLong()) }
        val d = DailySeries(days, days.map { null }, days.map { null }, mapOf("temperature_2m_max" to days.map { 10.0 }, "temperature_2m_min" to days.map { 10.0 }))
        return Forecast(Place("X", null, null, 0.0, 0.0), t0, emptyMap(), h, d, 0.0, "Europe/Rome", 0)
    }

    @Test fun blendAveragesSourcesAndRecomputesDays() {
        val f = forecast(48)
        val n = f.hourly.time.size
        fun member(id: String, t: Double, p: Double) = Member(
            Sources.byId(id)!!,
            mapOf(
                "temperature_2m" to List(n) { t }, "precipitation" to List(n) { p },
                "weather_code" to List(n) { if (p > 0) 61.0 else 3.0 }, "cloud_cover" to List(n) { 100.0 },
            )
        )
        val ens = Ensemble(f.hourly.time, listOf(member("ecmwf_ifs025", 12.0, 0.0), member("gfs_seamless", 14.0, 1.0), member("icon_seamless", 16.0, 2.0)), 0)

        val b = Blend.apply(f, ens, Blend.CONSENSUS)
        assertEquals(14.0, b.hourly.at("temperature_2m", 5)!!, 1e-9)
        assertEquals(12.0, b.hourly.at("temperature_2m_models_min", 5)!!, 1e-9)
        assertEquals(16.0, b.hourly.at("temperature_2m_models_max", 5)!!, 1e-9)
        assertEquals(12.0, b.hourly.at("apparent_temperature", 5)!!, 1e-9) // spostata come la temperatura (+4)
        assertEquals(3.1 / 2.6, b.hourly.at("precipitation", 5)!!, 1e-9) // ICON pesa 1,2, le altre due 0,7
        assertEquals(66.0, b.hourly.at("precipitation_probability", 5)!!, 1.0) // 2 fonti su 3 con il loro peso, probabilità tarata
        assertTrue(b.trust.all { it == null }) // tre fonti: troppo poche per dire quanto fidarsi
        assertEquals(61, b.hourly.at("weather_code", 5)!!.toInt())
        assertEquals(14.0, b.daily.at("temperature_2m_max", 0)!!, 1e-9)
        assertEquals(24 * 3.1 / 2.6, b.daily.at("precipitation_sum", 0)!!, 1e-9)
        assertEquals(3, b.sourceCount)
        assertEquals("Media di 3 fonti", b.sourceLabel)

        // una sola fonte
        val g = Blend.apply(f, ens, "gfs_seamless")
        assertEquals(14.0, g.hourly.at("temperature_2m", 5)!!, 1e-9)
        assertEquals("NOAA GFS", g.sourceLabel)

        // "miglior modello": nulla cambia
        assertEquals(10.0, Blend.apply(f, ens, Blend.BEST).hourly.at("temperature_2m", 5)!!, 1e-9)
    }

    @Test fun blendKeepsBaseWhereTooFewSources() {
        val f = forecast(24)
        val one = Member(Sources.byId("gfs_seamless")!!, mapOf("temperature_2m" to List(24) { 30.0 }))
        val b = Blend.apply(f, Ensemble(f.hourly.time, listOf(one), 0), Blend.CONSENSUS)
        assertEquals(10.0, b.hourly.at("temperature_2m", 3)!!, 1e-9)
    }
}

class ClimateTest {
    @Test fun percentile() {
        val v = (1..11).map { it.toDouble() }
        assertEquals(6.0, ClimateStats.percentile(v, 50.0), 1e-9)
        assertEquals(2.0, ClimateStats.percentile(v, 10.0), 1e-9)
        assertEquals(10.0, ClimateStats.percentile(v, 90.0), 1e-9)
    }

    @Test fun computeUsesWindowAndRecords() {
        // 30 anni, tmax = 10 + (anno - 1996) * 0.1, un anno con record
        val dates = ArrayList<LocalDate>(); val tmax = ArrayList<Double?>(); val tmin = ArrayList<Double?>(); val p = ArrayList<Double?>()
        var d = LocalDate.of(1996, 1, 1)
        while (d.year <= 2025) {
            dates += d
            tmax += if (d == LocalDate.of(2015, 7, 20)) 40.0 else 10.0 + (d.year - 1996) * 0.1
            tmin += 0.0
            p += if (d.dayOfMonth % 4 == 0) 4.0 else 0.0
            d = d.plusDays(1)
        }
        val c = ClimateStats.compute(dates, tmax, tmin, p)
        assertEquals(1996, c.fromYear); assertEquals(2025, c.toYear)
        val jan = c.forDate(LocalDate.of(2027, 1, 15))!!
        assertEquals(11.45, jan.tmaxMean, 0.01)
        assertEquals(12.9, jan.recordMax, 0.01)
        assertEquals(2025, jan.recordMaxYear)
        val jul = c.forDate(LocalDate.of(2026, 7, 22))!! // entro ±3 giorni dal 20 luglio
        assertEquals(40.0, jul.recordMax, 0.01)
        assertEquals(2015, jul.recordMaxYear)
        assertTrue(jul.tmaxP90 < 20.0) // un solo giorno estremo non sposta il 90° percentile
        assertNotNull(c.forDate(LocalDate.of(2028, 2, 29)))
        assertEquals(1.0, jan.precipMean, 0.3)
    }

    @Test fun leapDayIndex() {
        assertEquals(59, Climate.dayIndex(LocalDate.of(2024, 2, 29)))
        assertEquals(60, Climate.dayIndex(LocalDate.of(2026, 3, 1)))
        assertEquals(365, Climate.dayIndex(LocalDate.of(2026, 12, 31)))
    }
}

class UpdateTest {
    @Test fun versionFromTag() {
        assertEquals(12, AppUpdate.codeFromTag("v1.12"))
        assertEquals(0, AppUpdate.codeFromTag("v1.0"))
        assertEquals(103, AppUpdate.codeFromTag("v1.103"))
        assertNull(AppUpdate.codeFromTag("latest"))
    }
}
