package it.cielo.meteo.data

import android.content.Context
import android.graphics.Bitmap
import it.cielo.meteo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Griglia del radar nazionale: 1200 × 1400 celle da 1 km, proiezione di Mercatore trasversa centrata in 42°N 12,5°E.
 * Anche la mappa di base (assets/italia.txt) usa queste coordinate, così non serve deformare niente.
 */
object RadarGrid {
    const val W = 1200
    const val H = 1400
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val E2 = F * (2 - F)

    private fun meridian(p: Double) = A * ((1 - E2 / 4 - 3 * E2 * E2 / 64 - 5 * E2 * E2 * E2 / 256) * p -
        (3 * E2 / 8 + 3 * E2 * E2 / 32 + 45 * E2 * E2 * E2 / 1024) * sin(2 * p) +
        (15 * E2 * E2 / 256 + 45 * E2 * E2 * E2 / 1024) * sin(4 * p) - (35 * E2 * E2 * E2 / 3072) * sin(6 * p))

    /** Coordinate geografiche → posizione sulla griglia, in km dall'angolo in alto a sinistra. */
    fun project(lat: Double, lon: Double): Pair<Double, Double> {
        val p = Math.toRadians(lat)
        val ep = E2 / (1 - E2)
        val n = A / sqrt(1 - E2 * sin(p) * sin(p))
        val t = tan(p) * tan(p)
        val c = ep * cos(p) * cos(p)
        val a = Math.toRadians(lon - 12.5) * cos(p)
        val a2 = a * a
        val x = n * a * (1 + (1 - t + c) * a2 / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep) * a2 * a2 / 120)
        val y = meridian(p) - meridian(Math.toRadians(42.0)) +
            n * tan(p) * a2 * (0.5 + (5 - t + 9 * c + 4 * c * c) * a2 / 24 + (61 - 58 * t + t * t + 600 * c - 330 * ep) * a2 * a2 / 720)
        return (x + 600_000) / 1000 to (650_000 - y) / 1000
    }

    /** Il contrario di [project]: si parte da una stima e la si corregge finché torna (bastano pochi passi). */
    fun unproject(x: Double, y: Double): Pair<Double, Double> {
        var lat = 42 + (650 - y) / 111.1
        var lon = 12.5 + (x - 600) / (111.3 * cos(Math.toRadians(lat)))
        repeat(6) {
            val (px, py) = project(lat, lon)
            val ex = x - px; val ey = y - py
            if (hypot(ex, ey) < 1e-3) return lat to lon
            val (nx, ny) = project(lat + 0.01, lon)
            val (mx, my) = project(lat, lon + 0.01)
            val a = (nx - px) / 0.01; val b = (mx - px) / 0.01; val c = (ny - py) / 0.01; val d = (my - py) / 0.01
            val det = a * d - b * c
            lat += (ex * d - b * ey) / det
            lon += (a * ey - c * ex) / det
        }
        return lat to lon
    }

    fun inside(x: Double, y: Double) = x >= 0 && y >= 0 && x < W && y < H
}

/** Il radar italiano vede solo l'Italia e dintorni: altrove non serve. */
fun radarCovers(p: Place): Boolean = p.lat in 34.0..49.0 && p.lon in 3.0..22.0 && RadarGrid.project(p.lat, p.lon).let { RadarGrid.inside(it.first, it.second) }

/** Intensità della pioggia, dalla più debole. Il colore è ARGB. */
enum class RainLevel(val from: Float, val label: String, val argb: Int) {
    TRACE(0.1f, "0,1", 0x997FC4FF.toInt()),
    LIGHT(0.5f, "0,5", 0xCC4D9BF5.toInt()),
    MODERATE(2f, "2", 0xE02ECC71.toInt()),
    STRONG(5f, "5", 0xE6F7D038.toInt()),
    HEAVY(10f, "10", 0xEEFF9226.toInt()),
    VIOLENT(20f, "20", 0xF2F0413C.toInt()),
    EXTREME(50f, "50", 0xF7C04BE0.toInt());

