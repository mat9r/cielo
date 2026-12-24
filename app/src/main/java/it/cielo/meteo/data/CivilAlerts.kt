package it.cielo.meteo.data

import android.content.Context
import it.cielo.meteo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.CRC32
import java.util.zip.Inflater
import kotlin.math.cos
import kotlin.math.hypot

/** Livelli di allerta della Protezione Civile. */
enum class CivilLevel(val word: String, val dot: String) {
    NONE("nessuna", ""), YELLOW("gialla", "🟡"), ORANGE("arancione", "🟠"), RED("rossa", "🔴");

    companion object {
        /** Dalla dicitura del bollettino; null se non si riconosce: meglio dire "non so" che "nessuna allerta". */
        fun of(text: String): CivilLevel? = text.uppercase().let { t ->
            when {
                "ALLERTA ROSSA" in t -> RED
                "ALLERTA ARANCIONE" in t -> ORANGE
                "ALLERTA GIALLA" in t -> YELLOW
                "NESSUNA ALLERTA" in t -> NONE
                else -> null
            }
        }
    }
}

/** L'allerta di un giorno in una zona. [risks]: cosa si teme, dal più grave. */
data class CivilDay(val date: LocalDate, val level: CivilLevel, val risks: List<String>)

/** Quello che dice il bollettino per una località. I giorni non coperti sono null. */
data class CivilInfo(val zone: String, val issued: LocalDate, val today: CivilDay?, val tomorrow: CivilDay?) {
    val worst: CivilLevel get() = listOfNotNull(today, tomorrow).maxOfOrNull { it.level } ?: CivilLevel.NONE
}

/** Bollettino nazionale: per ogni zona i livelli del giorno di emissione e del giorno dopo. */
class Bulletin(val issued: LocalDate, private val first: Map<String, Map<String, String>>, private val second: Map<String, Map<String, String>>) {

    fun day(zone: String, date: LocalDate): CivilDay? {
        val row = when (date) { issued -> first; issued.plusDays(1) -> second; else -> return null }[zone] ?: return null
        val levels = RISKS.map { (field, name) -> name to (CivilLevel.of(row[field] ?: "") ?: return null) }
        val whole = CivilLevel.of(row["Criticita"] ?: "") ?: return null
        return CivilDay(
            date, maxOf(whole, levels.maxOf { it.second }),
            levels.filter { it.second > CivilLevel.NONE }.sortedByDescending { it.second }.map { it.first },
        )
    }

    fun info(zone: CivilZones.Zone, today: LocalDate): CivilInfo? {
        val a = day(zone.code, today)
        val b = day(zone.code, today.plusDays(1))
        return if (a == null && b == null) null else CivilInfo(zone.name, issued, a, b)
    }

    companion object {
        private val RISKS = listOf("Temporali" to "temporali", "Idrogeo" to "frane e allagamenti", "Idraulico" to "piene dei fiumi")

        fun parse(issued: LocalDate, todayDbf: ByteArray, tomorrowDbf: ByteArray) = Bulletin(issued, rows(todayDbf), rows(tomorrowDbf))
        private fun rows(b: ByteArray) = Dbf.rows(b).associateBy { it["Zona_all"] ?: "" }
    }
}

/** Le zone di allerta (assets/zone.txt), semplificate a circa 200 metri. */
class CivilZones(private val zones: List<Zone>) {
    class Zone(val code: String, val name: String, internal val rings: List<IntArray>) {
        private val x0 = rings.minOf { r -> r.indices.step(2).minOf { r[it] } }
        private val x1 = rings.maxOf { r -> r.indices.step(2).maxOf { r[it] } }
        private val y0 = rings.minOf { r -> r.indices.step(2).minOf { r[it + 1] } }
        private val y1 = rings.maxOf { r -> r.indices.step(2).maxOf { r[it + 1] } }

        internal fun near(x: Double, y: Double, pad: Double) = x >= x0 - pad && x <= x1 + pad && y >= y0 - pad && y <= y1 + pad

