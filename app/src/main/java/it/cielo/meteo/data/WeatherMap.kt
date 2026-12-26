package it.cielo.meteo.data

import android.content.Context
import it.cielo.meteo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin

/** Da dove vengono le mappe previste. La griglia comincia in basso a sinistra: la riga 0 è la più a sud. */
enum class MapModel(
    val path: String, val lat0: Double, val lon0: Double, val dLat: Double, val dLon: Double,
    /** Quanti byte leggere in fondo al file: devono contenere l'elenco delle grandezze e, se è piccolo, anche gli indici. */
    val tail: Int, val hours: Int, val credit: String,
) {
    ITALY("italia_meteo_arpae_icon_2i", 33.7, 3.0, 0.02, 0.025, 84_000, 72, "ICON-2I di ItaliaMeteo e ARPAE, a 2 km"),
    WAVES("meteofrance_wave", -79.958336, -179.95833, 1 / 12.0, 1 / 12.0, 6_000, 120, "Météo-France / Copernicus Marine, a 8 km"),
    WATER("meteofrance_sea_surface_temperature", -79.958336, -179.95833, 1 / 12.0, 1 / 12.0, 6_000, 120, "Météo-France / Copernicus Marine, a 8 km"),
}

/** Quello che si può vedere sulla mappa. */
enum class MapLayer(
    val label: String, val model: MapModel, val value: String, val direction: String?,
    /** Per passare dal valore del file a quello che si mostra (km/h, cm…). */
    val factor: Float,
    /** Valore → colore. Tra due valori il colore sfuma. */
    val stops: List<Pair<Float, Long>>,
    val about: String,
) {
    RAIN("Pioggia", MapModel.ITALY, "precipitation", null, 1f, listOf(
        0.1f to 0x007FC4FF, 0.3f to 0x997FC4FF, 0.8f to 0xCC4D9BF5, 2f to 0xE02ECC71, 5f to 0xE6F7D038, 10f to 0xEEFF9226, 20f to 0xF2F0413C, 50f to 0xF7C04BE0,
    ), "Fino ad adesso è pioggia misurata dai radar; dopo è prevista, in millimetri nell'ora prima."),
    WIND("Vento", MapModel.ITALY, "wind_speed_10m", "wind_direction_10m", 3.6f, listOf(
        0f to 0x604A6FA5, 10f to 0x904A90C2, 20f to 0xB03FB59B, 35f to 0xC07CC653, 50f to 0xD0F2C744, 70f to 0xDDF07F3C, 90f to 0xE6D8405B, 120f to 0xF09B3FA8,
    ), "Vento medio a 10 metri dal suolo."),
    GUST("Raffiche", MapModel.ITALY, "wind_gusts_10m", "wind_direction_10m", 3.6f, listOf(
        0f to 0x604A6FA5, 15f to 0x904A90C2, 30f to 0xB03FB59B, 45f to 0xC07CC653, 60f to 0xD0F2C744, 80f to 0xDDF07F3C, 100f to 0xE6D8405B, 140f to 0xF09B3FA8,
    ), "Le raffiche più forti previste nell'ora."),
    TEMP("Temperatura", MapModel.ITALY, "temperature_2m", null, 1f, listOf(
        -20f to 0xD07B4FBF, -10f to 0xD04C63D2, 0f to 0xD04BA9E8, 8f to 0xD04CC3B0, 15f to 0xD07FCB5A, 22f to 0xD0F2D046, 28f to 0xD8F39A3C, 34f to 0xE0E5533F, 42f to 0xE89E2A5B,
    ), "Temperatura dell'aria a 2 metri dal suolo."),
    CLOUDS("Nuvole", MapModel.ITALY, "cloud_cover", null, 1f, listOf(
        0f to 0x00E6ECF5, 20f to 0x20E6ECF5, 60f to 0x90DCE4EF, 100f to 0xE0D2DBE8,
    ), "Quanto cielo è coperto, tra nuvole basse, medie e alte."),
    STORM("Temporali", MapModel.ITALY, "cape", null, 1f, listOf(
        50f to 0x00F6E27A, 200f to 0x80F6E27A, 700f to 0xB0F5B942, 1500f to 0xC8EF7A3A, 2500f to 0xDDD8405B, 4000f to 0xE89B3FA8,
    ), "Energia disponibile per i temporali (CAPE): se è alta possono essere forti, ma non è detto che si formino."),
    PRESSURE("Pressione", MapModel.ITALY, "pressure_msl", null, 1f, listOf(
        980f to 0xB06A4FBF, 995f to 0xA04C7BD2, 1008f to 0x904BA9C8, 1016f to 0x8058B58A, 1024f to 0x90E0B84A, 1040f to 0xB0DD6B3F,
    ), "Pressione al livello del mare. Le linee uniscono i punti con la stessa pressione."),
    SNOW("Neve a terra", MapModel.ITALY, "snow_depth", null, 100f, listOf(
        0.5f to 0x00CFE6FF, 2f to 0xA0CFE6FF, 20f to 0xD08FC4FF, 50f to 0xE05C93F0, 100f to 0xE86A5FDB, 200f to 0xF0A24FC4, 400f to 0xF5E05A9B,
    ), "Quanta neve c'è a terra secondo il modello: su cime e valli strette può sbagliare molto."),
    WAVES("Onde", MapModel.WAVES, "wave_height", "wave_direction", 1f, listOf(
        0f to 0x904A90C2, 0.5f to 0xB03FA8C4, 1.25f to 0xC04CC38A, 2.5f to 0xD0F2C744, 4f to 0xDDF07F3C, 6f to 0xE6D8405B, 9f to 0xF09B3FA8,
    ), "Altezza delle onde al largo; vicino a riva può essere diversa."),
    WATER("Acqua del mare", MapModel.WATER, "sea_surface_temperature", null, 1f, listOf(
        8f to 0xD04C63D2, 12f to 0xD04BA9E8, 16f to 0xD04CC3B0, 20f to 0xD07FCB5A, 24f to 0xD0F2D046, 27f to 0xD8F39A3C, 30f to 0xE0E5533F,
    ), "Temperatura dell'acqua in superficie.");

    /** Questo livello mostra già il movimento o le linee: non serve sovrapporli. */
    val canWind get() = direction == null
    val canLines get() = this != PRESSURE

    /** Solo sul mare: la terra resta scoperta. */
    val sea get() = model != MapModel.ITALY
    val min get() = stops.first().first
    val max get() = stops.last().first

    fun argb(v: Float): Int {
        if (v.isNaN()) return 0
        if (v <= min) return stops.first().second.toInt()
        val k = stops.indexOfFirst { v < it.first }
        if (k < 0) return stops.last().second.toInt()
        val (a, ca) = stops[k - 1]; val (b, cb) = stops[k]
        val t = (v - a) / (b - a)
        var out = 0
        for (s in intArrayOf(24, 16, 8, 0)) {
            val x = (ca shr s and 255).toInt(); val y = (cb shr s and 255).toInt()
            out = out or ((x + (y - x) * t + 0.5f).toInt() shl s)
        }
        return out
    }
}

