package it.cielo.meteo.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Le sezioni di Cielo, sempre a portata di dito. */
enum class Section(val label: String, val icon: ImageVector) {
    TODAY("Oggi", Icons.Filled.WbSunny),
    MAPS("Mappe", Icons.Filled.Map),
    GROUND("Mare e neve", Icons.Filled.Waves),
    MOMENTS("Attività", Icons.Filled.EventAvailable),
    ARCHIVE("Archivio", Icons.Filled.History),
}

private val BarColor = Color(0x59000000)

/** In basso sul telefono. */
@Composable
fun SectionBar(now: Section, onPick: (Section) -> Unit) {
    Row(Modifier.fillMaxWidth().background(BarColor).navigationBarsPadding().height(66.dp).selectableGroup()) {
        Section.values().forEach { s -> SectionItem(s, s == now, Modifier.weight(1f).fillMaxHeight()) { onPick(s) } }
    }
}

/** Di lato in orizzontale e sui tablet, dove l'altezza serve al meteo. */
@Composable
fun SectionRail(now: Section, onPick: (Section) -> Unit) {
    Column(
        Modifier.fillMaxHeight().width(88.dp).background(BarColor).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(vertical = 10.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Section.values().forEach { s -> SectionItem(s, s == now, Modifier.fillMaxWidth().height(64.dp)) { onPick(s) } }
    }
}

@Composable
private fun SectionItem(s: Section, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    // Come nelle altre app: qui il testo cresce solo fino a un certo punto, perché lo spazio è fisso.
    val density = LocalDensity.current
    val font = (12f * minOf(density.fontScale, 1.1f) / density.fontScale).sp
    val lit by animateFloatAsState(if (on) 1f else 0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "sezione")
    Column(modifier.selectable(selected = on, role = Role.Tab, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 30.dp).drawBehind {
            // La pillola si allarga dal centro.
            val w = size.width * (0.5f + 0.5f * lit)
            drawRoundRect(Palette.info.copy(alpha = 0.28f * lit.coerceIn(0f, 1f)), Offset((size.width - w) / 2, 0f), Size(w, size.height), CornerRadius(size.height / 2))
        }, Alignment.Center) {
            Icon(s.icon, null, tint = if (on) Palette.text else Palette.dim, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(s.label, color = if (on) Palette.text else Palette.dim, fontSize = font, lineHeight = font * 1.2f, letterSpacing = 0.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