    /** Descrizione in parole, da mettere dopo "Adesso". */
    val words: String get() = when (this) {
        TRACE -> "qualche goccia"
        LIGHT -> "pioggia debole"
        MODERATE -> "pioggia moderata"
        STRONG -> "pioggia forte"
        HEAVY -> "pioggia molto forte"
        VIOLENT, EXTREME -> "nubifragio"
    }

    companion object {
        /** Da un'intensità sulla scala da 0 a 7 ai mm in un'ora: il contrario di [NextRain.level]. */
        fun mm(level: Double): Double {
            val l = values()
            if (level < 1) return level.coerceAtLeast(0.0) * l[0].from
            val k = (level.toInt() - 1).coerceAtMost(l.size - 1)
            val top = l.getOrNull(k + 1)?.from ?: return l[k].from.toDouble()
            return l[k].from + (level - (k + 1)) * (top - l[k].from)
        }
    }
}

/** Un'immagine radar: per ogni cella 0 = asciutto, 1..7 = [RainLevel], -1 = zona non coperta. */
class RadarFrame(val time: Long, private val cells: ByteArray) {
    fun covered(x: Int, y: Int) = x in 0 until RadarGrid.W && y in 0 until RadarGrid.H && cells[y * RadarGrid.W + x] >= 0
    fun level(x: Int, y: Int): RainLevel? {
        if (x !in 0 until RadarGrid.W || y !in 0 until RadarGrid.H) return null
        val v = cells[y * RadarGrid.W + x].toInt()
        return if (v <= 0) null else LEVELS[v - 1]
    }

    /** Intensità da 0 a 7; 0 anche dove il radar non vede. */
    fun step(x: Int, y: Int): Int = if (x !in 0 until RadarGrid.W || y !in 0 until RadarGrid.H) 0 else cells[y * RadarGrid.W + x].toInt().coerceAtLeast(0)

    /** Riempie [into] (o ne crea una) con i colori della pioggia. */
    fun bitmap(into: Bitmap? = null): Bitmap {
        val b = into ?: Bitmap.createBitmap(RadarGrid.W, RadarGrid.H, Bitmap.Config.ARGB_8888)
        val row = IntArray(RadarGrid.W)
        for (y in 0 until RadarGrid.H) {
            for (x in 0 until RadarGrid.W) row[x] = when (val v = cells[y * RadarGrid.W + x].toInt()) { -1 -> NO_DATA; 0 -> 0; else -> LEVELS[v - 1].argb }
            b.setPixels(row, 0, RadarGrid.W, 0, y, RadarGrid.W, 1)
        }
        return b
    }

    /** La pioggia più vicina a un punto (almeno [RainLevel.LIGHT] e non una cella isolata), entro [maxKm]. */
    fun nearest(px: Double, py: Double, maxKm: Int = 100): Near? {
        val cx = px.toInt(); val cy = py.toInt()
        var best: Near? = null
        for (y in (cy - maxKm).coerceAtLeast(0)..(cy + maxKm).coerceAtMost(RadarGrid.H - 1)) {
            for (x in (cx - maxKm).coerceAtLeast(0)..(cx + maxKm).coerceAtMost(RadarGrid.W - 1)) {
                if (cells[y * RadarGrid.W + x] < 2) continue
                val d = hypot(x + 0.5 - px, y + 0.5 - py)
                if (d > maxKm || d >= (best?.km ?: Double.MAX_VALUE)) continue
                var around = 0
                for (dy in -1..1) for (dx in -1..1) if (level(x + dx, y + dy) != null) around++
                if (around >= 4) best = Near(d, (Math.toDegrees(atan2(x + 0.5 - px, py - y - 0.5)) + 360) % 360)
            }
        }
        return best
    }

    /** Distanza in km e direzione (0 = nord, 90 = est). */
    data class Near(val km: Double, val bearing: Double)