/** Una grandezza a una certa ora, sulla griglia del modello, ritagliata attorno all'Italia. */
class Field(
    private val raw: ShortArray, val rows: Int, val cols: Int,
    val lat0: Double, val lon0: Double, val dLat: Double, val dLon: Double,
    private val scale: Float, private val add: Float, private val factor: Float,
) {
    /**
     * Allarga i dati di [n] celle dentro alle zone vuote. Serve per il mare: le celle sono larghe 8 km e senza questo
     * tra l'acqua e la costa resterebbe un bordo a gradini.
     */
    fun spread(n: Int): Field {
        var a = raw
        repeat(n) {
            val b = a.copyOf()
            for (r in 0 until rows) for (c in 0 until cols) {
                if (a[r * cols + c] != OmFile.NONE) continue
                var sum = 0; var k = 0
                for (y in maxOf(0, r - 1)..minOf(rows - 1, r + 1)) for (x in maxOf(0, c - 1)..minOf(cols - 1, c + 1)) {
                    val v = a[y * cols + x]
                    if (v != OmFile.NONE) { sum += v; k++ }
                }
                if (k > 0) b[r * cols + c] = (sum / k).toShort()
            }
            a = b
        }
        return Field(a, rows, cols, lat0, lon0, dLat, dLon, scale, add, factor)
    }

    fun cell(r: Int, c: Int): Float = raw[r * cols + c].let { if (it == OmFile.NONE) Float.NaN else (it / scale - add) * factor }

    /** Valore in un punto, sfumato tra le quattro celle attorno; se qualcuna manca (la costa) vale la più vicina. */
    fun at(lat: Double, lon: Double): Float = grid(((lat - lat0) / dLat).toFloat(), ((lon - lon0) / dLon).toFloat())

    /** Il valore della cella più vicina: per le direzioni, che non si possono sfumare (tra 359° e 1° non c'è 180°). */
    fun near(lat: Double, lon: Double): Float {
        val r = Math.round((lat - lat0) / dLat).toInt(); val c = Math.round((lon - lon0) / dLon).toInt()
        return if (r in 0 until rows && c in 0 until cols) cell(r, c) else Float.NaN
    }

    /** Il punto con un dato più vicino, entro [km]: latitudine e longitudine. Sotto costa il modello del mare si ferma prima. */
    fun closest(lat: Double, lon: Double, km: Double): Pair<Double, Double>? {
        val dy = 111.2; val dx = 111.2 * Math.cos(Math.toRadians(lat))
        val nr = Math.ceil(km / (dy * dLat)).toInt(); val nc = Math.ceil(km / (dx * dLon)).toInt()
        val r0 = Math.round((lat - lat0) / dLat).toInt(); val c0 = Math.round((lon - lon0) / dLon).toInt()
        var best = km; var out: Pair<Double, Double>? = null
        for (r in maxOf(0, r0 - nr)..minOf(rows - 1, r0 + nr)) for (c in maxOf(0, c0 - nc)..minOf(cols - 1, c0 + nc)) {
            if (raw[r * cols + c] == OmFile.NONE) continue
            val la = lat0 + r * dLat; val lo = lon0 + c * dLon
            val d = Math.hypot((la - lat) * dy, (lo - lon) * dx)
            if (d <= best) { best = d; out = la to lo }
        }
        return out
    }

    fun grid(y: Float, x: Float): Float {
        if (!(y >= 0 && x >= 0 && y <= rows - 1 && x <= cols - 1)) return Float.NaN
        val r = y.toInt().coerceAtMost(rows - 2); val c = x.toInt().coerceAtMost(cols - 2)
        val fy = y - r; val fx = x - c
        val i = r * cols + c
        val a = raw[i]; val b = raw[i + 1]; val d = raw[i + cols]; val e = raw[i + cols + 1]
        if (a == OmFile.NONE || b == OmFile.NONE || d == OmFile.NONE || e == OmFile.NONE) return cell(if (fy < 0.5f) r else r + 1, if (fx < 0.5f) c else c + 1)
        val v = (a * (1 - fx) + b * fx) * (1 - fy) + (d * (1 - fx) + e * fx) * fy
        return (v / scale - add) * factor
    }
}

