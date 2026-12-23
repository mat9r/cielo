package it.cielo.meteo.background

import it.cielo.meteo.data.WidgetContent

/**
 * Misure del widget, in dp, calcolate sullo spazio vero. La regola: prima si toglie, poi si rimpicciolisce.
 * Le scritte secondarie non scendono mai sotto [MIN_TEXT]; se non ci stanno, la riga sparisce.
 */
data class WidgetPlan(
    val pad: Float,
    /** Righe accanto alla temperatura (true) o sopra e sotto (false). */
    val side: Boolean,
    val temp: Float,
    val icon: Float,
    val line: Float,
    val lines: Int,
    /** 0 = niente orologio. */
    val clock: Float,
    val date: Float,
    val hours: Strip?,
    val days: Strip?,
) {
    data class Strip(val count: Int, val label: Float, val icon: Float, val value: Float, val second: Float, val top: Float)

    companion object {
        const val MIN_TEXT = 14f
        /** Altezza di una riga rispetto alla dimensione del carattere. */
        const val LH = 1.2f
        private const val GLYPH = 0.56f

        /**
         * @param chars caratteri della temperatura ("-12°" = 4)
         * @param want righe richieste, compresa la località
         * @param k ingrandimento scelto dall'utente per il testo
         */
        fun of(w: Float, h: Float, content: WidgetContent, want: Int, chars: Int = 3, k: Float = 1f): WidgetPlan {
            val pad = (minOf(w, h) * 0.09f).coerceIn(6f, 18f)
            val iw = w - 2 * pad
            val ih = h - 2 * pad
            val min = MIN_TEXT * k

            // ---- quante strisce di previsione ci stanno
            val gap = 10f
            val headMin = 44f
            val hourMin = (min + 17f * k) * LH + 24f + 4f
            val dayMin = hourMin + min * LH
            val wantHours = content == WidgetContent.HOURS || content == WidgetContent.BOTH
            val wantDays = content == WidgetContent.DAYS || content == WidgetContent.BOTH
            val wide = iw >= 120f
            var hours = wantHours && wide && ih >= headMin + gap + hourMin
            var days = wantDays && wide && ih >= headMin + gap + dayMin
            if (hours && days && ih < headMin + 2 * gap + hourMin + dayMin) days = false

            // ---- divisione dell'altezza
            val n = (if (hours) 1 else 0) + (if (days) 1 else 0)
            val needs = (if (hours) hourMin else 0f) + (if (days) dayMin else 0f)
            val body = ih - n * gap
            val head = if (n == 0) ih else maxOf(headMin, minOf(body * (if (n == 2) 0.3f else if (days) 0.375f else 0.42f), body - needs))
            val free = body - head

            fun strip(height: Float, day: Boolean): Strip {
                val cells = if (iw < 210f) 3 else (iw / (54f * k)).toInt().coerceIn(4, if (day) 6 else 8)
                val cw = iw / cells
                val rows = if (day) 3 else 2
                val value = minOf(height * (if (day) 0.19f else 0.22f), cw / (3.2f * GLYPH)).coerceIn(min, 24f * k)
                val label = minOf(height * 0.17f, cw / (3.2f * GLYPH)).coerceIn(min, 18f * k)
                val text = (value + label * (rows - 1)) * LH
                val icon = minOf(height - text - 4f, cw * 0.8f).coerceIn(18f, 46f)
                return Strip(cells, label, icon, value, if (day) label else 0f, gap)
            }
            val hs = if (hours) strip(if (days) free * hourMin / needs else free, false) else null
            val ds = if (days) strip(if (hours) free * dayMin / needs else free, true) else null

            // ---- testata
            if (content == WidgetContent.CLOCK) {
                val side = iw >= 230f
                val chain = 1.1f + chars * GLYPH // icona + temperatura, in multipli della temperatura
                return if (side) {
                    val left = iw * 0.54f
                    val date = if (head >= 66f) (head * 0.15f).coerceIn(min, 20f * k) else 0f
                    val clock = minOf((head - date * LH) / LH, left / (4.4f * GLYPH)).coerceIn(24f, 96f)
                    val line = (head * 0.12f).coerceIn(min, 16f * k)
                    val lines = ((head - 34f * LH) / (line * LH)).toInt().coerceIn(0, minOf(want, 3))
                    val temp = minOf((head - lines * line * LH) / LH, (iw - left - 8f) / chain).coerceIn(18f, 44f)
                    WidgetPlan(pad, true, temp, temp, line, lines, clock, date, null, null)
                } else {
                    val clock = minOf(head * 0.42f, iw / (3f * GLYPH)).coerceIn(20f, 72f)
                    val rest = head - clock * LH
                    val date = if (rest >= min * LH + 26f && iw >= 100f) (rest * 0.2f).coerceIn(min, 18f * k) else 0f
                    val temp = minOf((rest - date * LH) / LH, iw / chain).coerceIn(14f, 40f)
                    val left = rest - (date + temp) * LH
                    val lines = (left / (min * LH)).toInt().coerceIn(0, want)
                    WidgetPlan(pad, false, temp, temp, min, lines, clock, date, null, null)
                }
            }

            val chain = 1.15f + chars * GLYPH
            if (iw >= 190f) {
                // Le righe hanno bisogno di spazio di fianco: la temperatura prende al massimo metà larghezza.
                val temp = minOf(head * 0.8f, iw * 0.5f / chain, 72f).coerceAtLeast(24f)
                val fit = (head / (min * LH)).toInt().coerceIn(1, 4)
                val lines = minOf(want, fit)
                val line = if (lines == 0) min else (head / (lines * LH) * 0.9f).coerceIn(min, 19f * k)
                return WidgetPlan(pad, true, temp, temp * 1.05f, line, lines, 0f, 0f, hs, ds)
            }
            val line = (head * 0.13f).coerceIn(min, 18f * k)
            val lines = if (iw < 70f) 0 else ((head - 36f) / (line * LH)).toInt().coerceIn(0, want)
            // Strettissimo ma alto (una casella): l'icona va sopra la temperatura.
            val stacked = iw < 70f && head >= 60f
            val temp = if (stacked) minOf(head * 0.42f, iw / (chars * GLYPH)).coerceIn(16f, 40f)
            else minOf((head - lines * line * LH) / LH, iw / chain, 72f).coerceAtLeast(16f)
            return WidgetPlan(pad, false, temp, if (stacked) minOf(head - temp * LH, iw).coerceIn(16f, 48f) else temp * 1.05f, line, lines, 0f, 0f, hs, ds)
        }
    }
}
