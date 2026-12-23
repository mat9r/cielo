package it.cielo.meteo

import it.cielo.meteo.background.WidgetPlan
import it.cielo.meteo.data.WidgetContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    /** A ogni misura e scelta: tutto sta dentro e nessuna scritta è più piccola del minimo. */
    @Test fun fitsEverySize() {
        for (w in 57..420 step 11) for (h in 52..420 step 11) for (c in WidgetContent.values()) for (want in 0..7) for (chars in 2..4) for (k in listOf(1f, 1.15f, 1.3f, 1.56f)) {
            val p = WidgetPlan.of(w.toFloat(), h.toFloat(), c, want, chars, k)
            val at = "$w×$h $c righe=$want caratteri=$chars k=$k → $p"
            val iw = w - 2 * p.pad
            val lines = p.lines * p.line * WidgetPlan.LH
            val temp = maxOf(p.temp * WidgetPlan.LH, p.icon)
            val head = when {
                p.clock > 0 && p.side -> maxOf((p.clock + p.date) * WidgetPlan.LH, temp + lines)
                p.clock > 0 -> (p.clock + p.date) * WidgetPlan.LH + temp + lines
                p.side -> maxOf(temp, lines)
                iw < 70 && h >= w -> p.temp * WidgetPlan.LH + p.icon
                else -> temp + lines
            }
            val strips = listOfNotNull(p.hours, p.days)
            val all = head + strips.map { it.top + (it.label + it.value + it.second) * WidgetPlan.LH + it.icon + 4 }.sum()
            assertTrue("alto ${all + 2 * p.pad}: $at", all + 2 * p.pad <= h + 1.5f)
            assertTrue("testo piccolo: $at", p.line >= 14f && strips.all { it.label >= 14f && it.value >= 14f })
            assertTrue("celle strette: $at", strips.all { it.value * 0.56f * 3 <= iw / it.count + 1 })
        }
    }

    @Test fun biggerWidgetBiggerText() {
        val small = WidgetPlan.of(300f, 150f, WidgetContent.HOURS, 3)
        val big = WidgetPlan.of(360f, 230f, WidgetContent.HOURS, 3)
        assertTrue(big.temp > small.temp && big.hours!!.value > small.hours!!.value)
        // Il vecchio widget largo scriveva la temperatura a 34 e le ore a 11, qualunque fosse lo spazio.
        assertTrue("$big", big.temp > 50f && big.hours!!.label >= 16f)
    }

    @Test fun dropsWhatDoesNotFit() {
        assertNull(WidgetPlan.of(300f, 60f, WidgetContent.HOURS, 3).hours)
        val both = WidgetPlan.of(340f, 330f, WidgetContent.BOTH, 3)
        assertNotNull(both.hours); assertNotNull(both.days)
        val onlyHours = WidgetPlan.of(340f, 180f, WidgetContent.BOTH, 3)
        assertNotNull(onlyHours.hours); assertNull(onlyHours.days)
        assertEquals(0, WidgetPlan.of(60f, 80f, WidgetContent.NOW, 3).lines)
    }
}
