package it.cielo.meteo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.AlertPreset
import it.cielo.meteo.data.Sky

/** Primo avvio: dove, come e quali avvisi. I permessi si chiedono qui, quando è chiaro a cosa servono. */
@Composable
fun IntroScreen(vm: WeatherViewModel, onLocate: () -> Unit, onEnd: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var alerts by rememberSaveable { mutableStateOf(AlertPreset.ESSENTIAL) }
    var morning by rememberSaveable { mutableStateOf(true) }
    BackHandler(enabled = step > 0) { step-- }
    val next: () -> Unit = {
        if (step < 2) step += 1
        else { vm.choosePreset(alerts); vm.changeRules(vm.rules.copy(morning = morning)); onEnd() }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp).clearAndSetSemantics { contentDescription = "Passo ${step + 1} di 3" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { Box(Modifier.weight(1f).height(4.dp).background(if (it <= step) Palette.info else Palette.faint, RoundedCornerShape(50))) }
        }
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { Motion.side(targetState - initialState) }, label = "passo") { now ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (now) {
                    0 -> Where(vm, onLocate)
                    1 -> How(vm)
                    else -> {
                        Title("Quali avvisi vuoi?", "Cielo può scriverti quando il tempo sta per cambiare. Di notte resta in silenzio.")
                        PresetList(listOf(AlertPreset.ESSENTIAL, AlertPreset.ALL, AlertPreset.OFF), alerts) { alerts = it }
                        Toggle("Riepilogo del mattino", "Alle 7:30, il tempo della giornata", morning) { morning = it }
                        Text(
                            if (alerts == AlertPreset.OFF && !morning) "Puoi cambiare idea nelle impostazioni." else "Adesso il telefono ti chiederà il permesso per le notifiche. Puoi cambiare tutto nelle impostazioni.",
                            color = Palette.dim, fontSize = 13.sp,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) TextButton(onClick = { step-- }) { Text("Indietro") }
            else if (vm.selected == null) TextButton(onClick = { vm.setGpsEnabled(false); next() }) { Text("Decido dopo") }
            Spacer(Modifier.weight(1f))
            Button(onClick = next, enabled = step > 0 || vm.selected != null, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (step < 2) "Avanti" else "Inizia") }
        }
    }
}

@Composable
private fun Title(title: String, text: String) {
    Text(title, color = Palette.text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.asHeading())
    Text(text, color = Palette.dim, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Where(vm: WeatherViewModel, onLocate: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { vm.clearSearch() } }
    WeatherIcon(Sky.PARTLY, true, size = 88.dp, description = null)
    Title("Ciao, questo è Cielo", "Per quale posto vuoi il meteo? Potrai aggiungerne altri quando vuoi.")
    val here = vm.selected
    if (here != null) Row(
        Modifier.fillMaxWidth().background(Palette.good.copy(alpha = 0.18f), RoundedCornerShape(16.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CheckCircle, null, tint = Palette.good)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(here.name, color = Palette.text, fontWeight = FontWeight.SemiBold)
            Text(if (here.isGps) "Dove ti trovi" else here.subtitle, color = Palette.dim, fontSize = 13.sp)
        }
    }
    if (here?.isGps != true) {
        FilledTonalButton(
            onClick = onLocate, enabled = !vm.locating, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Palette.info.copy(alpha = 0.22f), contentColor = Palette.text),
        ) {
            Icon(Icons.Filled.MyLocation, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(if (vm.locating) "Cerco la posizione…" else "Usa la mia posizione")
        }
        Text(vm.gpsNote ?: "La posizione serve solo a scaricare il meteo del posto in cui sei.", color = if (vm.gpsNote != null) Palette.warn else Palette.dim, fontSize = 13.sp)
    }
    OutlinedTextField(
        value = q, onValueChange = { q = it; vm.search(it) }, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Oppure cerca un comune", color = Palette.dim) }, leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.dim) },
        singleLine = true, shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Palette.text, unfocusedTextColor = Palette.text),
    )
    if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (q.trim().length >= 2) {
        val keyboard = LocalSoftwareKeyboardController.current
        vm.searchResults.take(6).forEach { hit ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.card)
                    .clickable(onClickLabel = "Scegli") { keyboard?.hide(); q = ""; vm.clearSearch(); vm.firstPlace(hit.place) }.padding(14.dp),
            ) {
                Text(hit.place.name, color = Palette.text, fontWeight = FontWeight.Medium)
                Text(hit.detail, color = Palette.dim, fontSize = 13.sp)
            }
        }
        if (!vm.searching && vm.searchResults.isEmpty()) Text(if (vm.searchError) "La ricerca non funziona adesso: controlla la connessione." else "Nessuna località trovata.", color = Palette.dim, fontSize = 14.sp)
    }
}

@Composable
private fun How(vm: WeatherViewModel) {
    Title("Come la preferisci?", "Puoi cambiare idea quando vuoi, con il pulsante Pro in alto.")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            Triple(false, "Semplice", "Che tempo fa, se piove e quando conviene uscire, a parole."),
            Triple(true, "Pro", "Grafici, confronto tra 13 fonti, indici per i temporali e tabella ora per ora."),
        ).forEach { (pro, name, about) ->
            val on = vm.proMode == pro
            val shape = RoundedCornerShape(18.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape).background(if (on) Palette.info.copy(alpha = 0.22f) else Palette.card).border(1.5.dp, if (on) Palette.info else Palette.cardBorder, shape)
                    .selectable(selected = on, role = Role.RadioButton) { vm.setPro(pro) }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, color = Palette.text, style = MaterialTheme.typography.titleMedium)
                    Text(about, color = Palette.dim, fontSize = 14.sp)
                }
                RadioButton(selected = on, onClick = null, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