/** Mappa di un'ora: i valori e, dove serve, da dove viene vento o onda (gradi). [painted] sono i valori da colorare. */
class MapHour(val layer: MapLayer, val time: Long, val value: Field, val direction: Field?, val painted: Field = value)

/** Come cambia una grandezza della mappa in un punto, ora per ora: solo le ore da [now] in poi. */
class PointDays(val times: List<LocalDateTime>, val values: List<Double?>) {
    companion object {
        fun parse(o: JSONObject, l: MapLayer, now: LocalDateTime): PointDays {
            // Qui le ore restano come nei file, dove la pioggia è quella dell'ora prima: i numeri devono essere quelli della mappa.
            val h = ForecastParser.asGiven(o.getJSONObject("hourly"))
            // Il servizio dà già il vento in km/h; la neve a terra invece è in metri, come nei file.
            val k = if (l == MapLayer.SNOW) l.factor.toDouble() else 1.0
            val all = h[l.value]
            val from = h.time.indexOfLast { it <= now }.coerceAtLeast(0)
            val to = all.indexOfLast { it != null }
            return if (to <= from) PointDays(emptyList(), emptyList()) else PointDays(h.time.subList(from, to + 1), all.subList(from, to + 1).map { it?.times(k) })
        }
    }
}

/** L'ultima corsa disponibile di un modello. */
class MapRun(val model: MapModel, val start: Long, val times: List<Long>) {
    fun url(t: Long) = "$BASE/${model.path}/${DIR.format(at(start))}/${FILE.format(at(t))}.om"

