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
import it.cielo.meteo.data.WeatherAlert

/** Notifiche meteo. Due canali, così dal telefono si possono silenziare separatamente. */
object Notifications {
    private const val MORNING = "riepilogo"
    private const val ALERTS = "avvisi"

    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun morning(ctx: Context, title: String, text: String) = show(ctx, MORNING, 2000, title, text)

    /** Un numero per tipo: un nuovo avviso di pioggia sostituisce il precedente. */
    fun alert(ctx: Context, a: WeatherAlert) = show(ctx, ALERTS, 2001 + a.kind.ordinal, a.title, a.text)

    @SuppressLint("MissingPermission")
    private fun show(ctx: Context, channel: String, id: Int, title: String, text: String) {
        if (!allowed(ctx)) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(MORNING, "Riepilogo del mattino", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(ALERTS, "Avvisi meteo", NotificationManager.IMPORTANCE_HIGH),
            )
        )
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(ctx).notify(
            id,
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
