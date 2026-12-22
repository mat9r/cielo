package it.cielo.meteo.background

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Sky
import it.cielo.meteo.data.Units
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.WeatherCodes
import it.cielo.meteo.data.movedTo
import it.cielo.meteo.ui.weatherBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Widget per la schermata Home: si adatta allo spazio (piccolo, largo, largo con le prossime ore). */
class WeatherWidget : AppWidgetProvider() {

    override fun onEnabled(ctx: Context) {
        Background.sync(ctx)
        Background.refreshNow(ctx)
    }

    override fun onDisabled(ctx: Context) = Background.sync(ctx)

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = redraw(ctx)

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) = redraw(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == REFRESH) Background.refreshNow(ctx) else super.onReceive(ctx, intent)
    }

    private fun redraw(ctx: Context) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { updateAll(ctx) } finally { pending.finish() }
        }
    }

    companion object {
        const val REFRESH = "it.cielo.meteo.AGGIORNA_WIDGET"
        private val hm = DateTimeFormatter.ofPattern("HH:mm")
        private const val HOURS = 6

        private fun name(ctx: Context) = ComponentName(ctx, WeatherWidget::class.java)

        fun exists(ctx: Context) = AppWidgetManager.getInstance(ctx)?.getAppWidgetIds(name(ctx))?.isNotEmpty() == true

        /** Chiede al launcher di aggiungere il widget; false se il launcher non lo permette. */
        fun requestPin(ctx: Context): Boolean {
            val m = AppWidgetManager.getInstance(ctx) ?: return false
            return m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(name(ctx), null, null)
        }

        /** Ridisegna tutti i widget con [fresh] o con l'ultima previsione salvata. Da chiamare fuori dal thread principale. */
        fun updateAll(ctx: Context, fresh: Forecast? = null) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(name(ctx))
            if (ids.isEmpty()) return
            val prefs = Prefs(ctx)
            val f = (fresh ?: prefs.home?.let { WeatherApi(ctx).latestCached(it, prefs.source) })?.let { it.movedTo(it.localNow()) }
            for (id in ids) runCatching {
                val views = if (Build.VERSION.SDK_INT >= 31) RemoteViews(
                    mapOf(
                        SizeF(110f, 40f) to build(ctx, R.layout.widget_small, f, prefs.units),
                        SizeF(230f, 40f) to build(ctx, R.layout.widget_wide, f, prefs.units),
                        SizeF(230f, 140f) to build(ctx, R.layout.widget_large, f, prefs.units),
                    )
                ) else {
                    val o = mgr.getAppWidgetOptions(id)
                    val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    build(ctx, if (w < 230) R.layout.widget_small else if (h < 140) R.layout.widget_wide else R.layout.widget_large, f, prefs.units)
                }
                mgr.updateAppWidget(id, views)
            }
        }

        private fun background(sky: Sky, day: Boolean) = when (sky) {
            Sky.CLEAR, Sky.PARTLY -> if (day) R.drawable.widget_bg_day else R.drawable.widget_bg_night
            else -> if (day) R.drawable.widget_bg_grey else R.drawable.widget_bg_dark
        }

        internal fun build(ctx: Context, layout: Int, f: Forecast?, u: Units): RemoteViews {
            val v = RemoteViews(ctx.packageName, layout)
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(android.R.id.background, open)
            val px = (56 * ctx.resources.displayMetrics.density).toInt()
            if (f == null) {
                v.setImageViewBitmap(R.id.w_icon, weatherBitmap(Sky.PARTLY, true, px))
                v.setTextViewText(R.id.w_place, "Cielo")
                v.setTextViewText(R.id.w_temp, "")
                v.setTextViewText(R.id.w_range, "Tocca per aprire")
                return v
            }
            val code = f.cur("weather_code")?.toInt()
            val day = (f.cur("is_day") ?: 1.0) > 0.5
            val today = f.daily.date.indexOf(f.currentTime.toLocalDate())
            val desc = WeatherCodes.describe(code)
            v.setInt(android.R.id.background, "setBackgroundResource", background(WeatherCodes.sky(code), day))
            v.setImageViewBitmap(R.id.w_icon, weatherBitmap(WeatherCodes.sky(code), day, px))
            v.setContentDescription(R.id.w_icon, desc)
            v.setTextViewText(R.id.w_place, f.place.name)
            v.setTextViewText(R.id.w_temp, u.t(f.cur("temperature_2m")))
            val range = "↑${u.t(f.daily.at("temperature_2m_max", today))} ↓${u.t(f.daily.at("temperature_2m_min", today))}"
            v.setTextViewText(R.id.w_range, if (layout == R.layout.widget_small) range else "$range  $desc")
            if (layout == R.layout.widget_small) return v

            v.setTextViewText(R.id.w_rain, rainLine(f))
            v.setTextViewText(R.id.w_updated, "↻ " + Instant.ofEpochMilli(f.fetchedAtMillis).atZone(ZoneId.systemDefault()).format(hm))
            v.setContentDescription(R.id.w_updated, "Aggiorna il meteo")
            v.setOnClickPendingIntent(
                R.id.w_updated,
                PendingIntent.getBroadcast(ctx, 2, Intent(ctx, WeatherWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE),
            )
            if (layout == R.layout.widget_wide) return v

            v.removeAllViews(R.id.w_hours)
            val h = f.hourly
            for (i in f.nowIndex + 1..minOf(f.nowIndex + HOURS, h.time.size - 1)) {
                val c = h.at("weather_code", i)?.toInt()
                val prob = h.at("precipitation_probability", i) ?: 0.0
                v.addView(R.id.w_hours, RemoteViews(ctx.packageName, R.layout.widget_hour).apply {
                    setTextViewText(R.id.h_time, "%02d".format(h.time[i].hour))
                    setImageViewBitmap(R.id.h_icon, weatherBitmap(WeatherCodes.sky(c), (h.at("is_day", i) ?: 1.0) > 0.5, px / 2))
                    setContentDescription(R.id.h_icon, WeatherCodes.describe(c))
                    setTextViewText(R.id.h_temp, u.t(h.at("temperature_2m", i)))
                    setTextViewText(R.id.h_rain, if (prob >= 20) "%.0f%%".format(prob) else "")
                })
            }
            return v
        }

        /** Una riga sulla pioggia nelle prossime 12 ore. */
        fun rainLine(f: Forecast): String {
            val h = f.hourly
            val i0 = f.nowIndex
            fun wet(i: Int) = (h.at("precipitation_probability", i) ?: 0.0) >= 50 && (h.at("precipitation", i) ?: 0.0) >= 0.2
            val next = i0..minOf(i0 + 12, h.time.size - 1)
            val first = next.firstOrNull { wet(it) } ?: return "12 ore senza pioggia"
            val word = if (WeatherCodes.sky(h.at("weather_code", first)?.toInt()) == Sky.SNOW) "Neve" else "Pioggia"
            if (first != i0) return "$word dalle ${h.time[first].format(hm)}"
            val end = next.firstOrNull { !wet(it) } ?: return "$word per molte ore"
            return "$word fino alle ${h.time[end].format(hm)}"
        }
    }
}
