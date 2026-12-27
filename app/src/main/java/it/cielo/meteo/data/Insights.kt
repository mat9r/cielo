package it.cielo.meteo.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Tipo di cielo, usato per icone e colori di sfondo. */
enum class Sky(val label: String) {
    /** Foschia: solo nella modalità Semplice, vedi [Scenes]. */
    MIST("foschia"),
    CLEAR("sereno"), PARTLY("poco nuvoloso"), CLOUDY("nuvoloso"), FOG("nebbia"),
    DRIZZLE("pioviggine"), RAIN("pioggia"), SNOW("neve"), STORM("temporale")
}

object WeatherCodes {
    /** Codici WMO restituiti da Open-Meteo. */
    fun describe(code: Int?): String = when (code) {
        0 -> "Sereno"
        1 -> "Prevalentemente sereno"
        2 -> "Parzialmente nuvoloso"
        3 -> "Coperto"
        45 -> "Nebbia"
        48 -> "Nebbia con brina"
        51 -> "Pioviggine debole"
        53 -> "Pioviggine"
        55 -> "Pioviggine intensa"
        56, 57 -> "Pioviggine gelata"
        61 -> "Pioggia debole"
        63 -> "Pioggia"
        65 -> "Pioggia forte"
        66, 67 -> "Pioggia gelata"
        71 -> "Neve debole"
        73 -> "Neve"
        75 -> "Neve forte"
        77 -> "Granelli di neve"
        80 -> "Rovesci deboli"
        81 -> "Rovesci"
        82 -> "Rovesci violenti"
        85 -> "Rovesci di neve"
        86 -> "Forti rovesci di neve"
        95 -> "Temporale"
        96, 99 -> "Temporale con grandine"
        else -> "—"
    }

    fun sky(code: Int?): Sky = when (code) {
        0, 1 -> Sky.CLEAR
        2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        51, 53, 55, 56, 57 -> Sky.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        95, 96, 99 -> Sky.STORM
        else -> Sky.CLOUDY
    }
}

enum class Level { GOOD, INFO, WARN, DANGER }

data class Insight(val icon: String, val text: String, val level: Level = Level.INFO)

private val itLocale = Locale.ITALIAN
private val hm = DateTimeFormatter.ofPattern("HH:mm")

fun dayName(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Oggi"
    today.plusDays(1) -> "Domani"
    else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, itLocale).replaceFirstChar { it.uppercase() } + " " + d.dayOfMonth
}

fun cardinal(deg: Double?): String {
    if (deg == null) return "–"
    val dirs = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO")
    return dirs[((deg / 22.5).roundToInt() % 16 + 16) % 16]
}

fun aqiLabel(eaqi: Double?): Pair<String, Level> = when {
    eaqi == null -> "n.d." to Level.INFO
    eaqi <= 20 -> "Ottima" to Level.GOOD
    eaqi <= 40 -> "Buona" to Level.GOOD
    eaqi <= 60 -> "Discreta" to Level.INFO
    eaqi <= 80 -> "Scadente" to Level.WARN
    eaqi <= 100 -> "Pessima" to Level.DANGER
    else -> "Molto pessima" to Level.DANGER
}

fun uvLabel(uv: Double?): Pair<String, Level> = when {
    uv == null -> "n.d." to Level.INFO
    uv < 3 -> "Basso" to Level.GOOD
    uv < 6 -> "Moderato" to Level.INFO
    uv < 8 -> "Alto" to Level.WARN
    uv < 11 -> "Molto alto" to Level.DANGER
    else -> "Estremo" to Level.DANGER
}

object Insights {

    /** Frase riassuntiva per il pubblico generale. */
    fun headline(f: Forecast, u: Units): String {
        val max = f.daily.at("temperature_2m_max", 0)
        val min = f.daily.at("temperature_2m_min", 0)
        val desc = Scenes(simple = true).day(f, 0).text.lowercase()
        return "Oggi $desc, tra ${u.t(min)} e ${u.t(max)}."
    }

    /** Come vestirsi, dalla minima e massima percepita. */
    fun clothes(lo: Double, hi: Double): String = when {
        lo < 0 -> "Molto freddo: piumino, guanti e cappello."
        lo < 7 -> "Freddo: cappotto pesante e sciarpa."
        lo < 13 -> "Fresco: serve una giacca."
        lo < 19 -> "Mite: basta una felpa o una giacca leggera."
        hi < 27 -> "Gradevole: maglietta, magari una felpa per la sera."
        hi < 33 -> "Caldo: vestiti leggeri e bevi spesso."
        else -> "Caldo intenso: evita il sole nelle ore centrali e bevi molto."
    }

