package it.cielo.meteo

import it.cielo.meteo.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class SeenTest {
    private val t0 = LocalDateTime.of(2026, 12, 27, 0, 0)
    private val now = t0.plusHours(14).plusMinutes(35)
    private val shot = now.minusMinutes(5).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun forecast(code: Double = 3.0, mm: Double = 0.0, temp: Double = 9.0): Forecast {
        val idx = 0 until 48
        val h = HourlySeries(idx.map { t0.plusHours(it.toLong()) }, mapOf(
            "weather_code" to idx.map { code }, "precipitation" to idx.map { mm }, "precipitation_probability" to idx.map { 5.0 }, "temperature_2m" to idx.map { temp }))
        val d = DailySeries(listOf(t0.toLocalDate(), t0.toLocalDate().plusDays(1)), emptyList(), emptyList(),
            mapOf("weather_code" to listOf(code, code), "precipitation_sum" to listOf(0.0, 0.0), "precipitation_probability_max" to listOf(5.0, 5.0)))
        return Forecast(Place("Roma", null, null, 41.9, 12.5), now, mapOf("weather_code" to code, "temperature_2m" to temp, "precipitation" to 0.0), h, d, 0.0, "UTC", 0)
    }

    private fun view(raining: Boolean = true, level: Double = 2.5, ends: Int? = null, time: Long = shot) =
        RadarView(time, Nowcast.Outlook(DoubleArray(12) { if (ends == null || (it + 1) * 5 < ends) level else 0.0 }, raining, ends), null)

    /** Il caso segnalato: fuori piove, la media delle fonti dice "coperto". */
    @Test fun radarBeatsDryForecast() {
        val f = forecast().seenBy(view(), now)
        assertEquals(Sky.RAIN, Scenes(true).now(f).sky)
        assertEquals(Sky.RAIN, Scenes(true).hour(f, 14).sky)
        assertTrue(f.hourly.isWet(14)); assertTrue("continua", f.hourly.isWet(15)); assertFalse(f.hourly.isWet(16)); assertFalse(f.hourly.isWet(13))
        assertEquals(Sky.RAIN, WeatherCodes.sky(f.daily.at("weather_code", 0)!!.toInt())); assertEquals(3.0, f.daily.at("weather_code", 1)!!, 0.0)
        assertTrue(f.daily.at("precipitation_sum", 0)!! > 0.3)
        assertEquals(shot, f.seenAt)
        assertTrue(Insights.simple(f, Units(), null).any { "già in corso" in it.text })
    }

    @Test fun leavesTheRestAlone() {
        val f = forecast()
        assertSame(f, f.seenBy(null, now))
        assertSame("non piove", f, f.seenBy(view(raining = false), now))
        assertSame("vecchia", f, f.seenBy(view(time = shot - 40 * 60_000L), now))
        assertSame("già finita", f, f.seenBy(view(ends = 5), now))
        // La pioggia prevista non si toglie, e temporali e neve restano quelli della previsione.
        assertEquals(95.0, forecast(code = 95.0, mm = 3.0).seenBy(view(), now).cur("weather_code")!!, 0.0)
        assertEquals(3.0, forecast(code = 95.0, mm = 3.0).seenBy(view(), now).hourly.at("precipitation", 14)!!, 0.0)
        // Finisce presto: l'ora dopo resta com'era.
        assertFalse(forecast().seenBy(view(ends = 20), now).hourly.isWet(15))
    }

    @Test fun snowAndStrength() {
        assertEquals(71.0, forecast(temp = -1.0).seenBy(view(level = 2.0), now).cur("weather_code")!!, 0.0)
        assertEquals(61.0, forecast().seenBy(view(level = 1.8), now).cur("weather_code")!!, 0.0)
        assertEquals(65.0, forecast().seenBy(view(level = 5.5), now).cur("weather_code")!!, 0.0)
        for (mm in listOf(0.1, 0.4, 1.0, 3.0, 8.0, 30.0)) assertEquals(mm, RainLevel.mm(NextRain.level(mm)), 1e-5)
    }

    /** Il radar si guarda anche se la pioggia la vede una fonte sola. */
    @Test fun oneSourceIsEnoughToLook() {
        val f = forecast()
        fun ens(vararg wet: Int) = Ensemble(f.hourly.time, listOf(
            Member(Sources.byId("gfs_seamless")!!, mapOf("precipitation" to List(48) { 0.0 })),
            Member(Sources.byId("icon_seamless")!!, mapOf("precipitation" to List(48) { if (it in wet) 0.3 else 0.0 }))), 0)
        assertTrue(f.rainPossible(now, null))
        assertFalse(f.rainPossible(now, ens())); assertFalse(f.rainPossible(now, ens(20)))
        assertTrue(f.rainPossible(now, ens(13))); assertTrue(f.rainPossible(now, ens(16)))
    }

    @Test fun betterSourcesCountMore() {
        val time = List(48) { t0.plusHours(it.toLong()) }
        fun m(id: String, mm: Double) = Member(Sources.byId(id)!!, mapOf("temperature_2m" to List(48) { 9.0 }, "precipitation" to List(48) { mm }, "cloud_cover" to List(48) { 90.0 }))
        val good = listOf("italia_meteo_arpae_icon_2i", "icon_seamless", "meteofrance_seamless"); val poor = listOf("gfs_seamless", "gem_seamless", "jma_seamless", "cma_grapes_global", "ecmwf_ifs025")
        fun code(wet: List<String>) = Blend.apply(forecast(), Ensemble(time, (good + poor).map { m(it, if (it in wet) 0.6 else 0.0) }, 0), Blend.CONSENSUS).hourly.at("weather_code", 14)!!
        assertTrue("3 su 8 ma le migliori", code(good) >= 51)
        assertEquals(3.0, code(poor.take(3)), 0.0)
    }

    /** Fonti divise: decide il radar. [wet] = le fonti che vedono pioggia. */
    private fun mixed(vararg wet: String): Forecast {
        val time = List(48) { t0.plusHours(it.toLong()) }
        val ids = listOf("italia_meteo_arpae_icon_2i", "icon_seamless", "meteofrance_seamless", "gfs_seamless", "ukmo_seamless", "dmi_seamless", "jma_seamless")
        return Blend.apply(forecast(), Ensemble(time, ids.map { id -> Member(Sources.byId(id)!!, mapOf("temperature_2m" to List(48) { 9.0 }, "precipitation" to List(48) { if (id in wet) 1.0 else 0.0 }, "cloud_cover" to List(48) { 90.0 })) }, 0), Blend.CONSENSUS)
    }
    private fun Forecast.rains() = Scenes(true).now(this).sky == Sky.RAIN

    @Test fun radarSettlesDisagreement() {
        val half = mixed("italia_meteo_arpae_icon_2i", "icon_seamless", "meteofrance_seamless")
        assertTrue("senza radar vale la media, anche se il modello di adesso dice coperto", half.rains())
        assertFalse("fonti divise, radar asciutto", half.seenBy(view(raining = false), now).rains())
        assertTrue(half.seenBy(view(), now).rains())
        assertTrue(Insights.simple(half.seenBy(view(raining = false), now), Units(), null).any { "in quest'ora" in it.text })
        val most = mixed("italia_meteo_arpae_icon_2i", "icon_seamless", "meteofrance_seamless", "ukmo_seamless", "dmi_seamless")
        assertTrue("quasi tutte d'accordo: può essere pioggerella", most.seenBy(view(raining = false), now).rains())
    }

    @Test fun weakEchoNeedsSomeAgreement() {
        val one = mixed("gfs_seamless")
        assertFalse(one.rains())
        assertTrue(one.seenBy(view(level = 2.0), now).rains())
        assertFalse("eco debolissimo", one.seenBy(view(level = 1.1), now).rains())
        assertFalse("nessuna fonte: falso eco", mixed().seenBy(view(level = 3.0), now).rains())
    }

    /** Senza rete, con dati di ieri: "adesso" e "oggi" devono essere quelli giusti. */
    @Test fun oldDataMovesToNow() {
        val f = forecast().let { x -> x.copy(daily = x.daily.withData(mapOf("temperature_2m_max" to listOf(10.0, 20.0))), trust = listOf(null, Trust.HIGH)) }
        val g = f.asOf(now.plusDays(1))
        assertEquals(now.plusDays(1).toLocalDate(), g.daily.date.single()); assertEquals(20.0, g.daily.at("temperature_2m_max", 0)!!, 0.0)
        assertEquals(listOf(Trust.HIGH), g.trust); assertEquals(38, g.nowIndex)
        assertEquals(9.0, g.cur("temperature_2m")!!, 0.0)
        // Nella stessa ora non cambia niente; se la previsione è finita resta com'era.
        assertSame(f, f.asOf(now.plusMinutes(10))); assertSame(f, f.asOf(now.plusDays(5)))
        // Dopo mezzanotte il giorno cambia anche se i dati hanno pochi minuti.
        val late = f.copy(currentTime = t0.plusHours(23).plusMinutes(50))
        assertEquals(1, late.asOf(t0.plusHours(24).plusMinutes(5)).daily.date.size)
    }
}
