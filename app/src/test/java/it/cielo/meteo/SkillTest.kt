package it.cielo.meteo

import it.cielo.meteo.data.Blend
import it.cielo.meteo.data.DailySeries
import it.cielo.meteo.data.Ensemble
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Member
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.RainChance
import it.cielo.meteo.data.Skill
import it.cielo.meteo.data.SkillStats
import it.cielo.meteo.data.Sources
import it.cielo.meteo.data.Station
import it.cielo.meteo.data.Trust
import it.cielo.meteo.data.Trusts
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

class SkillTest {
    private val bologna = Station("LIPE", 44.531, 11.297, 42.0, "Bologna")

    @Test fun stationFileAndNearest() {
        val all = SkillStats.parseStations(File("src/main/assets/stations.csv").readText())
        assertTrue(all.size > 5000)
        val (st, km) = SkillStats.nearest(all, 44.4938, 11.3387, 54.0).first()
        assertEquals("LIPE", st.id)
        assertTrue(km in 3.0..8.0)
        // Cervinia (2000 m): l'aeroporto di fondovalle non la rappresenta
        assertTrue(SkillStats.nearest(all, 45.936, 7.629, 2050.0).all { kotlin.math.abs(it.first.elevation - 2050) <= 300 })
        assertTrue(SkillStats.nearest(all, 0.0, -30.0, 0.0).isEmpty()) // oceano
    }

    @Test fun observationsUseTheNearestReport() {
        val o = SkillStats.parseObservations(
            "station,valid,tmpf,sknt,wxcodes\nLIPE,2026-12-01 09:50,50.00,10.00,-RA\nLIPE,2026-12-01 10:20,59.00,5.00,\nLIPE,2026-12-01 10:50,,5.00,\nrotta"
        )
        assertEquals(10.0, o[LocalDateTime.of(2026, 12, 1, 10, 0)]!!.temp!!, 1e-6)
        assertEquals(18.52, o[LocalDateTime.of(2026, 12, 1, 10, 0)]!!.wind!!, 1e-6)
        assertNull(o[LocalDateTime.of(2026, 12, 1, 11, 0)])
    }

    private fun skill(errors: Map<String, Double>): Skill? {
        val t0 = LocalDateTime.of(2026, 11, 1, 0, 0)
        val time = List(500) { t0.plusHours(it.toLong()) }
        val obs = time.associateWith { SkillStats.Observed(10.0 + it.hour / 4.0, 10.0) }
        val past = errors.map { (id, e) ->
            SkillStats.Past(id, time.mapIndexed { i, t -> 10.0 + t.hour / 4.0 + if (i % 2 == 0) e else -e }, time.map { 10.0 + e })
        }
        return SkillStats.compute(bologna, 5.0, obs, time, past)
    }

    @Test fun betterSourcesWeighMore() {
        val s = skill(mapOf("ecmwf_ifs025" to 0.5, "icon_seamless" to 1.0, "gfs_seamless" to 3.0))!!
        assertEquals("ecmwf_ifs025", s.scores.first().id)
        assertEquals(0.5, s.score("ecmwf_ifs025")!!.tempError, 1e-9)
        assertTrue(s.tempWeight("ecmwf_ifs025") > s.tempWeight("icon_seamless"))
        assertEquals(0.2, s.tempWeight("gfs_seamless"), 1e-9) // conta poco ma non sparisce
        assertEquals(1.0, s.tempWeight(Sources.METNO), 0.0)
        assertTrue(s.weightedError < s.plainError)
        assertNull(skill(mapOf("ecmwf_ifs025" to 0.5, "icon_seamless" to 1.0))) // due fonti non bastano
        assertEquals(s, Skill.fromJson(JSONObject(s.toJson().toString())))
    }

    @Test fun rainChance() {
        assertEquals(0.0, RainChance.hour(List(10) { 0.0 }), 0.0)
        // metà delle fonti: nei dati veri piove circa una volta su quattro
        assertEquals(25.0, RainChance.hour(List(5) { 0.5 } + List(5) { 0.0 }), 5.0)
        assertTrue(RainChance.hour(List(10) { 1.0 }) > 85)
        assertTrue(RainChance.day(80.0, List(10) { 5.0 }) > 95)
        assertTrue(RainChance.day(5.0, List(9) { 0.0 } + 0.5) < 15)
    }

    @Test fun trustFromAgreement() {
        assertEquals(Trust.HIGH, Trusts.of(0.8, 0.0))
        assertEquals(Trust.HIGH, Trusts.of(0.8, 1.0))
        assertEquals(Trust.LOW, Trusts.of(0.8, 0.5)) // metà vede pioggia e metà no
        assertEquals(Trust.MEDIUM, Trusts.of(0.8, 0.15))
        assertEquals(Trust.LOW, Trusts.of(5.0, 0.0))
    }

    @Test fun blendUsesWeights() {
        val day = LocalDate.of(2026, 12, 15)
        val time = List(24) { day.atStartOfDay().plusHours(it.toLong()) }
        val f = Forecast(
            Place("X", null, null, 0.0, 0.0), time[0], emptyMap(),
            HourlySeries(time, mapOf("temperature_2m" to List(24) { 0.0 })),
            DailySeries(listOf(day), listOf(null), listOf(null), emptyMap()), 0.0, "Europe/Rome", 0,
        )
        fun m(id: String, t: Double) = Member(Sources.byId(id)!!, mapOf("temperature_2m" to List(24) { t }, "precipitation" to List(24) { 0.0 }))
        val ens = Ensemble(time, listOf(m("ecmwf_ifs025", 10.0), m("icon_seamless", 10.0), m("gfs_seamless", 16.0), m("gem_seamless", 10.0)), 0)
        assertEquals(11.5, Blend.apply(f, ens, Blend.CONSENSUS).hourly.at("temperature_2m", 3)!!, 1e-9)
        val s = skill(mapOf("ecmwf_ifs025" to 0.5, "icon_seamless" to 0.5, "gem_seamless" to 0.5, "gfs_seamless" to 3.0))
        assertNotNull(s)
        val b = Blend.apply(f, ens, Blend.CONSENSUS, s)
        assertTrue(b.hourly.at("temperature_2m", 3)!! < 10.6)
        assertEquals("Media pesata di 4 fonti", b.sourceLabel)
        assertNotNull(b.trust.single())
    }
}
