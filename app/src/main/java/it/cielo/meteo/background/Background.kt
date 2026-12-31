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
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.AlertKind
import it.cielo.meteo.data.Alerts
import it.cielo.meteo.data.CivilApi
import it.cielo.meteo.data.CivilText
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.Nowcast
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.RadarApi
import it.cielo.meteo.data.WeatherAlert
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.movedTo
import it.cielo.meteo.data.radarCovers
import it.cielo.meteo.data.rainPlausible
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
    private const val RAIN = "pioggia-radar"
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
        if (!rules.soon) stopRainWatch(ctx)
        scheduleMorning(ctx)
    }

    /**
     * Controlli del radar fino al prossimo giro orario. Si fanno solo quando la previsione vede pioggia vicina:
     * ogni controllo scarica circa mezzo MB.
     */
    fun watchRain(ctx: Context) = (0..3).forEach { k ->
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "$RAIN-$k", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RainWorker>().setConstraints(online).setInitialDelay(k * 15L, TimeUnit.MINUTES).build(),
        )
    }

    fun stopRainWatch(ctx: Context) = (0..3).forEach { WorkManager.getInstance(ctx).cancelUniqueWork("$RAIN-$it") }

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

/** Se richiesto, prima di scaricare guarda dove si trova il telefono. Senza permesso o senza segnale resta l'ultimo posto noto. */
private suspend fun followGps(ctx: Context, prefs: Prefs) {
    if (!prefs.useGps || !prefs.followGps || !LocationHelper.alwaysAllowed(ctx)) return
    try {
        LocationHelper(ctx).passingBy(prefs.lastGps)?.let { prefs.lastGps = it.place; prefs.lastGpsAt = it.at }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // Posizione spenta o negata all'ultimo momento.
    }
}

/** Ogni ora: scarica la previsione, aggiorna il widget e manda gli avvisi nuovi. */
class HourlyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        val rules = prefs.rules
        followGps(ctx, prefs)
        val notify = rules.anyAlert && !Alerts.isQuiet(LocalTime.now()) && Notifications.allowed(ctx)
        // Per prime le allerte ufficiali: non dipendono dal servizio meteo.
        if (notify && rules.civil) runCatching { civil(ctx, prefs) }

        // Widget e avvisi possono avere località proprie: se una non si scarica, le altre vanno avanti.
        val watched = if (notify) prefs.alertPlaces else emptyList()
        val all = HashMap<String, Forecast>()
        for (p in (WeatherWidget.places(ctx) + watched).distinctBy { it.key }) if (p.key != prefs.home?.key)
            runCatching { WeatherApi(ctx).background(p, prefs.source) }.onSuccess { all[p.key] = it }
        val place = prefs.home ?: run { if (WeatherWidget.hasGround(ctx)) GroundRows.refresh(ctx); WeatherWidget.updateAll(ctx); return Result.success() }
        val f = try {
            WeatherApi(ctx).background(place, prefs.source)
        } catch (e: java.io.IOException) {
            WeatherWidget.updateAll(ctx) // almeno porta all'ora attuale i dati salvati
            null
        }
        if (f != null) { all[place.key] = f; WeatherWidget.updateAll(ctx, f) }

        if (WeatherWidget.hasGround(ctx)) { GroundRows.refresh(ctx); WeatherWidget.updateAll(ctx) }
        for (p in watched) {
            val w = all[p.key] ?: continue
            for (a in Alerts.onlyNew(Alerts.evaluate(w, w.localNow(), rules, prefs.units), prefs.lastAlerts(p))) {
                Notifications.alert(ctx, a, p)
                prefs.markSent(p, a)
            }
        }
        if (rules.soon && watched.any { p -> all[p.key]?.let { it.rainPlausible(it.localNow()) } == true }) Background.watchRain(ctx)
        else Background.stopRainWatch(ctx)
        if (notify && rules.pollen) runCatching { pollen(ctx, prefs, place) }
        if (notify && rules.waves) runCatching { waves(ctx, prefs, place) }
        if (notify && rules.snow) runCatching { snow(ctx, prefs, place) }
        if (f == null) return if (runAttemptCount < 2) Result.retry() else Result.success()
        // Per ultima, perché può essere lenta: la pagella delle fonti si rifà una volta a settimana.
        runCatching { withTimeoutOrNull(6 * 60_000L) { WeatherApi(ctx).skill(place, f.elevation) } }
        return Result.success()
    }

    private suspend fun civil(ctx: Context, prefs: Prefs) {
        val api = CivilApi(ctx)
        for (p in prefs.alertPlaces) {
            val info = api.info(p) ?: continue
            val days = CivilText.fresh(info, prefs.civilSent(p), prefs.rules.civilFrom)
            if (days.isEmpty()) continue
            Notifications.alert(ctx, Alerts.civil(p, info, days, LocalDateTime.now()), p)
            prefs.markCivil(p, days)
        }
    }

    /** La spiaggia scelta in "Mare e neve"; altrimenti la località principale, se è proprio sul mare. */
    private suspend fun waves(ctx: Context, prefs: Prefs, home: Place) {
        val p = prefs.seaPlace ?: home
        val sea = WeatherApi(ctx).sea(p) ?: return
        if (prefs.seaPlace == null && sea.km > 20) return
        val a = Alerts.waves(p, sea, sea.now(), prefs.rules, prefs.lastAlerts(p)[AlertKind.WAVES]?.toLocalDate()) ?: return
        Notifications.alert(ctx, a, p)
        prefs.markSent(p, a)
    }

    /** La montagna scelta, alla quota scelta; altrimenti la località principale alla sua quota. */
    private suspend fun snow(ctx: Context, prefs: Prefs, home: Place) {
        val p = prefs.snowPlace ?: home
        val s = WeatherApi(ctx).snow(p, prefs.limits[Activity.SNOW]?.alt.takeIf { prefs.snowPlace != null })
        val a = Alerts.snowfall(p, s, s.now(), prefs.rules, prefs.units, prefs.lastAlerts(p)[AlertKind.SNOWFALL]?.toLocalDate()) ?: return
        Notifications.alert(ctx, a, p)
        prefs.markSent(p, a)
    }

    /** Una volta al giorno, al mattino, e solo per chi ha scelto i suoi pollini. */
    private suspend fun pollen(ctx: Context, prefs: Prefs, place: Place) {
        val mine = Pollen.of(prefs.allergies)
        val today = LocalDate.now()
        if (mine.isEmpty() || LocalTime.now().hour !in 7..12 || prefs.lastAlerts(place)[AlertKind.POLLEN]?.toLocalDate() == today) return
        val air = WeatherApi(ctx).airQuality(place)
        val text = Pollen.warning(air, today, mine)
        val a = WeatherAlert(AlertKind.POLLEN, today.atStartOfDay(), "🌼 Pollini nell'aria oggi", "${place.name}: $text.")
        if (text != null) Notifications.alert(ctx, a, place)
        prefs.markSent(place, a) // anche se non c'era niente da dire: per oggi si è già guardato
    }
}

