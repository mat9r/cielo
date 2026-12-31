package it.cielo.meteo.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.coroutines.resume

/** Preferenze dell'utente: località salvate, modalità Pro, unità di misura. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("cielo", Context.MODE_PRIVATE)

    /** I preferiti, nell'ordine scelto dall'utente. */
    var places: List<Place>
        get() = readPlaces("places")
        set(value) = writePlaces("places", value)

    /** Località aperte di recente che non sono tra i preferiti. */
    var recents: List<Place>
        get() = readPlaces("recents")
        set(value) = writePlaces("recents", value)

    /** La spiaggia e la montagna di "Mare e neve"; null = la località aperta. */
    var seaPlace: Place?
        get() = readPlaces("seaPlace").firstOrNull()
        set(v) = writePlaces("seaPlace", listOfNotNull(v))
    var snowPlace: Place?
        get() = readPlaces("snowPlace").firstOrNull()
        set(v) = writePlaces("snowPlace", listOfNotNull(v))

    private fun readPlaces(name: String): List<Place> = runCatching {
        val arr = JSONArray(sp.getString(name, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Place(
                o.getString("name"),
                o.optString("region").takeIf { it.isNotBlank() },
                o.optString("country").takeIf { it.isNotBlank() },
                o.getDouble("lat"), o.getDouble("lon"),
            )
        }
    }.getOrDefault(emptyList())

    private fun writePlaces(name: String, value: List<Place>) {
        val arr = JSONArray()
        value.filter { !it.isGps }.forEach {
            arr.put(
                JSONObject().put("name", it.name).put("region", it.region ?: "")
                    .put("country", it.country ?: "").put("lat", it.lat).put("lon", it.lon)
            )
        }
        sp.edit().putString(name, arr.toString()).apply()
    }

    var selectedKey: String?
        get() = sp.getString("selected", null)
        set(v) = sp.edit().putString("selected", v).apply()

    var useGps: Boolean
        get() = sp.getBoolean("gps", true)
        set(v) = sp.edit().putBoolean("gps", v).apply()

    /** Aggiorna la posizione anche ad app chiusa: spento finché non lo si chiede. */
    var followGps: Boolean
        get() = sp.getBoolean("gpsFollow", false)
        set(v) = sp.edit().putBoolean("gpsFollow", v).apply()

    var proMode: Boolean
        get() = sp.getBoolean("pro", false)
        set(v) = sp.edit().putBoolean("pro", v).apply()

    /** Quali schede mostrare e in che ordine, per ognuna delle due modalità. */
    fun layout(pro: Boolean) = HomeLayout.parse(sp.getString(if (pro) "cardsPro" else "cardsSimple", null), pro)
    fun saveLayout(pro: Boolean, l: HomeLayout) = sp.edit().putString(if (pro) "cardsPro" else "cardsSimple", l.save()).apply()

    /** Il primo avvio guidato: chi usava già Cielo ha una località salvata e non lo vede. */
    var introDone: Boolean
        get() {
            if (!sp.contains("intro")) introDone = selectedKey != null || places.isNotEmpty() || lastGps != null
            return sp.getBoolean("intro", true)
        }
        set(v) = sp.edit().putBoolean("intro", v).apply()

    /** Chi ha scelto "Personalizzati" ritrova i dettagli aperti anche se per ora coincidono con una scelta pronta. */
    var customAlerts: Boolean
        get() = sp.getBoolean("nCustom", false)
        set(v) = sp.edit().putBoolean("nCustom", v).apply()

    /** Fonte delle previsioni: [Blend.CONSENSUS], [Blend.BEST] o l'id di una fonte. */
    var source: String
        get() = sp.getString("source", Blend.CONSENSUS) ?: Blend.CONSENSUS
        set(v) = sp.edit().putString("source", v).apply()

    var units: Units
        get() = Units(
            runCatching { TempUnit.valueOf(sp.getString("tu", "C")!!) }.getOrDefault(TempUnit.C),
            runCatching { WindUnit.valueOf(sp.getString("wu", "KMH")!!) }.getOrDefault(WindUnit.KMH),
        )
        set(v) = sp.edit().putString("tu", v.temp.name).putString("wu", v.wind.name).apply()

    var lastGps: Place?
        get() = runCatching {
            val o = JSONObject(sp.getString("lastGps", null) ?: return null)
            Place(o.getString("name"), o.optString("region").ifBlank { null }, null, o.getDouble("lat"), o.getDouble("lon"), isGps = true)
        }.getOrNull()
        set(v) {
            // La posizione attuale ha sempre la stessa chiave: in un'altra zona gli avvisi già mandati non valgono più.
            val old = lastGps
            if (v != null && old != null && v.km(old) > 20) sp.edit().apply {
                AlertKind.values().forEach { remove("sent_${it.name}_gps") }
                remove("civil_gps")
            }.apply()
            if (v == null) sp.edit().remove("lastGps").remove("lastGpsAt").apply()
            else sp.edit().putString(
                "lastGps",
                JSONObject().put("name", v.name).put("region", v.region ?: "").put("lat", v.lat).put("lon", v.lon).toString()
            ).apply()
        }

    /** Quando il telefono ha preso [lastGps]; 0 se non si sa. */
    var lastGpsAt: Long
        get() = sp.getLong("lastGpsAt", 0L)
        set(v) = sp.edit().putLong("lastGpsAt", v).apply()

    // ---------------------------------------------------------------- widget e avvisi

    /** Località scelta per widget e avvisi ("gps" o la chiave di una località salvata); null = automatica. */
    var homeKey: String?
        get() = sp.getString("home", null)
        set(v) = sp.edit().putString("home", v).apply()

    /** Località di widget e avvisi: quella scelta, altrimenti la posizione GPS, altrimenti quella aperta nell'app. */
    val home: Place?
        get() {
            val saved = places
            val gps = lastGps.takeIf { useGps }
            homeKey?.let { k -> (if (k == "gps") gps else saved.firstOrNull { it.key == k })?.let { return it } }
            return gps ?: (saved + recents).firstOrNull { it.key == selectedKey } ?: saved.firstOrNull()
        }

    /** Altre località per cui mandare gli avvisi, oltre a [home]. */
    var alertKeys: Set<String>
        get() = sp.getStringSet("alertPlaces", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("alertPlaces", v).apply()

    /** Le località per cui mandare gli avvisi: quella principale e al massimo [MAX_EXTRA] altre tra i preferiti. */
    val alertPlaces: List<Place>
        get() {
            val keys = alertKeys
            return (listOfNotNull(home) + places.filter { it.key in keys }.filter { it.key != home?.key }.take(MAX_EXTRA)).distinctBy { it.key }
        }

    /** Livello di allerta già notificato, per giorno; si tengono solo i giorni che contano ancora. */
    fun civilSent(place: Place): Map<LocalDate, Int> = (sp.getString("civil_${place.key}", "") ?: "").split(';').mapNotNull { s ->
        runCatching { s.split('=').let { LocalDate.parse(it[0]) to it[1].toInt() } }.getOrNull()
    }.toMap()

    fun markCivil(place: Place, days: List<CivilDay>) {
        val all = civilSent(place) + days.associate { it.date to it.level.ordinal }
        val from = LocalDate.now().minusDays(1)
        sp.edit().putString("civil_${place.key}", all.filterKeys { it >= from }.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    // ---------------------------------------------------------------- "Quando mi conviene?" e pollini

    var activities: Set<Activity>
        get() = sp.getStringSet("activities", null)?.mapNotNull { n -> Activity.values().firstOrNull { it.name == n } }?.toSet() ?: Activity.DEFAULT
        set(v) = sp.edit().putStringSet("activities", v.map { it.name }.toSet()).apply()

    var limits: Map<Activity, Limits>
        get() = runCatching {
            val o = JSONObject(sp.getString("limits", "{}")!!)
            Activity.values().mapNotNull { a ->
                val l = o.optJSONObject(a.name) ?: return@mapNotNull null
                fun v(k: String): Int? = if (l.has(k)) l.getInt(k) else null
                a to Limits(v("minT"), v("maxT"), v("gust"), v("rain"), v("wave"), v("alt"))
            }.toMap()
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            v.filterValues { it.any }.forEach { (a, l) ->
                o.put(a.name, JSONObject().apply { l.minT?.let { put("minT", it) }; l.maxT?.let { put("maxT", it) }; l.gust?.let { put("gust", it) }; l.rain?.let { put("rain", it) }; l.wave?.let { put("wave", it) }; l.alt?.let { put("alt", it) } })
            }
            sp.edit().putString("limits", o.toString()).apply()
        }

    var allergies: Set<String>
        get() = sp.getStringSet("allergies", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("allergies", v).apply()

    var rules: AlertRules
        get() = AlertRules().let { d ->
            // Chi aveva spento tutti gli avvisi non deve ritrovarsi accesi quelli arrivati dopo.
            val wanted = sp.getBoolean("nRain", d.rain) || sp.getBoolean("nStorm", d.storm) || sp.getBoolean("nWind", d.wind) || sp.getBoolean("nFrost", d.frost)
            AlertRules(
                morning = sp.getBoolean("nMorning", d.morning), morningMinutes = sp.getInt("nMorningAt", d.morningMinutes),
                rain = sp.getBoolean("nRain", d.rain), rainProb = sp.getInt("nRainChance", oldRainProb() ?: d.rainProb),
                storm = sp.getBoolean("nStorm", d.storm),
                wind = sp.getBoolean("nWind", d.wind), windKmh = sp.getInt("nWindKmh", d.windKmh),
                frost = sp.getBoolean("nFrost", d.frost), frostC = sp.getInt("nFrostC", d.frostC),
                soon = sp.getBoolean("nSoon", d.soon && sp.getBoolean("nRain", d.rain)), civil = sp.getBoolean("nCivil", d.civil && wanted),
                maybe = sp.getBoolean("nMaybe", d.maybe),
                civilFrom = CivilLevel.values().getOrNull(sp.getInt("nCivilFrom", d.civilFrom.ordinal)) ?: d.civilFrom,
                pollen = sp.getBoolean("nPollen", d.pollen && wanted),
                waves = sp.getBoolean("nWaves", d.waves && wanted), waveCm = sp.getInt("nWaveCm", d.waveCm),
                snow = sp.getBoolean("nSnow", d.snow && wanted), snowCm = sp.getInt("nSnowCm", d.snowCm),
            )
        }
        set(r) = sp.edit()
            .putBoolean("nMorning", r.morning).putInt("nMorningAt", r.morningMinutes)
            .putBoolean("nRain", r.rain).putInt("nRainChance", r.rainProb)
            .putBoolean("nStorm", r.storm)
            .putBoolean("nWind", r.wind).putInt("nWindKmh", r.windKmh)
            .putBoolean("nFrost", r.frost).putInt("nFrostC", r.frostC)
            .putBoolean("nSoon", r.soon).putBoolean("nMaybe", r.maybe).putBoolean("nCivil", r.civil).putInt("nCivilFrom", r.civilFrom.ordinal).putBoolean("nPollen", r.pollen)
            .putBoolean("nWaves", r.waves).putInt("nWaveCm", r.waveCm).putBoolean("nSnow", r.snow).putInt("nSnowCm", r.snowCm)
            .apply()

    /**
     * Fino alla 1.4 la soglia era sulla quota di fonti; ora è sulla probabilità tarata, che è più bassa.
     * Si traduce la scelta fatta allora, così gli avvisi arrivano più o meno quanto prima.
     */
    private fun oldRainProb(): Int? = when (sp.getInt("nRainProb", 0)) { 40 -> 30; 60 -> 40; 80 -> 70; else -> null }

    /** Inizio dell'ultimo fenomeno notificato, per tipo e località. */
    fun lastAlerts(place: Place): Map<AlertKind, LocalDateTime> = AlertKind.values().mapNotNull { k ->
        val v = sp.getString("sent_${k.name}_${place.key}", null) ?: return@mapNotNull null
        runCatching { k to LocalDateTime.parse(v) }.getOrNull()
    }.toMap()

    fun markSent(place: Place, a: WeatherAlert) =
        sp.edit().putString("sent_${a.kind.name}_${place.key}", a.start.toString()).apply()

    /** Giorno dell'ultimo riepilogo mandato. */
    var morningSent: String?
        get() = sp.getString("morningSent", null)
        set(v) = sp.edit().putString("morningSent", v).apply()

    companion object { const val MAX_EXTRA = 3 }
}

/** Una posizione e l'ora in cui il telefono l'ha presa davvero. */
class Fix(val place: Place, val at: Long)

/** Posizione GPS senza Google Play Services: usa il LocationManager di sistema. */
class LocationHelper(private val context: Context) {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /** L'interruttore "Posizione" del telefono. */
    val on: Boolean get() = if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else QUICK.plus(LocationManager.GPS_PROVIDER).any(::enabled)

    private fun enabled(p: String) = runCatching { lm.isProviderEnabled(p) }.getOrDefault(false)

    /** L'ultima posizione conosciuta dal telefono, da qualunque parte arrivi. */
    @SuppressLint("MissingPermission")
    private fun last(): Location? = runCatching { lm.allProviders }.getOrDefault(emptyList())
        .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }

    private fun age(l: Location) = System.currentTimeMillis() - l.time

    /**
     * Dove si è adesso. Una posizione di pochi istanti fa va bene così; altrimenti se ne chiede una nuova, e se quella
     * vecchia è già lontana da [old] si dà intanto a [onEarly]. Se nessuno risponde resta l'ultima conosciuta, con la sua ora.
     */
    suspend fun current(old: Place?, onEarly: (Fix) -> Unit = {}): Fix? = withContext(Dispatchers.Main) {
        val last = last()
        if (last != null && age(last) < FRESH_MS) return@withContext fix(last, old)
        if (!on) return@withContext last?.let { fix(it, old) }
        coroutineScope {
            val early = launch {
                if (last != null && age(last) < 30 * 60_000L && old != null && old.km(last.latitude, last.longitude) >= NEAR_KM) onEarly(fix(last, old))
            }
            val now = withTimeoutOrNull(WAIT_MS) { firstAnswer() }
            early.cancel()
            // Mentre si aspettava può esserne arrivata una chiesta da un'altra app.
            (now ?: last())?.let { fix(it, old) }
        }
    }

    /** Rete e posizione "unita" di Android insieme: vince la prima. Il GPS, che consuma di più, parte se dopo poco tacciono. */
    private suspend fun firstAnswer(): Location? = coroutineScope {
        val first = CompletableDeferred<Location?>()
        val quick = QUICK.filter(::enabled).map { p -> launch { answer(p)?.let { first.complete(it) } } }
        val gps = launch {
            withTimeoutOrNull(GPS_AFTER_MS) { quick.joinAll() }
            if (enabled(LocationManager.GPS_PROVIDER)) answer(LocationManager.GPS_PROVIDER)?.let { first.complete(it) }
        }
        launch { quick.joinAll(); gps.join(); first.complete(null) }
        first.await().also { coroutineContext.cancelChildren() }
    }

    private suspend fun answer(provider: String): Location? =
        try { ask(lm, provider) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /** Se ci si è mossi poco resta [old], così la pagina non si ricarica e non si cerca di nuovo il nome del comune. */
    private suspend fun fix(l: Location, old: Place?): Fix {
        val km = old?.km(l.latitude, l.longitude) ?: Double.MAX_VALUE
        if (old != null && km < STILL_KM && old.name != UNKNOWN) return Fix(old, l.time)
        // Certi telefoni non rispondono mai: il nome non deve bloccare la posizione.
        val answer = CompletableDeferred<Pair<String, String?>?>()
        CoroutineScope(Dispatchers.IO).launch { answer.complete(reverseGeocode(l.latitude, l.longitude)) }
        val name = withTimeoutOrNull(5_000) { answer.await() }
            ?: (if (old != null && km < NEAR_KM) old.name to old.region else UNKNOWN to null)
        return Fix(Place(name.first, name.second, null, l.latitude, l.longitude, isGps = true), l.time)
    }

    /**
     * Per i controlli ad app chiusa: la posizione approssimativa della rete, senza accendere il GPS; dove manca (telefoni
     * senza servizi Google) quella che Android sceglie da sé. null se non c'è niente di recente.
     */
    suspend fun passingBy(old: Place?): Fix? = withContext(Dispatchers.Main) {
        fun recent(ms: Long) = last()?.takeIf { age(it) < ms }
        val l = recent(20 * 60_000L)
            ?: QUICK.firstOrNull(::enabled)?.let { withTimeoutOrNull(15_000) { answer(it) } }
            ?: recent(60 * 60_000L) ?: return@withContext null
        fix(l, old)
    }

    @SuppressLint("MissingPermission")
    private suspend fun ask(lm: LocationManager, provider: String): Location? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val stop = android.os.CancellationSignal()
            cont.invokeOnCancellation { stop.cancel() }
            lm.getCurrentLocation(provider, stop, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
        } else {
            val l = object : android.location.LocationListener {
                override fun onLocationChanged(l: Location) { if (cont.isActive) cont.resume(l) }
                @Deprecated("Serve prima di Android 10") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            }
            cont.invokeOnCancellation { lm.removeUpdates(l) }
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, l, android.os.Looper.getMainLooper())
        }
    }

    companion object {
        const val UNKNOWN = "Posizione attuale"
        private const val FRESH_MS = 2 * 60_000L
        private const val WAIT_MS = 20_000L
        private const val GPS_AFTER_MS = 4_000L
        private const val STILL_KM = 1.0
        private const val NEAR_KM = 3.0

        /** Chi risponde in fretta e consuma poco, in ordine di preferenza. */
        private val QUICK = listOfNotNull(LocationManager.NETWORK_PROVIDER, if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null)

        private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED

        fun allowed(ctx: Context) = has(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION)

        /** Prima di Android 10 il permesso normale vale anche ad app chiusa. */
        fun alwaysAllowed(ctx: Context) = allowed(ctx) && (Build.VERSION.SDK_INT < 29 || has(ctx, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION))
    }

    /** Comune e regione; null se il telefono non li sa dire. */
    private fun reverseGeocode(lat: Double, lon: Double): Pair<String, String?>? = runCatching {
        @Suppress("DEPRECATION")
        val a = Geocoder(context, Locale.ITALY).getFromLocation(lat, lon, 1)?.firstOrNull()
        (a?.locality ?: a?.subAdminArea ?: a?.adminArea)?.let { it to a?.adminArea }
    }.getOrNull()
}
