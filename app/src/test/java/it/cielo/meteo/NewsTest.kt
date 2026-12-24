package it.cielo.meteo

import it.cielo.meteo.data.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime

/** Novità della 1.9.1: allerte, pioggia in arrivo, errori, pollini, attività con limiti, confronto. */
class NewsTest {
    private fun res(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes()
    private val zones by lazy { CivilZones.parse(File("src/main/assets/zone.txt").readText()) }
    private val d20 = LocalDate.of(2026, 12, 20)
    /** Bollettino vero del 20 dicembre 2026, letto a pezzi come fa l'app. */
    private val bulletin by lazy {
        val e = ZipTail.entries(res("allerte_coda.bin"))
        fun part(end: String, file: String) = ZipTail.extract(e.first { it.name.endsWith(end) }, res(file))
        Bulletin.parse(d20, part("_today.dbf", "allerte_oggi.bin"), part("_tomorrow.dbf", "allerte_domani.bin"))
    }

    @Test fun zonesOfCities() {
        fun z(lat: Double, lon: Double) = zones.find(lat, lon)?.code
        assertTrue(z(44.494, 11.343)!!.startsWith("Emil-"))
        assertTrue(z(41.893, 12.483)!!.startsWith("Lazi-"))
        assertTrue(z(45.438, 12.327)!!.startsWith("Vene-")) // Venezia, sull'acqua
        assertTrue(z(38.116, 13.361)!!.startsWith("Sici-"))
        assertTrue(z(39.223, 9.121)!!.startsWith("Sard-"))
        assertTrue(z(35.501, 12.609)!!.startsWith("Sici-")) // Lampedusa
        assertTrue(z(46.498, 11.354)!!.startsWith("Tren-") || z(46.498, 11.354)!!.contains("B"))
        assertNull(z(48.857, 2.352)); assertNull(z(43.70, 7.27)); assertNull(z(42.5, 10.9)) // Parigi, Nizza, mare aperto
    }

    @Test fun realBulletin() {
        val bo = zones.find(44.494, 11.343)!!
        val i = bulletin.info(bo, d20)!!
        println("Bologna 20/12: ${bo.code} ${bo.name} $i\n${CivilText.title(i)} | ${CivilText.risks(i)}")
        assertEquals(CivilLevel.ORANGE, i.today!!.level)
        assertTrue("piene dei fiumi" in i.today!!.risks)
        // Il mattino dopo vale la parte "domani" del bollettino di ieri; due giorni dopo non vale più niente.
        val next = bulletin.info(bo, d20.plusDays(1))!!
        assertEquals(i.tomorrow, next.today); assertNull(next.tomorrow)
        assertNull(bulletin.info(bo, d20.plusDays(2)))
    }

    @Test fun damagedBulletinIsNeverNoAlert() {
        val e = ZipTail.entries(res("allerte_coda.bin")).first { it.name.endsWith("_today.dbf") }
        val b = res("allerte_oggi.bin").also { it[900] = (it[900] + 1).toByte() }
        assertThrows(Exception::class.java) { ZipTail.extract(e, b) }
        assertNull(CivilLevel.of("dicitura nuova"))
        assertNull(CivilLevel.of(""))
    }

    @Test fun civilNotificationsOnlyWhenWorse() {
        val a = CivilDay(d20, CivilLevel.YELLOW, listOf("temporali")); val b = CivilDay(d20.plusDays(1), CivilLevel.ORANGE, listOf("piene dei fiumi"))
        val i = CivilInfo("Z", d20, a, b)
        assertEquals(listOf(a, b), CivilText.fresh(i, emptyMap(), CivilLevel.YELLOW))
        assertEquals(listOf(b), CivilText.fresh(i, mapOf(d20 to 1, d20.plusDays(1) to 1), CivilLevel.YELLOW))
        assertEquals(emptyList<CivilDay>(), CivilText.fresh(i, mapOf(d20 to 1, d20.plusDays(1) to 2), CivilLevel.YELLOW))
        assertEquals(listOf(b), CivilText.fresh(i, emptyMap(), CivilLevel.ORANGE))
        assertEquals("Allerta gialla oggi, arancione domani", CivilText.title(i))
        assertEquals("Nessuna allerta oggi", CivilText.title(CivilInfo("Z", d20, a.copy(level = CivilLevel.NONE), null)))
        val n = Alerts.civil(Place("Bologna", null, null, 44.5, 11.3), i, listOf(b), d20.atTime(15, 0))
        println("${n.title} | ${n.text}")
        assertEquals("🟠 Allerta arancione domani", n.title); assertFalse("temporali" in n.text)
    }

    private fun frame(min: Int, wet: (Int, Int) -> Boolean) = RadarFrame.of(min * 60_000L, FloatArray(RadarGrid.W * RadarGrid.H) { if (wet(it % RadarGrid.W, it / RadarGrid.W)) 3f else 0f })

    @Test fun rainMovesTowardsUs() {
        val (x, y) = RadarGrid.project(44.494, 11.343); val px = x.toInt(); val py = y.toInt()
        // Fascia irregolare che va verso est a 60 km/h: il bordo è a 30 km, quindi arriva in circa mezz'ora.
        fun band(edge: Int) = { a: Int, b: Int -> a <= edge + (b % 7) - 3 && a > edge - 40 && b in py - 45..py + 45 }
        val r = Nowcast.arrival(frame(0, band(px - 50)), frame(20, band(px - 30)), 44.494, 11.343)
        println("arrivo $r")
        assertTrue(r != null && r.minutes in 25..35 && r.level == RainLevel.MODERATE)
        assertNull("si allontana", Nowcast.arrival(frame(0, band(px - 20)), frame(20, band(px - 40)), 44.494, 11.343))
        assertNull("asciutto", Nowcast.arrival(frame(0) { _, _ -> false }, frame(20) { _, _ -> false }, 44.494, 11.343))
        assertNull("piove già", Nowcast.arrival(frame(0, band(px - 10)), frame(20, band(px + 10)), 44.494, 11.343))
        assertNull("immagini troppo lontane", Nowcast.arrival(frame(0, band(px - 50)), frame(60, band(px - 30)), 44.494, 11.343))
        assertNull("fuori dal radar", Nowcast.arrival(frame(0, band(px - 50)), frame(20, band(px - 30)), 48.857, 2.352))
    }

    @Test fun soonTexts() {
        val p = Place("Bologna", null, null, 44.5, 11.3); val t = 1_797_537_600_000L; val a = Nowcast.Arrival(35, RainLevel.MODERATE)
        fun n(late: Int) = Alerts.soon(p, t, a, t + late * 60_000L, LocalDateTime.now()).also { println("${it.title} | ${it.text}") }
        assertEquals("🌧️ Pioggia tra circa 25 minuti", n(10).title)
        assertEquals("🌧️ Sta per piovere", n(32).title)
        assertTrue(n(10).text.startsWith("Bologna: ")); assertTrue("(stima)" in n(10).text)
    }

    /** Con immagini vere salvate in CIELO_RADAR_DIR: la percentuale scritta nell'app deve restare vera. */
    @Test fun nowcastOnRealRadar() {
        val dir = System.getenv("CIELO_RADAR_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue(dir != null && dir.exists())
        fun load(t: Long) = RadarFrame.of(t, Tiff.floats(File(dir, "$t.tif").readBytes()))
        var ok = 0; var drops = 0; var no = 0; var missed = 0; var on = 0; var ms = 0L; var calls = 0
        val rnd = java.util.Random(7)
        for (k in 0..13) {
            val t = 1797537600000L + k * 36_000_000L
            val f = (-20..60 step 10).filter { it != -10 }.associateWith { load(t + it * 60_000L) }
            var n = 0
            while (n < 120) {
                val lat = 37 + rnd.nextDouble() * 9.5; val lon = 7.5 + rnd.nextDouble() * 10.5
                val (x, y) = RadarGrid.project(lat, lon); val cx = x.toInt(); val cy = y.toInt()
                if (!RadarGrid.inside(x, y) || f.values.any { !it.covered(cx, cy) }) continue
                val near = f[0]!!.nearest(x, y, 40) ?: continue
                if (near.km < 2) continue
                fun wet(m: Int, l: Int) = (-1..1).sumOf { j -> (-1..1).count { i -> f[m]!!.step(cx + i, cy + j) >= l } }
                if (wet(0, 1) > 0) continue
                n++
                val s = System.nanoTime(); val a = Nowcast.arrival(f[-20]!!, f[0]!!, lat, lon); ms += System.nanoTime() - s; calls++
                val rain = (10..60 step 10).firstOrNull { wet(it, 2) >= 3 }
                when {
                    a != null && rain != null -> { ok++; if (Math.abs(rain - a.minutes) <= 10) on++ }
                    a != null && (10..60 step 10).any { wet(it, 1) >= 2 } -> drops++
                    a != null -> no++
                    rain != null && rain <= 45 -> missed++
                }
            }
        }
        val all = ok + drops + no
        println("Radar vero: avvisi $all, giusti ${ok * 100 / all}%, solo gocce ${drops * 100 / all}%, sbagliati ${no * 100 / all}%, prese ${ok * 100 / (ok + missed)}%, orario entro 10 min ${on * 100 / ok}%, ${ms / 1_000_000 / calls} ms a stima")
        assertTrue(ok >= all * 0.68)
    }

    @Test fun errorsAreInItalian() {
        listOf(
            IOException("Daily API request limit exceeded. Please try again tomorrow."), IOException("Minutely API request limit exceeded."),
            IOException("Errore del server (502)"), java.net.UnknownHostException("api.open-meteo.com"), java.net.SocketTimeoutException("timeout"),
            javax.net.ssl.SSLHandshakeException("Trust anchor for certification path not found"), IOException("unexpected end of stream on com.android"), org.json.JSONException("Unterminated string"),
        ).map { Errors.friendly(it) }.also { println(it.joinToString("\n")) }.forEach {
            assertFalse(it, Regex("API|limit |exceeded|Trust|stream|timeout|Unterminated|open-meteo").containsMatchIn(it))
        }
        assertTrue("oggi" in Errors.friendly(IOException("Daily API request limit exceeded. Please try again tomorrow.")))
    }

    @Test fun pollenClasses() {
        assertEquals(Pollen.Amount.HIGH, Pollen.OLIVE.amount(26.0)); assertEquals(Pollen.Amount.MID, Pollen.BIRCH.amount(26.0))
        val t = List(48) { d20.atStartOfDay().plusHours(it.toLong()) }
        val air = AirQuality(emptyMap(), HourlySeries(t, mapOf("grass_pollen" to t.map { if (it.toLocalDate() == d20) 35.0 else 0.0 }, "olive_pollen" to t.map { null })))
        assertEquals(Pollen.Amount.HIGH, Pollen.GRASS.on(air, d20)); assertEquals(Pollen.Amount.NONE, Pollen.GRASS.on(air, d20.plusDays(1))); assertNull(Pollen.OLIVE.on(air, d20))
        assertEquals("graminacee (alta)", Pollen.warning(air, d20, listOf(Pollen.GRASS, Pollen.OLIVE)))
        assertNull(Pollen.warning(air, d20.plusDays(1), listOf(Pollen.GRASS)))
    }

    private fun forecast(name: String, max: Double, pp: Double, vars: Map<String, (LocalDateTime) -> Double> = emptyMap()): Forecast {
        val d0 = LocalDate.of(2026, 7, 15); val t = List(120) { d0.atStartOfDay().plusHours(it.toLong()) }; val days = List(7) { d0.plusDays(it.toLong()) }
        val def = mapOf<String, (LocalDateTime) -> Double>(
            "temperature_2m" to { max }, "apparent_temperature" to { max }, "relative_humidity_2m" to { 50.0 }, "precipitation_probability" to { pp }, "precipitation" to { 0.0 },
            "wind_speed_10m" to { 8.0 }, "wind_gusts_10m" to { 15.0 }, "cloud_cover" to { 10.0 }, "uv_index" to { 5.0 }, "weather_code" to { 0.0 }, "is_day" to { if (it.hour in 6..19) 1.0 else 0.0 }, "visibility" to { 20000.0 },
        ) + vars
        return Forecast(
            Place(name, null, null, 41.9, 12.5), t[8], emptyMap(), HourlySeries(t, def.mapValues { (_, f) -> t.map(f) }),
            DailySeries(days, days.map { null }, days.map { null }, mapOf("temperature_2m_max" to days.map { max }, "precipitation_probability_max" to days.map { pp }, "wind_gusts_10m_max" to days.map { 30.0 })),
            20.0, "Europe/Rome", 0,
        )
    }

    @Test fun activitiesAndLimits() {
        val u = Units(); val f = forecast("Roma", 30.0, 0.0)
        for (a in Activity.values()) Moments.plan(f, a, u).forEach { assertTrue(it.score in 0..100 && it.to > it.from) }
        assertTrue(Moments.pick(Moments.plan(f, Activity.SEA, u))!!.score >= 80)
        assertEquals(Grade.BAD, Moments.pick(Moments.plan(f, Activity.SNOW, u))!!.grade)
        val lim = Moments.plan(f, Activity.SEA, u, Limits(maxT = 25)).first()
        assertEquals(Grade.BAD, lim.grade); assertEquals("sopra i tuoi 25°", lim.cons.first())
        // Limite che vale solo in alcune ore: si propongono le altre.
        val g = forecast("Roma", 20.0, 0.0, mapOf("temperature_2m" to { if (it.hour < 12) 3.0 else 12.0 }))
        assertTrue(Moments.plan(g, Activity.RUN, u, Limits(minT = 5)).first().from.hour >= 12)
        // L'auto si lava quando poi non piove: qui piove il secondo giorno dalle 12.
        val rain = forecast("Roma", 20.0, 0.0, mapOf("precipitation_probability" to { if (it.dayOfMonth == 16 && it.hour >= 12) 90.0 else 0.0 }))
        val car = Moments.plan(rain, Activity.CAR, u, days = 3)
        assertTrue(Moments.pick(car)!!.day.dayOfMonth != 16)
        assertTrue("piove entro 24 ore" in car.first { it.day.dayOfMonth == 16 }.cons)
    }

    @Test fun compareWeekend() {
        val a = forecast("Bologna", 34.0, 60.0); val b = forecast("Rimini", 29.0, 10.0)
        val w = Compare.weekend(Compare.rows(a, b))
        assertEquals(listOf(18, 19), w.map { it.date.dayOfMonth })
        assertEquals("Pioggia meno probabile a Rimini (10% contro 60%), più caldo a Bologna di 5°.", Compare.words(a, b, w, Units()))
        assertEquals("Pioggia poco probabile in entrambe, temperature simili.", Compare.words(b, b, w, Units()))
        assertTrue(Compare.weekend(emptyList()).isEmpty())
    }

    @Test fun oldAppsRecogniseTheTag() {
        assertEquals(9, AppUpdate.codeFromTag("v1.9.1-9"))
        val r = AppUpdate.parse("""{"tag_name":"v1.9.1-9","body":"x","assets":[{"name":"Cielo-1.9.1.apk","size":1,"browser_download_url":"https://github.com/mat9r/cielo/releases/download/v1.9.1-9/Cielo-1.9.1.apk"}]}""")!!
        assertEquals("1.9.1", r.name); assertEquals(9, r.versionCode)
    }
}
