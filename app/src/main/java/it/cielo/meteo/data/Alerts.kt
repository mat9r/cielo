package it.cielo.meteo.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class AlertKind(val gapHours: Long) { RAIN(6), STORM(8), WIND(12), FROST(16), SOON(2), CIVIL(0), POLLEN(20), MAYBE(2), WAVES(0), SNOWFALL(0) }

/** Quali avvisi mandare e da quale soglia (sempre in °C, km/h e %, come i dati). */
data class AlertRules(
    val morning: Boolean = true,
    /** Ora del riepilogo, in minuti da mezzanotte. */
    val morningMinutes: Int = 7 * 60 + 30,
    val rain: Boolean = true,
    val rainProb: Int = 40,
    val storm: Boolean = true,
    val wind: Boolean = true,
    val windKmh: Int = 60,
    val frost: Boolean = true,
    val frostC: Int = 0,
    /** Pioggia in arrivo entro 45 minuti, dal radar. */
    val soon: Boolean = true,
    /** Anche quando è solo possibile: notifica silenziosa. */
    val maybe: Boolean = true,
    /** Allerte della Protezione Civile. */
    val civil: Boolean = true,
    val civilFrom: CivilLevel = CivilLevel.YELLOW,
    /** Pollini a cui si è allergici: vale solo se se ne è scelto almeno uno. */
    val pollen: Boolean = true,
    /** Onde da questa altezza in su, in centimetri, dove si va al mare. */
    val waves: Boolean = true,
    val waveCm: Int = 150,
    /** Neve in arrivo da questi centimetri in su, dove si va in montagna. */
    val snow: Boolean = true,
    val snowCm: Int = 20,
) {
    val anyAlert: Boolean get() = rain || storm || wind || frost || soon || civil || pollen || waves || snow
}

/** Le scelte già pronte per gli avvisi. Cambiano solo quali sono accesi: le soglie restano quelle dell'utente. */
enum class AlertPreset(val label: String, val about: String) {
    ESSENTIAL("Essenziali", "Allerte ufficiali, temporali, vento forte e pioggia vicina quando è probabile"),
    ALL("Tutti", "Anche pioggia nelle prossime ore, gelo, pollini, mare mosso e neve"),
    CUSTOM("Personalizzati", "Scegli tu quali e da quale soglia"),
    OFF("Nessuno", "Resta solo il riepilogo del mattino, se è acceso");

    fun apply(r: AlertRules): AlertRules = when (this) {
        ESSENTIAL -> flags(r, more = false).copy(civil = true, storm = true, wind = true, soon = true)
        ALL -> flags(r, more = true).copy(civil = true, storm = true, wind = true, soon = true)
        OFF -> flags(r, more = false).copy(civil = false, storm = false, wind = false, soon = false, maybe = r.maybe)
        CUSTOM -> r
    }

    private fun flags(r: AlertRules, more: Boolean) = r.copy(maybe = more, rain = more, frost = more, pollen = more, waves = more, snow = more)

    companion object {
        /** La scelta pronta che corrisponde agli avvisi accesi adesso. */
        fun of(r: AlertRules): AlertPreset = listOf(ESSENTIAL, ALL, OFF).firstOrNull { it.apply(r) == r } ?: CUSTOM
    }
}

/** [start] = quando comincia il fenomeno: serve a non ripetere lo stesso avviso ogni ora. */
data class WeatherAlert(val kind: AlertKind, val start: LocalDateTime, val title: String, val text: String)

/** Decide quali notifiche meteo mandare. Niente Android qui dentro, così si può provare con i test. */
object Alerts {
    private val hm = DateTimeFormatter.ofPattern("HH:mm")
    private val weekday = DateTimeFormatter.ofPattern("EEEE", Locale.ITALIAN)
    private val QUIET_FROM = LocalTime.of(22, 30)
    private val QUIET_TO = LocalTime.of(7, 0)

    /** Di notte si tace: se al mattino l'avviso vale ancora, arriva allora. */
    fun isQuiet(t: LocalTime): Boolean = t >= QUIET_FROM || t < QUIET_TO

