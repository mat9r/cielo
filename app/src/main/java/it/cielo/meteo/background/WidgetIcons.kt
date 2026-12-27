package it.cielo.meteo.background

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import it.cielo.meteo.data.Sky
import kotlin.math.cos
import kotlin.math.sin

/** Icone piatte del widget: forme piene, separate da un filo vuoto, leggibili su qualsiasi sfondo e anche in un solo colore. */
object WidgetIcons {
    data class Colors(val sun: Int, val moon: Int, val cloud: Int, val back: Int, val drop: Int, val bolt: Int)

    fun draw(sky: Sky, day: Boolean, px: Int, c: Colors, wind: Boolean = false): Bitmap {
        val s = px.coerceAtLeast(1).toFloat()
        val bmp = Bitmap.createBitmap(s.toInt(), s.toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp).apply { scale(s / 100f, s / 100f) }
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun line(color: Int, w: Float) = fill(color).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

        fun sun(x: Float, y: Float, r: Float, rays: Boolean) {
            cv.drawCircle(x, y, r, fill(c.sun))
            if (rays) for (k in 0 until 8) {
                val a = Math.PI * k / 4
                val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
                cv.drawLine(x + dx * r * 1.5f, y + dy * r * 1.5f, x + dx * r * 1.9f, y + dy * r * 1.9f, line(c.sun, r * 0.27f))
            }
        }
        fun moon(x: Float, y: Float, r: Float, side: Float = 1f) {
            val full = Path().apply { addCircle(x, y, r, Path.Direction.CW) }
            full.op(Path().apply { addCircle(x + side * r * 0.52f, y - r * 0.38f, r * 0.86f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
            cv.drawPath(full, fill(c.moon))
        }
        /** Nuvola larga [w] con la base in [y]; [cut] lascia un filo vuoto attorno, per staccarla da ciò che ha dietro. */
        fun cloud(x: Float, y: Float, w: Float, color: Int, cut: Boolean = false) {
            val p = cloudPath(x, y, w)
            if (cut) cv.drawPath(p, line(0, 9f).apply { style = Paint.Style.FILL_AND_STROKE; xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
            cv.drawPath(p, fill(color))
        }

        /** Un soffio di vento: una linea che finisce in un ricciolo. */
        fun gust(x: Float, y: Float, w: Float, r: Float, up: Boolean) {
            val cy = if (up) y - r else y + r
            cv.drawPath(Path().apply { moveTo(x, y); lineTo(x + w, y); arcTo(RectF(x + w - r, cy - r, x + w + r, cy + r), if (up) 90f else -90f, if (up) -230f else 230f, false) }, line(c.cloud, 7f))
        }
        if (wind) {
            when (sky) {
                Sky.CLEAR -> if (day) sun(39f, 30f, 16f, true) else moon(43f, 32f, 23f)
                Sky.PARTLY -> {
                    if (day) sun(62f, 24f, 17f, false) else moon(64f, 24f, 18f, side = -1f)
                    cloud(46f, 54f, 58f, c.cloud, cut = true)
                }
                else -> {
                    cloud(62f, 40f, 46f, c.back)
                    cloud(46f, 54f, 58f, c.cloud, cut = true)
                }
            }
            gust(12f, 74f, 60f, 9f, up = true)
            gust(24f, 87f, 42f, 5f, up = false)
            return bmp
        }

        when (sky) {
            Sky.MIST -> {
                if (day) sun(50f, 37f, 18f, true) else moon(50f, 34f, 25f)
                cv.drawLine(16f, 78f, 84f, 78f, line(c.cloud, 7f))
                cv.drawLine(30f, 92f, 70f, 92f, line(c.cloud, 7f))
            }
            Sky.CLEAR -> if (day) sun(50f, 50f, 22f, true) else moon(48f, 52f, 34f)
            Sky.PARTLY -> {
                if (day) sun(64f, 36f, 23f, false) else moon(66f, 36f, 25f, side = -1f) // la gobba a destra, così la nuvola non ne lascia spuntare la punta
                cloud(46f, 82f, 78f, c.cloud, cut = true)
            }
            Sky.CLOUDY -> {
                cloud(62f, 60f, 60f, c.back)
                cloud(45f, 82f, 78f, c.cloud, cut = true)
            }
            Sky.FOG -> {
                cloud(50f, 58f, 76f, c.cloud)
                cv.drawLine(20f, 71f, 80f, 71f, line(c.back, 7f))
                cv.drawLine(32f, 86f, 68f, 86f, line(c.back, 7f))
            }
            Sky.DRIZZLE, Sky.RAIN -> {
                cloud(50f, 62f, 80f, c.cloud)
                val xs = if (sky == Sky.RAIN) listOf(32f, 52f, 72f) else listOf(42f, 64f)
                for (x in xs) cv.drawLine(x, 74f, x - 6f, 90f, line(c.drop, 7.5f))
            }
            Sky.SNOW -> {
                cloud(50f, 62f, 80f, c.cloud)
                for ((x, y) in listOf(30f to 77f, 50f to 88f, 70f to 77f)) cv.drawCircle(x, y, 5.5f, fill(c.drop))
            }
            Sky.STORM -> {
                cloud(50f, 62f, 80f, c.cloud)
                val bolt = Path().apply { moveTo(56f, 52f); lineTo(38f, 76f); lineTo(49f, 76f); lineTo(44f, 96f); lineTo(65f, 69f); lineTo(53f, 69f); close() }
                cv.drawPath(bolt, line(0, 7f).apply { style = Paint.Style.FILL_AND_STROKE; xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
                cv.drawPath(bolt, fill(c.bolt))
            }
        }
        return bmp
    }

    private fun canvas(px: Int, paint: (Canvas) -> Unit): Bitmap {
        val s = px.coerceAtLeast(1)
        return Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888).also { paint(Canvas(it).apply { scale(s / 100f, s / 100f) }) }
    }

    private fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Tre onde, per il mare. */
    fun waves(px: Int, c: Colors): Bitmap = canvas(px) { cv ->
        listOf(28f, 52f, 76f).forEach { y ->
            cv.drawPath(Path().apply { moveTo(10f, y + 5); cubicTo(24f, y - 13, 36f, y - 13, 50f, y); cubicTo(64f, y + 13, 76f, y + 13, 90f, y - 5) }, stroke(c.drop, 10f))
        }
    }

    /** Un fiocco, per la neve a terra. */
    fun flake(px: Int, c: Colors): Bitmap = canvas(px) { cv ->
        val p = stroke(c.drop, 8f)
        repeat(6) {
            cv.drawLine(50f, 50f, 50f, 10f, p); cv.drawLine(50f, 27f, 37f, 15f, p); cv.drawLine(50f, 27f, 63f, 15f, p)
            cv.rotate(60f, 50f, 50f)
        }
    }

    private fun cloudPath(x: Float, y: Float, w: Float) = Path().apply {
        val h = w * 0.36f
        addRoundRect(RectF(x - w / 2, y - h, x + w / 2, y), h / 2, h / 2, Path.Direction.CW)
        op(Path().apply { addCircle(x + w * 0.09f, y - h * 0.98f, w * 0.265f, Path.Direction.CW) }, Path.Op.UNION)
        op(Path().apply { addCircle(x - w * 0.2f, y - h * 0.86f, w * 0.17f, Path.Direction.CW) }, Path.Op.UNION)
    }
}
