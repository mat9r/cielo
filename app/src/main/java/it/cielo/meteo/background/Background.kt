package it.cielo.meteo.background

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.cielo.meteo.data.Alerts
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.movedTo
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Ora locale della località della previsione. */
fun Forecast.localNow(): LocalDateTime =
    LocalDateTime.now(runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault()))

/** Accende e spegne il lavoro in background: gira solo se c'è un widget o almeno un avviso attivo. */
object Background {
    private const val HOURLY = "meteo-orario"
    private const val NOW = "meteo-adesso"
    private const val MORNING = "riepilogo"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun sync(ctx: Context) {
        val rules = Prefs(ctx).rules
        val wm = WorkManager.getInstance(ctx)
        if (rules.anyAlert || WeatherWidget.exists(ctx)) {
            wm.enqueueUniquePeriodicWork(
                HOURLY, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<HourlyWorker>(1, TimeUnit.HOURS).setConstraints(online).build(),
            )
        } else wm.cancelUniqueWork(HOURLY)
        scheduleMorning(ctx)
    }

    /** Aggiornamento immediato: widget appena aggiunto o toccato. */
    fun refreshNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<HourlyWorker>().setConstraints(online).build(),
        )
    }

    /**
     * Sveglia per il riepilogo del mattino. WorkManager da solo potrebbe tardare di ore con il telefono fermo sul
     * comodino; questa sveglia può slittare di qualche minuto ma non richiede permessi speciali.
     */
    fun scheduleMorning(ctx: Context) {
        val rules = Prefs(ctx).rules
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, WakeReceiver::class.java).setAction(WakeReceiver.MORNING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (!rules.morning) { am.cancel(pi); return }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMorning(ZonedDateTime.now(), rules.morningMinutes).toInstant().toEpochMilli(), pi)
    }

    fun nextMorning(now: ZonedDateTime, minutes: Int): ZonedDateTime {
        val at = LocalTime.of(minutes / 60, minutes % 60)
        val today = now.toLocalDate().atTime(at).atZone(now.zone)
        return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(at).atZone(now.zone)
    }

    fun runMorning(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<MorningWorker>()
        // Prima di Android 12 "expedited" vorrebbe una notifica fissa: si usa il lavoro normale.
        if (Build.VERSION.SDK_INT >= 31) req.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(ctx).enqueueUniqueWork(MORNING, ExistingWorkPolicy.REPLACE, req.build())
    }
}

/** Ogni ora: scarica la previsione, aggiorna il widget e manda gli avvisi nuovi. */
class HourlyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        // I widget possono avere località proprie: se una non si scarica, le altre vanno avanti.
        for (p in WeatherWidget.places(ctx)) if (p.key != prefs.home?.key) runCatching { WeatherApi(ctx).background(p, prefs.source) }
        val place = prefs.home ?: run { WeatherWidget.updateAll(ctx); return Result.success() }
        val f = try {
            WeatherApi(ctx).background(place, prefs.source)
        } catch (e: java.io.IOException) {
            WeatherWidget.updateAll(ctx) // almeno porta all'ora attuale i dati salvati
            return if (runAttemptCount < 2) Result.retry() else Result.success()
        }
        WeatherWidget.updateAll(ctx, f)

        val rules = prefs.rules
        if (rules.anyAlert && !Alerts.isQuiet(LocalTime.now()) && Notifications.allowed(ctx)) {
            val alerts = Alerts.evaluate(f, f.localNow(), rules, prefs.units)
            for (a in Alerts.onlyNew(alerts, prefs.lastAlerts(place))) {
                Notifications.alert(ctx, a)
                prefs.markSent(place, a)
            }
        }
        // Per ultima, perché può essere lenta: la pagella delle fonti si rifà una volta a settimana.
        runCatching { withTimeoutOrNull(6 * 60_000L) { WeatherApi(ctx).skill(place, f.elevation) } }
        return Result.success()
    }
}

/** Riepilogo del mattino (o di prova, dalle impostazioni). */
class MorningWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        val today = LocalDate.now().toString()
        if (!prefs.rules.morning || prefs.morningSent == today) return Result.success()
        // Telefono spento o senza rete fino a tardi: un "buongiorno" a mezzogiorno non serve.
        val minutesLate = LocalTime.now().toSecondOfDay() / 60 - prefs.rules.morningMinutes
        if (minutesLate !in 0..180) return Result.success()
        return when (send(applicationContext)) {
            true -> { prefs.morningSent = today; Result.success() }
            false -> if (runAttemptCount < 5) Result.retry() else Result.success()
        }
    }

    companion object {
        /** false = nessun dato abbastanza recente. */
        suspend fun send(ctx: Context): Boolean {
            val prefs = Prefs(ctx)
            val place = prefs.home ?: return false
            val api = WeatherApi(ctx)
            val f = try {
                api.background(place, prefs.source).also { WeatherWidget.updateAll(ctx, it) }
            } catch (e: java.io.IOException) {
                api.latestCached(place, prefs.source)
                    ?.takeIf { Duration.ofMillis(System.currentTimeMillis() - it.fetchedAtMillis).toHours() < 12 }
            } ?: return false
            val now = f.localNow()
            val (title, text) = Alerts.morning(f.movedTo(now), now, prefs.units) ?: return false
            Notifications.morning(ctx, title, text)
            return true
        }
    }
}

/** Sveglia del mattino, riavvio del telefono, aggiornamento dell'app, cambio di ora. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == MORNING) Background.runMorning(ctx)
        Background.sync(ctx) // la sveglia vale una volta sola: qui si prepara la prossima
    }

    companion object {
        const val MORNING = "it.cielo.meteo.RIEPILOGO"
    }
}
