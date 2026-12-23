package cz.remio.android.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import cz.remio.android.R

/** Widths of a side pane in dp: narrowest, what the content beside it keeps, and where a released drag closes the pane. */
private const val PANE_MIN = 300f
private const val MAIN_MIN = 260f
private const val PANE_CLOSE = 250f
/** A release this close to the other edge gives the pane the whole width. */
private const val FULL_WITHIN = 154f

sealed interface PaneSnap {
    data object Close : PaneSnap
    data object Full : PaneSnap
    data class Width(val dp: Float) : PaneSnap
}

fun paneMax(total: Float) = maxOf(PANE_MIN, total - MAIN_MIN)

/** Where a pane dragged to [width] comes to rest when the finger lifts. */
fun snapPane(width: Float, total: Float, closable: Boolean): PaneSnap = when {
    width < PANE_CLOSE && closable -> PaneSnap.Close
    width > total - FULL_WITHIN -> PaneSnap.Full
    else -> PaneSnap.Width(width.coerceIn(PANE_MIN, paneMax(total)))
}

/**
 * Two panes side by side on wide layouts: the content, and the open detail whose edge can be dragged. Until something is open the content
 * has the whole width. The width is remembered per [module]; the whole-width state only lasts while the pane stays open.
 */
@Composable
fun ResizablePanes(
    module: String, open: Boolean, defaultWidth: (total: Float) -> Float, onClose: () -> Unit,
    modifier: Modifier = Modifier, closable: Boolean = true,
    main: @Composable () -> Unit, pane: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    val scheme = MaterialTheme.colorScheme
    val motion = LocalMotionOn.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val total = maxWidth.value
        var saved by remember(module) { mutableFloatStateOf(prefs.getFloat("pane_$module", 0f)) }
        var full by rememberSaveable(module) { mutableStateOf(false) }
        // the width under the finger (and on its way to rest), else null
        var live by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(open) { if (!open) { full = false; live = null } }
        val rest = if (full) total else (if (saved > 0f) saved else defaultWidth(total)).coerceIn(PANE_MIN, paneMax(total))
        val width = if (open) (live ?: rest).coerceIn(0f, total) else 0f
        val mainWidth = (total - minOf(width, paneMax(total))).dp
        val covered = width >= total
        Box(Modifier.width(mainWidth).fillMaxHeight().then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) { main() }
        if (!open) return@BoxWithConstraints
        Surface(
            Modifier.align(Alignment.CenterEnd).width(width.dp).fillMaxHeight(), color = scheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = if (covered) 0.dp else 24.dp),
        ) {
            // a pane narrower than its minimum (while being closed) keeps its layout and is cut off instead
            Box(Modifier.clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).width(width.dp.coerceAtLeast(PANE_MIN.dp)).fillMaxHeight()) {
                // the pane has the cards' own tone, so inside it they step one tone up
                MaterialTheme(colorScheme = scheme.copy(background = scheme.surfaceContainerLow, surface = scheme.surfaceContainerLow, surfaceContainerLow = scheme.surfaceContainerHigh)) { pane() }
            }
        }

        fun keep(snap: PaneSnap) {
            full = snap == PaneSnap.Full
            if (snap is PaneSnap.Width) { saved = snap.dp; prefs.edit().putFloat("pane_$module", snap.dp).apply() }
            if (snap == PaneSnap.Close) onClose()
        }
        val density = LocalDensity.current.density
        val touch = remember { MutableInteractionSource() }
        val pressed by touch.collectIsPressedAsState()
        val dragged by touch.collectIsDraggedAsState()
        val held = pressed || dragged
        val label = stringResource(R.string.pane_resize)
        val wider = stringResource(R.string.pane_wider)
        val narrower = stringResource(R.string.pane_narrower)
        fun step(by: Float): Boolean { keep(PaneSnap.Width((rest + by).coerceIn(PANE_MIN, paneMax(total)))); return true }
        Box(
            Modifier.align(Alignment.CenterStart).offset(x = (total - width - 24f).coerceAtLeast(0f).dp).size(48.dp, 60.dp)
                .draggable(
                    rememberDraggableState { px -> live = ((live ?: rest) - px / density).coerceIn(0f, total) },
                    Orientation.Horizontal, interactionSource = touch, startDragImmediately = true,
                    onDragStopped = {
                        val from = live ?: return@draggable
                        val snap = snapPane(from, total, closable)
                        val to = when (snap) { PaneSnap.Close -> 0f; PaneSnap.Full -> total; is PaneSnap.Width -> snap.dp }
                        animate(from, to, animationSpec = tween(if (motion) Motion.BASE else 0, easing = Motion.EaseOut)) { v, _ -> live = v }
                        keep(snap)
                        live = null
                    },
                )
                .semantics { contentDescription = label; customActions = listOf(CustomAccessibilityAction(wider) { step(60f) }, CustomAccessibilityAction(narrower) { step(-60f) }) },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(if (held) 12.dp else 4.dp, if (held) 52.dp else 48.dp).background(if (held) scheme.onSurface else scheme.outline, RoundedCornerShape(6.dp)))
        }
    }
}