    companion object {
        private val LEVELS = RainLevel.values()
        const val NO_DATA = 0x2E9AA7B8

        fun of(time: Long, mmh: FloatArray): RadarFrame {
            require(mmh.size == RadarGrid.W * RadarGrid.H) { "Immagine radar di dimensioni inattese" }
            return RadarFrame(time, ByteArray(mmh.size) { i ->
                val v = mmh[i]
                if (v.isNaN() || v < 0) -1 else LEVELS.count { v >= it.from }.toByte()
            })
        }
    }
}

/** Frase semplice su cosa vede il radar nella località. */
object RadarText {
    fun now(frames: List<RadarFrame>, lat: Double, lon: Double): String {
        val f = frames.lastOrNull() ?: return ""
        val (x, y) = RadarGrid.project(lat, lon)
        if (!f.covered(x.toInt(), y.toInt())) return "Il radar non copre questa zona: vede solo l'Italia e i mari vicini."
        f.level(x.toInt(), y.toInt())?.let { return "Adesso qui: ${it.words}." }
        frames.lastOrNull { f.time - it.time in 9 * 60_000L..31 * 60_000L && f.time - it.time >= 19 * 60_000L }?.let { b ->
            Nowcast.arrival(b, f, lat, lon)?.let { return "Adesso qui non piove, ma ${soon(f.time, it, System.currentTimeMillis())}" }
        }
        val near = f.nearest(x, y) ?: return "Adesso qui non piove, e non c'è pioggia nel raggio di 100 km."
        if (near.km < 3) return "Adesso qui non piove, ma la pioggia è a due passi."
        val txt = "Adesso qui non piove. La pioggia più vicina è a %.0f km verso %s".format(near.km, side(near.bearing))
        // Confronto con circa mezz'ora prima: dice solo se la distanza è cambiata, non è una previsione.
        val before = frames.lastOrNull { f.time - it.time >= 25 * 60_000L } ?: return "$txt."
        val old = before.nearest(x, y)
        val min = (f.time - before.time) / 60_000
        return txt + when {
            old == null -> " (${min} minuti fa era oltre 100 km)."
            old.km - near.km >= 5 -> ", in avvicinamento: ${min} minuti fa era a %.0f km.".format(old.km)
            near.km - old.km >= 5 -> ", in allontanamento: ${min} minuti fa era a %.0f km.".format(old.km)
            else -> "."
        }
    }

    /** L'arrivo della pioggia con l'orario, che resta giusto anche se si legge qualche minuto dopo. */
    fun soon(frame: Long, a: Nowcast.Arrival, now: Long): String {
        val at = frame + a.minutes * 60_000L
        if (!a.sure) return if (at - now < 4 * 60_000L) "è possibile ${a.level.words} da un momento all'altro (stima incerta)."
        else "è possibile ${a.level.words} verso le ${clock(at)} (stima incerta)."
        return if (at - now < 4 * 60_000L) "${a.level.words} in arrivo da un momento all'altro (stima)."
        else "${a.level.words} in arrivo verso le ${clock(at)} (stima)."
    }

    /** Ora locale arrotondata ai 5 minuti: di più sarebbe una precisione finta. */
    fun clock(t: Long): String = java.time.Instant.ofEpochMilli((t + 150_000L) / 300_000L * 300_000L).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))

    fun side(b: Double) = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ovest", "ovest", "nord-ovest")[(((b % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
}

