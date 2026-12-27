package it.cielo.meteo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.cielo.meteo.data.Brief
import it.cielo.meteo.data.Place
import it.cielo.meteo.data.WeatherCodes

/** Le località: ricerca, posizione attuale, preferiti con il tempo di adesso, ultime aperte. */
@Composable
fun PlacesScreen(vm: WeatherViewModel, onBack: () -> Unit, onCompare: () -> Unit = {}, onRequestGps: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var sorting by rememberSaveable { mutableStateOf(false) }
    val go: (Place) -> Unit = { vm.open(it); onBack() }
    LaunchedEffect(vm.gpsPlace?.key, vm.places.size) { vm.loadBriefs() }
    DisposableEffect(Unit) { onDispose { vm.clearSearch(); vm.forgetRemoved() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTitle("Località", onBack) {
            if (vm.places.size > 1 && q.isBlank()) TextButton(onClick = { sorting = !sorting }) { Text(if (sorting) "Fatto" else "Riordina") }
        }
        OutlinedTextField(
            value = q, onValueChange = { q = it; sorting = false; vm.search(it) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Cerca un comune o una città", color = Palette.dim) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.dim) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = ""; vm.clearSearch() }) { Icon(Icons.Filled.Close, "Cancella la ricerca", tint = Palette.dim) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.searchResults.firstOrNull()?.let { go(it.place) } }),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Palette.text, unfocusedTextColor = Palette.text),
        )
        if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) else Spacer(Modifier.height(10.dp))

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (q.trim().length >= 2) {
                items(vm.searchResults, key = { it.place.key }) { hit ->
                    PlaceRow(
                        hit.place.name, hit.detail, selected = false, favorite = vm.isFavorite(hit.place),
                        onStar = { vm.toggleFavorite(hit.place) }, onClick = { go(hit.place) },
                    )
                }
                if (!vm.searching && vm.searchResults.isEmpty()) item {
                    Hint(if (vm.searchError) "La ricerca non funziona adesso: controlla la connessione e riprova." else "Nessuna località trovata per \"${q.trim()}\". Controlla come è scritto il nome.")
                }
                return@LazyColumn
            }

            item {
                val gps = vm.gpsPlace.takeIf { vm.useGps }
                PlaceRow(
                    gps?.name ?: "Usa la mia posizione",
                    when {
                        vm.locating -> "Cerco la posizione…"
                        vm.gpsNote != null -> vm.gpsNote!!
                        gps != null -> "Dove ti trovi"
                        else -> "Tocca per attivarla"
                    },
                    selected = vm.selected?.isGps == true, brief = gps?.let { vm.briefs[it.key] }, home = vm.homeKey == "gps",
                    onClick = { if (gps != null) go(gps) else { vm.askGps(); onRequestGps() } },
                )
            }

            item { Header("Preferiti") }
            if (vm.places.isEmpty()) item {
                Hint("Non hai ancora preferiti. Cerca un comune e tocca la stella: lo ritroverai qui con il tempo di adesso.")
            }
            itemsIndexed(vm.places, key = { _, p -> "f" + p.key }) { i, p ->
                PlaceRow(
                    p.name, p.subtitle, selected = vm.selected?.key == p.key, favorite = true, brief = vm.briefs[p.key], home = vm.homeKey == p.key,
                    onStar = { vm.toggleFavorite(p) }, onClick = { go(p) },
                    onUp = if (sorting) ({ vm.moveFavorite(p, -1) }) else null, onDown = if (sorting) ({ vm.moveFavorite(p, 1) }) else null,
                    first = i == 0, last = i == vm.places.lastIndex,
                )
            }

            if (vm.comparable.size > 1 && !sorting) item {
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onCompare).padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.CompareArrows, null, tint = Palette.info)
                    Spacer(Modifier.width(14.dp))
                    Text("Confronta due località", color = Palette.text, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.ChevronRight, null, tint = Palette.dim)
                }
            }

            if (vm.recents.isNotEmpty() && !sorting) {
                item {
                    Header("Aperte di recente") { TextButton(onClick = vm::clearRecents) { Text("Svuota", fontSize = 13.sp) } }
                }
                items(vm.recents, key = { "r" + it.key }) { p ->
                    PlaceRow(
                        p.name, p.subtitle, selected = vm.selected?.key == p.key, favorite = false, brief = vm.briefs[p.key],
                        onStar = { vm.toggleFavorite(p) }, onClick = { go(p) },
                    )
                }
            }
        }

        vm.removed?.let { r ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).background(Color(0xFF223047), RoundedCornerShape(14.dp)).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${r.place.name} non è più tra i preferiti" + if (r.wasHome) ". Avvisi e widget tornano in automatico." else "",
                    color = Palette.text, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                TextButton(onClick = vm::undoRemove) { Text("Annulla") }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun Header(text: String, trailing: @Composable () -> Unit = {}) {
    SectionTitle(text, modifier = Modifier.padding(top = 18.dp, start = 4.dp), trailing = trailing)
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
}

/** Riga di una località. [favorite] null = posizione attuale, che non ha la stella. */
@Composable
private fun PlaceRow(
    name: String,
    detail: String,
    selected: Boolean,
    favorite: Boolean? = null,
    brief: Brief? = null,
    home: Boolean = false,
    onClick: () -> Unit,
    onStar: () -> Unit = {},
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    first: Boolean = false,
    last: Boolean = false,
) {
    val u = LocalUnits.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(shape)
            .background(if (selected) Palette.info.copy(alpha = 0.24f) else Palette.card, shape)
            .then(if (selected) Modifier.border(1.5.dp, Palette.info, shape) else Modifier)
            .semantics { this.selected = selected }
            .clickable(onClickLabel = "Apri", onClick = onClick).padding(end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (favorite == null) IconSpot { Icon(Icons.Filled.MyLocation, null, tint = Palette.info) }
        else IconButton(onClick = onStar) {
            Icon(
                if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                if (favorite) "Togli $name dai preferiti" else "Aggiungi $name ai preferiti",
                tint = if (favorite) Palette.sun else Palette.dim,
            )
        }
        Column(Modifier.weight(1f).padding(vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = Palette.text, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (home) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.Notifications, "Usata per avvisi e widget", tint = Palette.dim, modifier = Modifier.size(14.dp))
                }
            }
            if (detail.isNotBlank()) Text(detail, color = Palette.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onUp != null && onDown != null) {
            IconButton(onClick = onUp, enabled = !first) { Icon(Icons.Filled.KeyboardArrowUp, "Sposta $name in su", tint = if (first) Palette.faint else Palette.text) }
            IconButton(onClick = onDown, enabled = !last) { Icon(Icons.Filled.KeyboardArrowDown, "Sposta $name in giù", tint = if (last) Palette.faint else Palette.text) }
        } else if (brief != null) {
            Spacer(Modifier.width(8.dp))
            WeatherIcon(LocalScenes.current.brief(brief), brief.isDay, size = 28.dp)
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(u.t(brief.temp), color = Palette.text, fontSize = 20.sp, style = Tabular)
                Text("${u.t(brief.max)} / ${u.t(brief.min)}", color = Palette.dim, fontSize = 12.sp, style = Tabular)
            }
        }
    }
}

@Composable
private fun IconSpot(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { content() }
}