        internal fun contains(x: Double, y: Double): Boolean {
            var inside = false
            for (r in rings) {
                var j = r.size - 2
                for (i in r.indices step 2) {
                    if ((r[i + 1] > y) != (r[j + 1] > y) && x < (r[j] - r[i]) * (y - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) inside = !inside
                    j = i
                }
            }
            return inside
        }

        /** Distanza dal bordo in millesimi di grado di latitudine (circa 111 m). */
        internal fun distance(x: Double, y: Double): Double {
            val k = cos(Math.toRadians(y / 1000))
            var best = Double.MAX_VALUE
            for (r in rings) for (i in 0 until r.size - 2 step 2) {
                val ax = (r[i] - x) * k; val ay = r[i + 1] - y
                val dx = (r[i + 2] - r[i]) * k; val dy = (r[i + 3] - r[i + 1]).toDouble()
                val l = dx * dx + dy * dy
                val t = if (l == 0.0) 0.0 else (-(ax * dx + ay * dy) / l).coerceIn(0.0, 1.0)
                best = minOf(best, hypot(ax + t * dx, ay + t * dy))
            }
            return best
        }
    }

    /** La zona di un punto; sulla costa e sui confini si accetta quella più vicina, entro circa 1,5 km. Fuori dall'Italia null. */
    fun find(lat: Double, lon: Double): Zone? {
        val x = lon * 1000; val y = lat * 1000
        zones.firstOrNull { it.near(x, y, 0.0) && it.contains(x, y) }?.let { return it }
        return zones.filter { it.near(x, y, 25.0) }.map { it to it.distance(x, y) }.minByOrNull { it.second }?.takeIf { it.second <= 13.5 }?.first
    }

    companion object {
        fun parse(text: String): CivilZones {
            val out = ArrayList<Zone>()
            var head: List<String>? = null
            val rings = ArrayList<IntArray>()
            fun close() { head?.let { if (rings.isNotEmpty()) out += Zone(it[0], it[1], rings.toList()) }; rings.clear() }
            text.lineSequence().filter { it.isNotEmpty() }.forEach { line ->
                if (line.startsWith("Z ")) { close(); head = line.substring(2).split('|', limit = 2) } else {
                    val v = line.split(' ')
                    var x = 0; var y = 0
                    rings += IntArray(v.size).also { p -> for (k in v.indices step 2) { x += v[k].toInt(); y += v[k + 1].toInt(); p[k] = x; p[k + 1] = y } }
                }
            }
            close()
            return CivilZones(out)
        }

        @Volatile private var loaded: CivilZones? = null
        fun get(ctx: Context): CivilZones = loaded ?: parse(ctx.assets.open("zone.txt").bufferedReader().use { it.readText() }).also { loaded = it }
    }
}

/** Lettore minimo di tabelle DBF: solo testo. */
object Dbf {
    fun rows(b: ByteArray): List<Map<String, String>> {
        val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val n = h.getInt(4)
        val head = h.getShort(8).toInt() and 0xFFFF
        val size = h.getShort(10).toInt() and 0xFFFF
        if (n !in 1..5000 || head + n.toLong() * size > b.size + 1L) throw IOException("Bollettino incompleto")
        val fields = ArrayList<Pair<String, Int>>()
        var o = 32
        while (o + 32 <= head && b[o] != 13.toByte()) {
            fields += String(b, o, 11, Charsets.ISO_8859_1).substringBefore('\u0000') to (b[o + 16].toInt() and 0xFF)
            o += 32
        }
        return (0 until n).map { i ->
            var p = head + i * size + 1
            fields.associate { (name, len) -> (name to text(b, p, len)).also { p += len } }
        }
    }

    /** I bollettini usano a volte UTF-8 e a volte Latin-1. */
    private fun text(b: ByteArray, at: Int, len: Int): String = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b, at, len)).toString()
    }.getOrElse { String(b, at, len, Charsets.ISO_8859_1) }.trim()
}