    companion object {
        const val BASE = "https://openmeteo.s3.amazonaws.com/data_spatial"
        private val DIR = DateTimeFormatter.ofPattern("yyyy/MM/dd/HHmm'Z'")
        private val FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmm")
        private fun at(t: Long) = Instant.ofEpochMilli(t).atOffset(ZoneOffset.UTC)

        fun parse(m: MapModel, text: String): MapRun {
            val o = JSONObject(text)
            fun ms(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()
            val a = o.getJSONArray("valid_times")
            return MapRun(m, ms(o.getString("reference_time")), (0 until a.length()).map { ms(a.getString(it)) }.sorted())
        }
    }
}

/**
 * Mappe previste, prese dall'archivio aperto di Open-Meteo su AWS (CC BY 4.0). Di ogni file, che è di molti MB, si
 * scaricano solo l'indice e la grandezza da mostrare: qualche centinaio di kB per ogni ora.
 */
class MapApi(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.cacheDir, "mappe"))

    private class Head(val vars: Map<String, OmFile.Variable>, val tail: ByteArray, val start: Long)
    private val runs = HashMap<MapModel, Pair<Long, MapRun>>()
    private val heads = object : LinkedHashMap<String, Head>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Head>) = size > 24
    }
    private val headLock = Mutex()

    suspend fun run(m: MapModel): MapRun = withContext(Dispatchers.IO) {
        synchronized(runs) { runs[m] }?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000L }?.let { return@withContext it.second }
        val saved = File(dir, "${m.path}.json")
        val run = try {
            val b = http("${MapRun.BASE}/${m.path}/latest.json", null).first
            MapRun.parse(m, String(b)).also { save(saved, b) }
        } catch (e: IOException) {
            // Senza rete si possono ancora vedere le ore già scaricate.
            if (saved.exists() && System.currentTimeMillis() - saved.lastModified() < 18 * 3600_000L) MapRun.parse(m, saved.readText()) else throw e
        }
        synchronized(runs) { runs[m] = System.currentTimeMillis() to run }
        run
    }

    suspend fun hour(run: MapRun, layer: MapLayer, t: Long): MapHour = withContext(Dispatchers.IO) {
        val name = "${run.model.name}_${run.start}_$t"
        val head = headLock.withLock { heads[name] ?: head(run, t, name).also { heads[name] = it } }
        coroutineScope {
            val v = async { field(run, t, name, head, layer.value, layer.factor) }
            val d = layer.direction?.let { async { field(run, t, name, head, it, 1f) } }
            val value = v.await()
            if (layer.sea) MapHour(layer, t, value.spread(1), d?.await(), value.spread(4)) else MapHour(layer, t, value, d?.await())
        }
    }

    private fun head(run: MapRun, t: Long, name: String): Head {
        val file = File(dir, "$name.fine")
        var size = 0L
        val tail = if (file.exists()) file.readBytes().let { size = java.nio.ByteBuffer.wrap(it).getLong(0); it.copyOfRange(8, it.size) }
        else {
            var (b, n) = http(run.url(t), "bytes=-${run.model.tail}")
            // Se l'elenco delle grandezze è più lungo del previsto se ne prende un pezzo più grande.
            val need = n - OmFile.root(b).first
            if (need > b.size) { val r = http(run.url(t), "bytes=-$need"); b = r.first; n = r.second }
            size = n
            save(file, java.nio.ByteBuffer.allocate(8 + b.size).putLong(n).put(b).array())
            b
        }
        return Head(OmFile.variables(tail, size).associateBy { it.name }, tail, size - tail.size)
    }

    private fun field(run: MapRun, t: Long, name: String, head: Head, variable: String, factor: Float): Field {
        val v = head.vars[variable] ?: throw IOException("Questa mappa non c'è per l'ora scelta")
        val m = run.model
        val r0 = Math.round((SOUTH - m.lat0) / m.dLat).toInt().coerceIn(0, v.rows - 2)
        val r1 = (Math.round((NORTH - m.lat0) / m.dLat).toInt() + 1).coerceIn(r0 + 2, v.rows)
        val c0 = Math.round((WEST - m.lon0) / m.dLon).toInt().coerceIn(0, v.cols - 2)
        val c1 = (Math.round((EAST - m.lon0) / m.dLon).toInt() + 1).coerceIn(c0 + 2, v.cols)
        val inTail = v.lutOffset >= head.start
        val lut = if (inTail) head.tail else piece(run.url(t), "$name.$variable.indice", v.lutOffset, v.lutOffset + v.lutSize)
        val idx = OmFile.index(v, lut, if (inTail) (v.lutOffset - head.start).toInt() else 0)
        val from = idx[r0 / v.chunkRows * v.across + c0 / v.chunkCols]
        val to = idx[(r1 - 1) / v.chunkRows * v.across + (c1 - 1) / v.chunkCols + 1]
        val data = if (to > from) piece(run.url(t), "$name.$variable", from, to) else ByteArray(0)
        val raw = OmFile.read(v, idx, data, from, r0, r1, c0, c1)
        // Nei file delle onde la direzione è quella verso cui vanno; dappertutto, qui, è quella da cui vengono.
        val add = if (variable == "wave_direction") v.add - 180 else v.add
        return Field(raw, r1 - r0, c1 - c0, m.lat0 + r0 * m.dLat, m.lon0 + c0 * m.dLon, m.dLat, m.dLon, v.scale, add, factor)
    }

    private fun piece(url: String, name: String, from: Long, to: Long): ByteArray {
        val f = File(dir, name)
        if (f.length() == to - from) return f.readBytes()
        val b = http(url, "bytes=$from-${to - 1}").first
        if (b.size.toLong() != to - from) throw IOException("Mappa incompleta")
        save(f, b)
        return b
    }

    private fun save(f: File, b: ByteArray) {
        dir.mkdirs()
        val tmp = File.createTempFile("pezzo", null, dir)
        try { tmp.writeBytes(b); if (!tmp.renameTo(f)) tmp.delete() } catch (e: IOException) { tmp.delete() } // spazio finito: si va avanti senza
    }

    /** Via le mappe vecchie e, se occupano troppo, le meno recenti. */
    suspend fun clean() = withContext(Dispatchers.IO) {
        var total = 0L
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { f ->
            total += f.length()
            if (total > 60_000_000 || System.currentTimeMillis() - f.lastModified() > 24 * 3600_000L) f.delete()
        }
        Unit
    }

    /** Il contenuto e la lunghezza di tutto il file. */
    private fun http(url: String, range: String?): Pair<ByteArray, Long> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 30_000
            setRequestProperty("User-Agent", "Cielo/${BuildConfig.VERSION_NAME} (app meteo Android)")
            setRequestProperty("Accept-Encoding", "identity")
            if (range != null) setRequestProperty("Range", range)
        }
        val code = conn.responseCode
        if (code !in 200..299 || (range != null && code != 206)) { conn.disconnect(); throw IOException("Mappa non disponibile ($code)") }
        val b = conn.inputStream.use { it.readBytes() } // senza disconnect: la connessione serve anche per il pezzo dopo
        return b to (conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: b.size.toLong())
    }

    companion object {
        const val SOUTH = 33.7; const val NORTH = 48.9; const val WEST = 3.0; const val EAST = 22.0
    }
}

