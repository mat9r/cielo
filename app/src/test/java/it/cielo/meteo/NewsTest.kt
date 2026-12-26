package it.cielo.meteo

import it.cielo.meteo.data.*
import org.json.JSONObject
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
        val m = Alerts.soon(p, t, a.copy(chance = 0.45), t, LocalDateTime.now())
        assertEquals(AlertKind.MAYBE, m.kind); assertEquals("🌦️ Possibile pioggia tra poco", m.title); assertTrue(m.text, m.text.startsWith("Bologna: è possibile pioggia moderata verso le "))
    }

    /** "Possibile" può diventare "sta per piovere", non il contrario; e ognuno arriva una volta sola. */
    @Test fun twoLevelsWithoutRepeating() {
        val t = LocalDateTime.of(2026, 12, 24, 15, 0); val r = AlertRules()
        fun a(k: AlertKind, min: Long = 0) = WeatherAlert(k, t.plusMinutes(min), "", "")
        assertTrue(Alerts.newRain(a(AlertKind.MAYBE), emptyMap(), r))
        assertTrue(Alerts.newRain(a(AlertKind.SOON, 15), mapOf(AlertKind.MAYBE to t), r))
        assertFalse(Alerts.newRain(a(AlertKind.MAYBE, 15), mapOf(AlertKind.SOON to t), r))
        assertFalse(Alerts.newRain(a(AlertKind.MAYBE, 15), mapOf(AlertKind.MAYBE to t), r))
        assertFalse(Alerts.newRain(a(AlertKind.SOON, 15), mapOf(AlertKind.SOON to t), r))
        assertTrue(Alerts.newRain(a(AlertKind.MAYBE, 180), mapOf(AlertKind.SOON to t), r))
        assertFalse(Alerts.newRain(a(AlertKind.MAYBE), emptyMap(), r.copy(maybe = false)))
        assertFalse(Alerts.newRain(a(AlertKind.SOON), emptyMap(), r.copy(soon = false)))
    }

    private fun json(vars: Map<String, (Int) -> Double?>, from: String, n: Int = 168, lat: Double = 44.0, lon: Double = 12.6, el: Double = 1200.0): JSONObject {
        val t0 = LocalDateTime.parse(from)
        return JSONObject().put("latitude", lat).put("longitude", lon).put("elevation", el).put("hourly", JSONObject().apply {
            put("time", org.json.JSONArray(List(n) { t0.plusHours(it.toLong()).toString() }))
            vars.forEach { (k, f) -> put(k, org.json.JSONArray(List(n) { f(it) ?: JSONObject.NULL })) }
        })
    }

    @Test fun beachCountsWavesAndWater() {
        val u = Units(); val f = forecast("Rimini", 30.0, 0.0); val p = f.place
        fun sea(w: Double, s: Double) = Ground(sea = Sea.parse(p, json(mapOf("wave_height" to { w }, "sea_surface_temperature" to { s }), "2026-07-15T00:00")))
        val calm = Moments.plan(f, Activity.SEA, u, g = sea(0.3, 25.0)).first(); val rough = Moments.plan(f, Activity.SEA, u, g = sea(1.6, 25.0)).first()
        println(calm.facts); println("${rough.facts} ${rough.cons}")
        assertTrue(calm.facts.endsWith("onde 0,3 m, acqua 25°")); assertTrue(rough.score < calm.score - 20); assertTrue("mare mosso" in rough.cons)
        assertEquals("senza dati non cambia niente", Moments.plan(f, Activity.SEA, u).first().score, calm.score)
        val lim = Moments.plan(f, Activity.SEA, u, Limits(wave = 50), g = sea(0.6, 25.0)).first()
        assertEquals(Grade.BAD, lim.grade); assertEquals("onde oltre 0,5 m", lim.cons.first())
        assertNull("lontano dal mare", Sea.parse(p, json(mapOf("wave_height" to { null }, "sea_surface_temperature" to { null }), "2026-07-15T00:00")))
    }

    @Test fun snowUsesTheChosenAltitude() {
        val u = Units(); val f = forecast("Cortina", 6.0, 60.0)
        fun snow(alt: Int?, temp: Double, depth: List<Double?>, fall: Double) = Ground(snow = Snow.parse(alt, json(
            Snow.MODELS.withIndex().flatMap { (i, m) -> listOf<Pair<String, (Int) -> Double?>>(
                "temperature_2m_$m" to { temp }, "apparent_temperature_$m" to { temp - 3 }, "snowfall_$m" to { h -> if (h < 72) fall else 0.0 },
                "precipitation_$m" to { 0.0 }, "snow_depth_$m" to { depth[i] }) }.toMap(), "2026-07-13T00:00", el = (alt ?: 1200).toDouble())))
        val town = Moments.plan(f, Activity.SNOW, u).first(); val top = Moments.plan(f, Activity.SNOW, u, g = snow(2000, -4.0, listOf(0.2, 0.6, null), 0.5)).first()
        println(town.facts); println("${top.facts} ${top.cons} ${top.score}")
        assertTrue(top.score > town.score); assertTrue(top.facts, top.facts.startsWith("-4° a 2000 m, "))
        assertTrue(top.facts, "tra 20 e 60 cm" in top.facts); assertTrue(top.facts, "fresca circa 24 cm in 48 ore" in top.facts)
        val bare = Moments.plan(f, Activity.SNOW, u, g = snow(null, -2.0, listOf(0.0, 0.0, 0.01), 0.0)).first()
        assertTrue("quasi niente neve a terra" in bare.cons); assertTrue(bare.facts, "a 1200 m" in bare.facts)
        assertNull(snow(null, 0.0, listOf(null, null, null), 0.0).snow!!.depth(LocalDateTime.of(2026, 7, 15, 10, 0)))
    }

    /** Con immagini vere salvate in CIELO_RADAR_DIR: la percentuale scritta nell'app deve restare vera. */
    @Test fun nowcastOnRealRadar() {
        val dir = System.getenv("CIELO_RADAR_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue(dir != null && dir.exists())
        fun load(t: Long) = RadarFrame.of(t, Tiff.floats(File(dir, "$t.tif").readBytes()))
        var ok = 0; var drops = 0; var no = 0; var may = 0; var mayOk = 0; var missed = 0; var on = 0; var ms = 0L; var calls = 0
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
                if (a != null && !a.sure) { may++; if (rain != null) mayOk++; continue }
                when {
                    a != null && rain != null -> { ok++; if (Math.abs(rain - a.minutes) <= 10) on++ }
                    a != null && (10..60 step 10).any { wet(it, 1) >= 2 } -> drops++
                    a != null -> no++
                    rain != null && rain <= 45 -> missed++
                }
            }
        }
        val all = ok + drops + no
        println("Radar vero: avvisi $all, giusti ${ok * 100 / all}%, solo gocce ${drops * 100 / all}%, sbagliati ${no * 100 / all}%, prese ${ok * 100 / (ok + missed)}%, orario entro 10 min ${on * 100 / ok}%; possibili $may, giusti ${mayOk * 100 / may}%, prese con questi ${(ok + mayOk) * 100 / (ok + mayOk + missed)}%; ${ms / 1_000_000 / calls} ms a stima")
        assertTrue(ok >= all * 0.72); assertTrue(mayOk >= may * 0.38)
    }

    /** "Smette verso le…": quante volte è vero, sulle immagini vere. */
    @Test fun rainEndsOnRealRadar() {
        val dir = System.getenv("CIELO_RADAR_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue(dir != null && dir.exists())
        val times = dir!!.list()!!.mapNotNull { it.removeSuffix(".tif").toLongOrNull() }.toSet()
        val starts = times.filter { t -> (-20..70 step 10).all { it == -10 || t + it * 60_000L in times } }.sorted()
        val out = starts.parallelStream().map { t ->
            val f = (-20..70 step 10).filter { it != -10 }.associateWith { val k = t + it * 60_000L; RadarFrame.of(k, Tiff.floats(File(dir, "$k.tif").readBytes())) }
            val rnd = java.util.Random(t); val l = ArrayList<Pair<Int?, Int?>>(); var tries = 0
            while (l.size < 80 && tries++ < 60_000) {
                val (lat, lon) = RadarGrid.unproject(200 + rnd.nextDouble() * 800, 150 + rnd.nextDouble() * 1000)
                val (x, y) = RadarGrid.project(lat, lon); val cx = x.toInt(); val cy = y.toInt()
                if (f.values.any { !it.covered(cx, cy) }) continue
                fun wet(m: Int) = (-1..1).sumOf { j -> (-1..1).count { i -> f[m]!!.step(cx + i, cy + j) >= 1 } } >= 3
                if (!wet(0)) continue
                val o = Nowcast.outlook(f[-20]!!, f[0]!!, lat, lon) ?: continue
                l += o.ends to (10..60 step 10).firstOrNull { !wet(it) && !wet(it + 10) }
            }
            l
        }.toList().flatten()
        val said = out.filter { it.first != null }; val hit = said.count { (p, r) -> r != null && Math.abs(r - p!!) <= 15 }
        val stop = said.count { it.second != null }
        val quiet = out.filter { it.first == null }
        println("Fine della pioggia: ${starts.size} istanti, ${out.size} punti; smette davvero entro l'ora ${out.count { it.second != null } * 100 / out.size}%. Detto ${said.size}: smette entro l'ora ${stop * 100 / said.size}%, entro 15 min dall'orario ${hit * 100 / said.size}%; non detto: continua ${quiet.count { it.second == null } * 100 / quiet.size}%")
        for (g in listOf(5..15, 20..30, 35..50)) said.filter { it.first in g }.let { s -> println("  tra $g min: ${s.size}, smette ${s.count { it.second != null } * 100 / s.size}%, puntuale ${s.count { (p, r) -> r != null && Math.abs(r - p!!) <= 15 } * 100 / s.size}%") }
    }

    /** Con CIELO_PUNTI (episodio,x,y,…) scrive gli indizi di [Nowcast] per ogni punto: servono a ricalcolare i pesi. */
    @Test fun nowcastSigns() {
        val pts = System.getenv("CIELO_PUNTI")?.takeIf { it.isNotBlank() }?.let(::File); val dir = File(System.getenv("CIELO_RADAR_DIR") ?: "/non-esiste")
        assumeTrue(pts != null && pts.exists() && dir.exists())
        fun load(t: Long) = RadarFrame.of(t, Tiff.floats(File(dir, "$t.tif").readBytes()))
        for (dt in (System.getenv("CIELO_DT") ?: "20").split(",").map { it.toInt() }) File(pts!!.path + ".indizi$dt").writeText(
            pts.readLines().groupBy { it.substringBefore(',').toLong() }.entries.toList().parallelStream().map { (t, l) ->
                val a = load(t - dt * 60_000L); val b = load(t)
                l.joinToString("") { r -> val c = r.split(','); Nowcast.signs(a, b, c[1].toDouble() + 0.5, c[2].toDouble() + 0.5)?.let { r + "," + it.minutes + "," + it.values.joinToString(",") + "\n" } ?: "" }
            }.toList().joinToString(""),
        )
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