    fun evaluate(f: Forecast, now: LocalDateTime, r: AlertRules, u: Units): List<WeatherAlert> {
        val h = f.hourly
        val i0 = h.time.indexOfLast { !it.isAfter(now) }
        if (i0 < 0) return emptyList()
        fun ahead(hours: Int) = i0 until minOf(i0 + hours + 1, h.time.size)
        fun whenTxt(i: Int) = if (i == i0) "in corso" else "dalle ${h.time[i].format(hm)}"
        val out = ArrayList<WeatherAlert>()

        val storm = if (r.storm) ahead(6).firstOrNull { (h.at("weather_code", it) ?: 0.0) >= 95 } else null
        if (storm != null) out += WeatherAlert(
            AlertKind.STORM, h.time[storm], "⛈️ Possibili temporali ${whenTxt(storm)}",
            "${f.place.name}: meglio evitare le attività all'aperto nelle ore a rischio.",
        )

        // Pioggia: solo se sta per arrivare, non se piove già. Il temporale la comprende.
        fun wet(i: Int) = h.isWet(i, r.rainProb.toDouble())
        if (r.rain && storm == null && !wet(i0)) ahead(3).firstOrNull { wet(it) }?.let { s ->
            var e = s
            while (e + 1 < h.time.size && wet(e + 1)) e++
            val mm = (s..e).sumOf { h.at("precipitation", it) ?: 0.0 }
            val snow = Sky.SNOW == WeatherCodes.sky(h.at("weather_code", s)?.toInt())
            val until = "fino alle ${h.time[e].plusHours(1).format(hm)} circa"
            val prob = "probabilità %.0f%%".format(h.at("precipitation_probability", s))
            out += if (snow) WeatherAlert(AlertKind.RAIN, h.time[s], "❄️ Neve in arrivo ${whenTxt(s)}", "${f.place.name}: $until, $prob. Attenzione alle strade.")
            else WeatherAlert(AlertKind.RAIN, h.time[s], "☔ Pioggia in arrivo ${whenTxt(s)}", "${f.place.name}: $until, circa ${"%.0f".format(mm.coerceAtLeast(1.0))} mm, $prob.")
        }

        if (r.wind) ahead(12).firstOrNull { (h.at("wind_gusts_10m", it) ?: 0.0) >= r.windKmh }?.let { s ->
            val top = ahead(12).maxOf { h.at("wind_gusts_10m", it) ?: 0.0 }
            out += WeatherAlert(
                AlertKind.WIND, h.time[s], "🌬️ Vento forte ${whenTxt(s)}",
                "${f.place.name}: raffiche fino a ${u.w(top)}. Fissa ciò che può volare via.",
            )
        }

        // Gelo: si avvisa la sera per la notte.
        if (r.frost && now.hour >= 17) {
            val night = ahead(15)
            val low = night.filter { h.at("temperature_2m", it) != null }.minByOrNull { h.at("temperature_2m", it)!! }
            val min = low?.let { h.at("temperature_2m", it) }
            if (low != null && min != null && min <= r.frostC) out += WeatherAlert(
                AlertKind.FROST, h.time[low], "🧊 Stanotte rischio gelo",
                "${f.place.name}: minima ${u.t(min)} verso le ${h.time[low].format(hm)}. Proteggi le piante e occhio al ghiaccio sulle strade.",
            )
        }
        return out
    }

    /** Toglie gli avvisi già mandati per lo stesso fenomeno. [sent] = inizio dell'ultimo avviso per tipo. */
    fun onlyNew(alerts: List<WeatherAlert>, sent: Map<AlertKind, LocalDateTime>): List<WeatherAlert> = alerts.filter { a ->
        val last = sent[a.kind]
        last == null || Duration.between(last, a.start).abs().toHours() >= a.kind.gapHours
    }

    /** Se si è già avvisato che sta per piovere, "possibile pioggia" non aggiunge niente; il contrario invece sì. */
    fun newRain(a: WeatherAlert, sent: Map<AlertKind, LocalDateTime>, r: AlertRules): Boolean {
        if (!r.soon || a.kind == AlertKind.MAYBE && !r.maybe) return false
        val soon = sent[AlertKind.SOON]
        if (a.kind == AlertKind.MAYBE && soon != null && Duration.between(soon, a.start).abs().toHours() < AlertKind.SOON.gapHours) return false
        return onlyNew(listOf(a), sent).isNotEmpty()
    }