/**
 * Trasforma le griglie dei modelli nella proiezione della mappa di base: un'immagine colorata, le frecce
 * del vento e le linee della pressione.
 */
object MapPaint {
    // La zona disegnata, in km sulla griglia del radar: un po' più larga di quella vista dai radar.
    const val X0 = -200; const val Y0 = -120; const val X1 = 1400; const val Y1 = 1680
    private const val STEP = 2.5f
    const val W = ((X1 - X0) / STEP).toInt()
    const val H = ((Y1 - Y0) / STEP).toInt()

    /** Latitudine e longitudine di ogni punto dell'immagine. Si calcola una volta sola: è la parte lenta. */
    private val coords: FloatArray by lazy {
        val e = 10
        val gw = W / e + 2; val gh = H / e + 2
        val la = FloatArray(gw * gh); val lo = FloatArray(gw * gh)
        for (j in 0 until gh) for (i in 0 until gw) {
            val (a, b) = RadarGrid.unproject((X0 + (i * e + 0.5f) * STEP).toDouble(), (Y0 + (j * e + 0.5f) * STEP).toDouble())
            la[j * gw + i] = a.toFloat(); lo[j * gw + i] = b.toFloat()
        }
        FloatArray(W * H * 2).also { out ->
            for (y in 0 until H) for (x in 0 until W) {
                val i = x / e; val j = y / e
                val fx = (x % e) / e.toFloat(); val fy = (y % e) / e.toFloat()
                val k = j * gw + i
                fun mix(g: FloatArray) = (g[k] * (1 - fx) + g[k + 1] * fx) * (1 - fy) + (g[k + gw] * (1 - fx) + g[k + gw + 1] * fx) * fy
                out[(y * W + x) * 2] = mix(la); out[(y * W + x) * 2 + 1] = mix(lo)
            }
        }
    }

