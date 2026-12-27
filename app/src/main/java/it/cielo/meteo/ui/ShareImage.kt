package it.cielo.meteo.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.core.content.FileProvider
import it.cielo.meteo.background.WidgetIcons
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.dayName
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

/** La giornata in un'immagine quadrata, da mandare a chi non ha l'app. */
object ShareImage {
    private const val S = 1080
    private const val PAD = 72f
    private val icons = WidgetIcons.Colors(0xFFFFCB45.toInt(), 0xFFDDE4F5.toInt(), 0xFFFFFFFF.toInt(), 0xFFA9B8CC.toInt(), 0xFF7CC0FF.toInt(), 0xFFFFCB45.toInt())

    fun draw(f: Forecast, u: Units, scenes: Scenes = Scenes(simple = false)): Bitmap {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val today = f.currentTime.toLocalDate()
        val i = f.daily.date.indexOf(today).coerceAtLeast(0)
        val scene = scenes.day(f, i)
        val sky = scene.sky
        val (top, low) = when (sky) {
            Sky.CLEAR, Sky.PARTLY -> 0xFF2F7BD9.toInt() to 0xFF1B4C97.toInt()
            Sky.SNOW -> 0xFF5D7FA3.toInt() to 0xFF3C5775.toInt()
            Sky.STORM -> 0xFF4A4F6B.toInt() to 0xFF262A3C.toInt()
            else -> 0xFF50637C.toInt() to 0xFF2E3B4D.toInt()
        }
        cv.drawRect(0f, 0f, S.toFloat(), S.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, S.toFloat(), top, low, Shader.TileMode.CLAMP) })

        fun paint(size: Float, alpha: Int = 255, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFF or (alpha shl 24); textSize = size; textAlign = align
            typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        /** Scrive su una riga: se non ci sta rimpicciolisce fino a tre quarti, poi taglia. */
        fun text(s: String, x: Float, y: Float, p: TextPaint, max: Float = S - 2 * PAD) {
            val full = p.textSize
            while (p.measureText(s) > max && p.textSize > full * 0.75f) p.textSize -= 1f
            cv.drawText(TextUtils.ellipsize(s, p, max, TextUtils.TruncateAt.END).toString(), x, y, p)
        }

        text(f.place.name, PAD, 128f, paint(64f, bold = true))
        text(f.currentTime.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)).replaceFirstChar { it.uppercase() }, PAD, 184f, paint(38f, 0xD0))

        cv.drawBitmap(WidgetIcons.draw(sky, true, 270, icons, scene.wind), PAD - 14, 214f, null)
        val x = 400f
        val max = u.t(f.daily.at("temperature_2m_max", i))
        val big = paint(168f)
        cv.drawText(max, x, 376f, big)
        cv.drawText(u.t(f.daily.at("temperature_2m_min", i)), x + big.measureText(max) + 28, 376f, paint(84f, 0xB0))
        text(scene.text, x, 444f, paint(44f, bold = true), S - PAD - x)

        val rain = f.daily.at("precipitation_probability_max", i)
        val gust = f.daily.at("wind_gusts_10m_max", i)
        text(listOfNotNull(rain?.let { "Pioggia %.0f%%".format(it) }, gust?.let { "raffiche ${u.w(it)}" }).joinToString("  ·  "), PAD, 546f, paint(40f, 0xE6))

        // Le ore che restano oggi; di sera proseguono nella notte.
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
        cv.drawRoundRect(RectF(PAD - 24, 588f, S - PAD + 24, 800f), 40f, 40f, card)
        val h = f.hourly
        val cell = (S - 2 * PAD) / 6
        for (k in 0 until 6) {
            val at = f.nowIndex + k * 3
            if (at >= h.time.size) break
            val cx = PAD + cell * (k + 0.5f)
            cv.drawText(if (k == 0) "Ora" else "${h.time[at].hour}", cx, 638f, paint(32f, 0xD0, align = Paint.Align.CENTER))
            cv.drawBitmap(scenes.hour(f, at).let { WidgetIcons.draw(it.sky, (h.at("is_day", at) ?: 1.0) > 0.5, 82, icons, it.wind) }, cx - 41, 650f, null)
            cv.drawText(u.t(h.at("temperature_2m", at)), cx, 780f, paint(40f, bold = true, align = Paint.Align.CENTER))
        }

        val next = (i + 1..i + 3).filter { it < f.daily.date.size }
        val w = (S - 2 * PAD) / 3
        next.forEachIndexed { k, d ->
            val x0 = PAD + w * k
            cv.drawBitmap(scenes.day(f, d).let { WidgetIcons.draw(it.sky, true, 88, icons, it.wind) }, x0, 850f, null)
            text(dayName(f.daily.date[d], today), x0 + 104, 886f, paint(32f, 0xD0), w - 110)
            text("${u.t(f.daily.at("temperature_2m_max", d))} / ${u.t(f.daily.at("temperature_2m_min", d))}", x0 + 104, 930f, paint(36f, bold = true), w - 110)
        }
        text("Cielo · Dati Open-Meteo.com e MET Norway (CC BY 4.0)", PAD, 1026f, paint(26f, 0xB0))
        return bmp
    }

    fun words(f: Forecast, u: Units, scenes: Scenes = Scenes(simple = false)): String {
        val i = f.daily.date.indexOf(f.currentTime.toLocalDate()).coerceAtLeast(0)
        return "${f.place.name}, oggi: ${scenes.day(f, i).text.lowercase()}, " +
            "massima ${u.t(f.daily.at("temperature_2m_max", i))}, minima ${u.t(f.daily.at("temperature_2m_min", i))}."
    }

    fun send(ctx: Context, f: Forecast, u: Units, scenes: Scenes) {
        try {
            val file = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "cielo.png")
            file.outputStream().use { draw(f, u, scenes).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, words(f, u, scenes))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = android.content.ClipData.newRawUri(null, uri) // senza, l'anteprima di Android non può leggere l'immagine
            ctx.startActivity(Intent.createChooser(i, "Condividi il meteo"))
        } catch (e: java.io.IOException) {
            Toast.makeText(ctx, "Non riesco a preparare l'immagine: forse la memoria è piena.", Toast.LENGTH_LONG).show()
        }
    }
}
