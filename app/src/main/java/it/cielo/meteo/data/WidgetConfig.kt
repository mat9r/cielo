package it.cielo.meteo.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Cosa mostra il widget oltre al tempo di adesso. */
enum class WidgetContent(val label: String) {
    NOW("Solo adesso"), HOURS("Prossime ore"), DAYS("Prossimi giorni"), BOTH("Ore e giorni"), CLOCK("Orologio"), GROUND("Mare e neve")
}

enum class WidgetTheme(val label: String) { SKY("Cielo"), DARK("Scuro"), LIGHT("Chiaro"), PHONE("Telefono") }

enum class WidgetText(val label: String) { AUTO("Automatico"), WHITE("Bianco"), BLACK("Nero") }

enum class WidgetIconStyle(val label: String) { COLOR("A colori"), MONO("Un solo colore") }

/** Le righe accanto alla temperatura, in ordine di importanza: se lo spazio è poco spariscono le ultime. */
enum class WidgetField(val label: String) {
    PLACE("Nome della località"), RANGE("Massima e minima"), RAIN("Prossima pioggia"), SKY("Descrizione del cielo"),
    FEELS("Temperatura percepita"), WIND("Vento"), UPDATED("Ora dell'aggiornamento")
}

/** Le scelte fatte per un singolo widget. */
data class WidgetConfig(
    val content: WidgetContent = WidgetContent.HOURS,
    val theme: WidgetTheme = WidgetTheme.SKY,
    /** Quanto si vede lo sfondo: 100 pieno, 0 trasparente. */
    val opacity: Int = 100,
    val text: WidgetText = WidgetText.AUTO,
    val icons: WidgetIconStyle = WidgetIconStyle.COLOR,
    /** Ingrandimento del testo, in percentuale. */
    val scale: Int = 100,
    /** Una colonna ogni quante ore. */
    val step: Int = 1,
    val fields: Set<WidgetField> = setOf(WidgetField.PLACE, WidgetField.RANGE, WidgetField.RAIN),
    /** Località propria del widget; null = la stessa degli avvisi. Con isGps segue la posizione attuale. */
    val place: Place? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("content", content.name).put("theme", theme.name).put("opacity", opacity).put("text", text.name)
        .put("icons", icons.name).put("scale", scale).put("step", step)
        .put("fields", JSONArray(fields.map { it.name }))
        .apply {
            place?.let {
                put(
                    "place",
                    JSONObject().put("name", it.name).put("region", it.region ?: "").put("country", it.country ?: "")
                        .put("lat", it.lat).put("lon", it.lon).put("gps", it.isGps),
                )
            }
        }

    companion object {
        val SCALES = listOf(100, 115, 130)
        val STEPS = listOf(1, 2, 3)

        private inline fun <reified T : Enum<T>> JSONObject.enum(key: String, default: T): T =
            enumValues<T>().firstOrNull { it.name == optString(key) } ?: default

        /** Le voci mancanti o sconosciute (per esempio di una versione futura) tornano al valore di [d]. */
        fun fromJson(o: JSONObject, d: WidgetConfig = WidgetConfig()) = WidgetConfig(
            o.enum("content", d.content), o.enum("theme", d.theme), o.optInt("opacity", d.opacity).coerceIn(0, 100),
            o.enum("text", d.text), o.enum("icons", d.icons),
            o.optInt("scale", d.scale).coerceIn(100, 130), o.optInt("step", d.step).coerceIn(1, 3),
            o.optJSONArray("fields")?.let { a ->
                val names = (0 until a.length()).map { a.optString(it) }
                WidgetField.values().filter { it.name in names }.toSet()
            } ?: d.fields,
            o.optJSONObject("place")?.let { p ->
                Place(
                    p.optString("name"), p.optString("region").ifBlank { null }, p.optString("country").ifBlank { null },
                    p.optDouble("lat"), p.optDouble("lon"), p.optBoolean("gps"),
                ).takeIf { !it.lat.isNaN() && !it.lon.isNaN() }
            },
        )
    }
}

/** Le scelte di ogni widget, per numero assegnato dal telefono. */
class WidgetStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)

    fun get(id: Int, default: WidgetConfig = WidgetConfig()): WidgetConfig =
        sp.getString("w$id", null)?.let { t -> runCatching { WidgetConfig.fromJson(JSONObject(t), default) }.getOrNull() } ?: default

    fun set(id: Int, c: WidgetConfig) = sp.edit().putString("w$id", c.toJson().toString()).apply()

    fun remove(ids: IntArray) = sp.edit().apply { ids.forEach { remove("w$it") } }.apply()

    /** Dopo un ripristino su un altro telefono i numeri cambiano. */
    fun renumber(old: IntArray, new: IntArray) {
        val saved = old.map { sp.getString("w$it", null) }
        sp.edit().apply {
            old.forEach { remove("w$it") }
            new.forEachIndexed { i, id -> saved.getOrNull(i)?.let { putString("w$id", it) } }
        }.apply()
    }
}