    /** Consigli pratici in linguaggio semplice. */
    fun simple(f: Forecast, u: Units, air: AirQuality?, climate: Climate? = null): List<Insight> {
        val out = mutableListOf<Insight>()
        val h = f.hourly
        val i0 = f.nowIndex
        val next12 = (i0 until minOf(i0 + 12, h.time.size))

        // Pioggia / neve nelle prossime 12 ore
        val wetHour = next12.firstOrNull { h.isWet(it) }
        if (wetHour != null) {
            val snow = next12.any { (h.at("snowfall", it) ?: 0.0) > 0.1 }
            val start = h.time[wetHour]
            val total = next12.sumOf { h.at("precipitation", it) ?: 0.0 }
            val whenTxt = if (wetHour == i0) (if ((f.cur("weather_code") ?: 99.0) >= 51) "già in corso" else "in quest'ora") else "dalle ${start.format(hm)}"
            out += if (snow) Insight("❄️", "Neve probabile $whenTxt: attenzione alle strade.", Level.WARN)
            else if (total < 1) Insight("🌦️", "Possibile pioggia leggera $whenTxt: poche gocce, tieni l'ombrello a portata di mano.")
            else Insight("☔", "Pioggia probabile $whenTxt (circa %.0f mm): porta l'ombrello.".format(total), Level.WARN)
        } else if (next12.any { (h.at("precipitation_probability", it) ?: 0.0) >= 15 }) {
            out += Insight("🌂", "Pioggia poco probabile nelle prossime 12 ore.", Level.GOOD)
        } else {
            out += Insight("🌂", "Niente pioggia prevista nelle prossime 12 ore.", Level.GOOD)
        }

        // Temporali
        val storm = next12.any { (h.at("weather_code", it)?.toInt() ?: 0) >= 95 }
        if (storm) out += Insight("⛈️", "Possibili temporali: evita le attività all'aperto nelle ore più a rischio.", Level.DANGER)

        // Abbigliamento in base alla temperatura percepita
        val feels = next12.mapNotNull { h.at("apparent_temperature", it) }
        if (feels.isNotEmpty()) {
            val lo = feels.min()
            val hi = feels.max()
            val lvl = if (lo < 0 || hi >= 33) Level.WARN else Level.INFO
            out += Insight("🧥", "Percepita ${u.t(lo)}…${u.t(hi)}. ${clothes(lo, hi)}", lvl)
        }

        // Vento
        val gust = next12.mapNotNull { h.at("wind_gusts_10m", it) }.maxOrNull() ?: 0.0
        when {
            gust >= 75 -> out += Insight("🌬️", "Vento molto forte, raffiche fino a ${u.w(gust)}: fissa oggetti all'aperto.", Level.DANGER)
            gust >= 50 -> out += Insight("🌬️", "Giornata ventosa, raffiche fino a ${u.w(gust)}.", Level.WARN)
        }

        // UV
        val uvMax = f.daily.at("uv_index_max", 0)
        if (uvMax != null && uvMax >= 6) out += Insight("🧴", "UV ${uvLabel(uvMax).first.lowercase()} (%.0f): crema solare tra le 11 e le 16.".format(uvMax), Level.WARN)

        // Gelo e nebbia
        val minT = f.daily.at("temperature_2m_min", 1)
        if (minT != null && minT <= 0.5) out += Insight("🧊", "Stanotte possibile gelo (min ${u.t(minT)}): attenzione al ghiaccio.", Level.WARN)
        val fog = next12.firstOrNull { i -> h.at("weather_code", i)?.toInt().let { it == 45 || it == 48 } }
        if (fog != null) out += Insight("🌫️", "Nebbia ${if (fog == i0) "già adesso" else "dalle ${h.time[fog].format(hm)}"}: guida con prudenza.", Level.WARN)
        else if (next12.any { (h.at("visibility", it) ?: 99999.0) < 1000 }) out += Insight("🌫️", "Possibile nebbia: guida con prudenza.", Level.WARN)

        // Confronto con domani
        val todayMax = f.daily.at("temperature_2m_max", 0)
        val tomMax = f.daily.at("temperature_2m_max", 1)
        if (todayMax != null && tomMax != null) {
            val diff = tomMax - todayMax
            if (abs(diff) >= 3) {
                val word = if (diff > 0) "più caldo" else "più freddo"
                out += Insight("📅", "Domani $word di %.0f°.".format(abs(u.deltaT(diff))))
            }
        }

        // Rispetto alla norma (ultimi 30 anni)
        if (climate != null) {
            val devs = (1..minOf(5, f.daily.date.size - 1)).mapNotNull { k ->
                val n = climate.forDate(f.daily.date[k]) ?: return@mapNotNull null
                f.daily.at("temperature_2m_max", k)?.let { it - n.tmaxMean }
            }
            if (devs.size >= 3) {
                val avg = devs.average()
                if (abs(avg) >= 2) {
                    val word = if (avg > 0) "più caldi" else "più freddi"
                    out += Insight(if (avg > 0) "🔥" else "🥶", "I prossimi giorni saranno $word della media del periodo di circa %.0f°.".format(abs(u.deltaT(avg))),
                        if (abs(avg) >= 5) Level.WARN else Level.INFO)
                } else out += Insight("📊", "Temperature in linea con la media degli ultimi 30 anni.", Level.GOOD)
            }
        }

        // Aria
        air?.current?.get("european_aqi")?.let {
            val (label, lvl) = aqiLabel(it)
            out += Insight("🍃", "Qualità dell'aria: ${label.lowercase()}.", lvl)
        }
        return out
    }

