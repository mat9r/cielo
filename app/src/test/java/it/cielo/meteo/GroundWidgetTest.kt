package it.cielo.meteo

import it.cielo.meteo.background.GroundRows
import it.cielo.meteo.data.HourlySeries
import it.cielo.meteo.data.Sea
import it.cielo.meteo.data.Snow
import it.cielo.meteo.data.Units
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/** Le scritte del widget "Mare e neve". */
class GroundWidgetTest {
    private val now = LocalDateTime.of(2026, 12, 25, 10, 0) // venerdì
    private val t = List(144) { now.minusHours(58).plusHours(it.toLong()) }

    @Test fun seaRow() {
        val sea = Sea(2.0, HourlySeries(t, mapOf("wave_height" to t.map { if (it.dayOfMonth == 26 && it.hour == 15) 1.8 else 0.6 }, "sea_surface_temperature" to t.map { 13.2 }))) { now }
        val r = GroundRows.sea("Rimini", sea, now, Units())
        assertEquals("0,6 m", r.big)
        assertEquals(listOf("Mosso · acqua 13°", "Mosso"), r.ways[0]); assertEquals("Domani onde fino a 1,8 m", r.ways[1][0])
        assertEquals("Sab" to "1,8 m", r.days.first())
        val none = GroundRows.sea("Rimini", null, now, Units())
        assertEquals("–", none.big); assertEquals("Dati non disponibili", none.ways.single()[0])
    }

    @Test fun snowRow() {
        fun snow(depth: Double, fall: (LocalDateTime) -> Double) = Snow(2000, true, HourlySeries(t, Snow.MODELS.flatMap { m ->
            listOf("snow_depth_$m" to t.map { depth }, "snowfall_$m" to t.map(fall), "temperature_2m_$m" to t.map { -3.0 })
        }.toMap())) { now }
        val r = GroundRows.snow("Livigno", snow(0.5) { if (it.dayOfMonth == 27) 0.5 else if (it < now) 0.25 else 0.0 }, now)
        assertEquals("50 cm", r.big)
        assertEquals("A terra, di cui 12 cm freschi", r.ways[0][0]); assertEquals("Dom nevica a 2000 m: 12 cm", r.ways[1][0])
        assertEquals(listOf("Sab" to "0 cm", "Dom" to "12 cm"), r.days.take(2))
        val dry = GroundRows.snow("Livigno", snow(0.0) { 0.0 }, now)
        assertEquals("0 cm", dry.big); assertEquals("Nessuna nevicata in arrivo", dry.ways[1][0])
    }
}