/** Voci di un archivio ZIP lette dalla sua parte finale: permette di scaricare solo i file che servono. */
object ZipTail {
    class Entry(val name: String, val method: Int, val crc: Long, val packed: Int, val size: Int, val offset: Long)

    fun entries(tail: ByteArray): List<Entry> {
        val h = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        var i = (0..tail.size - 46).firstOrNull { h.getInt(it) == 0x02014b50 } ?: return emptyList()
        val out = ArrayList<Entry>()
        while (i + 46 <= tail.size && h.getInt(i) == 0x02014b50) {
            fun short(k: Int) = h.getShort(i + k).toInt() and 0xFFFF
            fun int(k: Int) = h.getInt(i + k).toLong() and 0xFFFFFFFFL
            val len = short(28)
            if (i + 46 + len > tail.size) break
            out += Entry(String(tail, i + 46, len, Charsets.UTF_8), short(10), int(16), int(20).toInt(), int(24).toInt(), int(42))
            i += 46 + len + short(30) + short(32)
        }
        return out
    }

    /** [local] comincia dall'intestazione della voce. */
    fun extract(e: Entry, local: ByteArray): ByteArray {
        val h = ByteBuffer.wrap(local).order(ByteOrder.LITTLE_ENDIAN)
        if (local.size < 30 || h.getInt(0) != 0x04034b50) throw IOException("Bollettino cambiato durante lo scaricamento")
        val at = 30 + (h.getShort(26).toInt() and 0xFFFF) + (h.getShort(28).toInt() and 0xFFFF)
        if (at + e.packed > local.size || e.size !in 1..5_000_000) throw IOException("Bollettino incompleto")
        val out = if (e.method == 0) local.copyOfRange(at, at + e.packed) else ByteArray(e.size).also { o ->
            Inflater(true).run { setInput(local, at, e.packed); var n = 0; while (n < o.size) { val k = inflate(o, n, o.size - n); if (k <= 0) break; n += k }; end() }
        }
        if (CRC32().apply { update(out) }.value != e.crc) throw IOException("Bollettino rovinato")
        return out
    }
}

/**
 * Bollettino di criticità nazionale del Dipartimento della Protezione Civile (dati CC BY 4.0), pubblicato ogni giorno
 * verso le 15 su GitHub. L'archivio pesa quasi 5 MB, ma le due tabelle che servono stanno in circa 10 KB.
 */
class CivilApi(private val ctx: Context) {
    private val dir = File(ctx.cacheDir, "allerte").apply { mkdirs() }
    private val meta = File(dir, "meta.txt")

