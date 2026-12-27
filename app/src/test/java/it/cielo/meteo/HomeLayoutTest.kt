package it.cielo.meteo

import it.cielo.meteo.data.AlertPreset
import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test
    fun startsWithEverythingShown() {
        for (pro in listOf(true, false)) {
            val l = HomeLayout.parse(null, pro)
            assertEquals(HomeLayout.default(pro), l)
            assertEquals(HomeCard.of(pro), l.shown)
            assertEquals(l, HomeLayout.parse("", pro))
        }
    }

    @Test
    fun remembersOrderAndHidden() {
        val l = HomeLayout.default(false).move(HomeCard.DAYS, -3).toggle(HomeCard.POLLEN).move(HomeCard.RAIN, 99)
        assertEquals(l, HomeLayout.parse(l.save(), false))
        assertFalse(HomeCard.POLLEN in l.shown)
        assertEquals(HomeCard.RAIN, l.order.last())
        assertEquals(l.copy(hidden = emptySet()), l.toggle(HomeCard.POLLEN))
        // Oltre i bordi non si perde niente.
        assertEquals(HomeCard.of(false).toSet(), l.move(HomeCard.HOURS, -50).order.toSet())
    }

    /** Un salvataggio vecchio, rovinato o dell'altra modalità non fa sparire né raddoppiare le schede. */
    @Test
    fun survivesOldOrBrokenSaves() {
        val l = HomeLayout.parse("DAYS,HOURS,HOURS,BOH,TABLE,-RAIN", false)
        assertEquals(HomeCard.of(false).toSet(), l.order.toSet())
        assertEquals(l.order.size, l.order.toSet().size)
        assertTrue(l.order.indexOf(HomeCard.DAYS) < l.order.indexOf(HomeCard.HOURS))
        assertEquals(setOf(HomeCard.RAIN), l.hidden)
        // Una scheda nuova sta vicino alla sua di partenza, non in fondo.
        val old = HomeLayout.default(true).save().split(',').filter { it != "GROUND" }.joinToString(",")
        assertEquals(HomeLayout.default(true), HomeLayout.parse(old, true))
    }

    @Test
    fun presetsKeepThresholds() {
        val mine = AlertRules(windKmh = 40, frostC = -3, morning = false, morningMinutes = 400)
        assertEquals(AlertPreset.ALL, AlertPreset.of(AlertRules()))
        for (p in listOf(AlertPreset.ESSENTIAL, AlertPreset.ALL, AlertPreset.OFF)) {
            val r = p.apply(mine)
            assertEquals(p, AlertPreset.of(r))
            assertEquals(40, r.windKmh); assertEquals(-3, r.frostC); assertEquals(400, r.morningMinutes); assertFalse(r.morning)
        }
        assertEquals(AlertPreset.CUSTOM, AlertPreset.of(AlertRules(rain = false)))
        assertFalse(AlertPreset.OFF.apply(mine).anyAlert)
        AlertPreset.ESSENTIAL.apply(mine).let { assertTrue(it.civil && it.storm && it.wind && it.soon); assertFalse(it.maybe || it.rain || it.snow || it.pollen) }
    }
}
