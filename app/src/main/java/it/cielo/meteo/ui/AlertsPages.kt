package it.cielo.meteo.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.cielo.meteo.background.Notifications
import it.cielo.meteo.background.LockWidgets
import it.cielo.meteo.background.WeatherWidget
import it.cielo.meteo.data.Activity
import it.cielo.meteo.data.AlertPreset
import it.cielo.meteo.data.CivilLevel
import it.cielo.meteo.data.LocationHelper
import it.cielo.meteo.data.Pollen
import it.cielo.meteo.data.Prefs
import it.cielo.meteo.data.WidgetContent
import kotlinx.coroutines.launch

/** Quali notifiche ricevere: tre scelte pronte, i dettagli solo per chi li vuole. */
@Composable
internal fun AlertsPage(vm: WeatherViewModel) {
    val ctx = LocalContext.current
    val r = vm.rules
    val preset = vm.preset

    if (!Notifications.allowed(ctx)) Row(
        Modifier.fillMaxWidth().background(Palette.warn.copy(alpha = 0.18f), RoundedCornerShape(14.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Le notifiche di Cielo sono disattivate sul telefono.", color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }) { Text("Attiva") }
    }

    GlassCard {
        SectionTitle("Quali avvisi vuoi?")
        PresetList(listOf(AlertPreset.ESSENTIAL, AlertPreset.ALL, AlertPreset.CUSTOM, AlertPreset.OFF), preset, vm::choosePreset)
        if (preset == AlertPreset.ALL) Text("I pollini si scelgono nella loro scheda, la spiaggia e la montagna in \"Mare e neve\".", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        if (preset != AlertPreset.OFF) Text("Dalle 22:30 alle 7:00 gli avvisi restano in silenzio.", color = Palette.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (preset == AlertPreset.CUSTOM) GlassCard {
        SectionTitle("I tuoi avvisi")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { CustomAlerts(vm) }
    }

    GlassCard {
        SectionTitle("Al mattino")
        Toggle("Riepilogo del mattino", "Il tempo della giornata in una notifica", r.morning) { vm.changeRules(r.copy(morning = it)) }
        if (r.morning) {
            Spacer(Modifier.height(10.dp))
            Choice(listOf(360, 390, 420, 450, 480, 540), r.morningMinutes, { "%d:%02d".format(it / 60, it % 60) }) { vm.changeRules(r.copy(morningMinutes = it)) }
        }
        TextButton(enabled = !vm.testing, onClick = {
            vm.testNotification { ok -> Toast.makeText(ctx, if (ok) "Riepilogo inviato: guarda le notifiche" else "Non riesco a scaricare i dati. Riprova.", Toast.LENGTH_LONG).show() }
        }) { Text(if (vm.testing) "Invio…" else "Invia ora una prova") }
    }

    GlassCard {
        SectionTitle("Per quale località?")
        HomeOption("Automatica" + (vm.home?.takeIf { vm.homeKey == null }?.let { " · ${it.name}" } ?: ""), vm.homeKey == null) { vm.changeHome(null) }
        if (vm.useGps) vm.gpsPlace?.let { p -> HomeOption("Posizione attuale · ${p.name}", vm.homeKey == "gps") { vm.changeHome("gps") } }
        vm.places.forEach { p -> HomeOption(p.name, vm.homeKey == p.key) { vm.changeHome(p.key) } }
        Text("Vale anche per i widget, ma ognuno può averne una sua.", color = Palette.dim, fontSize = 12.sp)
        val others = vm.places.filter { it.key != vm.home?.key }
        if (others.isNotEmpty() && preset != AlertPreset.OFF) {
            Text("Manda gli avvisi anche per:", color = Palette.text, modifier = Modifier.padding(top = 12.dp))
            ChipRow(others, { it.name }, { it.key in vm.alertKeys }, vm::toggleAlertPlace)
            Text("Fino a ${Prefs.MAX_EXTRA} preferiti in più. Il riepilogo del mattino e i pollini restano per la località principale.", color = Palette.dim, fontSize = 12.sp)
        }
    }
}

/** Le scelte pronte, con scritto cosa comprendono. */
@Composable
internal fun PresetList(all: List<AlertPreset>, now: AlertPreset, onPick: (AlertPreset) -> Unit) {
    Column(Modifier.selectableGroup()) {
        all.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (p == now) Color(0x1F8EC5FF) else Color.Transparent)
                    .selectable(selected = p == now, role = Role.RadioButton) { onPick(p) }.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = p == now, onClick = null, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.label, color = Palette.text, fontWeight = FontWeight.Medium)
                    Text(p.about, color = Palette.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun CustomAlerts(vm: WeatherViewModel) {
    val r = vm.rules
    val u = vm.units
    Toggle("Allerte della Protezione Civile", "Quelle ufficiali per la tua zona, a partire da:", r.civil) { vm.changeRules(r.copy(civil = it)) }
    if (r.civil) Choice(listOf(CivilLevel.YELLOW, CivilLevel.ORANGE, CivilLevel.RED), r.civilFrom, { it.word.replaceFirstChar { c -> c.uppercase() } }) {
        vm.changeRules(r.copy(civilFrom = it))
    }
    Toggle("Sta per piovere", "Entro 45 minuti, dal radar. Quando la pioggia è vicina usa circa 2 MB di dati all'ora", r.soon) { vm.changeRules(r.copy(soon = it)) }
    if (r.soon) {
        Choice(listOf(true, false), r.maybe, { if (it) "Anche se incerta" else "Solo se probabile" }) { vm.changeRules(r.copy(maybe = it)) }
        Text(
            if (r.maybe) "\"Sta per piovere\" ci prende circa 4 volte su 5. \"Possibile pioggia\" circa 1 su 2, per questo arriva senza suono."
            else "Ci prende circa 4 volte su 5, ma avvisa solo per metà delle piogge.",
            color = Palette.dim, fontSize = 12.sp,
        )
    }
    Toggle("Pioggia o neve in arrivo", "Entro 3 ore, se la probabilità è almeno:", r.rain) { vm.changeRules(r.copy(rain = it)) }
    if (r.rain) Choice(listOf(30, 40, 70), r.rainProb, { "$it%" }) { vm.changeRules(r.copy(rainProb = it)) }

    Toggle("Temporali", "Entro 6 ore", r.storm) { vm.changeRules(r.copy(storm = it)) }

    Toggle("Vento forte", "Entro 12 ore, con raffiche da:", r.wind) { vm.changeRules(r.copy(wind = it)) }
    if (r.wind) Choice(listOf(40, 50, 60, 75), r.windKmh, { u.w(it.toDouble()) }) { vm.changeRules(r.copy(windKmh = it)) }

    Toggle("Gelo notturno", "La sera, se la minima scende a:", r.frost) { vm.changeRules(r.copy(frost = it)) }
    if (r.frost) Choice(listOf(3, 0, -3), r.frostC, { u.t(it.toDouble()) }) { vm.changeRules(r.copy(frostC = it)) }

    Toggle("Pollini", "Al mattino, se nell'aria ce ne sono tanti di quelli che ti danno fastidio:", r.pollen) { vm.changeRules(r.copy(pollen = it)) }
    if (r.pollen) ChipRow(Pollen.values().toList(), { it.label }, { it.name in vm.allergies }, vm::toggleAllergy)

    val seaAt = vm.shore.seaPlace?.name; val snowAt = vm.shore.snowPlace?.name
    Toggle("Mare mosso", (seaAt?.let { "A $it" } ?: "Nella tua località, se è sul mare") + ", oggi o domani, con onde da:", r.waves) { vm.changeRules(r.copy(waves = it)) }
    if (r.waves) Choice(listOf(50, 100, 150, 250), r.waveCm, { (if (it % 100 == 0) "%.0f m" else "%.1f m").format(it / 100.0) }) { vm.changeRules(r.copy(waveCm = it)) }
    Toggle("Tanta neve", (snowAt?.let { "A $it" + (vm.limits[Activity.SNOW]?.alt?.let { q -> " a $q m" } ?: "") } ?: "Nella tua località") + ", entro dopodomani, da:", r.snow) { vm.changeRules(r.copy(snow = it)) }
    if (r.snow) Choice(listOf(5, 10, 20, 40), r.snowCm, { "$it cm" }) { vm.changeRules(r.copy(snowCm = it)) }
    if ((r.waves && seaAt == null) || (r.snow && snowAt == null)) Text("La spiaggia e la montagna si scelgono in \"Mare e neve\".", color = Palette.dim, fontSize = 12.sp)
}

/** Posizione aggiornata anche ad app chiusa: serve il permesso "Consenti sempre", che Android fa dare a parte. */
@Composable
internal fun FollowGps(vm: WeatherViewModel) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(LocationHelper.alwaysAllowed(ctx)) }
    var explain by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = LocationHelper.alwaysAllowed(ctx)
        onPauseOrDispose { }
    }
    // Senza il permesso l'opzione resta accesa con l'avviso sotto: quando il permesso arriva, funziona da sola.
    fun check() {
        allowed = LocationHelper.alwaysAllowed(ctx)
        vm.changeFollow(true)
    }
    fun openSettings() = ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))
    val always = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { check() }
    val first = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (LocationHelper.alwaysAllowed(ctx)) check() else if (LocationHelper.allowed(ctx)) explain = true
    }
    fun ask() {
        if (LocationHelper.alwaysAllowed(ctx)) check()
        else if (LocationHelper.allowed(ctx)) explain = true
        else first.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }

    Toggle(
        "Aggiorna la posizione anche ad app chiusa",
        "Circa una volta all'ora e in modo approssimativo, per consumare poca batteria. In viaggio può restare indietro.", vm.followGps,
    ) { if (it) ask() else vm.changeFollow(false) }
    if (vm.followGps && !allowed) Row(
        Modifier.fillMaxWidth().background(Palette.warn.copy(alpha = 0.18f), RoundedCornerShape(14.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Manca il permesso \"Consenti sempre\": per ora la posizione si aggiorna solo quando apri l'app.", color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        TextButton(onClick = ::openSettings) { Text("Apri") }
    }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false }, containerColor = Color(0xFF162133),
        title = { Text("Serve \"Consenti sempre\"") },
        text = { Text("Nella prossima schermata scegli \"Consenti sempre\". La posizione serve solo a scaricare il meteo del posto in cui sei, e puoi cambiare idea quando vuoi.") },
        confirmButton = { TextButton(onClick = { explain = false; if (Build.VERSION.SDK_INT >= 29) always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Continua") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Annulla") } },
    )
}

