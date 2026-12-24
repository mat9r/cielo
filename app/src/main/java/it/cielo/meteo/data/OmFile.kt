package it.cielo.meteo.data

import java.io.IOException

/**
 * Lettura dei file ".om", il formato con cui Open-Meteo pubblica le mappe dei modelli.
 *
 * Un file contiene una griglia per ogni grandezza, divisa in riquadri compressi. In fondo ci sono gli indici:
 * si scarica prima la coda, si cerca la grandezza che serve e poi si prende solo il suo pezzo di file.
 *
 * Ogni riquadro è una lista di interi a 16 bit: differenze con la riga sopra, poi differenze col valore prima
 * (a zig-zag), poi blocchi di 128 numeri con pochi bit ciascuno e i valori fuori misura scritti a parte.
 */
object OmFile {
    const val TRAILER = 24

    /** Una grandezza dentro al file: dove sta il suo indice e come sono divisi i riquadri. */
    class Variable(
        val name: String, val lutOffset: Long, val lutSize: Int, val scale: Float, val add: Float,
        val rows: Int, val cols: Int, val chunkRows: Int, val chunkCols: Int,
    ) {
        val across get() = (cols + chunkCols - 1) / chunkCols
        val down get() = (rows + chunkRows - 1) / chunkRows
        val chunks get() = across * down
    }

    /** Posizione e lunghezza della descrizione principale, dagli ultimi [TRAILER] byte del file. */
    fun root(tail: ByteArray): Pair<Long, Int> {
        val r = Reader(tail, tail.size - TRAILER)
        if (tail.size < TRAILER || r.u8() != 'O'.code || r.u8() != 'M'.code || r.u8() != 3) throw IOException("Mappa non riconosciuta")
        r.at += 5
        return r.i64() to r.i64().toInt()
    }

    /** Le grandezze presenti. [tail] sono gli ultimi byte del file, che è lungo [fileSize]. */
    fun variables(tail: ByteArray, fileSize: Long): List<Variable> {
        val base = fileSize - tail.size
        val (at, size) = root(tail)
        val r = Reader(tail, inside(at - base, size, tail.size))
        r.at += 4
        val n = r.i32()
        if (n !in 1..4096 || 8 + n * 16L > size) throw IOException("Mappa non riconosciuta")
        val sizes = LongArray(n) { r.i64() }
        val offsets = LongArray(n) { r.i64() }
        val out = ArrayList<Variable>(n)
        for (k in 0 until n) {
            // Le voci fuori dalla coda sono testi e date, che qui non servono.
            if (offsets[k] < base || sizes[k] < 72) continue
            val v = Reader(tail, inside(offsets[k] - base, sizes[k].toInt(), tail.size))
            val type = v.u8(); val packing = v.u8(); val name = v.u16(); val children = v.i32()
            if (type != FLOATS || packing != 0) continue
            val lutSize = v.i64(); val lut = v.i64()
            if (v.i64() != 2L) continue
            val scale = v.f32(); val add = v.f32()
            v.at += children * 16
            val dims = IntArray(4) { v.i64().toInt() }
            if (dims.any { it <= 0 } || v.at + name > tail.size) throw IOException("Mappa non riconosciuta")
            out += Variable(String(tail, v.at, name, Charsets.UTF_8), lut, lutSize.toInt(), scale, add, dims[0], dims[1], dims[2], dims[3])
        }
        return out
    }

    /** Inizio di ogni riquadro nel file; l'ultimo numero è la fine dell'ultimo riquadro. */
    fun index(v: Variable, lut: ByteArray, from: Int = 0): LongArray {
        val n = v.chunks + 1
        val groups = (n + 63) / 64
        val step = v.lutSize / groups
        val out = LongArray(n)
        for (g in 0 until groups) {
            val first = g * 64
            val count = minOf(64, n - first)
            val r = Reader(lut, from + g * step)
            var last = r.first()
            out[first] = last
            if (count > 1) {
                val d = LongArray(count - 1)
                r.block(d, count - 1, 64)
                for (k in 1 until count) { last += d[k - 1]; out[first + k] = last }
            }
        }
        for (k in 1 until n) if (out[k] < out[k - 1]) throw IOException("Indice della mappa rovinato")
        return out
    }