    /** Analisi tecnica per utenti esperti. */
    fun pro(f: Forecast, u: Units, ens: Ensemble?, climate: Climate? = null): List<Insight> {
        val out = mutableListOf<Insight>()
        val h = f.hourly
        val i0 = f.nowIndex
        val n24 = (i0 until minOf(i0 + 24, h.time.size))

        // Massa d'aria
        val t850 = h.at("temperature_850hPa", i0)
        if (t850 != null) {
            val desc = when {
                t850 >= 24 -> "aria molto calda di origine subtropicale/africana"
                t850 >= 16 -> "aria calda"
                t850 >= 8 -> "aria mite"
                t850 >= 0 -> "aria fresca"
                t850 >= -5 -> "aria fredda: neve possibile a quote collinari con precipitazioni"
                else -> "aria molto fredda: neve possibile fino in pianura con precipitazioni"
            }
            out += Insight("🌡️", "T850 ${u.t1(t850)} → $desc.")
        }

        // Tendenza barica
        val p0 = h.at("pressure_msl", i0)
        val p3 = h.at("pressure_msl", (i0 - 3).coerceAtLeast(0))
        val p24 = n24.lastOrNull()?.let { h.at("pressure_msl", it) }
        if (p0 != null && p3 != null) {
            val d3 = p0 - p3
            val (txt, lvl) = when {
                d3 <= -3 -> "in rapido calo (%.1f hPa/3h): possibile peggioramento o vento in rinforzo" to Level.WARN
                d3 <= -1 -> "in calo (%.1f hPa/3h)" to Level.INFO
                d3 >= 3 -> "in rapido aumento (+%.1f hPa/3h): miglioramento con possibile vento" to Level.INFO
                d3 >= 1 -> "in aumento (+%.1f hPa/3h)" to Level.GOOD
                else -> "stazionaria (%.1f hPa/3h)" to Level.INFO
            }
            val fut = p24?.let { " Prossime 24h: %.0f hPa.".format(it) } ?: ""
            out += Insight("📉", "Pressione %.1f hPa, ".format(p0) + txt.format(d3) + "." + fut, lvl)
        }

        // Instabilità convettiva
        val capeMax = n24.mapNotNull { h.at("cape", it) }.maxOrNull()
        val liMin = n24.mapNotNull { h.at("lifted_index", it) }.minOrNull()
        if (capeMax != null) {
            val capeAt = n24.maxByOrNull { h.at("cape", it) ?: -1.0 }?.let { h.time[it].format(hm) } ?: ""
            val (txt, lvl) = when {
                capeMax >= 2000 && (liMin ?: 0.0) <= -4 -> "forte instabilità, temporali anche intensi possibili" to Level.DANGER
                capeMax >= 1000 && (liMin ?: 0.0) <= -2 -> "instabilità moderata, temporali possibili" to Level.WARN
                capeMax >= 300 -> "debole instabilità, rovesci isolati" to Level.INFO
                else -> "atmosfera stabile" to Level.GOOD
            }
            val li = liMin?.let { ", LI min %.1f".format(it) } ?: ""
            out += Insight("⚡", "CAPE max %.0f J/kg (ore $capeAt)$li: $txt.".format(capeMax), lvl)
        }

        // Zero termico e quota neve
        val fz = h.at("freezing_level_height", i0)
        if (fz != null) {
            val snow = (fz - 300).coerceAtLeast(0.0)
            val elev = f.elevation?.let { " (località a %.0f m)".format(it) } ?: ""
            out += Insight("🏔️", "Zero termico %.0f m, quota neve indicativa ~%.0f m$elev.".format(fz, snow))
        }

        // Nebbia: spread T - Td
        val t = f.cur("temperature_2m")
        val td = f.cur("dew_point_2m")
        val wind = f.cur("wind_speed_10m") ?: 0.0
        if (t != null && td != null) {
            val spread = t - td
            when {
                spread < 1.5 && wind < 8 -> out += Insight("🌫️", "Spread T–Td %.1f° con vento debole: condizioni favorevoli a nebbia/foschia.".format(u.deltaT(spread)), Level.WARN)
                spread > 15 -> out += Insight("🏜️", "Spread T–Td %.1f°: aria molto secca.".format(u.deltaT(spread)))
            }
        }

        // Vento in quota (utile per droni, parapendio, nautica)
        val w10 = h.at("wind_speed_10m", i0)
        val w120 = h.at("wind_speed_120m", i0)
        if (w10 != null && w120 != null && w120 - w10 >= 20) {
            out += Insight("🪁", "Forte gradiente verticale: ${u.w(w10)} a 10 m, ${u.w(w120)} a 120 m.", Level.WARN)
        }

        // Anomalia rispetto al clima 1996-2025
        if (climate != null) {
            val n = climate.forDate(f.currentTime.toLocalDate())
            val tmax = f.daily.at("temperature_2m_max", 0)
            if (n != null && tmax != null) {
                val d = tmax - n.tmaxMean
                val pos = when {
                    tmax > n.recordMax -> "oltre il record (${u.t1(n.recordMax)} nel ${n.recordMaxYear})"
                    tmax >= n.tmaxP90 -> "sopra il 90° percentile"
                    tmax <= n.tmaxP10 -> "sotto il 10° percentile"
                    else -> "entro la variabilità normale"
                }
                out += Insight("📊", "Tmax oggi ${u.t1(tmax)}: anomalia %+.1f° rispetto alla media ${climate.fromYear}-${climate.toYear} (${u.t1(n.tmaxMean)}), $pos.".format(u.deltaT(d)),
                    if (tmax > n.recordMax || tmax >= n.tmaxP90 || tmax <= n.tmaxP10) Level.WARN else Level.INFO)
            }
        }

        // Accordo tra modelli
        if (ens != null) confidence(ens, i0Time = f.currentTime)?.let { out += it }
        return out
    }

    /** Dispersione tra le fonti sulla temperatura a +24/+72h → affidabilità della previsione. */
    fun confidence(e: Ensemble, i0Time: java.time.LocalDateTime): Insight? {
        val start = e.time.indexOfFirst { !it.isBefore(i0Time.withMinute(0)) }.takeIf { it >= 0 } ?: return null
        fun spreadAt(i: Int): Pair<Double, Int>? {
            val v = e.values("temperature_2m", i)
            return Blend.stdDev(v)?.takeIf { v.size >= 3 }?.let { it to v.size }
        }
        val s24 = spreadAt(start + 24)
        val (s72, n72) = spreadAt(start + 72) ?: return null
        val (txt, lvl) = when {
            s72 < 1.2 -> "alta" to Level.GOOD
            s72 < 2.5 -> "media" to Level.INFO
            else -> "bassa" to Level.WARN
        }
        val a = s24?.let { "σ +24h %.1f° (${it.second} fonti), ".format(it.first) } ?: ""
        return Insight("🧮", "Affidabilità $txt: ${a}σ +72h %.1f° ($n72 fonti).".format(s72), lvl)
    }
}
