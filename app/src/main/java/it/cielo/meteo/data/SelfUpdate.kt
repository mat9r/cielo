package it.cielo.meteo.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.cielo.meteo.BuildConfig
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Ultima versione pubblicata nella pagina Releases di GitHub (repository pubblico, nessuna chiave). */
object AppUpdate {
    const val REPO = "mat9r/cielo"

    data class Release(val versionCode: Int, val name: String, val apkUrl: String, val size: Long, val notes: String)

    /**
     * tag "v1.9.1-9" -> 9: l'ultimo numero è quello della compilazione, lo stesso usato da Android come versionCode.
     * Deve restare in fondo: è così che le versioni già installate riconoscono un aggiornamento.
     */
    fun codeFromTag(tag: String): Int? = Regex("(\\d+)$").find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun parse(text: String): Release? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val tag = o.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val code = codeFromTag(tag) ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        val url = apk.optString("browser_download_url").takeIf { it.startsWith("https://github.com/$REPO/") } ?: return null
        return Release(code, tag.removePrefix("v").substringBefore('-'), url, apk.optLong("size"), o.optString("body"))
    }
}

/** Aggiornamento dell'app: controllo, download e apertura dell'installazione di Android. */
class SelfUpdate private constructor(private val ctx: Context) {
    sealed interface State {
        object Idle : State
        object Checking : State
        object UpToDate : State
        data class Available(val r: AppUpdate.Release) : State
        data class Downloading(val r: AppUpdate.Release, val pct: Int) : State
        data class Ready(val r: AppUpdate.Release, val file: File) : State
        data class Error(val msg: String) : State
    }

    private val prefs = ctx.getSharedPreferences("cielo", Context.MODE_PRIVATE)
    var state by mutableStateOf<State>(State.Idle); private set
    var dismissed by mutableStateOf(false)
    private val dir get() = File(ctx.cacheDir, "update").apply { mkdirs() }
    private var lastRelease: AppUpdate.Release? = null

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    /** Controlla se c'è una versione nuova (al massimo ogni 6 ore, a meno di [force]). */
    suspend fun check(force: Boolean = false): AppUpdate.Release? = withContext(Dispatchers.IO) {
        val last = prefs.getLong("updCheck", 0)
        if (!force && System.currentTimeMillis() - last < 6 * 3600_000L && state !is State.Error && state !is State.Idle) {
            return@withContext (state as? State.Available)?.r
        }
        if (force) state = State.Checking
        try {
            val (code, body) = http("https://api.github.com/repos/${AppUpdate.REPO}/releases/latest")
            if (code == 404) error("404")
            if (code !in 200..299) error("HTTP $code")
            val r = AppUpdate.parse(body)
            prefs.edit().putLong("updCheck", System.currentTimeMillis()).apply()
            if (r != null && r.versionCode > BuildConfig.VERSION_CODE) {
                lastRelease = r
                val f = apk(r)
                state = if (f.exists() && (r.size == 0L || f.length() == r.size)) State.Ready(r, f) else State.Available(r)
                r
            } else {
                state = State.UpToDate
                dir.listFiles()?.forEach { it.delete() }
                null
            }
        } catch (e: Exception) {
            state = if (force) State.Error(
                if (e.message == "404") "Nessuna versione pubblicata (il repository GitHub deve essere pubblico)"
                else "Controllo non riuscito: verifica la connessione",
            ) else State.Idle
            null
        }
    }

    private fun apk(r: AppUpdate.Release) = File(dir, "Cielo-${r.versionCode}.apk")

    suspend fun download() = withContext(Dispatchers.IO) {
        val r = (state as? State.Available)?.r ?: lastRelease ?: return@withContext
        val f = apk(r)
        val tmp = File(dir, f.name + ".part")
        try {
            state = State.Downloading(r, 0)
            val conn = (URL(r.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Cielo-Android/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != lastPct) { lastPct = pct; state = State.Downloading(r, pct) }
                    }
                }
            }
            conn.disconnect()
            if (r.size > 0 && tmp.length() != r.size) error("file incompleto")
            tmp.renameTo(f)
            state = State.Ready(r, f)
        } catch (e: Exception) {
            tmp.delete()
            state = State.Error("Download non riuscito: riprova")
        }
    }

    /** Apre l'installazione. Se manca il permesso "Installa app sconosciute", apre prima quell'impostazione. */
    fun install(): Boolean {
        val s = state as? State.Ready ?: return false
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", s.file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    private fun http(url: String): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Cielo-Android/${BuildConfig.VERSION_NAME}")
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to body
    }

    companion object {
        @Volatile private var instance: SelfUpdate? = null
        fun get(ctx: Context): SelfUpdate = instance ?: synchronized(this) {
            instance ?: SelfUpdate(ctx.applicationContext).also { instance = it }
        }

        private const val CHANNEL = "aggiornamenti"

        /** Una volta al giorno: se su GitHub c'è una versione nuova, lo dice con una notifica. */
        fun scheduleDailyCheck(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<VersionWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(2, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("controllo-versione", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun notify(ctx: Context, title: String, text: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Aggiornamenti dell'app", NotificationManager.IMPORTANCE_DEFAULT))
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(ctx).notify(1001, n)
        }
    }
}

class VersionWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val r = SelfUpdate.get(applicationContext).check(force = true) ?: return Result.success()
        val prefs = applicationContext.getSharedPreferences("cielo", Context.MODE_PRIVATE)
        if (prefs.getInt("updNotified", 0) < r.versionCode) {
            prefs.edit().putInt("updNotified", r.versionCode).apply()
            SelfUpdate.notify(applicationContext, "Nuova versione di Cielo: ${r.name}", "Apri l'app e tocca \"Aggiorna\".")
        }
        return Result.success()
    }
}
