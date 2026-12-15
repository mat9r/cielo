package it.cielo.meteo.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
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
        if (f.exists()) parseForecast(place, JSONObject(f.readText()), f.lastModified(), fromCache = true) else null
    } catch (e: Exception) {
        null
    }

    suspend fun forecast(place: Place): Forecast {
        val url = "https://api.open-meteo.com/v1/forecast?${coords(place)}" +
            "&current=${currentVars.joinToString(",")}" +
            "&hourly=${hourlyVars.joinToString(",")}" +
            "&daily=${dailyVars.joinToString(",")}" +
            "&timezone=auto&forecast_days=10&past_hours=6&wind_speed_unit=kmh"
        val text = get(url)
        val json = JSONObject(text)
        withContext(Dispatchers.IO) {
            File(cacheDir, place.key.replace(',', '_') + ".json").writeText(text)
        }
        return parseForecast(place, json, System.currentTimeMillis(), fromCache = false)
    }

    private fun parseForecast(place: Place, json: JSONObject, fetched: Long, fromCache: Boolean): Forecast {
        val cur = json.getJSONObject("current")
        val curMap = mutableMapOf<String, Double?>()
        cur.keys().forEach { k -> if (k != "time" && k != "interval") curMap[k] = cur.optDoubleOrNull(k) }
        val d = json.getJSONObject("daily")
        return Forecast(
            place = place,
            currentTime = LocalDateTime.parse(cur.getString("time")),
            current = curMap,
            hourly = parseHourly(json.getJSONObject("hourly")),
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

    // ---------------------------------------------------------------- confronto modelli

    suspend fun models(place: Place): ModelComparison {
        val models = WeatherModel.values()
        val url = "https://api.open-meteo.com/v1/forecast?${coords(place)}" +
            "&hourly=temperature_2m,precipitation&models=${models.joinToString(",") { it.apiName }}" +
            "&timezone=auto&forecast_days=7"
        val h = JSONObject(get(url)).getJSONObject("hourly")
        val time = h.getJSONArray("time").strings().map { LocalDateTime.parse(it) }
        val t = mutableMapOf<WeatherModel, List<Double?>>()
        val p = mutableMapOf<WeatherModel, List<Double?>>()
        for (m in models) {
            h.optJSONArray("temperature_2m_${m.apiName}")?.doubles()?.takeIf { l -> l.any { it != null } }?.let { t[m] = it }
            h.optJSONArray("precipitation_${m.apiName}")?.doubles()?.takeIf { l -> l.any { it != null } }?.let { p[m] = it }
        }
        return ModelComparison(time, t, p)
    }

    // ---------------------------------------------------------------- qualità dell'aria

    suspend fun airQuality(place: Place): AirQuality {
        val vars = "european_aqi,pm10,pm2_5,nitrogen_dioxide,ozone,sulphur_dioxide,carbon_monoxide," +
            "alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen"
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?${coords(place)}" +
            "&current=$vars&hourly=european_aqi,pm2_5,pm10,ozone,nitrogen_dioxide&timezone=auto&forecast_days=4"
        val json = JSONObject(get(url))
        val cur = json.getJSONObject("current")
        val curMap = mutableMapOf<String, Double?>()
        cur.keys().forEach { k -> if (k != "time" && k != "interval") curMap[k] = cur.optDoubleOrNull(k) }
        return AirQuality(curMap, json.optJSONObject("hourly")?.let { parseHourly(it) })
    }

    // ---------------------------------------------------------------- ricerca località

    suspend fun search(query: String): List<Place> {
        if (query.isBlank()) return emptyList()
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val json = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=12&language=it&format=json"))
        val arr = json.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Place(
                name = o.getString("name"),
                region = o.optString("admin1").takeIf { it.isNotBlank() },
                country = o.optString("country").takeIf { it.isNotBlank() },
                lat = o.getDouble("latitude"),
                lon = o.getDouble("longitude"),
            )
        }
    }

    // ---------------------------------------------------------------- HTTP

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(3) { attempt ->
            var fatal = false
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", "Cielo-Android/1.0")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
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

    // ---------------------------------------------------------------- parsing helpers

    private fun parseHourly(h: JSONObject): HourlySeries = HourlySeries(
        time = h.getJSONArray("time").strings().map { LocalDateTime.parse(it) },
        data = h.numericSeries(skip = setOf("time")),
    )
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
