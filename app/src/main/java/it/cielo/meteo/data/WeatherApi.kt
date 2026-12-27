package it.cielo.meteo.data

import android.content.Context
import it.cielo.meteo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/**
 * Client per le API gratuite di Open-Meteo (https://open-meteo.com, dati CC BY 4.0).
 * Nessuna chiave richiesta. Le risposte delle previsioni vengono salvate in cache
 * così l'app mostra subito l'ultimo dato disponibile anche offline.
 */
class WeatherApi(context: Context) {

    private val cacheDir = File(context.cacheDir, "forecasts").apply { mkdirs() }

    private val currentVars = listOf(
        "temperature_2m", "relative_humidity_2m", "dew_point_2m", "apparent_temperature", "is_day",
        "precipitation", "weather_code", "cloud_cover", "pressure_msl", "wind_speed_10m",
        "wind_direction_10m", "wind_gusts_10m", "visibility", "uv_index",
    )

    private val hourlyVars = listOf(
        "temperature_2m", "relative_humidity_2m", "dew_point_2m", "apparent_temperature",
        "precipitation_probability", "precipitation", "snowfall", "weather_code", "pressure_msl",
        "cloud_cover", "cloud_cover_low", "cloud_cover_mid", "cloud_cover_high", "visibility",
        "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m", "wind_speed_80m", "wind_speed_120m",
        "cape", "lifted_index", "convective_inhibition", "freezing_level_height", "boundary_layer_height",
        "uv_index", "is_day", "sunshine_duration", "temperature_850hPa", "temperature_500hPa",
        "geopotential_height_500hPa",
    )

    private val dailyVars = listOf(
        "weather_code", "temperature_2m_max", "temperature_2m_min", "apparent_temperature_max",
        "apparent_temperature_min", "sunrise", "sunset", "daylight_duration", "sunshine_duration",
        "uv_index_max", "precipitation_sum", "precipitation_hours", "precipitation_probability_max",
        "wind_speed_10m_max", "wind_gusts_10m_max", "wind_direction_10m_dominant",
    )

    private fun coords(p: Place) = "latitude=%.4f&longitude=%.4f".format(Locale.US, p.lat, p.lon)

    // ---------------------------------------------------------------- previsioni

    fun cachedForecast(place: Place): Forecast? = try {
        val f = File(cacheDir, place.key.replace(',', '_') + ".json")
        if (f.exists()) JSONObject(f.readText()).takeIf { near(it, place) }?.let { ForecastParser.forecast(place, it, f.lastModified(), fromCache = true) } else null
    } catch (e: Exception) {
        null
    }

    /** "Posizione attuale" ha sempre lo stesso file: se intanto ci si è spostati, quei dati sono di un altro posto. */
    private fun near(o: JSONObject, p: Place): Boolean =
        Math.abs(o.optDouble("latitude", p.lat) - p.lat) < 0.5 && Math.abs(o.optDouble("longitude", p.lon) - p.lon) < 0.6

    /**
     * La previsione completa, uguale a quella della schermata principale; se è stata scaricata da meno di mezz'ora non si
     * riscarica. Senza rete vale quella salvata.
     */
    suspend fun full(place: Place, source: String): Forecast {
        fun fresh(at: Long) = System.currentTimeMillis() - at < 30 * 60_000L
        val saved = cachedForecast(place)
        val base = saved?.takeIf { fresh(it.fetchedAtMillis) } ?: try { forecast(place) } catch (e: IOException) { saved ?: throw e }
        val old = cachedEnsemble(place, base.timezone)
        val ens = old?.takeIf { fresh(it.fetchedAtMillis) } ?: try { ensemble(place, base.timezone) } catch (e: IOException) { old }
        return if (ens == null) base else runCatching { Blend.apply(base, ens, source, cachedSkill(place)) }.getOrDefault(base)
    }

    suspend fun forecast(place: Place): Forecast {
        val url = "https://api.open-meteo.com/v1/forecast?${coords(place)}" +
            "&current=${currentVars.joinToString(",")}" +
            "&hourly=${hourlyVars.joinToString(",")}" +
            "&daily=${dailyVars.joinToString(",")}" +
            "&timezone=auto&forecast_days=10&forecast_hours=240&past_hours=24&wind_speed_unit=kmh"
        val text = get(url)
        val json = JSONObject(text)
        withContext(Dispatchers.IO) {
            File(cacheDir, place.key.replace(',', '_') + ".json").writeText(text)
        }
        return ForecastParser.forecast(place, json, System.currentTimeMillis(), fromCache = false)
    }

    // ---------------------------------------------------------------- tutte le fonti (ensemble)

    private val ensVars = EnsembleParser.VARS

