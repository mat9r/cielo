package it.cielo.meteo.background

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import it.cielo.meteo.data.AlertKind
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.WeatherAlert

/** Notifiche meteo. Due canali, così dal telefono si possono silenziare separatamente. */
object Notifications {
    private const val MORNING = "riepilogo"
    private const val ALERTS = "avvisi"
    private const val CIVIL = "allerte"
    /** Località da aprire quando si tocca la notifica. */
    const val EXTRA_PLACE = "luogo"

    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun morning(ctx: Context, title: String, text: String) = show(ctx, MORNING, 2000, title, text)

    /** Un numero per tipo e località: un nuovo avviso di pioggia sostituisce il precedente dello stesso posto. */
    fun alert(ctx: Context, a: WeatherAlert, p: Place) =
        show(ctx, if (a.kind == AlertKind.CIVIL) CIVIL else ALERTS, 2001 + a.kind.ordinal, a.title, a.text, p.key)

    @SuppressLint("MissingPermission")
    private fun show(ctx: Context, channel: String, id: Int, title: String, text: String, place: String? = null) {
        if (!allowed(ctx)) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(MORNING, "Riepilogo del mattino", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(ALERTS, "Avvisi meteo", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CIVIL, "Allerte della Protezione Civile", NotificationManager.IMPORTANCE_HIGH),
            )
        )
        val open = PendingIntent.getActivity(
            ctx, place?.hashCode() ?: 0,
            Intent(ctx, MainActivity::class.java).apply { if (place != null) putExtra(EXTRA_PLACE, place).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        NotificationManagerCompat.from(ctx).notify(
            place, id,
            NotificationCompat.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}
