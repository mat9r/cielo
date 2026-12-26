package it.cielo.meteo

import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.Alerts
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Sea
import it.cielo.meteo.data.Snow
import it.cielo.meteo.data.Units
import it.cielo.meteo.ui.GroundText
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** La sezione "Mare e neve". */
class GroundTest {
    private val t0 = LocalDateTime.of(2026, 12, 24, 0, 0)

    private fun json(n: Int, vars: Map<String, (Int) -> Double?>) = JSONObject()
        .put("latitude", 44.2).put("longitude", 12.7).put("elevation", 1224.0).put("timezone", "Asia/Tokyo")
        .put("hourly", JSONObject().apply {
            put("time", JSONArray(List(n) { t0.plusHours(it.toLong()).toString() }))
            vars.forEach { (k, f) -> put(k, JSONArray(List(n) { f(it) ?: JSONObject.NULL })) }
        })

    @Test fun seaDayByDay() {
        val p = Place("Rimini", null, null, 44.06, 12.57)
        val s = Sea.parse(p, json(72, mapOf(
            "wave_height" to { h -> if (h == 5) 9.0 else if (h == 30) 1.4 else 0.3 }, "wave_direction" to { 45.0 },
            "wave_period" to { h -> if (h == 30) 6.0 else 3.0 }, "sea_surface_temperature" to { 11.0 },
        )))!!
        assertEquals(18.7, s.km, 1.0)
        val now = t0.plusHours(12); val d = s.days(now)
        assertEquals(3, d.size)
        assertEquals("le ore passate non contano", 0.3, d[0].wave!!, 1e-9)
        assertEquals(1.4, d[1].wave!!, 1e-9); assertEquals(6, d[1].at!!.hour); assertEquals(6.0, d[1].period!!, 1e-9)
        assertEquals("onde 0,3 m, poco mosso · acqua 11°", GroundText.sea(s, now, Units()))
        assertEquals("dati non disponibili adesso", GroundText.sea(s, now.plusDays(9), Units()))
        assertEquals("l'ora è quella del posto", LocalDateTime.now(ZoneId.of("Asia/Tokyo")).hour, s.now().hour)
    }

    @Test fun waveAlerts() {
        val p = Place("Rimini", null, null, 44.06, 12.57); val r = AlertRules()
        fun sea(vararg top: Double) = Sea.parse(p, json(24 * top.size, mapOf("wave_height" to { h -> if (h % 24 == 14) top[h / 24] else 0.4 })))!!
        val now = t0.plusHours(9) // giovedì
        val a = Alerts.waves(p, sea(0.5, 1.8, 3.0), now, r, null)!!
        assertEquals("🌊 Domani onde fino a 1,8 m", a.title); assertEquals("Rimini: mare molto mosso. Il momento peggiore è verso le 14:00.", a.text)
        assertEquals("già detto", null, Alerts.waves(p, sea(0.5, 1.8, 3.0), now.plusHours(1), r, a.start.toLocalDate()))
        assertEquals("dura di più: il giorno nuovo si dice", "🌊 Domani onde fino a 3,0 m", Alerts.waves(p, sea(0.5, 1.8, 3.0), now.plusDays(1), r, a.start.toLocalDate())!!.title)
        val two = Alerts.waves(p, sea(1.6, 2.2), now, r, null)!!
        assertEquals("🌊 Da oggi a domani onde fino a 2,2 m", two.title); assertTrue(two.text, "venerdì verso le 14:00" in two.text)
        assertNull(Alerts.waves(p, sea(1.4, 1.4), now, r, null)); assertNull("oltre domani è presto", Alerts.waves(p, sea(0.1, 0.1, 3.0), now, r, null))
        assertNull("l'onda di stamattina è passata", Alerts.waves(p, sea(2.0, 0.1), t0.plusHours(20), r, null))
    }

