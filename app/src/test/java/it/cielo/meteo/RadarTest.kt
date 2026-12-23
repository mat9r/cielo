package it.cielo.meteo

import it.cielo.meteo.data.ItalyMap
import it.cielo.meteo.data.RadarFrame
import it.cielo.meteo.data.RadarGrid
import it.cielo.meteo.data.RadarText
import it.cielo.meteo.data.RainLevel
import it.cielo.meteo.data.Tiff
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class RadarTest {
    private fun res(n: String) = javaClass.getResourceAsStream("/$n")!!.readBytes()

    /** Gli angoli della griglia pubblicati nella documentazione Radar-DPC. */
    @Test fun projectionMatchesDocumentedCorners() {
        fun check(lat: Double, lon: Double, x: Double, y: Double) = RadarGrid.project(lat, lon).let {
            assertEquals(x, it.first, 0.01); assertEquals(y, it.second, 0.01)
        }
        check(42.0, 12.5, 600.0, 650.0)
        check(47 + 34 / 60.0 + 15.10 / 3600, 4 + 31 / 60.0 + 24.21 / 3600, 0.0, 0.0)
        check(35 + 3 / 60.0 + 54.31 / 3600, 19 + 4 / 60.0 + 22.36 / 3600, 1200.0, 1400.0)
    }

    @Test fun readsLzwTiff() {
        val expected = ByteBuffer.wrap(res("lzw.bin")).asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }
        assertArrayEquals(expected, Tiff.floats(res("lzw.tif")), 0f)
    }

    private fun frame(time: Long, vararg cells: Triple<Int, Int, Float>, noData: Boolean = false): RadarFrame {
        val v = FloatArray(RadarGrid.W * RadarGrid.H) { if (noData) -9999f else 0f }
        cells.forEach { (x, y, r) -> for (dy in 0..2) for (dx in 0..2) v[(y + dy) * RadarGrid.W + x + dx] = r }
        return RadarFrame.of(time, v)
    }

    @Test fun phrases() {
        val lat = 42.0; val lon = 12.5 // cella 600, 650
        assertTrue(RadarText.now(listOf(frame(0)), lat, lon).contains("non c'è pioggia nel raggio di 100 km"))
        assertEquals("Adesso qui: pioggia moderata.", RadarText.now(listOf(frame(0, Triple(599, 649, 3f))), lat, lon))
        assertTrue(RadarText.now(listOf(frame(0, noData = true)), lat, lon).contains("non copre"))
        val old = frame(0, Triple(540, 649, 3f))
        val new = frame(30 * 60_000L, Triple(570, 649, 3f))
        val t = RadarText.now(listOf(old, new), lat, lon)
        assertTrue(t, t.contains("verso ovest, in avvicinamento: 30 minuti fa era a"))
        assertEquals("", RadarText.now(emptyList(), lat, lon))
    }

    @Test fun levels() {
        val f = frame(0, Triple(10, 10, 0.05f), Triple(20, 20, 0.1f), Triple(30, 30, 60f))
        assertNull(f.level(10, 10)); assertTrue(f.covered(10, 10))
        assertEquals(RainLevel.TRACE, f.level(20, 20)); assertEquals(RainLevel.EXTREME, f.level(30, 30))
        assertFalse(f.covered(-1, 0))
    }

    @Test fun mapAsset() {
        val m = ItalyMap.parse(File("src/main/assets/italia.txt").readText())
        assertTrue(m.italy.size > 10 && m.abroad.size > 10 && m.regions.size > 15)
        val roma = m.cities.first { it.name == "Roma" }
        val (x, y) = RadarGrid.project(41.8933, 12.4829)
        assertEquals(x, roma.x.toDouble(), 5.0); assertEquals(y, roma.y.toDouble(), 5.0)
    }

    /** Un'immagine vera scaricata dalla Protezione Civile, se disponibile. */
    @Test fun realImage() {
        val f = File(System.getenv("CIELO_RADAR") ?: "/non-esiste")
        assumeTrue(f.exists())
        val t0 = System.nanoTime()
        val v = Tiff.floats(f.readBytes())
        println("RADAR ${(System.nanoTime() - t0) / 1_000_000} ms, max ${v.max()}, somma ${v.filter { it > 0 }.sumOf { it.toDouble() }}, vuote ${v.count { it < 0 }}")
        val fr = RadarFrame.of(0, v)
        for ((n, la, lo) in listOf(Triple("Bologna", 44.49, 11.34), Triple("Roma", 41.89, 12.48), Triple("Palermo", 38.12, 13.36), Triple("Bari", 41.12, 16.87)))
            println("RADAR $n: " + RadarText.now(listOf(fr), la, lo))
    }
}
