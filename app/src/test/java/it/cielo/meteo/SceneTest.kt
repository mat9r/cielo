package it.cielo.meteo

import it.cielo.meteo.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class SceneTest {
    private val t0 = LocalDateTime.of(2026, 1, 10, 0, 0)
    private val simple = Scenes(simple = true)

    private fun forecast(
        code: (Int) -> Double = { 0.0 }, wind: (Int) -> Double = { 5.0 }, gust: (Int) -> Double = { 10.0 }, mist: (Int) -> Double = { 0.0 },
        temp: Double = 10.0, dew: Double = 5.0, dayCode: Double = 0.0, now: Int = 12, cur: Map<String, Double?> = emptyMap(), sources: Int = 1,
    ): Forecast {
        val idx = 0 until 48
        val h = HourlySeries(
            idx.map { t0.plusHours(it.toLong()) }, mapOf(
                "weather_code" to idx.map(code), "wind_speed_10m" to idx.map(wind), "wind_gusts_10m" to idx.map(gust), "mist" to idx.map(mist),
                "temperature_2m" to idx.map { temp }, "dew_point_2m" to idx.map { dew }, "is_day" to idx.map { if (it % 24 in 7..18) 1.0 else 0.0 },
            )
        )
        val d = DailySeries(listOf(t0.toLocalDate(), t0.toLocalDate().plusDays(1)), emptyList(), emptyList(), mapOf("weather_code" to listOf(dayCode, dayCode)))
        return Forecast(Place("Roma", null, null, 0.0, 0.0), t0.plusHours(now.toLong()), cur, h, d, 0.0, "Europe/Rome", 0, sourceCount = sources)
    }

    @Test fun hours() {
        fun at(f: Forecast, i: Int = 12) = simple.hour(f, i)
        assertEquals("Soleggiato", at(forecast()).text)
        assertEquals("Sereno", at(forecast(), 22).text)
        assertEquals("Soleggiato e ventoso", at(forecast(wind = { 32.0 })).text)
        assertEquals("Soleggiato e molto ventoso", at(forecast(gust = { 80.0 })).text)
        assertEquals("Coperto e ventoso", at(forecast(code = { 3.0 }, gust = { 55.0 })).text)
        assertTrue(at(forecast(gust = { 55.0 })).wind)
        assertEquals("Nebbioso", at(forecast(code = { 45.0 })).text)
        assertEquals(Sky.MIST, at(forecast(mist = { 1.0 })).sky)
        assertEquals("Coperto con foschia", at(forecast(code = { 3.0 }, mist = { 1.0 })).text)
        assertEquals("Soleggiato e afoso", at(forecast(temp = 31.0, dew = 21.0)).text)
        // Con la pioggia l'icona resta quella della pioggia.
        val rain = at(forecast(code = { 61.0 }, gust = { 60.0 }))
        assertTrue(rain.text, rain.text.endsWith(" e vento")); assertEquals(Sky.RAIN, rain.sky); assertFalse(rain.wind)
        assertEquals("Bufera di neve", at(forecast(code = { 75.0 }, gust = { 80.0 })).text)
    }

    @Test fun proKeepsWmoWords() {
        val f = forecast(gust = { 80.0 }, mist = { 1.0 })
        assertEquals(Scene(Sky.CLEAR, WeatherCodes.describe(0)), Scenes(simple = false).hour(f, 12))
        assertEquals(Scene(Sky.CLEAR, WeatherCodes.describe(0)), Scenes(simple = false).day(f, 0))
    }

    @Test fun days() {
        fun day(f: Forecast) = simple.day(f, 0).text
        // Una raffica isolata o il vento della notte non fanno una giornata ventosa.
        assertEquals("Soleggiato", day(forecast(gust = { if (it in 10..12) 60.0 else 10.0 })))
        assertEquals("Soleggiato", day(forecast(gust = { if (it in 0..6) 60.0 else 10.0 })))
        assertEquals("Soleggiato e ventoso", day(forecast(gust = { if (it in 10..14) 60.0 else 10.0 })))
        assertEquals("Nebbia al mattino, poi soleggiato", day(forecast(code = { if (it in 5..9) 45.0 else 0.0 })))
        assertEquals("Soleggiato, nebbia in serata", day(forecast(code = { if (it in 19..23) 45.0 else 0.0 })))
        assertEquals("Nebbioso", day(forecast(dayCode = 45.0)))
        assertEquals(WeatherCodes.describe(63), day(forecast(dayCode = 63.0, code = { if (it in 5..9) 45.0 else 0.0 })))
    }

    /** Sulla nebbia di adesso l'insieme delle fonti conta più del singolo modello; con una fonte sola resta quello che dice. */
    @Test fun fogNow() {
        assertEquals("Nebbioso", simple.now(forecast(code = { 45.0 }, cur = mapOf("weather_code" to 0.0), sources = 10)).text)
        assertEquals("Soleggiato", simple.now(forecast(cur = mapOf("weather_code" to 45.0), sources = 10)).text)
        assertEquals("Nebbioso", simple.now(forecast(cur = mapOf("weather_code" to 45.0))).text)
        assertTrue("Pioggia" in simple.now(forecast(code = { 45.0 }, cur = mapOf("weather_code" to 63.0), sources = 10)).text)
    }

    @Test fun brief() {
        assertEquals("Soleggiato e ventoso", simple.brief(Brief(10.0, 0, true, 12.0, 4.0, 35.0, 40.0)).text)
        assertEquals("Soleggiato", simple.brief(Brief(10.0, 0, true, 12.0, 4.0)).text)
    }

    private fun member(id: String, vararg codes: Double) = Member(Sources.byId(id)!!, mapOf("weather_code" to codes.toList()))

    /** Bastano le fonti che la nebbia la sanno prevedere, anche se le altre (la maggioranza) dicono "sereno". */
    @Test fun fogCountsOnlyAbleSources() {
        val others = listOf("gfs_seamless", "ecmwf_ifs025", "gem_seamless", "jma_seamless").map { member(it, 0.0, 0.0, 0.0) }
        val f = 45.0
        val hours = listOf(0, 1, 2)
        assertEquals(4.0, Blend.fogScore(others + member("ukmo_seamless", f, f, f) + member("dmi_seamless", f, f, f), hours)[1]!!, 1e-9)
        // ICON da solo la vede troppo spesso.
        assertEquals(1.0, Blend.fogScore(others + member("icon_seamless", f, f, f) + member("ukmo_seamless", 0.0, 0.0, 0.0), hours)[1]!!, 1e-9)
        // Un'ora isolata vale la metà.
        assertEquals(1.0, Blend.fogScore(listOf(member("ukmo_seamless", 0.0, f, 0.0)), hours)[1]!!, 1e-9)
        assertEquals(listOf(null, null, null), Blend.fogScore(others, hours))
        // Tutte le fonti con un peso devono esistere davvero.
        for (id in listOf("ukmo_seamless", "dmi_seamless", "knmi_seamless", "icon_seamless", "italia_meteo_arpae_icon_2i")) assertNotNull(id, Sources.byId(id))
    }

    @Test fun consensusShowsFog() {
        val time = List(24) { t0.plusHours(it.toLong()) }
        fun m(id: String, code: Double) = Member(Sources.byId(id)!!, mapOf("weather_code" to List(24) { code }, "temperature_2m" to List(24) { 4.0 }, "precipitation" to List(24) { 0.0 }, "cloud_cover" to List(24) { 10.0 }))
        val dry = listOf("gfs_seamless", "ecmwf_ifs025", "gem_seamless", "jma_seamless", "knmi_seamless", "italia_meteo_arpae_icon_2i").map { m(it, 0.0) }
        fun run(vararg fog: String) = Blend.apply(forecast(), Ensemble(time, dry + fog.map { m(it, 45.0) }, 0), Blend.CONSENSUS)
        val f = run("ukmo_seamless", "icon_seamless")
        assertEquals("Nebbioso", simple.hour(f, 12).text)
        assertEquals("Nebbioso", simple.day(f, 0).text)
        val light = run("ukmo_seamless")
        assertEquals("Foschia", simple.hour(light, 12).text)
        assertEquals("Soleggiato", simple.hour(run("icon_seamless"), 12).text)
    }
}
