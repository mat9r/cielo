package it.cielo.meteo.background

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.widget.RemoteViews
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Scene
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WidgetConfig
import it.cielo.meteo.data.WidgetField

/** Icona e temperatura, una casella. */
class LockSmallWidget : WeatherWidget()

/** Icona, temperatura e la cosa più utile da sapere, due caselle. */
class LockWideWidget : WeatherWidget()

/**
 * I riquadri della schermata di blocco e dello schermo sempre acceso dei Samsung (One UI 7 e successive). Hanno solo due
 * misure, e il telefono li disegna in un colore solo su un fondo suo: quindi forme bianche su niente. Samsung non
 * documenta come dichiararli: gli attributi in res/xml/lock_* sono quelli che usano le sue app e altre app aperte.
 */
object LockWidgets {
    val KINDS = listOf(LockSmallWidget::class.java, LockWideWidget::class.java)

    /** Dove il telefono può avere questi riquadri. */
    val supported get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true) && Build.VERSION.SDK_INT >= 35

    fun ids(ctx: Context): Map<Int, Boolean> {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return emptyMap()
        return KINDS.flatMap { k -> mgr.getAppWidgetIds(ComponentName(ctx, k)).map { it to (k == LockWideWidget::class.java) } }.toMap()
    }

    fun updateAll(ctx: Context, forecast: (it.cielo.meteo.data.Place) -> Forecast?) {
        val ids = ids(ctx)
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(ctx)
        val prefs = Prefs(ctx)
        val f = prefs.home?.let(forecast)
        for ((id, wide) in ids) runCatching {
            val w = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it >= 100 } ?: 124
            mgr.updateAppWidget(id, build(ctx, id, wide, w.toFloat(), f, prefs.units, Scenes(simple = !prefs.proMode)))
        }
    }

    /** [id] = 0 per l'anteprima, che non reagisce ai tocchi. */
    internal fun build(ctx: Context, id: Int, wide: Boolean, w: Float, f: Forecast?, u: Units, scenes: Scenes): RemoteViews {
        val dm = ctx.resources.displayMetrics
        val scene = if (f == null) Scene(Sky.PARTLY, "") else scenes.now(f)
        val v = RemoteViews(ctx.packageName, if (wide) R.layout.widget_lock_wide else R.layout.widget_lock_small)
        val half = Color.argb(0x80, 255, 255, 255)
        val colors = WidgetIcons.Colors(Color.WHITE, Color.WHITE, Color.WHITE, half, Color.WHITE, Color.WHITE)
        val icon = WidgetIcons.draw(scene.sky, (f?.cur("is_day") ?: 1.0) > 0.5, ((if (wide) 34f else 28f) * dm.density).toInt(), colors, scene.wind).apply { density = dm.densityDpi }
        val temp = if (f == null) "–" else u.t(f.cur("temperature_2m"))
        v.setImageViewBitmap(R.id.w_icon, icon)
        v.setTextViewText(R.id.w_temp, temp)
        val line = line(f, u, scenes, w - 16f - 34f - 6f)
        if (wide) v.setTextViewText(R.id.w_line, line)
        else if (temp.length > 3) v.setTextViewTextSize(R.id.w_temp, TypedValue.COMPLEX_UNIT_DIP, 15f)
        v.setContentDescription(android.R.id.background, if (f == null) "Cielo" else listOf(f.place.name, scene.text, temp, line).joinToString(", "))
        if (id != 0) v.setOnClickPendingIntent(
            android.R.id.background,
            PendingIntent.getActivity(
                ctx, id,
                Intent(ctx, MainActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return v
    }

    /** I dati vecchi si dicono; poi la pioggia, se arriva nelle prossime 12 ore; altrimenti massima e minima. */
    internal fun line(f: Forecast?, u: Units, scenes: Scenes, room: Float): String {
        if (f == null) return "Apri Cielo"
        val lines = WeatherWidget.lines(f, WidgetConfig(fields = setOf(WidgetField.RAIN)), u, scenes)
        val old = lines.firstOrNull { it.field == WidgetField.UPDATED }
        val rain = WeatherWidget.rainLine(f).takeIf { it != WeatherWidget.DRY }?.let { full ->
            // "Piove alle 15", e dove non ci sta "Piove h 15".
            val word = full.substringBefore(' ').replace("Pioggia", "Piove"); val hour = full.substringAfterLast(' ').removeSuffix(":00")
            when {
                " dalle " in full -> listOf("$word alle $hour", "$word h $hour", "Alle $hour")
                " fino " in full -> listOf("$word fino alle $hour", "Fino alle $hour", "Fino h $hour")
                else -> listOf("$word a lungo", word)
            }
        }
        val i = f.daily.date.indexOf(f.currentTime.toLocalDate())
        val ways = old?.ways ?: rain ?: listOf("↑${u.t(f.daily.at("temperature_2m_max", i))} ↓${u.t(f.daily.at("temperature_2m_min", i))}")
        return ways.firstOrNull { WeatherWidget.width(it, 13f) <= room * 0.95f } ?: ways.last()
    }
}