    private fun ensFile(place: Place, kind: String) = File(cacheDir, place.key.replace(',', '_') + "_$kind.json")

    fun cachedEnsemble(place: Place, zone: String): Ensemble? = runCatching {
        val m = ensFile(place, "models").takeIf { it.exists() } ?: return null
        EnsembleParser.parse(m.readText(), ensFile(place, "metno").takeIf { it.exists() }?.readText(), zone, m.lastModified())
    }.getOrNull()

    suspend fun ensemble(place: Place, zone: String): Ensemble = coroutineScope {
        val modelsUrl = "https://api.open-meteo.com/v1/forecast?${coords(place)}" +
            "&hourly=${ensVars.joinToString(",")}&models=${Sources.MODELS.joinToString(",") { it.id }}" +
            "&timezone=auto&forecast_days=10&forecast_hours=240&past_hours=24&wind_speed_unit=kmh"
        val metnoUrl = "https://api.met.no/weatherapi/locationforecast/2.0/compact?" +
            "lat=%.4f&lon=%.4f".format(Locale.US, place.lat, place.lon)
        val models = async { get(modelsUrl) }
        val metno = async { runCatching { get(metnoUrl) }.getOrNull() }
        val mText = models.await()
        val nText = metno.await()
        withContext(Dispatchers.IO) {
            ensFile(place, "models").writeText(mText)
            nText?.let { ensFile(place, "metno").writeText(it) }
        }
        EnsembleParser.parse(mText, nText, zone, System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- versione leggera per widget e avvisi

    private val bgHourly = listOf(
        "temperature_2m", "relative_humidity_2m", "dew_point_2m", "apparent_temperature", "precipitation_probability",
        "precipitation", "weather_code", "pressure_msl", "cloud_cover", "wind_speed_10m", "wind_direction_10m",
        "wind_gusts_10m", "is_day",
    )
    private val bgDaily = listOf("weather_code", "temperature_2m_max", "temperature_2m_min", "precipitation_sum", "precipitation_probability_max", "wind_gusts_10m_max")

    /** Scarica 60 ore, 7 giorni e poche variabili: gira ogni ora in background, quindi deve consumare pochi dati. */
    suspend fun background(place: Place, source: String): Forecast {
        val range = "&timezone=auto&forecast_days=7&forecast_hours=60&past_hours=24&wind_speed_unit=kmh"
        val text = get(
            "https://api.open-meteo.com/v1/forecast?${coords(place)}&current=temperature_2m,apparent_temperature,is_day,weather_code" +
                "&hourly=${bgHourly.joinToString(",")}&daily=${bgDaily.joinToString(",")}$range"
        )
        val base = ForecastParser.forecast(place, JSONObject(text), System.currentTimeMillis(), fromCache = false)
        val models = if (source == Blend.BEST) null else runCatching {
            get(
                "https://api.open-meteo.com/v1/forecast?${coords(place)}&hourly=${ensVars.joinToString(",")}" +
                    "&models=${Sources.MODELS.joinToString(",") { it.id }}$range"
            )
        }.getOrNull()
        val metno = if (source != Blend.CONSENSUS && source != Sources.METNO) null else runCatching {
            get("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f".format(Locale.US, place.lat, place.lon))
        }.getOrNull()
        withContext(Dispatchers.IO) {
            // Prima le fonti, per ultima la base: la sua data dice quanto è fresco l'insieme.
            listOf("bgmodels" to models, "bgmetno" to metno).forEach { (kind, t) ->
                if (t != null) ensFile(place, kind).writeText(t) else ensFile(place, kind).delete()
            }
            ensFile(place, "bg").writeText(text)
        }
        return blend(base, models, metno, source, cachedSkill(place))
    }

    /** L'ultima previsione salvata, dall'app o dal background: vince la più recente. */
    fun latestCached(place: Place, source: String): Forecast? {
        val bg = ensFile(place, "bg").takeIf { it.exists() }
        val full = cachedForecast(place)
        if (bg != null && bg.lastModified() > (full?.fetchedAtMillis ?: 0L)) runCatching {
            val base = ForecastParser.forecast(place, JSONObject(bg.readText()).also { check(near(it, place)) }, bg.lastModified(), fromCache = true)
            return blend(
                base, ensFile(place, "bgmodels").takeIf { it.exists() }?.readText(),
                ensFile(place, "bgmetno").takeIf { it.exists() }?.readText(), source, cachedSkill(place),
            )
        }
        val b = full ?: return null
        return cachedEnsemble(place, b.timezone)?.let { e -> runCatching { Blend.apply(b, e, source, cachedSkill(place)) }.getOrNull() } ?: b
    }

    private fun blend(base: Forecast, models: String?, metno: String?, source: String, skill: Skill?): Forecast =
        if (models == null) base else runCatching {
            Blend.apply(base, EnsembleParser.parse(models, metno, base.timezone, base.fetchedAtMillis), source, skill)
        }.getOrDefault(base)

    // ---------------------------------------------------------------- pagella delle fonti

    private val assets = context.assets
    private val skillDir = File(context.filesDir, "skill").apply { mkdirs() }
    private fun skillFile(place: Place) = File(skillDir, "%.2f_%.2f.json".format(Locale.US, place.lat, place.lon))

    /** Una pagella vecchia vale ancora qualcosa, ma non oltre due mesi: la stagione cambia. */
    fun cachedSkill(place: Place): Skill? = skillFile(place).takeIf { it.exists() && age(it) < 60 * DAY }?.let { f ->
        runCatching { JSONObject(f.readText()).optJSONObject("skill")?.let(Skill::fromJson) }.getOrNull()
    }

    private fun age(f: File) = System.currentTimeMillis() - f.lastModified()

    private fun pastUrl(st: Station, model: String, from: LocalDate, to: LocalDate) =
        "https://previous-runs-api.open-meteo.com/v1/forecast?" +
            "latitude=%.3f&longitude=%.3f&elevation=%.0f".format(Locale.US, st.lat, st.lon, st.elevation) +
            "&hourly=temperature_2m_previous_day1,wind_speed_10m_previous_day1" +
            "&models=$model&start_date=$from&end_date=$to&timezone=GMT&wind_speed_unit=kmh"

    /**
     * Confronta le previsioni passate delle fonti con l'aeroporto più vicino. Si rifà una volta a settimana;
     * null se non c'è una stazione adatta. In caso di errore di rete resta la pagella precedente.
     */
    suspend fun skill(place: Place, elevation: Double?): Skill? {
        val file = skillFile(place)
        if (file.exists() && age(file) < 7 * DAY) return cachedSkill(place)
        // Se l'ultimo tentativo è fallito da poco non si insiste: è un servizio gratuito e condiviso.
        val attempt = File(skillDir, file.name + ".tentativo")
        if (attempt.exists() && age(attempt) < 3 * 3600_000L) return cachedSkill(place)
        withContext(Dispatchers.IO) { attempt.writeText("") }
        val near = withContext(Dispatchers.IO) {
            val all = SkillStats.parseStations(assets.open("stations.csv").bufferedReader().use { it.readText() })
            SkillStats.nearest(all, place.lat, place.lon, elevation).take(3)
        }
        val to = LocalDate.now(ZoneOffset.UTC)
        val from = to.minusDays(SkillStats.DAYS.toLong())
        for ((st, km) in near) {
            val csv = get(
                "https://mesonet.agron.iastate.edu/cgi-bin/request/asos.py?station=${st.id}&data=tmpf,sknt" +
                    "&sts=${from}T00:00Z&ets=${to}T23:59Z&tz=UTC&format=onlycomma&missing=empty"
            )
            val obs = SkillStats.parseObservations(csv)
            if (obs.values.count { it.temp != null } < SkillStats.DAYS * 24 / 2) continue // stazione che trasmette poco
            // Una fonte alla volta: l'archivio è lento e tutte insieme spesso non rispondono in tempo.
            var time = emptyList<LocalDateTime>()
            val past = ArrayList<SkillStats.Past>()
            for (src in Sources.MODELS) {
                val part = runCatching { get(pastUrl(st, src.id, from, to), timeoutMs = 45_000) }
                    .recoverCatching { delay(4000); get(pastUrl(st, src.id, from, to), timeoutMs = 45_000) }.getOrNull() ?: continue
                val (t, list) = runCatching { SkillStats.parsePast(part, src.id) }.getOrNull() ?: continue
                if (time.isEmpty()) time = t
                if (t == time) past += list
                delay(300)
            }
            // Troppe risposte mancanti: meglio riprovare la prossima volta che dare una pagella parziale.
            if (past.size < Sources.MODELS.size - 3) throw IOException("Archivio delle previsioni non disponibile")
            val s = withContext(Dispatchers.Default) { SkillStats.compute(st, km, obs, time, past) } ?: continue
            withContext(Dispatchers.IO) { file.writeText(JSONObject().put("skill", s.toJson()).toString()) }
            return s
        }
        // Nessuna stazione utile: lo si segna per non riprovare ogni volta.
        withContext(Dispatchers.IO) { file.writeText("{}") }
        return null
    }

    // ---------------------------------------------------------------- com'è andata ieri

    /** Una volta al giorno; null se vicino non c'è un aeroporto che trasmette o se l'archivio non ha ancora tutto. */
    suspend fun yesterday(place: Place, elevation: Double?, timezone: String, skill: Skill?): Yesterday? {
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
        val now = LocalDateTime.now(zone)
        val date = now.toLocalDate().minusDays(1)
        val file = File(skillDir, "ieri_" + skillFile(place).name)
        if (file.exists()) runCatching {
            val o = JSONObject(file.readText())
            // Un tentativo a vuoto si ripete dopo tre ore: l'archivio delle previsioni può arrivare più tardi.
            if (o.optString("for") == date.toString() && (o.has("ieri") || age(file) < 3 * 3600_000L)) return o.optJSONObject("ieri")?.let(Yesterday::fromJson)
        }
        if (now.hour < 2) return null // gli ultimi bollettini della sera possono tardare
        withContext(Dispatchers.IO) { file.writeText(JSONObject().put("for", date.toString()).toString()) }
        val from = date.minusDays(1); val to = date.plusDays(1)
        val near = withContext(Dispatchers.IO) {
            SkillStats.nearest(SkillStats.parseStations(assets.open("stations.csv").bufferedReader().use { it.readText() }), place.lat, place.lon, elevation).take(3)
        }
        for ((st, km) in near) {
            val real = Yesterday.real(
                get("https://mesonet.agron.iastate.edu/cgi-bin/request/asos.py?station=${st.id}&data=tmpf,sknt,wxcodes&sts=${from}T00:00Z&ets=${to}T23:59Z&tz=UTC&format=onlycomma&missing=empty"),
                date, zone,
            ) ?: continue
            val url = "https://previous-runs-api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&elevation=%.0f".format(Locale.US, st.lat, st.lon, st.elevation) +
                "&hourly=temperature_2m_previous_day1,precipitation_previous_day1&models=${Sources.MODELS.joinToString(",") { it.id }}&start_date=$from&end_date=$to&timezone=GMT"
            val said = Yesterday.said(get(url, timeoutMs = 45_000), date, zone, skill) ?: return null
            val y = Yesterday(date, st.name, km, said, real)
            withContext(Dispatchers.IO) { file.writeText(JSONObject().put("for", date.toString()).put("ieri", y.toJson()).toString()) }
            return y
        }
        return null
    }

    // ---------------------------------------------------------------- clima (ultimi 30 anni)

    private val climateDir = File(context.filesDir, "climate").apply { mkdirs() }
    private fun climateFile(place: Place) = File(climateDir, "%.2f_%.2f.json".format(Locale.US, place.lat, place.lon))

    /** Clima dall'archivio ERA5 di Open-Meteo: si scarica una volta e resta salvato (cambia solo a gennaio). */
    suspend fun climate(place: Place): Climate = withContext(Dispatchers.IO) {
        val toYear = LocalDate.now().year - 1
        val f = climateFile(place)
        if (f.exists()) runCatching { readClimate(JSONObject(f.readText())) }.getOrNull()
            ?.takeIf { it.toYear == toYear }?.let { return@withContext it }
        val fromYear = toYear - 29
        val url = "https://archive-api.open-meteo.com/v1/archive?${coords(place)}" +
            "&start_date=$fromYear-01-01&end_date=$toYear-12-31" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&timezone=auto"
        val d = JSONObject(get(url)).getJSONObject("daily")
        val c = ClimateStats.compute(
            d.getJSONArray("time").strings().map { LocalDate.parse(it) },
            d.getJSONArray("temperature_2m_max").doubles(),
            d.getJSONArray("temperature_2m_min").doubles(),
            d.getJSONArray("precipitation_sum").doubles(),
        )
        f.writeText(writeClimate(c).toString())
        c
    }

    private fun writeClimate(c: Climate): JSONObject {
        val arr = JSONArray()
        c.days.forEach { d ->
            arr.put(
                if (d == null) JSONObject.NULL else JSONArray(
                    listOf(
                        d.tmaxMean, d.tminMean, d.tmaxP10, d.tmaxP90, d.tminP10, d.tminP90,
                        d.recordMax, d.recordMaxYear.toDouble(), d.recordMin, d.recordMinYear.toDouble(), d.precipMean, d.wetPct,
                    ).map { Math.round(it * 100) / 100.0 }
                )
            )
        }
        return JSONObject().put("from", c.fromYear).put("to", c.toYear).put("days", arr)
    }

    private fun readClimate(o: JSONObject): Climate {
        val arr = o.getJSONArray("days")
        val days = (0 until arr.length()).map { i ->
            val a = arr.optJSONArray(i) ?: return@map null
            fun v(k: Int) = a.getDouble(k)
            ClimateDay(v(0), v(1), v(2), v(3), v(4), v(5), v(6), v(7).toInt(), v(8), v(9).toInt(), v(10), v(11))
        }
        return Climate(o.getInt("from"), o.getInt("to"), days)
    }

    // ---------------------------------------------------------------- archivio dal 1940

    private val archiveDir = File(context.filesDir, "archive").apply { mkdirs() }
    private fun archiveFile(place: Place) = File(archiveDir, "${spot(place)}.bin")

    suspend fun cachedArchive(place: Place): Archive? = withContext(Dispatchers.IO) {
        archiveFile(place).takeIf { it.exists() }?.let { f -> runCatching { Archive.fromBytes(f.readBytes()) }.getOrNull() }
    }

    /**
     * Temperature di ogni giorno dal 1940. Tutta la serie vale circa 450 richieste delle 10.000 al giorno del servizio gratuito
     * (due sole variabili per restare sotto le 600 al minuto), quindi si scarica una volta e resta salvata: poi si chiedono solo
     * gli ultimi mesi, che l'archivio può ancora correggere.
     */
    suspend fun archive(place: Place, saved: Archive?): Archive {
        val f = archiveFile(place)
        val to = LocalDate.now(ZoneOffset.UTC).minusDays(1)
        if (saved != null && (saved.end >= to || (f.exists() && age(f) < 6 * 3600_000L))) return saved
        val from = saved?.end?.minusDays(120) ?: LocalDate.of(Archive.FROM, 1, 1)
        val text = get(
            "https://archive-api.open-meteo.com/v1/archive?${coords(place)}&start_date=$from&end_date=$to&daily=temperature_2m_max,temperature_2m_min&timezone=auto",
            timeoutMs = 60_000, gzip = true,
        )
        return withContext(Dispatchers.IO) {
            val d = JSONObject(text).getJSONObject("daily")
            val got = Archive.of(from, d.getJSONArray("temperature_2m_max").doubles(), d.getJSONArray("temperature_2m_min").doubles())
            val all = if (saved == null) got ?: throw IOException("Archivio vuoto") else got?.let(saved::merge) ?: saved
            // Si scrive a parte e poi si sostituisce: se l'app si chiude a metà, il file buono resta.
            val tmp = File(archiveDir, "nuovo.tmp")
            tmp.writeBytes(all.toBytes())
            tmp.renameTo(f)
            archiveDir.listFiles()?.filter { it.name.endsWith(".bin") }?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
            all
        }
    }

    // ---------------------------------------------------------------- qualità dell'aria

    suspend fun airQuality(place: Place): AirQuality {
        val vars = "european_aqi,pm10,pm2_5,nitrogen_dioxide,ozone,sulphur_dioxide,carbon_monoxide," +
            "alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen"
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?${coords(place)}" +
            "&current=$vars&hourly=european_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,${Pollen.values().joinToString(",") { it.key }}&timezone=auto&forecast_days=4"
        val json = JSONObject(get(url))
        val cur = json.getJSONObject("current")
        val curMap = mutableMapOf<String, Double?>()
        cur.keys().forEach { k -> if (k != "time" && k != "interval") curMap[k] = cur.optDoubleOrNull(k) }
        return AirQuality(curMap, json.optJSONObject("hourly")?.let { ForecastParser.hourly(it) })
    }

    // ---------------------------------------------------------------- mare e neve, per "Quando mi conviene?"

    /** Cambiano piano: quello che si è scaricato vale tre ore, e senza rete un giorno. */
    private suspend fun slow(name: String, url: String): JSONObject {
        val f = File(cacheDir, name)
        fun age() = System.currentTimeMillis() - f.lastModified()
        if (f.exists() && age() < 3 * 3600_000L) runCatching { return JSONObject(f.readText()) }
        return try {
            val text = get(url)
            JSONObject(text).also { withContext(Dispatchers.IO) { f.writeText(text) } }
        } catch (e: IOException) {
            if (f.exists() && age() < DAY) JSONObject(f.readText()) else throw e
        }
    }

    // Le coordinate nel nome: "Posizione attuale" si sposta.
    private fun spot(p: Place) = "%.2f_%.2f".format(Locale.US, p.lat, p.lon)

    /** Onde e temperatura dell'acqua nel punto di mare più vicino; null lontano dal mare. */
    suspend fun sea(place: Place): Sea? = Sea.parse(
        place, slow("mare_${spot(place)}.json", "https://marine-api.open-meteo.com/v1/marine?${coords(place)}&hourly=${Sea.VARS.joinToString(",")}&forecast_days=7&timezone=auto"),
    )

    /** Solo quello che è già sul telefono, se non è più vecchio di un giorno. */
    private fun kept(name: String): JSONObject? = File(cacheDir, name).takeIf { it.exists() && age(it) < DAY }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
    fun cachedSea(place: Place): Sea? = kept("mare_${spot(place)}.json")?.let { Sea.parse(place, it) }
    fun cachedSnow(place: Place, altitude: Int?): Snow? = kept("neve_${spot(place)}_${altitude ?: "qui"}.json")?.let { Snow.parse(altitude, it) }

    suspend fun shore(place: Place): Shore = Shore.parse(
        slow("riva_${spot(place)}.json", "https://api.open-meteo.com/v1/forecast?${coords(place)}&hourly=${Shore.VARS.joinToString(",")}&forecast_days=7&timezone=auto"),
    )

    /** I prossimi giorni in un punto toccato sulla mappa, dallo stesso modello della mappa. */
    suspend fun point(lat: Double, lon: Double, layer: MapLayer): PointDays {
        val p = Place("", null, null, lat, lon)
        val o = if (layer.sea) slow("punto_mare_${spot(p)}.json", "https://marine-api.open-meteo.com/v1/marine?${coords(p)}&hourly=wave_height,sea_surface_temperature&forecast_days=6&timezone=auto")
        else slow(
            "punto_${spot(p)}.json",
            "https://api.open-meteo.com/v1/forecast?${coords(p)}&hourly=${MapLayer.values().filter { !it.sea }.joinToString(",") { it.value }}&models=${MapModel.ITALY.path}&forecast_days=4&timezone=auto",
        )
        return PointDays.parse(o, layer, LocalDateTime.now())
    }

    /** Il tempo sulla neve alla quota scelta, o a quella della località se [altitude] è null. */
    suspend fun snow(place: Place, altitude: Int?): Snow = Snow.parse(
        altitude, slow(
            "neve_${spot(place)}_${altitude ?: "qui"}.json",
            "https://api.open-meteo.com/v1/forecast?${coords(place)}&hourly=${Snow.VARS.joinToString(",")}&models=${Snow.MODELS.joinToString(",")}" +
                (altitude?.let { "&elevation=$it" } ?: "") + "&past_days=2&forecast_days=6&timezone=auto",
        ),
    )

    // ---------------------------------------------------------------- ricerca località

    suspend fun search(query: String): List<SearchHit> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        // "Reggio Emilia" è registrata come "Reggio nell'Emilia": se il nome intero non si trova, si cercano le prime
        // parole e si tengono i risultati che contengono anche le altre, nel nome o nella provincia.
        for (k in words.size downTo maxOf(1, words.size - 2)) {
            val name = words.take(k).joinToString(" ")
            if (name.length < 2) break
            val q = URLEncoder.encode(name, "UTF-8")
            val hits = GeoParser.parse(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=${if (k == words.size) 30 else 100}&language=it&format=json"), query, words.drop(k))
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }

    /** Tempo attuale di più località con una sola richiesta. */
    suspend fun briefs(places: List<Place>): Map<String, Brief> {
        if (places.isEmpty()) return emptyMap()
        val lat = places.joinToString(",") { "%.4f".format(Locale.US, it.lat) }
        val lon = places.joinToString(",") { "%.4f".format(Locale.US, it.lon) }
        return GeoParser.briefs(
            places,
            get(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day,wind_speed_10m,wind_gusts_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"
            ),
        )
    }

    // ---------------------------------------------------------------- HTTP

    private suspend fun get(url: String, timeoutMs: Int = 20_000, gzip: Boolean = false): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(3) { attempt ->
            var fatal = false
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = timeoutMs
                    setRequestProperty("User-Agent", "Cielo/${BuildConfig.VERSION_NAME} (app meteo Android)")
                    setRequestProperty("Accept-Encoding", if (gzip) "gzip" else "identity")
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.let { if (conn.contentEncoding == "gzip") GZIPInputStream(it) else it }?.bufferedReader()?.use { it.readText() } ?: ""
                conn.disconnect()
                if (code in 200..299) return@withContext body
                val reason = runCatching { JSONObject(body).optString("reason") }.getOrNull()
                last = IOException(reason?.takeIf { it.isNotBlank() } ?: "Errore del server ($code)")
                fatal = code in 400..499
            } catch (e: IOException) {
                last = e
            }
            if (fatal) throw last!!
            delay(800L * (attempt + 1))
        }
        throw last ?: IOException("Errore di rete")
    }

}

private const val DAY = 24 * 3600_000L

/** Lettura della risposta "previsioni" di Open-Meteo. */
object ForecastParser {
    fun forecast(place: Place, json: JSONObject, fetched: Long, fromCache: Boolean): Forecast {
        val cur = json.getJSONObject("current")
        val curMap = mutableMapOf<String, Double?>()
        cur.keys().forEach { k -> if (k != "time" && k != "interval") curMap[k] = cur.optDoubleOrNull(k) }
        val d = json.getJSONObject("daily")
        return Forecast(
            place = place,
            currentTime = LocalDateTime.parse(cur.getString("time")),
            current = curMap,
            hourly = hourly(json.getJSONObject("hourly")),
            daily = DailySeries(
                date = d.getJSONArray("time").strings().map { LocalDate.parse(it) },
                sunrise = d.optJSONArray("sunrise")?.strings()?.map { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: emptyList(),
                sunset = d.optJSONArray("sunset")?.strings()?.map { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: emptyList(),
                data = d.numericSeries(skip = setOf("time", "sunrise", "sunset")),
            ),
            elevation = json.optDoubleOrNull("elevation"),
            timezone = json.optString("timezone", ""),
            fetchedAtMillis = fetched,
            fromCache = fromCache,
        )
    }

    fun asGiven(h: JSONObject) = HourlySeries(h.getJSONArray("time").strings().map { LocalDateTime.parse(it) }, h.numericSeries(skip = setOf("time")))

    fun hourly(h: JSONObject): HourlySeries = HourlySeries(
        time = h.getJSONArray("time").strings().map { LocalDateTime.parse(it) },
        data = h.numericSeries(skip = setOf("time")).mapValues { (k, v) -> Hours.forward(k, v) },
    )
}

/**
 * Open-Meteo scrive alle 18 la pioggia caduta tra le 17 e le 18, MET Norway quella tra le 18 e le 19. Nell'app un'ora
 * vale sempre fino a quella dopo: senza spostarle, "pioggia dalle 18" sarebbe in ritardo di un'ora.
 */
object Hours {
    private val SUMS = listOf("precipitation", "rain", "showers", "snowfall")
    private val OVER = SUMS + listOf("weather_code", "wind_gusts_10m")

    /** [name] può finire con il nome del modello. L'ultima ora non ha un "dopo": le somme restano vuote, il resto si ripete. */
    fun forward(name: String, v: List<Double?>): List<Double?> =
        if (v.isEmpty() || OVER.none { name == it || name.startsWith(it + "_") }) v
        else v.drop(1) + (if (SUMS.any { name.startsWith(it) }) null else v.last())
}

/** Lettura della ricerca dei comuni e del tempo in breve. */
object GeoParser {
    /** Prima i risultati più probabili: conta la popolazione, con un vantaggio all'Italia e ai nomi identici. */
    fun parse(text: String, query: String, others: List<String> = emptyList()): List<SearchHit> {
        val arr = JSONObject(text).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            val name = o.getString("name")
            fun s(k: String) = o.optString(k).takeIf { it.isNotBlank() }
            val italy = o.optString("country_code") == "IT"
            val town = s("admin3")?.removePrefix("Comune di ")?.takeIf { italy && !it.equals(name, ignoreCase = true) }
            val detail = listOfNotNull(
                town?.let { "nel comune di $it" }, s("admin2")?.takeIf { it != name }, s("admin1")?.takeIf { it != name }, if (italy) null else s("country"),
            ).distinct().joinToString(", ")
            val rank = kotlin.math.log10(o.optDouble("population", 0.0).let { if (it.isNaN()) 0.0 else it } + 1) +
                (if (italy) 1.5 else 0.0) + (if (name.equals(query.trim(), ignoreCase = true)) 1.0 else 0.0) +
                (if (others.isNotEmpty() && others.all { name.contains(it, ignoreCase = true) }) 5.0 else 0.0)
            rank to SearchHit(Place(name, s("admin1"), s("country"), o.getDouble("latitude"), o.getDouble("longitude")), detail)
        }.sortedByDescending { it.first }.map { it.second }
            .filter { h -> others.all { "${h.place.name} ${h.detail}".contains(it, ignoreCase = true) } }.distinctBy { it.place.key }.take(12)
    }

    fun briefs(places: List<Place>, text: String): Map<String, Brief> {
        // Una sola località: oggetto; più località: elenco nello stesso ordine.
        val arr = if (text.trimStart().startsWith("[")) JSONArray(text) else JSONArray().put(JSONObject(text))
        return places.take(arr.length()).mapIndexed { i, p ->
            val o = arr.getJSONObject(i)
            val c = o.getJSONObject("current")
            val d = o.optJSONObject("daily")
            p.key to Brief(
                c.optDoubleOrNull("temperature_2m"), c.optDoubleOrNull("weather_code")?.toInt(), c.optInt("is_day", 1) == 1,
                d?.optJSONArray("temperature_2m_max")?.doubles()?.firstOrNull(), d?.optJSONArray("temperature_2m_min")?.doubles()?.firstOrNull(),
                c.optDoubleOrNull("wind_speed_10m"), c.optDoubleOrNull("wind_gusts_10m"),
            )
        }.toMap()
    }
}

/** Lettura delle risposte di Open-Meteo (più modelli) e MET Norway in un [Ensemble]. */
object EnsembleParser {
    val VARS = listOf(
        "temperature_2m", "dew_point_2m", "relative_humidity_2m", "precipitation", "wind_speed_10m",
        "wind_gusts_10m", "wind_direction_10m", "cloud_cover", "pressure_msl", "weather_code",
    )
    private val ensVars = VARS

