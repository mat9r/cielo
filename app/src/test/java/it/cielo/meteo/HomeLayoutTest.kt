package it.cielo.meteo

import it.cielo.meteo.data.AlertPreset
import it.cielo.meteo.data.AlertRules
import it.cielo.meteo.data.CardGrid
import it.cielo.meteo.data.CardSize
import it.cielo.meteo.data.HomeCard
import it.cielo.meteo.data.HomeLayout
import it.cielo.meteo.data.ProTab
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
        val d = HomeLayout.default(false)
        val l = d.arrange(d.order - HomeCard.RAIN + HomeCard.RAIN).toggle(HomeCard.POLLEN)
        assertEquals(l, HomeLayout.parse(l.save(), false))
        assertFalse(HomeCard.POLLEN in l.shown)
        assertEquals(HomeCard.RAIN, l.order.last())
        assertEquals(l.copy(hidden = emptySet()), l.toggle(HomeCard.POLLEN))
    }

    /** Riordinando una pagina, le schede nascoste e quelle delle altre pagine restano dove sono. */
    @Test
    fun arrangesOnlyWhatIsVisible() {
        val l = HomeLayout.default(true).toggle(HomeCard.PRO_WIND)
        val page = l.shown.filter { it.tab == ProTab.CHARTS }
        val m = l.arrange(page.reversed())
        assertEquals(page.reversed(), m.shown.filter { it.tab == ProTab.CHARTS })
        assertEquals(l.order.filter { it !in page }, m.order.filter { it !in page })
        assertEquals(l.order.indexOf(HomeCard.PRO_WIND), m.order.indexOf(HomeCard.PRO_WIND))
        val now = l.shown.filter { it.tab == ProTab.NOW }
        val back = l.showLast(HomeCard.PRO_WIND, now)
        assertEquals(now + HomeCard.PRO_WIND, back.shown.filter { it.tab == ProTab.NOW })
        assertEquals(HomeCard.of(true).toSet(), back.order.toSet())
        // Se erano tutte nascoste ricompare al suo posto.
        assertEquals(listOf(HomeCard.UV), HomeLayout(HomeCard.of(false), HomeCard.of(false).toSet()).showLast(HomeCard.UV, emptyList()).shown)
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

    /** Dalla 1.20 alla 1.22 i riquadri, i grafici e l'analisi erano schede uniche. */
    @Test
    fun splitsTheOldCards() {
        val s = HomeLayout.parse("RAIN,TILES,BRIEF,GROUND,HOURS,DAYS,MOMENTS,YESTERDAY,CLIMATE,-POLLEN", false)
        assertEquals(listOf(HomeCard.NOW, HomeCard.RAIN) + HomeCard.SPLIT.getValue("TILES") + HomeCard.BRIEF, s.order.take(9))
        assertTrue(s.sizes.isEmpty())
        assertEquals(setOf(HomeCard.POLLEN), s.hidden)
        val p = HomeLayout.parse("-CHARTS,RAIN,-ANALYSIS,WORDS,GROUND,SOURCES,MOMENTS,YESTERDAY,SKILL,CLIMATE,AIR,TABLE", true)
        assertEquals((HomeCard.SPLIT.getValue("CHARTS") + HomeCard.SPLIT.getValue("ANALYSIS")).toSet(), p.hidden)
        assertEquals(HomeCard.CH_TEMP, p.order.first())
        assertEquals(p, HomeLayout.parse(p.save(), true))
        // Salvato di nuovo, una parte nascosta resta l'unica nascosta.
        val one = HomeLayout.default(true).toggle(HomeCard.ANALYSIS)
        assertEquals(setOf(HomeCard.ANALYSIS), HomeLayout.parse(one.save(), true).hidden)
    }

    @Test
    fun remembersSizes() {
        val d = HomeLayout.default(false)
        val l = d.resize(HomeCard.DAYS, CardSize.SMALL).resize(HomeCard.WIND, CardSize.LARGE).toggle(HomeCard.WIND)
        assertEquals(CardSize.SMALL, l.size(HomeCard.DAYS))
        assertEquals(CardSize.LARGE, l.size(HomeCard.WIND))
        assertEquals(HomeCard.UV.start, l.size(HomeCard.UV))
        assertTrue("DAYS:S" in l.save() && "-WIND:L" in l.save())
        assertEquals(l, HomeLayout.parse(l.save(), false))
        // Spostare e rimettere non cambia la grandezza; tornare a quella di partenza non lascia tracce.
        assertEquals(l.sizes, l.arrange(l.shown.reversed()).showLast(HomeCard.WIND, l.shown).sizes)
        assertEquals(d, d.resize(HomeCard.DAYS, CardSize.SMALL).resize(HomeCard.DAYS, HomeCard.DAYS.start))
        // Grandezze che la scheda non ha, o scritte male, non contano.
        assertEquals(d, d.resize(HomeCard.SUN, CardSize.LARGE))
        assertEquals(d, HomeLayout.parse(d.save().replace("SUN", "SUN:L").replace("DAYS", "DAYS:X"), false))
        for (c in HomeCard.values()) assertTrue(c.name, c.start in c.sizes)
    }

    /** Il salvataggio della 1.23 resta com'era, con il tempo di adesso in cima. */
    @Test
    fun keepsThePreviousVersion() {
        val old = "v2,DAYS,RAIN,-BRIEF,GROUND,HOURS,MOMENTS,YESTERDAY,CLIMATE,HUMIDITY,WIND,UV,AIR_NOW,SUN,PRESSURE,POLLEN"
        val l = HomeLayout.parse(old, false)
        assertEquals(listOf(HomeCard.NOW, HomeCard.DAYS, HomeCard.RAIN, HomeCard.BRIEF), l.order.take(4))
        assertEquals(setOf(HomeCard.BRIEF), l.hidden)
        assertTrue(l.sizes.isEmpty())
    }

    /** Tirando l'angolo si passa alla grandezza più vicina, senza buchi tra una e l'altra. */
    @Test
    fun pullsToTheNearestSize() {
        val all = listOf(CardSize.SMALL, CardSize.WIDE, CardSize.LARGE)
        fun near(w: Float, h: Float, s: List<CardSize> = all) = CardGrid.nearest(s, w, h, 210, 10) { if (it == CardSize.LARGE) 160 else 100 }
        assertEquals(CardSize.SMALL, near(100f, 100f)); assertEquals(CardSize.SMALL, near(60f, 40f))
        assertEquals(CardSize.WIDE, near(180f, 105f)); assertEquals(CardSize.WIDE, near(900f, 0f))
        assertEquals(CardSize.LARGE, near(210f, 150f)); assertEquals(CardSize.LARGE, near(400f, 900f))
        val ends = listOf(CardSize.SMALL, CardSize.LARGE)
        assertEquals(CardSize.LARGE, near(210f, 140f, ends))
        assertEquals(CardSize.SMALL, near(110f, 110f, ends))
        assertEquals(CardSize.LARGE, near(1f, 1f, listOf(CardSize.LARGE)))
    }

    @Test
    fun gridPutsHalvesSideBySide() {
        val half = { s: String -> s.startsWith("h") }
        assertEquals(listOf(listOf("A"), listOf("h1", "h2"), listOf("h3"), listOf("B"), listOf("h4")), CardGrid.rows(listOf("A", "h1", "h2", "h3", "B", "h4"), half))
        val (c, tall) = CardGrid.cells(listOf("A", "h1", "h2"), half, 210, 10) { if (it == "h2") 50 else 40 }
        assertEquals(100, tall)
        assertEquals(listOf(0, 50, 100, 50), c.getValue("h1").run { listOf(x, y, w, h) })
        assertEquals(listOf(110, 50, 100, 50), c.getValue("h2").run { listOf(x, y, w, h) })
        assertEquals(0, CardGrid.cells(emptyList<String>(), half, 210, 10) { 1 }.second)
    }

    /** Portata col dito su una casella qualsiasi, la scheda ci finisce; e da lì, ferma, non si muove più. */
    @Test
    fun dropsWhereTheFingerIs() {
        val half = { s: String -> s.startsWith("h") }
        val items = listOf("A", "h1", "h2", "B", "h3", "h4", "C")
        fun drop(l: List<String>, t: String, x: Float, y: Float) = CardGrid.drop(l, t, x, y, half, 210, 10) { 40 }
        assertEquals(listOf("A", "h2", "h1", "B", "h3", "h4", "C"), drop(items, "h1", 160f, 70f))
        assertEquals(listOf("C", "A", "h1", "h2", "B", "h3", "h4"), drop(items, "C", 105f, 0f))
        assertEquals(listOf("h1", "h2", "B", "h3", "h4", "C", "A"), drop(items, "A", 105f, 900f))
        for (t in items) for (x in 0..210 step 35) for (y in -20..320 step 20) {
            val once = drop(items, t, x.toFloat(), y.toFloat())
            assertEquals(items.toSet(), once.toSet())
            assertEquals("$t in $x,$y", once, drop(once, t, x.toFloat(), y.toFloat()))
        }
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