    fun soon(p: Place, frame: Long, a: Nowcast.Arrival, now: Long, at: LocalDateTime): WeatherAlert {
        val min = ((frame + a.minutes * 60_000L - now) / 60_000L).toInt()
        val title = if (!a.sure) "🌦️ Possibile pioggia tra poco" else if (min < 5) "🌧️ Sta per piovere" else "🌧️ Pioggia tra circa ${(min + 2) / 5 * 5} minuti"
        return WeatherAlert(if (a.sure) AlertKind.SOON else AlertKind.MAYBE, at, title, "${p.name}: ${RadarText.soon(frame, a, now)} Calcolata dal radar della Protezione Civile.")
    }

    fun civil(p: Place, info: CivilInfo, days: List<CivilDay>, now: LocalDateTime): WeatherAlert {
        val part = info.copy(today = info.today?.takeIf { it in days }, tomorrow = info.tomorrow?.takeIf { it in days })
        return WeatherAlert(
            AlertKind.CIVIL, now, "${days.maxOf { it.level }.dot} ${CivilText.title(part)}",
            "${p.name}, zona ${info.zone}. ${CivilText.risks(part)} Bollettino della Protezione Civile: segui le indicazioni del tuo Comune.",
        )
    }

    /** "Oggi", "Domani", "Domenica", oppure "Da domani a lunedì". */
    private fun days(l: List<LocalDate>, today: LocalDate): String {
        fun name(d: LocalDate) = when (d) { today -> "oggi"; today.plusDays(1) -> "domani"; else -> d.format(weekday) }
        return (if (l.size == 1) name(l[0]) else "da ${name(l.first())} a ${name(l.last())}").replaceFirstChar { it.uppercase() }
    }

    /** I primi giorni di fila che contano, senza quelli di cui si è già parlato ([sent] = l'ultimo). */
    private fun <T> run(all: List<T>, date: (T) -> LocalDate, sent: LocalDate?, today: LocalDate, ahead: Long, ok: (T) -> Boolean): List<T> =
        all.filter { date(it) <= today.plusDays(ahead) && (sent == null || date(it) > sent) }.dropWhile { !ok(it) }.takeWhile(ok)

    /**
     * Onde alte oggi o domani. Si ragiona a giorni: [WeatherAlert.start] è l'ultimo giorno detto, così lo stesso mare non
     * si annuncia due volte ma se dura di più lo si dice.
     */
    fun waves(p: Place, s: Sea, now: LocalDateTime, r: AlertRules, sent: LocalDate?): WeatherAlert? {
        val l = run(s.days(now), { it.date }, sent, now.toLocalDate(), 1) { (it.wave ?: 0.0) * 100 >= r.waveCm }
        val top = l.maxByOrNull { it.wave!! } ?: return null
        val at = top.at!!
        val peak = if (at == now) "Il momento peggiore è adesso" else "Il momento peggiore è ${if (l.size > 1) at.format(weekday) + " " else ""}verso le ${at.format(hm)}"
        return WeatherAlert(
            AlertKind.WAVES, l.last().date.atStartOfDay(), "🌊 ${days(l.map { it.date }, now.toLocalDate())} onde fino a ${Moments.metres(top.wave!!)}",
            "${p.name}: mare ${Sea.words(top.wave)}. $peak.",
        )
    }

