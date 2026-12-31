package it.cielo.meteo.background

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Scene
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.WidgetConfig
import it.cielo.meteo.data.WidgetContent
import it.cielo.meteo.data.WidgetField
import it.cielo.meteo.data.WidgetIconStyle
import it.cielo.meteo.data.WidgetStore
import it.cielo.meteo.data.WidgetText
import it.cielo.meteo.data.WidgetTheme
import it.cielo.meteo.data.isWet
import it.cielo.meteo.data.movedTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Le altre voci nell'elenco dei widget: stesso widget, diverso punto di partenza. */
class NowWidget : WeatherWidget()
class ClockWidget : WeatherWidget()
class GroundWidget : WeatherWidget()

/** Widget per la schermata Home. Contenuto e aspetto si scelgono per ognuno; le misure si calcolano sullo spazio vero. */
open class WeatherWidget : AppWidgetProvider() {

    override fun onEnabled(ctx: Context) {
        Background.sync(ctx)
        Background.refreshNow(ctx)
    }

    override fun onDisabled(ctx: Context) = Background.sync(ctx)

    override fun onDeleted(ctx: Context, ids: IntArray) = WidgetStore(ctx).remove(ids)

    override fun onRestored(ctx: Context, old: IntArray, new: IntArray) = WidgetStore(ctx).renumber(old, new)

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = redraw(ctx)

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) = redraw(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == REFRESH) Background.refreshNow(ctx) else super.onReceive(ctx, intent)
    }

    private fun redraw(ctx: Context) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { updateAll(ctx) } finally { pending?.finish() }
        }
    }

    /** Colori già scelti per sfondo, testo e icone. */
    internal class Look(val bg: Int, val alpha: Int, val text: Int, val dim: Int, val rain: Int, val icons: WidgetIcons.Colors)

    companion object {
        const val REFRESH = "it.cielo.meteo.AGGIORNA_WIDGET"
        internal const val DRY = "12 ore senza pioggia"
        private val hm = DateTimeFormatter.ofPattern("HH:mm")
        private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.ITALIAN)
        /** Oltre questa età il widget dice di quando sono i dati, anche se non è stato chiesto. */
        private const val OLD = 3 * 3_600_000L

        /** Le voci dell'elenco dei widget della Home (per la schermata di blocco vedi [LockWidgets]) e il contenuto con cui nascono. */
        val KINDS: Map<Class<out WeatherWidget>, WidgetContent> = linkedMapOf(
            WeatherWidget::class.java to WidgetContent.HOURS,
            NowWidget::class.java to WidgetContent.NOW,
            ClockWidget::class.java to WidgetContent.CLOCK,
            GroundWidget::class.java to WidgetContent.GROUND,
        )

        fun ids(ctx: Context): List<Int> {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return emptyList()
            return KINDS.keys.flatMap { mgr.getAppWidgetIds(ComponentName(ctx, it)).toList() }
        }

        fun exists(ctx: Context) = ids(ctx).isNotEmpty() || LockWidgets.ids(ctx).isNotEmpty()

        fun config(ctx: Context, id: Int): WidgetConfig {
            val name = AppWidgetManager.getInstance(ctx)?.getAppWidgetInfo(id)?.provider?.className
            val content = KINDS.entries.firstOrNull { it.key.name == name }?.value ?: WidgetContent.HOURS
            return WidgetStore(ctx).get(id, WidgetConfig(content = content))
        }

        /** La località di un widget: la sua, altrimenti quella degli avvisi. */
        fun placeOf(prefs: Prefs, c: WidgetConfig): Place? =
            (if (c.place?.isGps == true) prefs.lastGps else c.place) ?: prefs.home

        /** Tutte le località che servono ai widget, senza doppioni. */
        fun places(ctx: Context): List<Place> {
            val prefs = Prefs(ctx)
            return ids(ctx).map { config(ctx, it) }.filter { it.content != WidgetContent.GROUND }.mapNotNull { placeOf(prefs, it) }
                .let { l -> if (LockWidgets.ids(ctx).isEmpty()) l else l + listOfNotNull(prefs.home) }.distinctBy { it.key }
        }

        fun hasGround(ctx: Context) = ids(ctx).any { config(ctx, it).content == WidgetContent.GROUND }

        /** Chiede al launcher di aggiungere il widget; false se il launcher non lo permette. */
        fun requestPin(ctx: Context, kind: Class<out WeatherWidget> = WeatherWidget::class.java): Boolean {
            val m = AppWidgetManager.getInstance(ctx) ?: return false
            return m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(ComponentName(ctx, kind), null, null)
        }

        /** Le misure (dp) in cui il launcher può mostrare il widget: in verticale e in orizzontale. */
        fun sizes(ctx: Context, id: Int): List<SizeF> {
            val o = AppWidgetManager.getInstance(ctx).getAppWidgetOptions(id)
            if (Build.VERSION.SDK_INT >= 31) {
                @Suppress("DEPRECATION")
                val exact = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty()
                    .filter { it.width > 0 && it.height > 0 }.distinct()
                if (exact.isNotEmpty()) return exact.take(4)
            }
            fun v(k: String) = o.getInt(k).toFloat()
            val portrait = SizeF(v(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), v(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
            val landscape = SizeF(v(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), v(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
            return listOf(portrait, landscape).takeIf { l -> l.all { it.width > 0 && it.height > 0 } }
                ?: listOf(if (config(ctx, id).content == WidgetContent.NOW) SizeF(150f, 130f) else SizeF(300f, 130f))
        }

        /** Ridisegna tutti i widget con [fresh] o con le ultime previsioni salvate. Da chiamare fuori dal thread principale. */
        fun updateAll(ctx: Context, fresh: Forecast? = null) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val prefs = Prefs(ctx)
            val api = WeatherApi(ctx)
            val forecasts = HashMap<String, Forecast?>()
            fun forecast(p: Place) = forecasts.getOrPut(p.key) { fresh?.takeIf { it.place.key == p.key } ?: api.latestCached(p, prefs.source) }?.let { it.movedTo(it.localNow()) }
            for (id in ids(ctx)) runCatching {
                val c = config(ctx, id)
                val f = placeOf(prefs, c)?.let(::forecast)
                val s = sizes(ctx, id)
                fun one(z: SizeF) = build(ctx, id, z.width, z.height, c, f, prefs.units, scenes = Scenes(simple = !prefs.proMode))
                mgr.updateAppWidget(
                    id,
                    if (s.size == 1) one(s[0])
                    else if (Build.VERSION.SDK_INT >= 31) RemoteViews(s.associateWith(::one))
                    else RemoteViews(one(s[1]), one(s[0])),
                )
            }
            LockWidgets.updateAll(ctx, ::forecast)
        }

        private fun argb(alpha: Int, color: Int) = (color and 0xFFFFFF) or (alpha shl 24)

        private fun look(ctx: Context, c: WidgetConfig, sky: Sky, day: Boolean): Look {
            val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            fun rgb(v: Long) = v.toInt()
            val phone = c.theme == WidgetTheme.PHONE && Build.VERSION.SDK_INT >= 31
            var light = c.theme == WidgetTheme.LIGHT || (phone && !night)
            val bg = when {
                phone -> ctx.getColor(if (night) android.R.color.system_accent2_800 else android.R.color.system_accent1_100)
                c.theme == WidgetTheme.LIGHT -> rgb(0xFFF6F8FB)
                c.theme == WidgetTheme.SKY -> when (sky) {
                    Sky.CLEAR, Sky.PARTLY -> rgb(if (day) 0xFF2B6CC4 else 0xFF17223F)
                    else -> rgb(if (day) 0xFF4A5A70 else 0xFF242D3B)
                }
                else -> rgb(0xFF16181D)
            }
            if (c.text != WidgetText.AUTO) light = c.text == WidgetText.BLACK
            val text = if (light) rgb(0xFF14181F) else rgb(0xFFFFFFFF)
            val dim = argb(if (light) 0xB8 else 0xD0, text)
            val icons = when {
                c.icons == WidgetIconStyle.MONO -> argb(0x80, text).let { half -> WidgetIcons.Colors(text, text, text, half, text, text) }
                light -> WidgetIcons.Colors(rgb(0xFFF2A300), rgb(0xFF6B7FA8), rgb(0xFF8796AB), rgb(0xFFB9C4D2), rgb(0xFF1F75D8), rgb(0xFFF2A300))
                else -> WidgetIcons.Colors(rgb(0xFFFFCB45), rgb(0xFFDDE4F5), rgb(0xFFFFFFFF), rgb(0xFFA9B8CC), rgb(0xFF7CC0FF), rgb(0xFFFFCB45))
            }
            return Look(bg, c.opacity * 255 / 100, text, dim, if (light) rgb(0xFF1762B8) else rgb(0xFFA9D6FF), icons)
        }

        /** Disegna un widget di [w]×[h] dp. [id] = 0 per l'anteprima, che non reagisce ai tocchi. */
        internal fun build(ctx: Context, id: Int, w: Float, h: Float, c: WidgetConfig, f: Forecast?, u: Units, ground: List<GroundRows.Row>? = null, scenes: Scenes = Scenes(simple = false)): RemoteViews {
            val density = ctx.resources.displayMetrics.density
            fun px(dp: Float) = (dp * density).toInt()
            fun RemoteViews.text(v: Int, s: CharSequence, size: Float, color: Int) {
                setTextViewText(v, s)
                setTextViewTextSize(v, TypedValue.COMPLEX_UNIT_DIP, size)
                setTextColor(v, color)
            }
            fun view(layout: Int) = RemoteViews(ctx.packageName, layout)

            val scene = if (f == null) Scene(Sky.PARTLY, "") else scenes.now(f)
            val sky = scene.sky
            val day = (f?.cur("is_day") ?: 1.0) > 0.5
            val look = look(ctx, c, sky, day)
            fun icon(s: Scene, d: Boolean, size: Float) = WidgetIcons.draw(s.sky, d, px(size), look.icons, s.wind).apply { setDensity(ctx.resources.displayMetrics.densityDpi) }

            val root = view(R.layout.widget)
            // Il launcher riusa la vista di prima: senza svuotarla, ogni aggiornamento si aggiungerebbe al precedente.
            root.removeAllViews(R.id.w_body)
            root.setInt(R.id.w_bg, "setColorFilter", look.bg)
            root.setInt(R.id.w_bg, "setImageAlpha", look.alpha)
            if (id != 0) {
                val open = Intent(ctx, MainActivity::class.java)
                    .apply { if (c.content == WidgetContent.GROUND) putExtra(Notifications.EXTRA_GROUND, true) else putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                root.setOnClickPendingIntent(
                    android.R.id.background,
                    PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }

            if (c.content == WidgetContent.GROUND) {
                GroundRows.fill(ctx, root, w, h, c, look, ground ?: GroundRows.load(ctx))
                return root
            }

            val temp = if (f == null) "–" else u.t(f.cur("temperature_2m"))
            val lines = lines(f, c, u, scenes)
            // Anche la grandezza dei caratteri scelta sul telefono conta, ma con un tetto: lo spazio è quello che è.
            val k = c.scale / 100f * ctx.resources.configuration.fontScale.coerceIn(1f, 1.2f)
            val plan = WidgetPlan.of(w, h, if (f == null && c.content != WidgetContent.CLOCK) WidgetContent.NOW else c.content, lines.size, temp.length, k)
            root.setViewPadding(R.id.w_body, px(plan.pad), px(plan.pad), px(plan.pad), px(plan.pad))

            // ---- adesso
            val clock = plan.clock > 0
            val tiny = !clock && !plan.side && w - 2 * plan.pad < 70f && h >= w
            val head = view(
                when {
                    clock -> if (plan.side) R.layout.widget_clock_side else R.layout.widget_clock_stack
                    plan.side -> R.layout.widget_side
                    tiny -> R.layout.widget_tiny
                    else -> R.layout.widget_stack
                }
            )
            head.setImageViewBitmap(R.id.w_icon, icon(scene, day, plan.icon))
            head.setContentDescription(R.id.w_icon, if (f == null) "Cielo" else scene.text)
            head.text(R.id.w_temp, temp, plan.temp, look.text)
            if (clock) {
                head.setTextViewTextSize(R.id.w_clock, TypedValue.COMPLEX_UNIT_DIP, plan.clock)
                head.setTextColor(R.id.w_clock, look.text)
                if (plan.date > 0) {
                    head.setTextViewTextSize(R.id.w_date, TypedValue.COMPLEX_UNIT_DIP, plan.date)
                    head.setTextColor(R.id.w_date, look.dim)
                } else head.setViewVisibility(R.id.w_date, View.GONE)
            }
            if (!tiny) {
                val iw = w - 2 * plan.pad
                val room = when {
                    clock && plan.side -> iw * 0.46f
                    plan.side -> iw - plan.icon - width(temp, plan.temp) - 24f
                    else -> iw
                }
                lines.take(plan.lines).forEachIndexed { i, l ->
                    val v = view(if (l.field == WidgetField.PLACE) R.layout.widget_line_strong else R.layout.widget_line)
                    // Tra più modi di dirlo si prende il primo che ci sta intero.
                    v.text(R.id.w_line, l.ways.firstOrNull { width(it, plan.line) <= room } ?: l.ways.last(), plan.line, if (l.field == WidgetField.PLACE) look.text else look.dim)
                    if (l.field == WidgetField.UPDATED && id != 0) v.setOnClickPendingIntent(
                        R.id.w_line,
                        PendingIntent.getBroadcast(ctx, 2, Intent(ctx, WeatherWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE),
                    )
                    head.addView(if (i == 0 && l.field == WidgetField.PLACE && !plan.side && !clock) R.id.w_top else R.id.w_lines, v)
                }
            }
            root.addView(R.id.w_body, head)
            if (f == null) return root

            // ---- prossime ore e giorni
            fun strip(s: WidgetPlan.Strip, cells: List<RemoteViews>) {
                val v = view(R.layout.widget_strip)
                v.setViewPadding(R.id.w_strip, 0, px(s.top), 0, 0)
                cells.forEach { v.addView(R.id.w_strip, it) }
                root.addView(R.id.w_body, v)
            }
            fun cell(s: WidgetPlan.Strip, label: String, sk: Scene, d: Boolean, desc: String, value: String, second: String?) = view(R.layout.widget_cell).apply {
                text(R.id.c_label, label, s.label, look.dim)
                setImageViewBitmap(R.id.c_icon, icon(sk, d, s.icon))
                setContentDescription(R.id.c_icon, desc)
                text(R.id.c_value, value, s.value, look.text)
                if (second != null && s.second > 0) {
                    text(R.id.c_second, second, s.second, look.dim)
                    setViewVisibility(R.id.c_second, View.VISIBLE)
                }
            }
            plan.hours?.let { s ->
                val hh = f.hourly
                val at = (1..s.count).map { f.nowIndex + it * c.step }.filter { it < hh.time.size }
                strip(s, at.map { i ->
                    val sc = scenes.hour(f, i)
                    cell(s, "${hh.time[i].hour}", sc, (hh.at("is_day", i) ?: 1.0) > 0.5, "ore ${hh.time[i].hour}, ${sc.text}", u.t(hh.at("temperature_2m", i)), null)
                })
            }
            plan.days?.let { s ->
                val d = f.daily
                val today = f.currentTime.toLocalDate()
                // Se massima e minima di oggi sono già scritte sopra, l'elenco parte da domani.
                val first = d.date.indexOf(today) + if (WidgetField.RANGE in c.fields) 1 else 0
                strip(s, (first until minOf(first + s.count, d.date.size)).map { i ->
                    val sc = scenes.day(f, i)
                    // "Domani" accorciato sembrerebbe "domenica": per tutti il giorno della settimana.
                    val label = if (d.date[i] == today) "Oggi" else d.date[i].format(weekday).take(3).replaceFirstChar { it.uppercase() }
                    cell(s, label, sc, true, sc.text, u.t(d.at("temperature_2m_max", i)), u.t(d.at("temperature_2m_min", i)))
                })
            }
            return root
        }

        internal fun width(s: String, size: Float) = Paint().apply { textSize = size }.measureText(s)

        /** Una riga del widget: più modi di scriverla, dal più completo al più corto. */
        internal class Line(val field: WidgetField, val ways: List<String>)

        internal fun lines(f: Forecast?, c: WidgetConfig, u: Units, scenes: Scenes = Scenes(simple = false)): List<Line> {
            if (f == null) return listOf(Line(WidgetField.PLACE, listOf("Tocca per aprire", "Apri")))
            val today = f.daily.date.indexOf(f.currentTime.toLocalDate())
            val at = Instant.ofEpochMilli(f.fetchedAtMillis).atZone(ZoneId.systemDefault()).format(hm)
            val old = System.currentTimeMillis() - f.fetchedAtMillis > OLD
            return WidgetField.values().filter { it in c.fields || (old && it == WidgetField.UPDATED) }
                // Con dati vecchi l'avviso conta più del resto e passa davanti.
                .sortedBy { if (it == WidgetField.PLACE) 0 else if (old && it == WidgetField.UPDATED) 1 else 2 }
                .map { field ->
                    Line(
                        field,
                        when (field) {
                            WidgetField.PLACE -> listOf(f.place.name)
                            WidgetField.RANGE -> {
                                val hi = u.t(f.daily.at("temperature_2m_max", today)); val lo = u.t(f.daily.at("temperature_2m_min", today))
                                listOf("Max $hi  Min $lo", "$hi / $lo")
                            }
                            WidgetField.RAIN -> rainLine(f).let {
                                val short = it.replace("12 ore senza pioggia", "Niente pioggia").replace("per molte ore", "a lungo").removeSuffix(":00")
                                listOf(it, short, short.replace("Pioggia fino", "Piove fino").replace("Pioggia dalle", "Piove alle"), short.substringAfter(' ').replaceFirstChar { c -> c.uppercase() }.takeIf { s -> s.startsWith("Fino") } ?: short)
                            }
                            WidgetField.SKY -> scenes.now(f).let { s -> listOf(s.text, if (s.wind) "Ventoso" else s.sky.label.replaceFirstChar { it.uppercase() }) }
                            WidgetField.FEELS -> u.t(f.cur("apparent_temperature")).let { listOf("Percepita $it", "Perc. $it") }
                            WidgetField.WIND -> u.w(f.cur("wind_speed_10m") ?: f.hourly.at("wind_speed_10m", f.nowIndex)).let { listOf("Vento $it", it) }
                            WidgetField.UPDATED -> if (old) listOf("Dati delle $at", "Ore $at") else listOf("↻ Aggiornato $at", "↻ $at")
                        },
                    )
                }
        }

        /** Una riga sulla pioggia nelle prossime 12 ore. */
        fun rainLine(f: Forecast): String {
            val h = f.hourly
            val i0 = f.nowIndex
            fun wet(i: Int) = h.isWet(i)
            val next = i0..minOf(i0 + 12, h.time.size - 1)
            val first = next.firstOrNull { wet(it) } ?: return DRY
            val word = if (WeatherCodes.sky(h.at("weather_code", first)?.toInt()) == Sky.SNOW) "Neve" else "Pioggia"
            if (first != i0) return "$word dalle ${h.time[first].format(hm)}"
            val end = next.firstOrNull { !wet(it) } ?: return "$word per molte ore"
            return "$word fino alle ${h.time[end].format(hm)}"
        }
    }
}
