package it.cielo.meteo

import it.cielo.meteo.data.Sources
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.Yesterday
import it.cielo.meteo.data.Yesterday.Grade
import it.cielo.meteo.data.Yesterday.Side
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** "Com'è andata ieri". */
class YesterdayTest {
    private val day = LocalDate.of(2026, 12, 25); private val rome = ZoneId.of("Europe/Rome"); private val u = Units()
    private fun y(said: Side, real: Side) = Yesterday(day, "Bologna", 6.0, said, real)

    @Test fun grades() {
        val dry = Side(3.0, 11.0, emptySet())
        fun check(g: Grade, words: String, x: Yesterday) { assertEquals(g, x.grade); assertEquals(words, x.words(u)) }
        check(Grade.GOOD, "Le temperature erano giuste, e non ha piovuto, come previsto.", y(dry, Side(2.0, 12.0, emptySet())))
        check(Grade.CLOSE, "La massima è stata 14°, 3° più alta del previsto, e non ha piovuto, come previsto.", y(dry, Side(3.0, 14.0, emptySet())))
        check(Grade.BAD, "La minima è stata -2°, 5° più bassa del previsto, e non ha piovuto, come previsto.", y(dry, Side(-2.0, 11.0, emptySet())))
        check(Grade.BAD, "Le temperature erano giuste, e ha piovuto senza che fosse previsto.", y(dry, Side(3.0, 11.0, (14..18).toSet())))
        check(Grade.CLOSE, "Le temperature erano giuste, e ha piovuto senza che fosse previsto.", y(dry, Side(3.0, 11.0, setOf(14))))
        check(Grade.BAD, "Le temperature erano giuste, ma la pioggia prevista non è arrivata.", y(dry.copy(wet = (9..12).toSet()), dry))
        check(Grade.GOOD, "Le temperature erano giuste, e la pioggia è arrivata quando previsto.", y(dry.copy(wet = (9..12).toSet()), dry.copy(wet = (10..13).toSet())))
        check(Grade.CLOSE, "Le temperature erano giuste, e ha piovuto, ma non nelle ore previste.", y(dry.copy(wet = (3..6).toSet()), dry.copy(wet = (15..18).toSet())))
        assertEquals(listOf("no", "9–13", "a tratti, 4–21"), listOf(emptySet(), (9..12).toSet(), setOf(4, 9, 20)).map(Yesterday::hours))
        val a = y(dry.copy(wet = setOf(3)), dry); assertEquals(a, Yesterday.fromJson(JSONObject(a.toJson().toString())))
    }

    @Test fun measured() {
        val rows = (0..47).flatMap { h -> listOf(20, 50).map { m ->
            val wx = if (h == 23 && m == 50) "-RA" else if (h == 30) "VCSH" else if (h == 31 && m == 20) "FZFG" else if (h == 40) "+SN BR" else ""
            "LIPE,2026-12-%02d %02d:%02d,%.1f,3.00,%s".format(java.util.Locale.US, 24 + h / 24, h % 24, m, if (h == 36) 53.6 else 41.0, wx)
        } }
        val s = Yesterday.real((listOf("station,valid,tmpf,sknt,wxcodes") + rows).joinToString("\n"), day, rome)!!
        assertEquals(12.0, s.max, 0.01); assertEquals(5.0, s.min, 0.01)
        assertEquals("ore italiane: le 23:50 UTC del 24 sono le 0:50 del 25", setOf(0, 17), s.wet)
        assertNull("troppi bollettini mancanti", Yesterday.real((listOf("x") + rows.take(60)).joinToString("\n"), day, rome))
    }

    @Test fun forecastOfTheDayBefore() {
        val t = List(72) { LocalDate.of(2026, 12, 24).atStartOfDay().plusHours(it.toLong()) }
        fun json(models: Int) = JSONObject().put("hourly", JSONObject().put("time", JSONArray(t.map { it.toString() })).apply {
            Sources.MODELS.take(models).forEachIndexed { k, m ->
                put("temperature_2m_previous_day1_${m.id}", JSONArray(t.map { if (it.hour == 12) 10.0 + k else 4.0 }))
                put("precipitation_previous_day1_${m.id}", JSONArray(t.map { if (it.dayOfMonth == 25 && it.hour in 15..17) 1.0 else 0.0 }))
            }
        }).toString()
        val s = Yesterday.said(json(5), day, rome, null)!!
        assertEquals(12.0, s.max, 1e-9); assertEquals(4.0, s.min, 1e-9)
        // Alle 15 UTC c'è la pioggia caduta tra le 14 e le 15, cioè tra le 15 e le 16 italiane.
        assertEquals(setOf(15, 16, 17), s.wet)
        assertNull(Yesterday.said(json(2), day, rome, null))
    }
}
