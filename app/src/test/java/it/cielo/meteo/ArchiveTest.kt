package it.cielo.meteo

import it.cielo.meteo.data.Archive
import it.cielo.meteo.data.Rank
import it.cielo.meteo.data.Units
import it.cielo.meteo.ui.ArchiveText
import it.cielo.meteo.ui.wholeAxis
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ArchiveTest {
    private val start = LocalDate.of(1940, 1, 1)
    private val end = LocalDate.of(2026, 12, 26)

    /** Massima 20 e minima 10 tutti i giorni; dal 2021 un grado in più; il 1º gennaio 1940 manca, come nei dati veri. */
    private fun archive(change: (LocalDate) -> Pair<Double, Double>? = { null }): Archive {
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.toList()
        val t = days.map { d -> if (d == start) null else change(d) ?: if (d.year > 2020) 21.0 to 11.0 else 20.0 to 10.0 }
        return Archive.of(start, t.map { it?.first }, t.map { it?.second })!!
    }

    @Test fun daysAndEdges() {
        val a = archive()
        assertEquals(end, a.end); assertNull(a.at(start)); assertNull(a.at(end.plusDays(1))); assertNull(a.at(start.minusDays(1)))
        assertEquals(21.0, a.at(end)!!.max, 0.0)
        assertEquals(87, a.sameDay(12, 26).size); assertEquals(86, a.sameDay(1, 1).size)
        assertEquals("solo nei bisestili", 22, a.sameDay(2, 29).size)
        assertEquals(10.0, a.norm(LocalDate.of(2024, 2, 29))!!.min, 1e-9)
    }

    @Test fun trailingGapsAreCut() {
        val a = Archive.of(end.minusDays(3), listOf(1.0, 2.0, 3.0, null), listOf(0.0, 0.0, 0.0, null))!!
        assertEquals(end.minusDays(1), a.end)
        assertNull(Archive.of(end, listOf(null), listOf(null)))
    }

    @Test fun periodsAgainstNorm() {
        val a = archive { d -> if (d == LocalDate.of(2026, 7, 10)) 35.0 to 22.0 else if (d == LocalDate.of(2026, 1, 5)) 2.0 to -3.0 else null }
        val july = a.month(YearMonth.of(2026, 7))!!
        assertTrue(july.whole); assertEquals(LocalDate.of(2026, 7, 10), july.hottest); assertEquals(1, july.hot); assertEquals(1, july.tropical); assertEquals(0, july.frost)
        assertEquals(1 + (28.5 - 16.0) / 31, july.anomaly!!, 1e-6)
        assertEquals(Rank(1, true, 87), a.rankMonth(YearMonth.of(2026, 7)))
        val dec = a.month(YearMonth.of(2026, 12))!!
        assertFalse("mese in corso", dec.whole); assertNull(a.rankMonth(YearMonth.of(2026, 12)))
        assertEquals(LocalDate.of(2026, 1, 5), a.year(2026)!!.coldest); assertEquals(1, a.year(2026)!!.frost)
        assertTrue("manca solo un giorno", a.year(1940)!!.whole)
        assertEquals(15.0, a.yearNorm()!!, 1e-6); assertEquals(1.0, a.year(2023)!!.anomaly!!, 1e-6)
        assertEquals(listOf(1940, 1950, 1960, 1970, 1980, 1990, 2000, 2010, 2020), a.decades().map { it.first })
    }

    @Test fun oneRecordPerWave() {
        val a = archive { d -> if (d.year == 2003 && d.monthValue == 8 && d.dayOfMonth in 3..8) 38.0 + d.dayOfMonth / 10.0 to 24.0 else if (d == LocalDate.of(1983, 7, 28)) 38.1 to 23.0 else null }
        assertEquals(listOf(LocalDate.of(2003, 8, 8), LocalDate.of(1983, 7, 28)), a.hottestDays.take(2))
        assertEquals(5, a.hottestDays.size); assertEquals(5, a.coldestNights.size)
    }

    @Test fun savedAndUpdated() {
        val a = archive()
        val b = Archive.fromBytes(a.toBytes())!!
        assertEquals(a.end, b.end); assertEquals(a.at(end), b.at(end)); assertNull(b.at(start))
        assertNull(Archive.fromBytes(byteArrayOf(1, 2, 3))); assertNull(Archive.fromBytes(a.toBytes().copyOf(5000)))
        // Un giorno corretto, uno che manca nel nuovo (resta il vecchio) e uno in più.
        val c = b.merge(Archive.of(end.minusDays(1), listOf(null, 25.0, 26.0), listOf(null, 5.0, 6.0))!!)
        assertEquals(end.plusDays(1), c.end); assertEquals(21.0, c.at(end.minusDays(1))!!.max, 0.0); assertEquals(25.0, c.at(end)!!.max, 0.0); assertEquals(6.0, c.at(end.plusDays(1))!!.min, 0.0)
        assertSame("con un buco in mezzo non si unisce", b, b.merge(Archive.of(end.plusDays(5), listOf(1.0), listOf(1.0))!!))
    }

    @Test fun words() {
        val u = Units(); val d = LocalDate.of(2026, 12, 8)
        assertEquals("2,3° sopra la media 1991-2020", ArchiveText.anomaly(2.3, u)!!.replace('.', ',')); assertEquals("Nella media 1991-2020", ArchiveText.anomaly(-0.1, u))
        assertEquals("Il dicembre più caldo dal 1940", ArchiveText.rank(Rank(1, true, 87), "dicembre")); assertEquals("L'agosto più freddo dal 1940", ArchiveText.rank(Rank(1, false, 87), "agosto"))
        assertEquals("3º anno più caldo su 86", ArchiveText.rank(Rank(3, true, 86), "anno")); assertNull(ArchiveText.rank(Rank(40, true, 87), "anno"))
        assertEquals("L'8 dicembre", ArchiveText.ofDay(d)); assertEquals("Il 1º maggio", ArchiveText.ofDay(LocalDate.of(2000, 5, 1)))
        assertEquals("È il più caldo tra i 87 \"8 dicembre\" dell'archivio", ArchiveText.rankDay(Rank(1, true, 87), d))
        assertEquals("Anni '40", ArchiveText.decade(1940)); assertEquals("2020-2029", ArchiveText.decade(2020))
    }

    @Test fun axisHasWholeDegrees() {
        assertEquals(-5.0 to 15.0, wholeAxis(listOf(-2.4, null, 14.0))); assertEquals(11.0 to 15.0, wholeAxis(listOf(11.9, 14.2)))
        assertEquals(-20.0 to 20.0, wholeAxis(listOf(-13.8, 14.4))); assertEquals(10.0 to 18.0, wholeAxis(listOf(11.9, 16.1)))
        assertEquals(0.0 to 4.0, wholeAxis(listOf(null)))
    }
}