    /** L'ultimo bollettino; si ricontrolla al massimo ogni [maxAgeMin] minuti. */
    suspend fun bulletin(maxAgeMin: Int = 15): Bulletin = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val saved = runCatching { read() }.getOrNull()
            val age = System.currentTimeMillis() - meta.lastModified()
            if (saved != null && age in 0 until maxAgeMin * 60_000L) return@synchronized saved
            try {
                download(if (saved != null) meta.readLines()[1] else null) ?: saved!!
            } catch (e: IOException) {
                // Senza rete vale ancora quello salvato: ogni bollettino dice per quali giorni è valido.
                saved ?: throw e
            } catch (e: RuntimeException) {
                saved ?: throw IOException("Bollettino illeggibile", e)
            }
        }
    }

    suspend fun info(p: Place, maxAgeMin: Int = 15): CivilInfo? {
        val zone = zone(p) ?: return null
        return bulletin(maxAgeMin).info(zone, LocalDate.now(ROME))
    }

    suspend fun zone(p: Place): CivilZones.Zone? = withContext(Dispatchers.IO) { CivilZones.get(ctx).find(p.lat, p.lon) }

    private fun read(): Bulletin? {
        if (!meta.exists()) return null
        return Bulletin.parse(LocalDate.parse(meta.readLines()[0]), File(dir, "oggi.dbf").readBytes(), File(dir, "domani.dbf").readBytes())
    }

    /** null = non è cambiato niente. */
    private fun download(etag: String?): Bulletin? {
        val (tail, tag) = range("bytes=-8192", etag) ?: run { meta.setLastModified(System.currentTimeMillis()); return null }
        val all = ZipTail.entries(tail)
        fun entry(end: String) = all.firstOrNull { it.name.endsWith(end) } ?: throw IOException("Bollettino senza tabelle")
        val today = entry("_today.dbf"); val tomorrow = entry("_tomorrow.dbf")
        val date = LocalDate.parse(Regex("(\\d{8})_\\d{4}_today").find(today.name)?.groupValues?.get(1) ?: throw IOException("Bollettino senza data"), DateTimeFormatter.BASIC_ISO_DATE)
        fun load(e: ZipTail.Entry): ByteArray {
            val (part, t) = range("bytes=${e.offset}-${e.offset + e.packed + 600}", null)!!
            if (t != tag) throw IOException("Bollettino cambiato durante lo scaricamento")
            return ZipTail.extract(e, part)
        }
        val a = load(today); val b = load(tomorrow)
        val out = Bulletin.parse(date, a, b)
        meta.delete()
        File(dir, "oggi.dbf").writeBytes(a); File(dir, "domani.dbf").writeBytes(b)
        meta.writeText("$date\n$tag\n")
        return out
    }

    private fun range(range: String, etag: String?): Pair<ByteArray, String>? {
        val conn = (URL(FILE).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "Cielo/${BuildConfig.VERSION_NAME} (app meteo Android)")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Range", range)
            if (!etag.isNullOrBlank()) setRequestProperty("If-None-Match", etag)
        }
        try {
            val code = conn.responseCode
            if (code == 304) return null
            if (code != 206) throw IOException("Bollettino non disponibile ($code)") // 200 = tutto l'archivio: troppo pesante
            return conn.inputStream.use { it.readBytes() } to (conn.getHeaderField("ETag") ?: "")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val LOCK = Any()
        val ROME: java.time.ZoneId = java.time.ZoneId.of("Europe/Rome")
        const val PAGE = "https://mappe.protezionecivile.gov.it/it/mappe-rischi/bollettino-di-criticita/"
        private const val FILE = "https://raw.githubusercontent.com/pcm-dpc/DPC-Bollettini-Criticita-Idrogeologica-Idraulica/master/files/all/latest_all.zip"
    }
}

/** Testi delle allerte. */
object CivilText {
    fun title(i: CivilInfo): String {
        val a = i.today; val b = i.tomorrow
        val la = a?.level ?: CivilLevel.NONE; val lb = b?.level ?: CivilLevel.NONE
        return when {
            la > CivilLevel.NONE && la == lb -> "Allerta ${la.word} oggi e domani"
            la > CivilLevel.NONE && lb > CivilLevel.NONE -> "Allerta ${la.word} oggi, ${lb.word} domani"
            la > CivilLevel.NONE -> "Allerta ${la.word} oggi"
            lb > CivilLevel.NONE -> "Allerta ${lb.word} domani"
            a != null && b != null -> "Nessuna allerta oggi e domani"
            a != null -> "Nessuna allerta oggi"
            else -> "Nessuna allerta domani"
        }
    }

    fun risks(i: CivilInfo): String {
        val a = i.today?.risks.orEmpty(); val b = i.tomorrow?.risks.orEmpty()
        return when {
            a == b || b.isEmpty() -> list(a)
            a.isEmpty() -> list(b)
            else -> "Oggi: ${a.joinToString(", ")}. Domani: ${b.joinToString(", ")}."
        }
    }

    private fun list(l: List<String>) = if (l.isEmpty()) "" else "Rischio: ${l.joinToString(", ")}."

    /** Notifica per i giorni con un'allerta nuova o più grave di quella già detta. [sent]: livello già notificato per giorno. */
    fun fresh(i: CivilInfo, sent: Map<LocalDate, Int>, from: CivilLevel): List<CivilDay> =
        listOfNotNull(i.today, i.tomorrow).filter { it.level >= from && it.level > CivilLevel.NONE && it.level.ordinal > (sent[it.date] ?: 0) }
}
