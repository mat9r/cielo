package it.cielo.meteo.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import it.cielo.meteo.background.Background
import it.cielo.meteo.background.WeatherWidget
import it.cielo.meteo.background.WidgetPlan
import it.cielo.meteo.background.localNow
import it.cielo.meteo.data.Forecast
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.Scenes
import it.cielo.meteo.data.WeatherApi
import it.cielo.meteo.data.WidgetConfig
import it.cielo.meteo.data.WidgetContent
import it.cielo.meteo.data.WidgetField
import it.cielo.meteo.data.WidgetIconStyle
import it.cielo.meteo.data.WidgetStore
import it.cielo.meteo.data.WidgetText
import it.cielo.meteo.data.WidgetTheme
import it.cielo.meteo.data.movedTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

/** Si apre aggiungendo un widget, dal suo menu (tieni premuto → Personalizza) o dalle impostazioni di Cielo. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        // Uscendo senza "Fatto" non cambia niente.
        setResult(Activity.RESULT_CANCELED, result)
        if (id !in WeatherWidget.ids(this)) { finish(); return }
        val app = applicationContext
        val saved = WeatherWidget.config(app, id)
        val size = WeatherWidget.sizes(app, id).first()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = appColors, typography = appTypography) {
                WidgetConfigScreen(saved, size, onBack = { finish() }) { c ->
                    WidgetStore(app).set(id, c)
                    setResult(Activity.RESULT_OK, result)
                    CoroutineScope(Dispatchers.IO).launch { WeatherWidget.updateAll(app) }
                    Background.sync(app)
                    Background.refreshNow(app)
                    finish()
                }
            }
        }
    }
}

private val configSaver = Saver<WidgetConfig, String>({ it.toJson().toString() }, { WidgetConfig.fromJson(JSONObject(it)) })

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WidgetConfigScreen(initial: WidgetConfig, size: SizeF, onBack: () -> Unit, onDone: (WidgetConfig) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var c by rememberSaveable(stateSaver = configSaver) { mutableStateOf(initial) }

    val place = WeatherWidget.placeOf(prefs, c)
    // Prima i dati già salvati; se la località è nuova si scaricano, così l'anteprima è vera.
    val forecast by produceState<Forecast?>(null, place?.key) {
        val p = place ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val api = WeatherApi(ctx)
            (api.latestCached(p, prefs.source) ?: runCatching { api.background(p, prefs.source) }.getOrNull())?.let { it.movedTo(it.localNow()) }
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0E1626))) {
        ScreenTitle("Personalizza il widget", onBack)
        Preview(c, size, forecast)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Group("Cosa mostrare") {
                Pills(WidgetContent.values().toList(), c.content, { it.label }) { c = c.copy(content = it) }
                if (c.content == WidgetContent.HOURS || c.content == WidgetContent.BOTH) {
                    Hint("Una colonna ogni")
                    Pills(WidgetConfig.STEPS, c.step, { if (it == 1) "ora" else "$it ore" }) { c = c.copy(step = it) }
                }
                val plan = WidgetPlan.of(size.width, size.height, c.content, c.fields.size, k = c.scale / 100f)
                val small = when (c.content) {
                    WidgetContent.HOURS -> plan.hours == null
                    WidgetContent.DAYS -> plan.days == null
                    WidgetContent.BOTH -> plan.hours == null || plan.days == null
                    else -> false
                }
                if (small) Hint("Per vedere tutto, ingrandisci il widget sulla Home: tienilo premuto e trascina i bordi.")
            }
            if (c.content == WidgetContent.GROUND) Hint("Mostra la spiaggia e la montagna scelte in “Mare e neve”: per cambiarle apri quella sezione nell'app.")
            else Group("Località") {
                val gps = prefs.lastGps.takeIf { prefs.useGps }
                // La località già scelta resta in elenco anche se non è più tra i preferiti.
                val options = listOf(null) + listOfNotNull(gps) + (prefs.places + listOfNotNull(c.place?.takeIf { !it.isGps })).distinctBy { it.key }
                Pills(options, options.firstOrNull { it?.key == c.place?.key }, { p ->
                    when {
                        p == null -> "Come gli avvisi" + (prefs.home?.let { " · ${it.name}" } ?: "")
                        p.isGps -> "Dove mi trovo"
                        else -> p.name
                    }
                }) { c = c.copy(place = it) }
                Hint("Per averne altre, aggiungile ai preferiti nell'app.")
            }
            Group("Sfondo") {
                Pills(WidgetTheme.values().filter { it != WidgetTheme.PHONE || Build.VERSION.SDK_INT >= 31 }, c.theme, { it.label }) { c = c.copy(theme = it) }
                Hint(
                    when (c.theme) {
                        WidgetTheme.SKY -> "Il colore cambia con il tempo e tra giorno e notte."
                        WidgetTheme.PHONE -> "Riprende i colori del telefono e dello sfondo, chiaro o scuro."
                        else -> "Sempre uguale."
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Trasparenza", color = Palette.text, modifier = Modifier.padding(end = 12.dp))
                    Slider(
                        value = (100 - c.opacity) / 10f, onValueChange = { c = c.copy(opacity = 100 - it.roundToInt() * 10) }, valueRange = 0f..10f, steps = 9,
                        colors = SliderDefaults.colors(inactiveTrackColor = Palette.faint),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Trasparenza"; stateDescription = "${100 - c.opacity}%" },
                    )
                    Text("${100 - c.opacity}%", color = Palette.dim, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Group("Testo e icone") {
                Hint("Dimensione del testo")
                Pills(WidgetConfig.SCALES, c.scale, { when (it) { 100 -> "Normale"; 115 -> "Grande"; else -> "Molto grande" } }) { c = c.copy(scale = it) }
                Hint("Colore del testo")
                Pills(WidgetText.values().toList(), c.text, { it.label }) { c = c.copy(text = it) }
                Hint("Icone")
                Pills(WidgetIconStyle.values().toList(), c.icons, { it.label }) { c = c.copy(icons = it) }
            }
            if (c.content != WidgetContent.GROUND) Group("Righe di testo") {
                Hint("Se lo spazio è poco, restano le prime.")
                WidgetField.values().forEach { f ->
                    val on = f in c.fields
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .toggleable(on, role = Role.Checkbox) { c = c.copy(fields = if (it) c.fields + f else c.fields - f) }.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                        Text(f.label, color = Palette.text)
                    }
                }
            }
        }
        Button(onClick = { onDone(c) }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(52.dp)) { Text("Fatto", fontSize = 16.sp) }
    }
}

/** Il widget vero, alla sua misura, su un finto sfondo: così si vede anche la trasparenza. */
@Composable
private fun Preview(c: WidgetConfig, size: SizeF, f: Forecast?) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFE7A977), Color(0xFFB96F8F), Color(0xFF4C5C9A)))).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val w = minOf(size.width, maxWidth.value)
        val h = minOf(size.height, 250f)
        val density = LocalDensity.current
        AndroidView(
            factory = { FrameLayout(it) },
            modifier = Modifier.size(w.dp, h.dp).semantics { contentDescription = "Anteprima" },
            update = { box ->
                box.removeAllViews()
                val v = WeatherWidget.build(box.context, 0, w, h, c, f, Prefs(box.context).units, scenes = Scenes(simple = !Prefs(box.context).proMode)).apply(box.context, box)
                with(density) { box.addView(v, FrameLayout.LayoutParams(w.dp.roundToPx(), h.dp.roundToPx())) }
            },
        )
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Palette.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.asHeading())
        content()
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = Palette.dim, fontSize = 13.sp)

/** Scelte che vanno a capo da sole, invece di stringersi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Pills(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val sel = o == selected
            val shape = RoundedCornerShape(50)
            Box(
                Modifier.clip(shape).background(if (sel) Palette.info.copy(alpha = 0.28f) else Palette.card)
                    .border(1.dp, if (sel) Palette.info else Color.Transparent, shape)
                    .selectable(selected = sel, role = Role.RadioButton) { onSelect(o) }.padding(horizontal = 16.dp, vertical = 11.dp),
            ) { Text(label(o), color = if (sel) Palette.text else Palette.dim, fontSize = 14.sp, maxLines = 1) }
        }
    }
}