    /** I colori, riga per riga, in [out] (W × H). */
    fun colors(h: MapHour, out: IntArray = IntArray(W * H)): IntArray {
        val f = h.painted
        val l = h.layer
        // Una tabella di colori già pronti: calcolarli per ogni punto sarebbe lento.
        val n = 1024
        val lo = l.min; val k = (n - 1) / (l.max - lo)
        val table = IntArray(n) { l.argb(lo + it / k) }
        val c = coords
        val a = f.lat0.toFloat(); val b = f.lon0.toFloat(); val sa = (1 / f.dLat).toFloat(); val sb = (1 / f.dLon).toFloat()
        for (i in out.indices) {
            val v = f.grid((c[i * 2] - a) * sa, (c[i * 2 + 1] - b) * sb)
            out[i] = if (v.isNaN()) 0 else table[((v - lo) * k).toInt().coerceIn(0, n - 1)]
        }
        return out
    }

    /** Movimento verso cui va il vento (o l'onda), su una griglia larga: x verso destra, y verso il basso. */
    class Flow(private val u: FloatArray, private val v: FloatArray) {
        /** Scrive in [out] x, y; false dove non c'è dato. */
        fun at(x: Float, y: Float, out: FloatArray): Boolean {
            val gx = (x - X0) / CELL; val gy = (y - Y0) / CELL
            if (!(gx >= 0 && gy >= 0 && gx < GW - 1 && gy < GH - 1)) return false
            val i = gx.toInt(); val j = gy.toInt(); val fx = gx - i; val fy = gy - j; val k = j * GW + i
            fun mix(g: FloatArray) = (g[k] * (1 - fx) + g[k + 1] * fx) * (1 - fy) + (g[k + GW] * (1 - fx) + g[k + GW + 1] * fx) * fy
            out[0] = mix(u); out[1] = mix(v)
            return !out[0].isNaN()
        }
    }