    /** Neve in arrivo entro dopodomani: si sommano i giorni di fila in cui nevica, facendo la media dei modelli. */
    fun snowfall(p: Place, s: Snow, now: LocalDateTime, r: AlertRules, u: Units, sent: LocalDate?): WeatherAlert? {
        val l = run(s.days(now), { it.date }, sent, now.toLocalDate(), 2) { d -> d.fall?.let { (it.first + it.second) / 2 >= 1 } == true }
        val lo = l.sumOf { it.fall!!.first }; val hi = l.sumOf { it.fall!!.second }
        if (l.isEmpty() || (lo + hi) / 2 < r.snowCm) return null
        val a = Math.round(lo); val b = Math.round(hi)
        val min = l.mapNotNull { it.min }.minOrNull()
        return WeatherAlert(
            AlertKind.SNOWFALL, l.last().date.atStartOfDay(), "🌨️ ${days(l.map { it.date }, now.toLocalDate())} ${if (a == b) "circa $a" else "da $a a $b"} cm di neve",
            "${p.name}, a ${s.altitude} m" + (min?.let { ": temperatura fino a ${u.t(it)}" } ?: "") + ". Controlla strade e bollettino valanghe prima di partire.",
        )
    }

    /** Riepilogo del mattino: titolo e testo. */
    fun morning(f: Forecast, now: LocalDateTime, u: Units, simple: Boolean = false): Pair<String, String>? {
        val h = f.hourly
        val day = f.daily.date.indexOf(now.toLocalDate())
        val rest = h.time.indices.filter { h.time[it].toLocalDate() == now.toLocalDate() && !h.time[it].isBefore(now.withMinute(0).withSecond(0).withNano(0)) }
        if (day < 0 || rest.isEmpty()) return null
        val desc = Scenes(simple).day(f, day).text.lowercase()
        val title = "${f.place.name}: ${u.t(f.daily.at("temperature_2m_min", day))} / ${u.t(f.daily.at("temperature_2m_max", day))}, $desc"

        val parts = ArrayList<String>()
        val wet = rest.filter { h.isWet(it) }
        parts += if (wet.isEmpty()) "Niente pioggia prevista." else {
            val snow = wet.count { WeatherCodes.sky(h.at("weather_code", it)?.toInt()) == Sky.SNOW } * 2 > wet.size
            val from = if (wet.first() == rest.first()) "già da ora" else "dalle ${h.time[wet.first()].format(hm)}"
            // ore separate da una pausa: si parla di "a tratti"
            val gaps = wet.last() - wet.first() + 1 > wet.size
            val to = h.time[wet.last()].plusHours(1).let { if (it.toLocalDate() != now.toLocalDate()) "a mezzanotte" else "alle ${it.format(hm)}" }
            "${if (snow) "Neve" else "Pioggia"} $from fino $to${if (gaps) ", a tratti" else ""}: " + if (snow) "attenzione alle strade." else "prendi l'ombrello."
        }
        if (rest.any { (h.at("weather_code", it) ?: 0.0) >= 95 }) parts += "Possibili temporali."
        val gust = rest.mapNotNull { h.at("wind_gusts_10m", it) }.maxOrNull() ?: 0.0
        if (gust >= 50) parts += "Raffiche fino a ${u.w(gust)}."
        val feels = rest.mapNotNull { h.at("apparent_temperature", it) }
        if (feels.isNotEmpty()) parts += Insights.clothes(feels.min(), feels.max())
        return title to parts.joinToString(" ")
    }
}

/**
 * Porta la previsione all'ora [now]: i dati "attuali" salvati ore fa vengono sostituiti
 * con quelli previsti per adesso, così il widget non mostra la temperatura di stamattina.
 */
fun Forecast.movedTo(now: LocalDateTime): Forecast {
    if (Duration.between(currentTime, now).toMinutes() < 60) return this
    val i = hourly.indexOf(now)
    val names = current.keys - Blend.DRY_CODE + listOf("temperature_2m", "apparent_temperature", "weather_code", "is_day")
    return copy(currentTime = now, current = names.associateWith { hourly.at(it, i) ?: current[it] })
}

/** Come [movedTo], ma per le schermate, dove il primo giorno dell'elenco è sempre "oggi": toglie anche i giorni passati. */
fun Forecast.asOf(now: LocalDateTime): Forecast {
    val gone = daily.date.count { it < now.toLocalDate() }
    if (gone >= daily.date.size || hourly.time.lastOrNull()?.isBefore(now) != false) return this // troppo vecchia: resta com'era
    val f = movedTo(now)
    return if (gone == 0) f else f.copy(currentTime = now, daily = daily.drop(gone), trust = trust.drop(gone))
}