/** Guarda il radar per le località degli avvisi: se la pioggia arriva entro 45 minuti lo dice. */
class RainWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.rules.soon || Alerts.isQuiet(LocalTime.now()) || !Notifications.allowed(ctx)) return Result.success()
        val api = WeatherApi(ctx)
        val places = prefs.alertPlaces.filter { p ->
            radarCovers(p) && runCatching { api.latestCached(p, prefs.source) }.getOrNull()?.let { it.rainPlausible(it.localNow()) } == true
        }
        if (places.isEmpty()) return Result.success()
        val radar = RadarApi(ctx)
        val (before, last) = try { radar.pair() } catch (e: java.io.IOException) { null } ?: return Result.success()
        for (p in places) {
            val a = Nowcast.arrival(before, last, p.lat, p.lon) ?: continue
            val now = System.currentTimeMillis()
            val at = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(last.time + a.minutes * 60_000L), ZoneId.systemDefault())
            if (last.time + a.minutes * 60_000L < now - 5 * 60_000L) continue // l'immagine era vecchia: ormai piove
            val alert = Alerts.soon(p, last.time, a, now, at)
            if (Alerts.newRain(alert, prefs.lastAlerts(p), prefs.rules)) {
                Notifications.alert(ctx, alert, p)
                prefs.markSent(p, alert)
            }
        }
        runCatching { radar.clean() }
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
            followGps(ctx, prefs)
            val place = prefs.home ?: return false
            val api = WeatherApi(ctx)
            val f = try {
                api.background(place, prefs.source).also { WeatherWidget.updateAll(ctx, it) }
            } catch (e: java.io.IOException) {
                api.latestCached(place, prefs.source)
                    ?.takeIf { Duration.ofMillis(System.currentTimeMillis() - it.fetchedAtMillis).toHours() < 12 }
            } ?: return false
            val now = f.localNow()
            val (title, text) = Alerts.morning(f.movedTo(now), now, prefs.units, simple = !prefs.proMode) ?: return false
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
