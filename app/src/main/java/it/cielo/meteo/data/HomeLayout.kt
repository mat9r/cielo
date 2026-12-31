package it.cielo.meteo.data

import kotlin.math.hypot

/** Le pagine della modalità Pro: ognuna ha le sue schede. */
enum class ProTab(val label: String) { NOW("Adesso"), CHARTS("Grafici"), COMPARE("Confronti"), TABLES("Tabelle") }

/**
 * Le schede della schermata principale che si possono spostare o nascondere, nell'ordine di partenza.
 * [simple]: c'è nella modalità Semplice. [tab]: pagina della Pro in cui sta, null se non c'è. [half]: larga mezza schermata.
 */
enum class HomeCard(val label: String, val about: String, val simple: Boolean, val tab: ProTab?, val half: Boolean = false) {
    RAIN("Pioggia nelle prossime ore", "Solo se piove o sta per piovere", true, ProTab.NOW),
    ANALYSIS("Adesso in cifre", "Temperatura, cielo e pioggia", false, ProTab.NOW),
    PRO_HUMID("Umidità", "Percepita, rugiada, spread", false, ProTab.NOW, half = true),
    PRO_WIND("Vento", "A 10, 80 e 120 metri", false, ProTab.NOW, half = true),
    PRO_CLOUDS("Nubi", "Per livello, e visibilità", false, ProTab.NOW, half = true),
    PRO_PRESSURE("Pressione", "Valore e tendenza", false, ProTab.NOW, half = true),
    PRO_STORM("Temporali", "CAPE, CIN, Lifted Index", false, ProTab.NOW, half = true),
    PRO_UPPER("In quota", "Zero termico, 850 e 500 hPa", false, ProTab.NOW, half = true),
    BRIEF("In breve", "Il riassunto della giornata", true, null),
    WORDS("Analisi meteorologica", "La situazione spiegata a parole", false, ProTab.NOW),
    GROUND("Mare e neve", "Se hai scelto spiaggia o montagna", true, ProTab.NOW),
    HOURS("Prossime 24 ore", "Ora per ora", true, null),
    DAYS("Prossimi giorni", "Fino a 10 giorni", true, null),
    CH_TEMP("Grafico temperatura", "Con rugiada e percepita", false, ProTab.CHARTS),
    CH_RAIN("Grafico precipitazioni", "Millimetri e probabilità", false, ProTab.CHARTS),
    CH_PRESSURE("Grafico pressione", "Al livello del mare", false, ProTab.CHARTS),
    CH_WIND("Grafico vento", "Medio, raffiche e in quota", false, ProTab.CHARTS),
    CH_CLOUDS("Grafico nuvolosità", "Bassa, media e alta", false, ProTab.CHARTS),
    CH_STORM("Grafico convezione", "CAPE e Lifted Index", false, ProTab.CHARTS),
    CH_UPPER("Grafico quota", "Zero termico e 850 hPa", false, ProTab.CHARTS),
    SOURCES("Confronto tra le fonti", "Le previsioni dei vari modelli", false, ProTab.COMPARE),
    MOMENTS("Quando mi conviene?", "Le ore migliori per le tue attività", true, ProTab.NOW),
    YESTERDAY("Com'è andata ieri", "La previsione accanto alle misure", true, ProTab.COMPARE),
    SKILL("Pagella delle fonti", "Quanto sbagliano dalle tue parti", false, ProTab.COMPARE),
    CLIMATE("Rispetto alla norma", "Il confronto con gli ultimi 30 anni", true, ProTab.COMPARE),
    WIND("Vento", "Velocità, direzione e raffiche", true, null, half = true),
    HUMIDITY("Umidità", "E quanto si sente", true, null, half = true),
    UV("UV", "Quanto scotta il sole", true, null, half = true),
    AIR_NOW("Aria", "Indice di qualità", true, null, half = true),
    SUN("Sole", "Alba, tramonto e ore di luce", true, null, half = true),
    PRESSURE("Pressione", "Valore e tendenza", true, null, half = true),
    AIR("Aria e pollini", "Inquinanti e pollini", false, ProTab.NOW),
    POLLEN("Pollini", "Oggi e domani", true, null),
    PRO_DAYS("Tabella dei giorni", "Estremi, pioggia, raffiche e accordo", false, ProTab.TABLES),
    TABLE("Tabella oraria", "48 ore in cifre", false, ProTab.TABLES);

    /** Fatta soprattutto di un grafico, che si legge col dito. */
    val chart: Boolean get() = tab == ProTab.CHARTS || this == SOURCES || this == AIR