    @Test fun snowAlerts() {
        val p = Place("Livigno", null, null, 46.5, 10.1); val r = AlertRules()
        fun snow(vararg day: Double) = Snow.parse(2000, json(24 * day.size, Snow.MODELS.flatMapIndexed { i, m -> listOf<Pair<String, (Int) -> Double?>>(
            "snowfall_$m" to { h -> day[maxOf(0, h - 1) / 24] / 24 * (if (i == 0) 0.8 else if (i == 1) 1.0 else 1.2) }, "temperature_2m_$m" to { -6.0 },
        ) }.toMap()))
        val a = Alerts.snowfall(p, snow(0.0, 15.0, 10.0, 0.0), t0, r, Units(), null)!!
        assertEquals("🌨️ Da domani a sabato da 20 a 30 cm di neve", a.title); assertTrue(a.text, a.text.startsWith("Livigno, a 2000 m: temperatura fino a -6°.") )
        assertNull("già detto", Alerts.snowfall(p, snow(0.0, 15.0, 10.0, 0.0), t0, r, Units(), a.start.toLocalDate()))
        assertNull(Alerts.snowfall(p, snow(0.0, 15.0, 0.0, 30.0), t0, r, Units(), null))
        assertEquals("🌨️ Oggi da 24 a 36 cm di neve", Alerts.snowfall(p, snow(30.0, 0.0), t0, r, Units(), null)!!.title)
    }

    @Test fun seaWords() {
        assertEquals(listOf("calmo", "poco mosso", "mosso", "molto mosso", "agitato", "molto agitato", "grosso"), listOf(0.05, 0.3, 1.0, 2.0, 3.0, 5.0, 7.0).map(Sea::words))
    }

    @Test fun snowDayByDay() {
        val fall = listOf<(Int) -> Double?>({ 0.5 }, { 1.0 }, { h -> if (h < 30) 3.0 else null })
        val s = Snow.parse(2000, json(72, Snow.MODELS.flatMapIndexed { i, m -> listOf<Pair<String, (Int) -> Double?>>(
            "snowfall_$m" to fall[i], "temperature_2m_$m" to { h -> if (i == 0) -h.toDouble() / 10 else 5.0 },
            "freezing_level_height_$m" to { h -> if (i == 0) 1000.0 + h * 10 else null }, "wind_gusts_10m_$m" to { h -> h.toDouble() },
        ) }.toMap()))
        assertEquals(2000, s.altitude)
        val d = s.days(t0.plusHours(12))
        assertEquals("oggi: 12 ore, tre modelli", 6.0 to 36.0, d[0].fall)
        assertEquals("il modello che si ferma prima non abbassa il totale", 12.0 to 24.0, d[1].fall)
        assertEquals(-4.7, d[1].min!!, 1e-9); assertEquals(-2.4, d[1].max!!, 1e-9); assertEquals("il valore delle 24 è la raffica tra le 23 e le 24", 48.0, d[1].gust!!, 1e-9)
        assertEquals("1200–1500 m", GroundText.freezing(d[1].freezing))
        assertEquals(1224, Snow.parse(null, json(2, emptyMap())).altitude)
        assertTrue(Snow.parse(null, json(2, emptyMap())).days(t0).isEmpty())
        assertNull(Snow.parse(null, json(2, emptyMap())).fall(t0))
    }

    @Test fun words() {
        assertEquals("–", GroundText.depth(null)); assertEquals("niente neve", GroundText.depth(0 to 0))
        assertEquals("circa 20 cm", GroundText.depth(20 to 20)); assertEquals("0–35 cm", GroundText.depth(0 to 35))
        assertEquals("niente", GroundText.fall(0.0 to 0.05)); assertEquals("meno di 1 cm", GroundText.fall(0.0 to 0.3))
        assertEquals("0–4 cm", GroundText.fall(0.2 to 4.1)); assertEquals("4 cm", GroundText.fall(3.8 to 4.1)); assertEquals("–", GroundText.fall(null))
        assertEquals("800 m", GroundText.freezing(810.0 to 840.0))
        val o = LocalDate.of(2026, 12, 24)
        assertEquals(listOf("Oggi", "Domani", "Sabato 26"), (0L..2L).map { GroundText.day(o.plusDays(it), o) })
    }
}