/** I widget già sulla Home, da personalizzare, e quelli che si possono aggiungere. */
@Composable
internal fun WidgetsPage(vm: WeatherViewModel) {
    val ctx = LocalContext.current
    var ids by remember { mutableStateOf(emptyList<Int>()) }
    LifecycleResumeEffect(Unit) {
        ids = WeatherWidget.ids(ctx)
        onPauseOrDispose { }
    }
    if (ids.isNotEmpty()) SectionTitle("Sulla schermata Home")
    ids.forEach { id ->
        val c = WeatherWidget.config(ctx, id)
        val place = Prefs(ctx).let { p -> if (c.content == WidgetContent.GROUND) listOfNotNull(p.seaPlace, p.snowPlace).joinToString(" e ") { it.name }.ifEmpty { null } else WeatherWidget.placeOf(p, c)?.name }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.card).clickable(onClickLabel = "Personalizza") {
                ctx.startActivity(Intent(ctx, WidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(c.content.label + (place?.let { " · $it" } ?: ""), color = Palette.text)
                Text("Tocca per personalizzarlo", color = Palette.dim, fontSize = 12.sp)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
        }
    }
    SectionTitle(if (ids.isEmpty()) "Aggiungi alla schermata Home" else "Aggiungine un altro")
    WeatherWidget.KINDS.entries.chunked(2).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pair.forEach { (kind, content) ->
            val name = when (content) { WidgetContent.NOW -> "Adesso"; WidgetContent.CLOCK -> "Orologio"; WidgetContent.GROUND -> "Mare e neve"; else -> "Previsioni" }
            FilledTonalButton(
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Palette.info.copy(alpha = 0.22f), contentColor = Palette.text),
                contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f), onClick = {
                if (!WeatherWidget.requestPin(ctx, kind)) Toast.makeText(ctx, "Tieni premuto sulla schermata Home → Widget → Cielo", Toast.LENGTH_LONG).show()
            }) { Text(name, maxLines = 1) }
        }
    } }
    if (LockWidgets.supported) {
        SectionTitle("Schermata di blocco", modifier = Modifier.padding(top = 8.dp))
        Text(
            "Tieni premuta la schermata di blocco, sbloccala, tocca Widget e cerca Cielo: c'è un riquadro piccolo con tempo e temperatura e uno largo che dice anche quando piove. Si vedono anche a schermo spento, se tieni acceso Always On Display.",
            color = Palette.text, fontSize = 14.sp, lineHeight = 20.sp,
        )
    }
    vm.home?.let { Text("Se non scegli una località mostrano ${it.name}, la stessa degli avvisi.", color = Palette.dim, fontSize = 13.sp) }
}

@Composable
internal fun Toggle(title: String, subtitle: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text)
            Text(subtitle, color = Palette.dim, fontSize = 12.sp)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun HomeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 10.dp))
        Text(label, color = Palette.text)
    }
}