    private const val CELL = 10f
    private const val GW = ((X1 - X0) / CELL).toInt() + 1
    private const val GH = ((Y1 - Y0) / CELL).toInt() + 1

    private val coarse: Array<Pair<Double, Double>> by lazy { Array(GW * GH) { RadarGrid.unproject((X0 + it % GW * CELL).toDouble(), (Y0 + it / GW * CELL).toDouble()) } }

    fun flow(h: MapHour): Flow? {
        val d = h.direction ?: return null
        val u = FloatArray(GW * GH) { Float.NaN }; val v = FloatArray(GW * GH) { Float.NaN }
        for (k in u.indices) {
            val (la, lo) = coarse[k]
            val speed = h.value.at(la, lo)
            val from = d.near(la, lo)
            if (speed.isNaN()) continue
            if (from.isNaN()) continue
            // Lontano dal centro il nord della mappa è un po' inclinato.
            val a = Math.toRadians(from + 180.0 - (lo - 12.5) * sin(Math.toRadians(la)))
            u[k] = (speed * sin(a)).toFloat(); v[k] = (-speed * cos(a)).toFloat()
        }
        return Flow(u, v)
    }

    /** Una linea di uguale pressione: segmenti x1, y1, x2, y2 in km. */
    class Contour(val level: Int, val segments: FloatArray)

    fun contours(h: MapHour, step: Int = 4): List<Contour> {
        val raw = FloatArray(GW * GH) { val (la, lo) = coarse[it]; h.value.at(la, lo) }
        // Sui monti la pressione riportata al mare è tutta a gobbe: si ammorbidisce prima di tirare le linee.
        var g = raw
        repeat(3) {
            val o = FloatArray(g.size) { Float.NaN }
            for (y in 0 until GH) for (x in 0 until GW) {
                if (g[y * GW + x].isNaN()) continue
                var s = 0f; var n = 0
                for (b in maxOf(0, y - 2)..minOf(GH - 1, y + 2)) for (a in maxOf(0, x - 2)..minOf(GW - 1, x + 2)) { val q = g[b * GW + a]; if (!q.isNaN()) { s += q; n++ } }
                o[y * GW + x] = s / n
            }
            g = o
        }
        val ok = g.filter { !it.isNaN() }
        if (ok.isEmpty()) return emptyList()
        val first = Math.floorDiv(ok.min().toInt(), step) * step
        return (first..ok.max().toInt() + 1 step step).mapNotNull { level ->
            val seg = ArrayList<Float>()
            for (y in 0 until GH - 1) for (x in 0 until GW - 1) {
                val q = floatArrayOf(g[y * GW + x], g[y * GW + x + 1], g[(y + 1) * GW + x + 1], g[(y + 1) * GW + x])
                if (q.any { it.isNaN() }) continue
                val cut = ArrayList<Float>(8)
                for (s in 0 until 4) {
                    val a = q[s] - level; val b = q[(s + 1) % 4] - level
                    if ((a < 0) == (b < 0)) continue
                    val t = a / (a - b)
                    val (px, py) = when (s) { 0 -> x + t to y + 0f; 1 -> x + 1f to y + t; 2 -> x + 1 - t to y + 1f; else -> x + 0f to y + 1 - t }
                    cut += X0 + px * CELL; cut += Y0 + py * CELL
                }
                // Due tagli = un segmento; quattro (una sella) = due segmenti.
                for (s in 0 until cut.size / 4) for (e in 0 until 4) seg += cut[s * 4 + e]
            }
            if (seg.isEmpty()) null else Contour(level, seg.toFloatArray())
        }
    }
}

