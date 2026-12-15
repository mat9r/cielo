package it.cielo.meteo

import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.ClimateStats
import it.cielo.meteo.data.EnsembleParser
import it.cielo.meteo.data.ForecastParser
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Sources
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Prova con risposte vere delle API, salvate in una cartella indicata da CIELO_FIXTURES
 * (forecast.json, models.json, metno.json, archive.json). Senza la cartella il test viene saltato.
 */
class RealDataTest {
    private val dir = System.getenv("CIELO_FIXTURES")?.takeIf { it.isNotBlank() }?.let(::File)

    private fun read(name: String): String {
        assumeTrue("Fixture assenti", dir != null && File(dir, name).exists())
        return File(dir, name).readText()
    }

    @Test fun parseBlendAndClimate() {
        val place = Place("Bologna", null, null, 44.4938, 11.3387)
        val f = ForecastParser.forecast(place, JSONObject(read("forecast.json")), 0, fromCache = false)
        assertTrue(f.hourly.time.size >= 240)
        assertEquals(10, f.daily.date.size)

        val ens = EnsembleParser.parse(read("models.json"), read("metno.json"), f.timezone, 0, nowOverride = f.currentTime)
        val ids = ens.members.map { it.source.id }
        println("Fonti: ${ids.size} → $ids")
        assertTrue("almeno 10 fonti", ens.members.size >= 10)
        assertTrue("MET Norway presente", Sources.METNO in ids)
        val metno = ens.member(Sources.METNO)!!
        assertTrue("MET Norway allineato alla griglia", metno.data["temperature_2m"]!!.count { it != null } >= 40)
        // KNMI e DMI tagliati a 60 ore
        ens.member("knmi_seamless")?.let { m ->
            val last = m.data["temperature_2m"]!!.indexOfLast { it != null }
            assertTrue(ens.time[last] <= f.currentTime.plusHours(60))
        }

        val b = Blend.apply(f, ens, Blend.CONSENSUS)
        println("${b.sourceLabel}")
        assertTrue(b.sourceCount >= 10)
        for (i in f.nowIndex until f.nowIndex + 72) {
            val t = b.hourly.at("temperature_2m", i)!!
            val lo = b.hourly.at("temperature_2m_models_min", i)!!
            val hi = b.hourly.at("temperature_2m_models_max", i)!!
            assertTrue("media dentro la forbice a $i", t in lo..hi)
            assertTrue("forbice plausibile", hi - lo < 15)
            val code = b.hourly.at("weather_code", i)!!.toInt()
            assertTrue(code in listOf(0, 1, 2, 3, 45, 51, 61, 63, 65, 71, 73, 75, 80, 81, 82, 95))
            val prob = b.hourly.at("precipitation_probability", i)!!
            assertTrue(prob in 0.0..100.0)
        }
        for (k in 0 until 9) {
            assertTrue(b.daily.at("temperature_2m_max", k)!! >= b.daily.at("temperature_2m_min", k)!!)
        }
        println("Giorni (media): " + (0 until 10).joinToString { "%.1f/%.1f".format(b.daily.at("temperature_2m_min", it), b.daily.at("temperature_2m_max", it)) })
        println("Giorni (best):  " + (0 until 10).joinToString { "%.1f/%.1f".format(f.daily.at("temperature_2m_min", it), f.daily.at("temperature_2m_max", it)) })

        val d = JSONObject(read("archive.json")).getJSONObject("daily")
        fun arr(n: String) = d.getJSONArray(n).let { a -> (0 until a.length()).map { if (a.isNull(it)) null else a.getDouble(it) } }
        val dates = d.getJSONArray("time").let { a -> (0 until a.length()).map { LocalDate.parse(a.getString(it)) } }
        val c = ClimateStats.compute(dates, arr("temperature_2m_max"), arr("temperature_2m_min"), arr("precipitation_sum"))
        val dec = c.forDate(LocalDate.of(2026, 12, 16))!!
        val jul = c.forDate(LocalDate.of(2026, 7, 20))!!
        println("Clima Bologna ${c.fromYear}-${c.toYear}: 16/12 max %.1f min %.1f (record %.1f nel %d); 20/7 max %.1f".format(dec.tmaxMean, dec.tminMean, dec.recordMax, dec.recordMaxYear, jul.tmaxMean))
        assertTrue(dec.tmaxMean in 3.0..12.0)
        assertTrue(jul.tmaxMean in 26.0..36.0)
        assertTrue(dec.tmaxP10 < dec.tmaxMean && dec.tmaxMean < dec.tmaxP90)
    }
}