    companion object {
        fun of(pro: Boolean): List<HomeCard> = values().filter { if (pro) it.tab != null else it.simple }

        /** Le schede che dalla 1.23 sono state divise: chi le aveva spostate o nascoste ritrova le parti allo stesso posto. */
        internal val SPLIT = mapOf(
            "TILES" to listOf(WIND, HUMIDITY, UV, AIR_NOW, SUN, PRESSURE),
            "CHARTS" to listOf(CH_TEMP, CH_RAIN, CH_PRESSURE, CH_WIND, CH_CLOUDS, CH_STORM, CH_UPPER),
            "ANALYSIS" to listOf(ANALYSIS, PRO_HUMID, PRO_WIND, PRO_CLOUDS, PRO_PRESSURE, PRO_STORM, PRO_UPPER),
        )
    }
}

/** L'ordine scelto dall'utente; le schede nascoste restano al loro posto, pronte a tornare. */
data class HomeLayout(val order: List<HomeCard>, val hidden: Set<HomeCard> = emptySet()) {
    val shown: List<HomeCard> get() = order.filter { it !in hidden }

    fun toggle(c: HomeCard) = copy(hidden = if (c in hidden) hidden - c else hidden + c)

    /** Rimette una scheda nascosta in fondo a [list], quelle che si vedono: si nota subito dov'è finita. */
    fun showLast(c: HomeCard, list: List<HomeCard>): HomeLayout =
        copy(hidden = hidden - c, order = list.lastOrNull()?.let { last -> (order - c).toMutableList().apply { add(indexOf(last) + 1, c) } } ?: order)

    /** Dà alle schede di [list] l'ordine che hanno lì, lasciando dove sono tutte le altre (nascoste o di altre pagine). */
    fun arrange(list: List<HomeCard>): HomeLayout {
        val next = list.filter { it in order }.distinct().iterator()
        val moving = list.toSet()
        return copy(order = order.map { if (it in moving) next.next() else it })
    }

    /** "v2,RAIN,-BRIEF,…": il trattino vuol dire nascosta. */
    fun save(): String = order.joinToString(",", "$V2,") { if (it in hidden) "-${it.name}" else it.name }

    companion object {
        private const val V2 = "v2"

        fun default(pro: Boolean) = HomeLayout(HomeCard.of(pro))

        /** Una scheda arrivata con una versione nuova si mette dopo quella che la precede nell'ordine di partenza. */
        fun parse(s: String?, pro: Boolean): HomeLayout {
            val all = HomeCard.of(pro)
            val names = s.orEmpty().split(',')
            val split = if (V2 in names) emptyMap() else HomeCard.SPLIT
            val saved = names.flatMap { n ->
                val name = n.removePrefix("-")
                (split[name] ?: HomeCard.values().filter { it.name == name }).filter { it in all }.map { it to n.startsWith("-") }
            }.distinctBy { it.first }
            val order = saved.map { it.first }.toMutableList()
            all.forEachIndexed { i, c -> if (c !in order) order.add(if (i == 0) 0 else order.indexOf(all[i - 1]) + 1, c) }
            return HomeLayout(order, saved.filter { it.second }.map { it.first }.toSet())
        }
    }
}

/** La disposizione a due colonne: le schede strette vicine si affiancano, le altre prendono tutta la riga. */
object CardGrid {
    class Cell(val x: Int, val y: Int, val w: Int, val h: Int) {
        val cx get() = x + w / 2f
        val cy get() = y + h / 2f
    }

    fun <T> rows(items: List<T>, half: (T) -> Boolean): List<List<T>> {
        val out = ArrayList<List<T>>()
        var i = 0
        while (i < items.size) {
            val two = half(items[i]) && i + 1 < items.size && half(items[i + 1])
            out += items.subList(i, if (two) i + 2 else i + 1)
            i += out.last().size
        }
        return out
    }

    /** La casella di ogni scheda, larga in tutto [width], e l'altezza totale. */
    fun <T> cells(items: List<T>, half: (T) -> Boolean, width: Int, gap: Int, height: (T) -> Int): Pair<Map<T, Cell>, Int> {
        val out = LinkedHashMap<T, Cell>()
        val col = (width - gap) / 2
        var y = 0
        for (row in rows(items, half)) {
            val h = row.maxOf(height)
            row.forEachIndexed { k, t -> out[t] = Cell(k * (col + gap), y, if (half(t)) col else width, h) }
            y += h + gap
        }
        return out to (y - gap).coerceAtLeast(0)
    }

    /**
     * L'ordine che porta [moving] più vicino al punto ([x], [y]), dov'è adesso il suo centro. Dipende solo dal punto e non
     * da come si è arrivati fin lì: così le altre schede non tremano avanti e indietro.
     */
    fun <T> drop(items: List<T>, moving: T, x: Float, y: Float, half: (T) -> Boolean, width: Int, gap: Int, height: (T) -> Int): List<T> {
        val rest = items - moving
        return (0..rest.size).map { k -> rest.toMutableList().apply { add(k, moving) } }.minByOrNull { l ->
            val c = cells(l, half, width, gap, height).first.getValue(moving)
            hypot(c.cx - x, c.cy - y)
        } ?: items
    }
}
