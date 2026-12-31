package it.cielo.meteo.ui

import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/**
 * Come si muove Cielo. Tutto breve, perché il meteo si guarda di fretta; e chi ha tolto le animazioni dal telefono non le
 * vede neanche qui, ci pensa Compose.
 */
object Motion {
    private const val OUT = 100
    private const val IN = 230

    // Prima sparisce il vecchio, poi compare il nuovo: due testi uno sull'altro non si leggono.
    private val show = fadeIn(tween(IN - 60, delayMillis = 60))
    private val hide = fadeOut(tween(OUT))
    private fun <T> move() = tween<T>(IN, easing = FastOutSlowInEasing)

    /** Una pagina che si apre dal punto toccato ([from]); con [back] ci rientra. */
    fun open(from: TransformOrigin, back: Boolean): ContentTransform {
        val near = if (back) 1.06f else 0.86f
        val far = if (back) 0.86f else 1.06f
        return ContentTransform(show + scaleIn(move(), near, from), hide + scaleOut(move(), far, from), sizeTransform = null)
    }

    /** Pagine sorelle, una di fianco all'altra: [dir] positivo va avanti. */
    fun side(dir: Int): ContentTransform {
        val d = dir.coerceIn(-1, 1)
        return ContentTransform(show + slideInHorizontally(move()) { it / 10 * d }, hide + slideOutHorizontally(move()) { -it / 10 * d }, sizeTransform = null)
    }

    /** Lo stesso posto, visto in un altro modo. */
    fun swap(): ContentTransform = ContentTransform(show + scaleIn(move(), 0.96f), hide, sizeTransform = null)

    val none = ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
}

/** Sotto il dito si abbassa appena e poi torna su. Si vede anche con un tocco rapidissimo. */
@Composable
fun Modifier.pressed(source: InteractionSource, to: Float = 0.97f): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(source) {
        source.interactions.collectLatest {
            when (it) {
                is PressInteraction.Press -> scale.animateTo(to, tween(90))
                is PressInteraction.Release -> { scale.animateTo(to, tween(60)); scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
                is PressInteraction.Cancel -> scale.animateTo(1f, spring(stiffness = Spring.StiffnessMedium))
            }
        }
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Una pagina che se ne sta andando ([gone]) si vede ancora per un attimo, ma non sente più il dito. */
@Composable
fun Modifier.deafWhen(gone: Boolean): Modifier {
    val deaf by rememberUpdatedState(gone)
    return pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (deaf) e.changes.forEach { it.consume() } } } }
}

/** Il fondo della voce scelta, che scivola da una all'altra delle [count] in fila. Con [line] è solo una riga in basso. */
@Composable
fun Modifier.slider(index: Int, count: Int, color: Color, radius: Dp = 10.dp, line: Dp? = null): Modifier {
    val at by animateFloatAsState(index.toFloat(), spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "scelta")
    return drawBehind {
        val w = size.width / count
        val h = line?.toPx() ?: size.height
        drawRoundRect(color, Offset(w * at.coerceIn(0f, count - 1f), size.height - h), Size(w, h), CornerRadius(if (line == null) radius.toPx() else h / 2))
    }
}
