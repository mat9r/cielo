package it.cielo.meteo.data

/** Il tempo come lo racconta la modalità Semplice: oltre al cielo contano nebbia, foschia, vento e afa. */
data class Scene(val sky: Sky, val text: String, /** Va disegnato il vento accanto al cielo. */ val wind: Boolean = false)

/**
 * Sceglie il tipo di tempo da mostrare. Con [simple] falso (modalità Pro) resta la descrizione del codice WMO.
 *
 * Vento: "ventoso" da 30 km/h di media o 50 di raffica, "molto ventoso" da 50 e 75 (le stesse raffiche dei consigli).
 * Un giorno è ventoso se lo è per almeno quattro ore tra le 7 e le 22: una raffica isolata non basta.
 */
class Scenes(private val simple: Boolean) {

    fun now(f: Forecast): Scene {
        val h = f.hourly
        val i = f.nowIndex
        val code = f.cur("weather_code")?.toInt()
        if (!simple) return plain(code)
        // Le condizioni attuali vengono da un solo modello: sulla nebbia sbaglia più spesso dell'insieme delle fonti.
        val hour = h.at("weather_code", i)?.toInt()
        val c = if (f.sourceCount > 1 && (code.isFog() || (code.isDry() && hour.isFog()))) hour ?: code else code
        fun v(name: String) = f.cur(name) ?: h.at(name, i)
        return scene(c, (f.cur("is_day") ?: 1.0) > 0.5, h.mist(i), gale(v("wind_speed_10m"), v("wind_gusts_10m")), muggy(v("temperature_2m"), v("dew_point_2m")))
    }

    fun hour(f: Forecast, i: Int): Scene {
        val h = f.hourly
        val code = h.at("weather_code", i)?.toInt()
        if (!simple) return plain(code)
        return scene(code, (h.at("is_day", i) ?: 1.0) > 0.5, h.mist(i), h.gale(i), muggy(h.at("temperature_2m", i), h.at("dew_point_2m", i)))
    }

    /** [d] = posizione del giorno in [Forecast.daily]. */
    fun day(f: Forecast, d: Int): Scene {
        val code = f.daily.at("weather_code", d)?.toInt()
        val date = f.daily.date.getOrNull(d)
        if (!simple || date == null) return plain(code)
        val h = f.hourly
        val hrs = h.time.indices.filter { h.time[it].toLocalDate() == date && h.time[it].hour in 7..22 }
        val gales = hrs.map { h.gale(it) }
        val gale = when {
            hrs.size < 8 -> f.daily.at("wind_gusts_10m_max", d).let { g -> if (g == null || g < 60) 0 else if (g < 85) 1 else 2 }
            gales.count { it == 2 } >= LONG -> 2
            gales.count { it >= 1 } >= LONG -> 1
            else -> 0
        }
        val muggy = hrs.count { muggy(h.at("temperature_2m", it), h.at("dew_point_2m", it)) } >= LONG
        val s = scene(code, true, hrs.count { h.mist(it) } >= 6, gale, muggy)
        if (!code.isDry() || code.isFog()) return s
        // Poche ore di nebbia non fanno una giornata di nebbia, ma chi esce presto vuole saperlo.
        val fog = h.time.indices.filter { h.time[it].toLocalDate() == date && h.time[it].hour >= 5 && h.at("weather_code", it)?.toInt().isFog() }
        val early = fog.count { h.time[it].hour < 13 }
        val late = fog.count { h.time[it].hour >= 16 }
        return when {
            early >= 3 -> s.copy(sky = Sky.MIST, text = "Nebbia al mattino, poi ${s.text.lowercase()}")
            late >= 3 -> s.copy(text = "${s.text}, nebbia in serata")
            else -> s
        }
    }

    /** Senza i valori ora per ora, per l'elenco delle località. */
    fun brief(b: Brief): Scene = if (!simple) plain(b.code) else scene(b.code, b.isDay, false, gale(b.wind, b.gust), false)

    private fun scene(code: Int?, day: Boolean, mist: Boolean, gale: Int, muggy: Boolean): Scene {
        val sky = WeatherCodes.sky(code)
        val name = WeatherCodes.describe(code)
        if (code.isFog()) return Scene(sky, if (code == 48) name else "Nebbioso")
        if (!code.isDry()) return Scene(
            sky, when {
                gale == 0 -> name
                sky == Sky.SNOW && gale == 2 -> "Bufera di neve"
                gale == 2 -> "$name e vento forte"
                else -> "$name e vento"
            },
        )
        val base = when {
            code == null -> return Scene(sky, name)
            code <= 1 -> if (day) "Soleggiato" else "Sereno"
            else -> name
        }
        return when {
            gale == 2 -> Scene(sky, "$base e molto ventoso", wind = true)
            gale == 1 -> Scene(sky, "$base e ventoso", wind = true)
            mist -> Scene(Sky.MIST, if (code == 3) "Coperto con foschia" else "Foschia")
            muggy -> Scene(sky, "$base e afoso")
            else -> Scene(sky, base)
        }
    }

    private fun plain(code: Int?) = Scene(WeatherCodes.sky(code), WeatherCodes.describe(code))

    private fun HourlySeries.mist(i: Int) = (at("mist", i) ?: 0.0) > 0
    private fun HourlySeries.gale(i: Int) = gale(at("wind_speed_10m", i), at("wind_gusts_10m", i))
    private fun Int?.isFog() = this == 45 || this == 48
    private fun Int?.isDry() = this == null || this < 51

    private companion object {
        /** Ore che servono perché valga per tutta la giornata. */
        const val LONG = 4

        fun gale(wind: Double?, gust: Double?): Int = when {
            (wind ?: 0.0) >= 50 || (gust ?: 0.0) >= 75 -> 2
            (wind ?: 0.0) >= 30 || (gust ?: 0.0) >= 50 -> 1
            else -> 0
        }

        /** Afa: aria calda e così umida che il sudore non asciuga. */
        fun muggy(t: Double?, dew: Double?) = t != null && dew != null && t >= 27 && dew >= 20
    }
}
