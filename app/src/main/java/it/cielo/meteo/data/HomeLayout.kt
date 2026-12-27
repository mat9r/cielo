package it.cielo.meteo.data

/** Le schede della schermata principale che si possono spostare o nascondere, nell'ordine di partenza. */
enum class HomeCard(val label: String, val about: String, val simple: Boolean, val pro: Boolean) {
    RAIN("Pioggia nelle prossime ore", "Solo se piove o sta per piovere", true, true),
    ANALYSIS("Analisi attuale", "Tutti i valori di adesso", false, true),
    BRIEF("In breve", "Il riassunto della giornata", true, false),
    WORDS("Analisi meteorologica", "La situazione spiegata a parole", false, true),
    GROUND("Mare e neve", "Se hai scelto spiaggia o montagna", true, true),
    HOURS("Prossime 24 ore", "Ora per ora", true, false),
    DAYS("Prossimi giorni", "Fino a 10 giorni", true, false),
    CHARTS("Grafici", "Temperatura, pioggia, vento e altro", false, true),
    SOURCES("Confronto tra le fonti", "Le previsioni dei vari modelli", false, true),
    MOMENTS("Quando mi conviene?", "Le ore migliori per le tue attività", true, true),
    YESTERDAY("Com'è andata ieri", "La previsione accanto alle misure", true, true),
    SKILL("Pagella delle fonti", "Quanto sbagliano dalle tue parti", false, true),
    CLIMATE("Rispetto alla norma", "Il confronto con gli ultimi 30 anni", true, true),
    TILES("Vento, umidità, UV, aria, sole", "I riquadri con i valori di adesso", true, false),
    AIR("Aria e pollini", "Inquinanti e pollini", false, true),
    POLLEN("Pollini", "Oggi e domani", true, false),
    TABLE("Tabella oraria", "48 ore in cifre", false, true);

    companion object {
        fun of(pro: Boolean): List<HomeCard> = values().filter { if (pro) it.pro else it.simple }
    }
}

/** L'ordine scelto dall'utente; le schede nascoste restano al loro posto, pronte a tornare. */
data class HomeLayout(val order: List<HomeCard>, val hidden: Set<HomeCard> = emptySet()) {
    val shown: List<HomeCard> get() = order.filter { it !in hidden }

    fun toggle(c: HomeCard) = copy(hidden = if (c in hidden) hidden - c else hidden + c)

    fun move(c: HomeCard, by: Int): HomeLayout {
        val i = order.indexOf(c)
        if (i < 0) return this
        return copy(order = order.toMutableList().apply { add((i + by).coerceIn(0, order.lastIndex), removeAt(i)) })
    }

    /** "RAIN,-BRIEF,…": il trattino vuol dire nascosta. */
    fun save(): String = order.joinToString(",") { if (it in hidden) "-${it.name}" else it.name }

    companion object {
        fun default(pro: Boolean) = HomeLayout(HomeCard.of(pro))

        /** Una scheda arrivata con una versione nuova si mette dopo quella che la precede nell'ordine di partenza. */
        fun parse(s: String?, pro: Boolean): HomeLayout {
            val all = HomeCard.of(pro)
            val saved = s.orEmpty().split(',').mapNotNull { n -> all.firstOrNull { it.name == n.removePrefix("-") }?.let { it to n.startsWith("-") } }.distinctBy { it.first }
            val order = saved.map { it.first }.toMutableList()
            all.forEachIndexed { i, c -> if (c !in order) order.add(if (i == 0) 0 else order.indexOf(all[i - 1]) + 1, c) }
            return HomeLayout(order, saved.filter { it.second }.map { it.first }.toSet())
        }
    }
}
