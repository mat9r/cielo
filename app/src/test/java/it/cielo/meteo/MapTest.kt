package it.cielo.meteo

import it.cielo.meteo.data.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MapTest {
    /** Confronto con la libreria ufficiale su file interi: CIELO_OM = cartella con f/ (mappe) e truth/ (valori). */
    @Test fun omMatchesOfficial() {
        val dir = System.getenv("CIELO_OM"); assumeTrue(dir != null)
        var seen = 0
        File(dir, "f").listFiles()!!.sorted().forEach { file ->
            val all = file.readBytes()
            val vars = OmFile.variables(all, all.size.toLong())
            for (v in vars) {
                val truth = File(dir, "truth/${file.nameWithoutExtension}.${v.name}.f32").takeIf { it.exists() } ?: continue
                val idx = OmFile.index(v, all, v.lutOffset.toInt())
                val got = OmFile.read(v, idx, all, 0, 0, v.rows, 0, v.cols)
                val want = ByteBuffer.wrap(truth.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                assertEquals(want.remaining(), got.size)
                for (k in got.indices) {
                    val w = want[k]
                    if (w.isNaN()) assertEquals(OmFile.NONE, got[k]) else assertEquals("${file.name} ${v.name} $k", w, got[k] / v.scale - v.add, 1e-3f * maxOf(1f, Math.abs(w)))
                }
                seen++
            }
        }
        println("OM: $seen grandezze identiche")
        assertTrue(seen > 80)
    }

    @Test fun unprojectGoesBack() {
        for (la in listOf(34.0, 38.5, 42.0, 45.3, 48.5)) for (lo in listOf(3.5, 9.0, 12.5, 18.0, 21.5)) {
            val (x, y) = RadarGrid.project(la, lo)
            val (a, b) = RadarGrid.unproject(x, y)
            assertEquals(la, a, 1e-4); assertEquals(lo, b, 1e-4)
        }
    }

    @Test fun layerColors() {
        for (l in MapLayer.values()) {
            assertEquals(l.name, l.stops.map { it.first }.sorted(), l.stops.map { it.first })
            assertEquals(0, l.argb(Float.NaN))
            for ((v, c) in l.stops) assertEquals("${l.name} $v", c.toInt(), l.argb(v))
            assertEquals(l.stops.last().second.toInt(), l.argb(l.max * 3 + 100))
        }
        // A metà tra due valori c'è il colore a metà.
        assertEquals(0x10, MapLayer.CLOUDS.argb(10f) ushr 24)
    }

    private fun flat(v: Int, rows: Int = 400, cols: Int = 400) = Field(ShortArray(rows * cols) { v.toShort() }, rows, cols, 33.0, 2.0, 0.05, 0.055, 1f, 0f, 1f)

    @Test fun windGoesTheRightWay() {
        val out = FloatArray(2)
        fun go(from: Int): List<Float> {
            val f = MapPaint.flow(MapHour(MapLayer.WIND, 0, flat(10), flat(from)))!!
            assertTrue(f.at(600f, 650f, out)); return out.toList()
        }
        // Vento da nord = verso il basso; da ovest = verso destra.
        go(0).let { assertEquals(0f, it[0], 0.05f); assertEquals(10f, it[1], 0.05f) }
        go(270).let { assertEquals(10f, it[0], 0.05f); assertEquals(0f, it[1], 0.05f) }
        assertNull(MapPaint.flow(MapHour(MapLayer.TEMP, 0, flat(1), null)))
    }

    @Test fun fieldMixesAndKeepsCoast() {
        val n = OmFile.NONE
        val f = Field(shortArrayOf(10, 20, 30, n), 2, 2, 40.0, 10.0, 1.0, 1.0, 10f, 0f, 1f)
        assertEquals(1f, f.at(40.0, 10.0), 1e-4f)
        assertEquals(2f, f.at(40.2, 10.9), 1e-4f) // manca un angolo: vale il più vicino
        assertTrue(f.at(41.0, 11.0).isNaN())
        assertTrue(f.at(39.0, 10.0).isNaN())
        val g = Field(shortArrayOf(10, 20, 30, 40), 2, 2, 40.0, 10.0, 1.0, 1.0, 10f, 0f, 1f)
        assertEquals(2.5f, g.at(40.5, 10.5), 1e-4f)
    }

    @Test fun seaReachesTheCoast() {
        val n = OmFile.NONE
        val f = Field(shortArrayOf(10, n, n, n, 10, n, n, n), 2, 4, 40.0, 10.0, 1.0, 1.0, 10f, 0f, 1f)
        assertTrue(f.cell(0, 1).isNaN())
        f.spread(2).let { assertEquals(1f, it.cell(0, 2), 1e-4f); assertTrue(it.cell(0, 3).isNaN()) }
        assertTrue("l'originale non cambia", f.cell(0, 1).isNaN())
    }

    @Test fun nearestSea() {
        val n = OmFile.NONE; val p = Place("Rimini", "", "", 44.0, 12.0)
        // Celle da 0,1°: il mare comincia due celle a est (16 km) o sette (56 km).
        fun f(first: Int, v: Int) = Field(ShortArray(20) { if (it % 10 >= first) v.toShort() else n }, 2, 10, 44.0, 12.0, 0.1, 0.1, 10f, 0f, 1f)
        fun say(first: Int) = MapText.phrase(MapHour(MapLayer.WAVES, 0, f(first, 12), f(first, 3150)), p, Units())
        assertEquals("Mare vicino a Rimini: onde di 1,2 m da nord-ovest.", say(2))
        assertEquals("Rimini: onde di 1,2 m da nord-ovest.", say(0))
        assertTrue(say(7).startsWith("Rimini è lontana dal mare"))
        assertNull(f(7, 1).closest(44.0, 12.0, 30.0))
    }

    @Test fun words() {
        val p = Place("Bari", "", "", 41.0, 16.0); val u = Units()
        fun h(l: MapLayer, v: Int, d: Int? = null) = MapText.phrase(MapHour(l, 0, flat(v), d?.let { flat(it) }), p, u)
        assertEquals("Bari: vento 23 km/h da nord-ovest.", h(MapLayer.WIND, 23, 315))
        assertEquals("Bari: niente pioggia in quest'ora.", h(MapLayer.RAIN, 0))
        assertEquals("Bari: 12°.", h(MapLayer.TEMP, 12))
        assertEquals("Bari è lontana dal mare: tocca un punto della mappa per leggerlo lì.", h(MapLayer.WAVES, OmFile.NONE.toInt(), 0))
        assertEquals("nord-ovest", RadarText.side(-45.0)); assertEquals("nord", RadarText.side(359.0))
        for (l in MapLayer.values()) assertEquals(l.stops.size, MapText.scale(l, u).size)
        assertEquals("1,25 m va scritto corto", 7, MapText.scale(MapLayer.WAVES, u).size)
    }

    @Test fun pressureLines() {
        // Pressione che sale verso est: linee verticali, nell'ordine giusto.
        val raw = ShortArray(400 * 400) { (10000 + it % 400).toShort() }
        val c = MapPaint.contours(MapHour(MapLayer.PRESSURE, 0, Field(raw, 400, 400, 33.0, 2.0, 0.05, 0.055, 10f, 0f, 1f), null))
        assertTrue(c.size in 6..10)
        assertTrue(c.all { it.level % 4 == 0 && it.segments.size % 4 == 0 })
        val x = c.map { k -> k.segments.filterIndexed { i, _ -> i % 2 == 0 }.average() }
        assertEquals(x.sorted(), x)
    }

    @Test fun runNames() {
        val r = MapRun.parse(MapModel.ITALY, """{"reference_time":"2026-12-24T00:00:00Z","valid_times":["2026-12-24T00:00Z","2026-12-25T13:00Z"]}""")
        assertEquals("https://openmeteo.s3.amazonaws.com/data_spatial/italia_meteo_arpae_icon_2i/2026/12/24/0000Z/2026-12-25T1300.om", r.url(r.times[1]))
    }

    @Test fun brokenMapsAreRefused() {
        assertThrows(IOException::class.java) { OmFile.variables(ByteArray(10), 10) }
        assertThrows(IOException::class.java) { OmFile.variables(ByteArray(300) { 7 }, 9000) }
    }

    /** Dal vivo, con CIELO_RETE=1: scarica le mappe vere e le salva come immagini in CIELO_FOTO. */
    @Test fun live() = kotlinx.coroutines.runBlocking {
        assumeTrue(System.getenv("CIELO_RETE") != null)
        val dir = java.nio.file.Files.createTempDirectory("mappe").toFile()
        val api = MapApi(dir)
        for (l in MapLayer.values()) {
            val run = api.run(l.model)
            val now = System.currentTimeMillis()
            val before = dir.listFiles()!!.sumOf { it.length() }
            val t0 = System.nanoTime()
            val h = api.hour(run, l, run.times.first { it >= now })
            val t1 = System.nanoTime()
            val px = MapPaint.colors(h)
            val t2 = System.nanoTime()
            val f = MapPaint.flow(h); val c = if (l == MapLayer.PRESSURE) MapPaint.contours(h) else emptyList()
            if (l == MapLayer.WAVES) {
                // Il verso delle onde deve essere quello del servizio ufficiale, con lo stesso modello.
                val o = org.json.JSONObject(java.net.URL("https://marine-api.open-meteo.com/v1/marine?latitude=40&longitude=6&hourly=wave_direction,wave_height&models=meteofrance_wave&forecast_days=2&timezone=GMT").readText()).getJSONObject("hourly")
                val at = java.time.Instant.ofEpochMilli(h.time).toString().take(16)
                val i = (0 until o.getJSONArray("time").length()).first { o.getJSONArray("time").getString(it) == at }
                val want = o.getJSONArray("wave_direction").getDouble(i); val got = h.direction!!.near(40.0, 6.0)
                println("ONDE a 40N 6E: da $got°, ufficiale $want°, ${h.value.at(40.0, 6.0)} m contro ${o.getJSONArray("wave_height").getDouble(i)}")
                assertTrue(Math.abs(((got - want) % 360 + 540) % 360 - 180) < 15)
            }
            println("MAPPA ${l.label}: Roma ${h.value.at(41.89, 12.48)} mare ${h.value.at(40.0, 12.0)} Cortina ${h.value.at(46.54, 12.14)} · ${(dir.listFiles()!!.sumOf { it.length() } - before) / 1000} kB, rete ${(t1 - t0) / 1000000} ms, colori ${(t2 - t1) / 1000000} ms, altro ${(System.nanoTime() - t2) / 1000000} ms, linee ${c.map { it.level }} flusso ${f != null}")
            System.getenv("CIELO_FOTO")?.let { File(it, "${l.name}.argb").writeBytes(ByteBuffer.allocate(px.size * 4).also { b -> b.asIntBuffer().put(px) }.array()) }
        }
        dir.deleteRecursively(); Unit
    }
}