    /**
     * Apre i riquadri delle righe [r0, r1) e colonne [c0, c1). [data] è il pezzo di file che comincia a [dataStart].
     * I valori restano interi: il numero vero è `intero / scale - add`; [NONE] vuol dire "nessun dato".
     */
    fun read(v: Variable, index: LongArray, data: ByteArray, dataStart: Long, r0: Int, r1: Int, c0: Int, c1: Int): ShortArray {
        val out = ShortArray((r1 - r0) * (c1 - c0)) { NONE }
        val values = LongArray(v.chunkRows * v.chunkCols)
        for (cy in r0 / v.chunkRows..(r1 - 1) / v.chunkRows) for (cx in c0 / v.chunkCols..(c1 - 1) / v.chunkCols) {
            val k = cy * v.across + cx
            val h = minOf(v.chunkRows, v.rows - cy * v.chunkRows)
            val w = minOf(v.chunkCols, v.cols - cx * v.chunkCols)
            if (index[k + 1] == index[k]) continue
            val at = inside(index[k] - dataStart, (index[k + 1] - index[k]).toInt(), data.size)
            chunk(Reader(data, at), values, h * w)
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (y > 0) values[i] = (values[i] + values[i - w]) and 0xFFFF
                val row = cy * v.chunkRows + y
                val col = cx * v.chunkCols + x
                if (row in r0 until r1 && col in c0 until c1) out[(row - r0) * (c1 - c0) + col - c0] = values[i].toShort()
            }
        }
        return out
    }

    const val NONE: Short = Short.MAX_VALUE
    private const val FLOATS = 20

    private fun chunk(r: Reader, out: LongArray, n: Int) {
        var last = r.first() and 0xFFFF
        out[0] = last
        var done = 1
        val d = LongArray(128)
        while (done < n) {
            val m = minOf(128, n - done)
            r.block(d, m, 16)
            for (k in 0 until m) {
                val z = d[k]
                last = (last + ((z ushr 1) xor -(z and 1))) and 0xFFFF
                out[done + k] = last
            }
            done += m
        }
    }

    private fun inside(at: Long, size: Int, limit: Int): Int {
        if (at < 0 || size < 0 || at + size > limit) throw IOException("Mappa incompleta")
        return at.toInt()
    }

    private class Reader(val b: ByteArray, var at: Int) {
        fun u8(): Int = if (at in b.indices) b[at++].toInt() and 255 else throw IOException("Mappa incompleta")
        private fun little(n: Int): Long { var v = 0L; for (k in 0 until n) v = v or (u8().toLong() shl (8 * k)); return v }
        private fun big(n: Int, start: Long): Long { var v = start; repeat(n) { v = (v shl 8) or u8().toLong() }; return v }
        fun u16() = little(2).toInt()
        fun i32() = little(4).toInt()
        fun i64() = little(8)
        fun f32() = Float.fromBits(i32())

        /** Il primo numero di una lista: gli 1 iniziali del primo byte dicono quanti altri byte seguono. */
        fun first(): Long {
            val h = u8()
            val more = Integer.numberOfLeadingZeros(h.inv() and 255) - 24
            val bits = if (more >= 7) 0L else (h and (0x7F shr more)).toLong()
            return when (more) {
                0 -> h.toLong()
                1, 3, 7 -> big(more, bits)
                2, 4 -> little(more) or (bits shl (8 * more))
                5 -> (((bits shl 8) or u8().toLong()) shl 32) or little(4)
                6 -> (((bits shl 16) or little(2)) shl 32) or little(4)
                else -> little(8)
            }
        }

        /** Un blocco di al massimo 128 numeri di [size] bit. */
        fun block(out: LongArray, n: Int, size: Int) {
            val head = u8()
            var width = head and 63
            when (head shr 6) {
                3 -> { // tutti uguali
                    if (size == 64 && width == 63) width = 64
                    val v = little((width + 7) / 8)
                    java.util.Arrays.fill(out, 0, n, if (width == 64) v else v and ((1L shl width) - 1))
                }
                0 -> {
                    if (size == 64 && width == 63) width = 64
                    unpack(out, n, width, size)
                }
                2 -> { // una mappa di bit dice quali numeri hanno una parte alta in più
                    val extra = u8()
                    val map = at
                    at += (n + 7) / 8
                    if (at > b.size) throw IOException("Mappa incompleta")
                    var count = 0
                    for (k in 0 until n) count += (b[map + k / 8].toInt() shr (k % 8)) and 1
                    val high = LongArray(count)
                    line(high, count, extra)
                    unpack(out, n, width, size)
                    var e = 0
                    for (k in 0 until n) if ((b[map + k / 8].toInt() shr (k % 8)) and 1 == 1) out[k] = out[k] or (high[e++] shl width)
                }
                else -> { // le parti alte sono poche: prima i valori, poi le posizioni
                    val count = u8()
                    unpack(out, n, width, size)
                    val high = LongArray(count)
                    if (at < b.size && b[at].toInt() and 255 == 255) { at++; for (k in 0 until count) high[k] = little(size / 8) }
                    else for (k in 0 until count) high[k] = small()
                    for (k in 0 until count) {
                        val p = u8()
                        if (p >= n) throw IOException("Mappa rovinata")
                        out[p] = out[p] or (high[k] shl width)
                    }
                }
            }
        }

        private fun small(): Long {
            val h = u8()
            return when {
                h < 177 -> h.toLong()
                h < 241 -> 177L + ((h - 177) shl 8) + u8()
                h < 249 -> 16561L + ((h - 241) shl 16) + little(2)
                else -> little(h - 246)
            }
        }

        private fun unpack(out: LongArray, n: Int, width: Int, size: Int) = if (size == 16 && n == 128) lanes(out, width) else line(out, n, width)

        /** Numeri di [width] bit uno di seguito all'altro. */
        private fun line(out: LongArray, n: Int, width: Int) {
            val end = at + (n * width + 7) / 8
            if (width > 64 || end > b.size) throw IOException("Mappa incompleta")
            var bit = 0
            for (k in 0 until n) {
                var v = 0L
                var got = 0
                while (got < width) {
                    val off = bit and 7
                    val take = minOf(8 - off, width - got)
                    v = v or ((((b[at + (bit shr 3)].toInt() and 255) shr off) and ((1 shl take) - 1)).toLong() shl got)
                    got += take
                    bit += take
                }
                out[k] = v
            }
            at = end
        }

        /** 128 numeri su otto file parallele, ognuna fatta di parole da 16 bit. */
        private fun lanes(out: LongArray, width: Int) {
            val end = at + 16 * width
            if (width > 16 || end > b.size) throw IOException("Mappa incompleta")
            val mask = (1 shl width) - 1
            for (lane in 0 until 8) {
                var buffer = 0
                var have = 0
                var p = at + lane * 2
                for (k in 0 until 16) {
                    if (have < width) {
                        buffer = buffer or (((b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8)) shl have)
                        have += 16
                        p += 16
                    }
                    out[k * 8 + lane] = (buffer and mask).toLong()
                    buffer = buffer ushr width
                    have -= width
                }
            }
            at = end
        }
    }
}