    fun parse(modelsText: String, metnoText: String?, zone: String, fetched: Long, nowOverride: LocalDateTime? = null): Ensemble {
        val h = JSONObject(modelsText).getJSONObject("hourly")
        val time = h.getJSONArray("time").strings().map { LocalDateTime.parse(it) }
        val zoneId = runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault())
        val now = nowOverride ?: LocalDateTime.now(zoneId)
        val members = ArrayList<Member>()
        for (src in Sources.MODELS) {
            val limit = src.maxHours?.let { now.plusHours(it.toLong()) }
            val data = ensVars.associateWith { v ->
                val arr = h.optJSONArray("${v}_${src.id}")?.doubles()?.let { Hours.forward(v, it) } ?: List(time.size) { null }
                if (limit == null) arr else arr.mapIndexed { i, x -> if (time[i].isAfter(limit)) null else x }
            }
            if (data["temperature_2m"]!!.any { it != null }) members += Member(src, data)
        }
        metnoText?.let { t -> runCatching { parseMetno(t, time, zoneId) }.getOrNull()?.let { members += it } }
        return Ensemble(time, members, fetched)
    }

    /** MET Norway (yr.no): orari per ~2,5 giorni, poi ogni 6 ore. Orari in UTC, vento in m/s. */
    fun parseMetno(text: String, grid: List<LocalDateTime>, zone: ZoneId): Member? {
        val ts = JSONObject(text).getJSONObject("properties").getJSONArray("timeseries")
        val index = HashMap<LocalDateTime, Int>().apply { grid.forEachIndexed { i, t -> put(t, i) } }
        val cols = ensVars.associateWith { MutableList<Double?>(grid.size) { null } }
        for (k in 0 until ts.length()) {
            val e = ts.getJSONObject(k)
            val local = Instant.parse(e.getString("time")).atZone(zone).toLocalDateTime()
            val i = index[local] ?: continue
            val data = e.getJSONObject("data")
            val inst = data.getJSONObject("instant").getJSONObject("details")
            val t = inst.optDoubleOrNull("air_temperature") ?: continue
            val rh = inst.optDoubleOrNull("relative_humidity")
            cols["temperature_2m"]!![i] = t
            cols["relative_humidity_2m"]!![i] = rh
            cols["dew_point_2m"]!![i] = inst.optDoubleOrNull("dew_point_temperature") ?: rh?.let { Blend.dewPoint(t, it) }
            cols["cloud_cover"]!![i] = inst.optDoubleOrNull("cloud_area_fraction")
            cols["pressure_msl"]!![i] = inst.optDoubleOrNull("air_pressure_at_sea_level")
            cols["wind_speed_10m"]!![i] = inst.optDoubleOrNull("wind_speed")?.times(3.6)
            cols["wind_gusts_10m"]!![i] = inst.optDoubleOrNull("wind_speed_of_gust")?.times(3.6)
            cols["wind_direction_10m"]!![i] = inst.optDoubleOrNull("wind_from_direction")
            data.optJSONObject("next_1_hours")?.let { n1 ->
                cols["precipitation"]!![i] = n1.optJSONObject("details")?.optDoubleOrNull("precipitation_amount")
                cols["weather_code"]!![i] = Blend.metnoCode(n1.optJSONObject("summary")?.optString("symbol_code"))?.toDouble()
            }
        }
        if (cols["temperature_2m"]!!.none { it != null }) return null
        return Member(Sources.byId(Sources.METNO)!!, cols)
    }
}

private fun JSONObject.numericSeries(skip: Set<String>): Map<String, List<Double?>> {
    val out = mutableMapOf<String, List<Double?>>()
    keys().forEach { k -> if (k !in skip) optJSONArray(k)?.let { out[k] = it.doubles() } }
    return out
}

private fun JSONObject.optDoubleOrNull(k: String): Double? =
    if (isNull(k) || !has(k)) null else optDouble(k).takeIf { !it.isNaN() }

private fun JSONArray.doubles(): List<Double?> =
    (0 until length()).map { if (isNull(it)) null else optDouble(it).takeIf { d -> !d.isNaN() } }

private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