/** Le parole per i valori della mappa. */
object MapText {
    /** Breve, per il punto toccato. */
    fun short(l: MapLayer, v: Float, from: Float?, u: Units): String {
        if (v.isNaN()) return if (l.sea) "niente mare" else "nessun dato"
        val side = from?.takeIf { !it.isNaN() }?.let { " da " + RadarText.side(it.toDouble()) } ?: ""
        return when (l) {
            MapLayer.RAIN -> if (v < 0.1f) "asciutto" else "%.1f mm".format(v)
            MapLayer.WIND, MapLayer.GUST -> u.w(v.toDouble()) + side
            MapLayer.TEMP -> u.t(v.toDouble())
            MapLayer.WATER -> u.t1(v.toDouble())
            MapLayer.CLOUDS -> "${Math.round(v)}% coperto"
            MapLayer.STORM -> "${Math.round(v / 10) * 10} J/kg"
            MapLayer.PRESSURE -> "${Math.round(v)} hPa"
            MapLayer.SNOW -> if (v < 0.5f) "niente neve" else "${Math.round(v)} cm"
            MapLayer.WAVES -> Moments.metres(v.toDouble()) + side
        }
    }

    /** Una frase per la località aperta. */
    fun phrase(h: MapHour, p: Place, u: Units): String {
        val here = h.value.at(p.lat, p.lon)
        // Molte località di mare sono fuori dalla griglia per pochi km: si usa il punto più vicino, dicendolo.
        val sea = if (h.layer.sea && here.isNaN()) h.value.closest(p.lat, p.lon, 30.0) else null
        val (la, lo) = sea ?: (p.lat to p.lon)
        val v = if (sea != null) h.value.near(la, lo) else here
        val s = short(h.layer, v, (h.direction?.let { d -> d.near(la, lo).takeIf { !it.isNaN() } ?: d.closest(la, lo, 30.0)?.let { d.near(it.first, it.second) } }), u)
        if (v.isNaN()) return if (h.layer.sea) "${p.name} è lontana dal mare: tocca un punto della mappa per leggerlo lì." else "Per ${p.name} non ci sono dati su questa mappa."
        return (if (sea != null) "Mare vicino a ${p.name}: " else p.name + ": ") + when (h.layer) {
            MapLayer.RAIN -> when { v < 0.1f -> "niente pioggia in quest'ora"; v < 0.5f -> "qualche goccia, $s"; v < 2 -> "pioggia debole, $s"; v < 5 -> "pioggia moderata, $s"; v < 10 -> "pioggia forte, $s"; else -> "pioggia molto forte, $s" }
            MapLayer.WIND -> "vento $s"
            MapLayer.GUST -> "raffiche fino a $s"
            MapLayer.STORM -> "energia per i temporali " + when { v < 100 -> "quasi nulla"; v < 500 -> "bassa"; v < 1500 -> "media"; v < 2500 -> "alta"; else -> "molto alta" } + ", $s"
            MapLayer.WAVES -> "onde di $s"
            MapLayer.WATER -> "acqua a $s"
            MapLayer.CLOUDS -> when { v < 15 -> "sereno"; v < 50 -> "poco nuvoloso"; v < 85 -> "nuvoloso"; else -> "coperto" } + ", $s"
            else -> s
        } + "."
    }

    /** I numeri sotto alla scala dei colori. */
    fun scale(l: MapLayer, u: Units): List<String> = l.stops.map { (v, _) ->
        when (l) {
            MapLayer.WIND, MapLayer.GUST -> u.wNum(v.toDouble())
            MapLayer.TEMP, MapLayer.WATER -> "${Math.round(u.tc(v.toDouble()))}"
            else -> if (v < 10 && v % 1 != 0f) "%.1f".format(v).replace(Regex("[.,]0$"), "") else "${Math.round(v)}"
        }
    }

    fun unit(l: MapLayer, u: Units): String = when (l) {
        MapLayer.RAIN -> "mm/h"; MapLayer.WIND, MapLayer.GUST -> u.wind.label; MapLayer.TEMP, MapLayer.WATER -> u.temp.label
        MapLayer.CLOUDS -> "%"; MapLayer.STORM -> "J/kg"; MapLayer.PRESSURE -> "hPa"; MapLayer.SNOW -> "cm"; MapLayer.WAVES -> "m"
    }
}
