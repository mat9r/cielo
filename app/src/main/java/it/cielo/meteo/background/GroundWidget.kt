package it.cielo.meteo.background

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import it.cielo.meteo.R
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.Moments
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Sea
import it.cielo.meteo.data.Snow
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.WidgetConfig
import it.cielo.meteo.ui.GroundText
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Il widget "Mare e neve": la spiaggia e la montagna scelte nella sezione con lo stesso nome. */
object GroundRows {
    /** [ways]: ogni riga in più modi, dal più lungo al più corto. [days]: giorno e valore. */
    class Row(val snow: Boolean, val place: String, val big: String, val ways: List<List<String>>, val days: List<Pair<String, String>>)

    private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.ITALIAN)
    private fun name(d: LocalDate) = d.format(weekday).take(3).replaceFirstChar { it.uppercase() }

    fun sea(place: String, s: Sea?, now: LocalDateTime, u: Units): Row {
        val wave = s?.wave(now)
        val water = s?.water(now)?.let { "acqua ${u.t(it)}" }
        val days = s?.days(now).orEmpty().filter { it.date > now.toLocalDate() && it.wave != null }
        val state = when {
            s == null || (wave == null && water == null) -> listOf("Dati non disponibili", "Senza dati")
            wave == null -> listOf(water!!.replaceFirstChar { it.uppercase() })
            else -> Sea.words(wave).replaceFirstChar { it.uppercase() }.let { w -> listOfNotNull(water?.let { "$w · $it" }, w) }
        }
        return Row(
            false, place, wave?.let(Moments::metres) ?: "–",
            listOfNotNull(state, days.firstOrNull()?.let { d -> Moments.metres(d.wave!!).let { listOf("Domani onde fino a $it", "Domani $it") } }),
            days.map { name(it.date) to Moments.metres(it.wave!!) },
        )
    }

    fun snow(place: String, s: Snow?, now: LocalDateTime): Row {
        val depth = s?.depth(now)
        val days = s?.days(now).orEmpty().filter { it.date > now.toLocalDate() && it.fall != null }
        val at = s?.takeIf { it.chosen }?.let { " a ${it.altitude} m" }.orEmpty()
        val fresh = s?.fresh(now)?.roundToInt() ?: 0
        val next = days.firstOrNull { it.fall!!.second >= 1 }
        return Row(
            true, place,
            when { depth == null -> "–"; depth.second < 1 -> "0 cm"; else -> GroundText.depth(depth).removePrefix("circa ") },
            listOfNotNull(
                when {
                    depth == null -> listOf("Dati non disponibili", "Senza dati")
                    fresh >= 1 -> listOf("A terra, di cui $fresh cm freschi", "$fresh cm freschi")
                    else -> listOf("Neve a terra", "A terra")
                },
                when {
                    days.isEmpty() -> null
                    next == null -> listOf("Nessuna nevicata in arrivo", "Niente in arrivo")
                    else -> GroundText.fall(next.fall).let { v -> name(next.date).let { d -> listOf("$d nevica$at: $v", "$d nevica: $v", "$d $v") } }
                },
            ),
            days.map { d -> name(d.date) to d.fall!!.let { ((it.first + it.second) / 2).roundToInt() }.let { "$it cm" } },
        )
    }

    /** I posti scelti, con gli ultimi dati salvati. Se ce ne sono due, prima quello della stagione. */
    fun load(ctx: Context): List<Row> {
        val prefs = Prefs(ctx); val api = WeatherApi(ctx)
        val sea = prefs.seaPlace?.let { p -> runCatching { api.cachedSea(p) }.getOrNull().let { sea(p.name, it, it?.now?.invoke() ?: LocalDateTime.now(), prefs.units) } }
        val snow = prefs.snowPlace?.let { p -> runCatching { api.cachedSnow(p, prefs.limits[Activity.SNOW]?.alt) }.getOrNull().let { snow(p.name, it, it?.now?.invoke() ?: LocalDateTime.now()) } }
        return if (LocalDate.now().monthValue in 5..10) listOfNotNull(sea, snow) else listOfNotNull(snow, sea)
    }

    /** Scarica i dati dei posti scelti, se quelli salvati sono vecchi. */
    suspend fun refresh(ctx: Context) {
        val prefs = Prefs(ctx); val api = WeatherApi(ctx)
        prefs.seaPlace?.let { runCatching { api.sea(it) } }
        prefs.snowPlace?.let { runCatching { api.snow(it, prefs.limits[Activity.SNOW]?.alt) } }
    }

    /** Aggiunge le righe al corpo del widget; [w] e [h] sono le misure in dp. */
    internal fun fill(ctx: Context, root: RemoteViews, w: Float, h: Float, c: WidgetConfig, look: WeatherWidget.Look, rows: List<Row>) {
        val metrics = ctx.resources.displayMetrics
        fun px(dp: Float) = (dp * metrics.density).toInt()
        fun view(layout: Int) = RemoteViews(ctx.packageName, layout)
        fun RemoteViews.text(v: Int, s: String, size: Float, color: Int) {
            setTextViewText(v, s); setTextViewTextSize(v, TypedValue.COMPLEX_UNIT_DIP, size); setTextColor(v, color)
        }
        val k = c.scale / 100f * ctx.resources.configuration.fontScale.coerceIn(1f, 1.2f)
        val pad = (minOf(w, h) * 0.09f).coerceIn(6f, 18f)
        root.setViewPadding(R.id.w_body, px(pad), px(pad), px(pad), px(pad))
        val iw = w - 2 * pad; val ih = h - 2 * pad
        val line = WidgetPlan.MIN_TEXT * k; val lh = line * WidgetPlan.LH
        if (rows.isEmpty()) {
            val room = (ih / lh).toInt()
            for (t in listOf("Mare e neve", "Tocca per scegliere", "la spiaggia o la montagna").take(maxOf(1, minOf(room, if (iw < 170) 2 else 3)))) {
                val v = view(if (t == "Mare e neve") R.layout.widget_line_strong else R.layout.widget_line)
                v.text(R.id.w_line, t, line, if (t == "Mare e neve") look.text else look.dim); root.addView(R.id.w_body, v)
            }
            return
        }
        val gap = 10f
        // Uno sopra l'altro se c'è altezza, uno accanto all'altro se c'è larghezza, altrimenti solo il primo.
        val stacked = rows.size > 1 && ih >= 2 * lh * 2 + gap
        val beside = rows.size > 1 && !stacked && iw >= 260f
        val shown = if (stacked || beside) rows else rows.take(1)
        val bw = if (beside) (iw - gap) / 2 else iw
        val stripH = (line + minOf(line * 1.15f, 20f * k)) * WidgetPlan.LH + gap
        // I prossimi giorni solo se sotto resta posto comodo per le righe principali.
        val strips = !beside && iw >= 170f && ih >= shown.size * (lh * 2.2f + stripH) + (shown.size - 1) * gap
        val bh = (if (stacked) (ih - gap) / 2 else ih) - if (strips) stripH else 0f

        var bar: RemoteViews? = null
        shown.forEachIndexed { i, r ->
            val side = bw >= 190f
            val head = view(if (side) R.layout.widget_side else R.layout.widget_stack)
            val fit = if (side) (bh / lh).toInt().coerceIn(1, 3) else ((bh - 26f) / lh).toInt().coerceIn(0, 3)
            // Dove è molto stretto l'unità di misura ruberebbe posto al numero.
            val value = if (bw < 90f) r.big.removeSuffix(" cm") else r.big
            fun size(space: Float) = minOf(space / WidgetPlan.LH, 40f, ((if (side) bw * 0.5f else bw) - 9f) / (WeatherWidget.width(value, 100f) / 100f * 1.04f + 1f)).coerceAtLeast(12f)
            val room = if (side) bw - size(bh).let { it + WeatherWidget.width(value, it) } - 24f else bw
            // Con i prossimi giorni scritti sotto, la riga sul domani sarebbe un doppione. Quello che non ci sta intero si salta.
            val lines = listOf(r.place) + (if (strips) r.ways.take(1) else r.ways).mapNotNull { ways -> ways.firstOrNull { WeatherWidget.width(it, line) <= room } }
            val n = minOf(fit, lines.size)
            val big = size(if (side) bh else bh - n * lh)
            head.setImageViewBitmap(R.id.w_icon, (if (r.snow) WidgetIcons.flake(px(big), look.icons) else WidgetIcons.waves(px(big), look.icons)).apply { density = metrics.densityDpi })
            head.setContentDescription(R.id.w_icon, if (r.snow) "Neve" else "Mare")
            head.text(R.id.w_temp, value, big, look.text)
            lines.take(n).forEachIndexed { j, t ->
                val v = view(if (j == 0) R.layout.widget_line_strong else R.layout.widget_line)
                v.text(R.id.w_line, t, line, if (j == 0) look.text else look.dim)
                head.addView(if (j == 0 && !side) R.id.w_top else R.id.w_lines, v)
            }
            if (beside) {
                val b = bar ?: view(R.layout.widget_strip).also { it.removeAllViews(R.id.w_strip); bar = it }
                b.addView(R.id.w_strip, view(R.layout.widget_half).apply { addView(R.id.w_half, head) })
            } else {
                val box = view(R.layout.widget_box)
                box.setViewPadding(R.id.w_box, 0, if (i > 0) px(gap) else 0, 0, 0)
                box.addView(R.id.w_box, head)
                if (strips) {
                    val strip = view(R.layout.widget_strip); strip.setViewPadding(R.id.w_strip, 0, px(gap), 0, 0)
                    val cells = (iw / (54f * k)).toInt().coerceIn(3, 6)
                    r.days.take(cells).forEach { (d, value) ->
                        strip.addView(R.id.w_strip, view(R.layout.widget_cell).apply {
                            text(R.id.c_label, d, line, look.dim); setViewVisibility(R.id.c_icon, View.GONE)
                            text(R.id.c_value, value, minOf(line * 1.15f, 20f * k, iw / cells / (6 * 0.52f)).coerceAtLeast(12f), look.text)
                        })
                    }
                    box.addView(R.id.w_box, strip)
                }
                root.addView(R.id.w_body, box)
            }
        }
        bar?.let { root.addView(R.id.w_body, it) }
    }
}