/** Lettore minimo di TIFF: una banda di numeri a 32 bit con la virgola, senza compressione, LZW o Deflate. */
object Tiff {
    fun floats(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes)
        b.order(if (bytes[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        if (b.getShort(2).toInt() != 42) throw IOException("Non è un file TIFF")
        val ifd = b.getInt(4)
        val tags = HashMap<Int, LongArray>()
        for (k in 0 until (b.getShort(ifd).toInt() and 0xFFFF)) {
            val e = ifd + 2 + k * 12
            val type = b.getShort(e + 2).toInt()
            val size = when (type) { 3 -> 2; 4 -> 4; else -> continue }
            val n = b.getInt(e + 4)
            val at = if (n.toLong() * size <= 4) e + 8 else b.getInt(e + 8)
            tags[b.getShort(e).toInt() and 0xFFFF] = LongArray(n) {
                if (size == 2) (b.getShort(at + it * 2).toLong() and 0xFFFF) else (b.getInt(at + it * 4).toLong() and 0xFFFFFFFFL)
            }
        }
        fun one(t: Int, def: Long) = tags[t]?.firstOrNull() ?: def
        val w = one(256, 0).toInt()
        val h = one(257, 0).toInt()
        if (w <= 0 || h <= 0 || w.toLong() * h > 20_000_000) throw IOException("Dimensioni TIFF non valide")
        if (one(258, 1) != 32L || one(339, 1) != 3L || one(277, 1) != 1L || one(317, 1) != 1L) throw IOException("Formato TIFF non previsto")
        val offs = tags[273] ?: throw IOException("TIFF senza strisce")
        val lens = tags[279] ?: throw IOException("TIFF senza strisce")
        val rows = one(278, h.toLong()).toInt().coerceAtMost(h)
        val out = FloatArray(w * h)
        val buf = ByteArray(rows * w * 4)
        val view = ByteBuffer.wrap(buf).order(b.order()).asFloatBuffer()
        for (s in offs.indices) {
            val n = minOf(rows, h - s * rows) * w
            if (n <= 0) break
            val o = offs[s].toInt()
            val l = lens[s].toInt()
            val got = when (one(259, 1).toInt()) {
                1 -> { System.arraycopy(bytes, o, buf, 0, n * 4); n * 4 }
                5 -> lzw(bytes, o, l, buf, n * 4)
                8, 32946 -> Inflater().run { setInput(bytes, o, l); val r = inflate(buf, 0, n * 4); end(); r }
                else -> throw IOException("Compressione TIFF non prevista")
            }
            if (got < n * 4) throw IOException("File radar incompleto")
            view.position(0)
            view.get(out, s * rows * w, n)
        }
        return out
    }

    private fun lzw(src: ByteArray, off: Int, len: Int, dst: ByteArray, max: Int): Int {
        val prefix = IntArray(4097)
        val suffix = ByteArray(4097)
        val length = IntArray(4097)
        for (i in 0 until 256) { suffix[i] = i.toByte(); length[i] = 1; prefix[i] = -1 }
        var next = 258; var bits = 9; var acc = 0; var have = 0; var p = off; var out = 0; var old = -1
        val end = off + len
        while (out < max) {
            while (have < bits) { if (p >= end) return out; acc = (acc shl 8) or (src[p++].toInt() and 0xFF); have += 8 }
            val code = (acc shr (have - bits)) and ((1 shl bits) - 1)
            have -= bits
            acc = acc and ((1 shl have) - 1)
            if (code == 257) return out
            if (code == 256) { next = 258; bits = 9; old = -1; continue }
            if (code > next || (old < 0 && code > 255)) throw IOException("File radar rovinato")
            // Il codice appena in arrivo può essere quello che stiamo per creare: vale "precedente + suo primo byte".
            val fresh = old >= 0 && code == next
            val from = if (fresh) old else code
            val n = length[from]
            var c = from
            for (i in n - 1 downTo 0) { if (out + i < max) dst[out + i] = suffix[c]; c = prefix[c] }
            val first = dst[out]
            var total = n
            if (fresh) { if (out + n < max) dst[out + n] = first; total++ }
            if (old >= 0 && next < 4096) { prefix[next] = old; suffix[next] = first; length[next] = length[old] + 1; next++ }
            out = minOf(max, out + total)
            old = code
            bits = when { next >= 2047 -> 12; next >= 1023 -> 11; next >= 511 -> 10; else -> 9 }
        }
        return out
    }
}

/**
 * Radar della Protezione Civile (piattaforma Radar-DPC, licenza CC BY-SA 4.0), prodotto SRI:
 * intensità della pioggia al suolo in mm/h, ogni 5 minuti. Ogni immagine pesa circa mezzo MB.
 */
class RadarApi(context: Context) {
    private val dir = File(context.cacheDir, "radar").apply { mkdirs() }

    /** Ora dell'ultima immagine disponibile. */
    suspend fun latest(): Long = withContext(Dispatchers.IO) {
        val o = JSONObject(String(http("$BASE/findLastProductByType?type=SRI")))
        o.getJSONArray("lastProducts").getJSONObject(0).getLong("time")
    }

    suspend fun frame(time: Long): RadarFrame = withContext(Dispatchers.IO) {
        val f = File(dir, "$time.tif")
        val bytes = if (f.exists()) f.readBytes() else {
            val o = JSONObject(String(http("$BASE/downloadProduct", """{"productType":"SRI","productDate":$time}""")))
            val url = o.getString("url").takeIf { it.startsWith("https://") } ?: throw IOException("Indirizzo del radar non valido")
            http(url)
        }
        val frame = try {
            RadarFrame.of(time, Tiff.floats(bytes))
        } catch (e: RuntimeException) {
            f.delete()
            throw IOException("File radar illeggibile", e)
        }
        if (!f.exists()) {
            val tmp = File(dir, "$time.part")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        frame
    }

    /**
     * L'ultima immagine e una di circa 20 minuti prima, per [Nowcast]. Tra quelle possibili si preferisce una già
     * scaricata. null se il radar è fermo da troppo tempo per dire qualcosa di utile.
     */
    suspend fun pair(): Pair<RadarFrame, RadarFrame>? {
        val t = latest()
        if (System.currentTimeMillis() - t > 25 * 60_000L) return null
        val last = frame(t)
        val steps = listOf(20, 15, 25).sortedBy { if (File(dir, "${t - it * 60_000L}.tif").exists()) 0 else 1 }
        for (m in steps) return try { frame(t - m * 60_000L) } catch (e: IOException) { continue } to last
        return null
    }

    /** Le immagini servono solo per poco: si buttano dopo due ore. */
    suspend fun clean() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { f ->
            val t = f.nameWithoutExtension.toLongOrNull() ?: 0L
            if (System.currentTimeMillis() - t > 2 * 3600_000L) f.delete() // vale anche per i pezzi rimasti a metà
        }
        Unit
    }

    private fun http(url: String, body: String? = null): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 30_000
            setRequestProperty("User-Agent", "Cielo/${BuildConfig.VERSION_NAME} (app meteo Android)")
            if (url.startsWith(BASE)) setRequestProperty("Origin", "https://radar.protezionecivile.it") // richiesto dalla documentazione
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode !in 200..299) throw IOException("Radar non disponibile (${conn.responseCode})")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private companion object { const val BASE = "https://radar-api.protezionecivile.it" }
}

/** Mappa di base: coste, confini, regioni e città (Natural Earth, pubblico dominio), in quarti di km sulla griglia del radar. */
class ItalyMap(val abroad: List<FloatArray>, val italy: List<FloatArray>, val regions: List<FloatArray>, val cities: List<City>) {
    class City(val rank: Int, val x: Float, val y: Float, val name: String)

    companion object {
        fun parse(text: String): ItalyMap {
            val l = ArrayList<FloatArray>(); val i = ArrayList<FloatArray>(); val r = ArrayList<FloatArray>(); val c = ArrayList<City>()
            text.lineSequence().filter { it.length > 2 }.forEach { line ->
                if (line[0] == 'C') {
                    val p = line.split(' ', limit = 5)
                    c += City(p[1].toInt(), p[2].toInt() / 4f, p[3].toInt() / 4f, p[4])
                } else {
                    // il primo punto è assoluto, gli altri sono differenze dal precedente
                    val v = line.substring(2).split(' ')
                    var x = 0; var y = 0
                    val pts = FloatArray(v.size)
                    for (k in v.indices step 2) { x += v[k].toInt(); y += v[k + 1].toInt(); pts[k] = x / 4f; pts[k + 1] = y / 4f }
                    when (line[0]) { 'L' -> l; 'I' -> i; else -> r } += pts
                }
            }
            return ItalyMap(l, i, r, c)
        }
    }
}
