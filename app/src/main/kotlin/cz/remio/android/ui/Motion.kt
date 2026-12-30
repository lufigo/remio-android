package cz.remio.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import kotlinx.coroutines.launch

/** Motion tokens: strong ease-out for things that enter or leave, quick durations (UI stays under 300 ms). */
object Motion {
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    /** For something that moves back to where it was (a refused drag slides home). */
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    const val FAST = 120
    const val BASE = 200
    const val SLOW = 260
}

/** False when the user turned system animations off ("Remove animations" / animator scale 0): then nothing moves. */
val LocalMotionOn = compositionLocalOf { true }

/** Rows of a lazy list fade in, slide to their new place and fade out, so adding, deleting and completing a task is legible. */
@Composable
fun LazyItemScope.rowMotion(): Modifier =
    if (LocalMotionOn.current) Modifier.animateItem(
        fadeInSpec = tween(Motion.BASE, easing = Motion.EaseOut),
        placementSpec = tween<IntOffset>(Motion.SLOW, easing = Motion.EaseOut),
        fadeOutSpec = tween(Motion.FAST, easing = Motion.EaseOut),
    ) else Modifier

/** Press feedback: the element sinks a little under the finger. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, to: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed && LocalMotionOn.current) to else 1f, tween(Motion.FAST, easing = Motion.EaseOut), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s }
}

/** A number that rolls to its new value instead of jumping. */
@Composable
fun CountText(count: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    if (!LocalMotionOn.current) { Text(count.toString(), modifier, style = style, color = color); return }
    AnimatedContent(
        count, modifier,
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(tween(Motion.BASE, easing = Motion.EaseOut)) { if (up) it / 3 else -it / 3 } + fadeIn(tween(Motion.BASE, easing = Motion.EaseOut))) togetherWith
                (slideOutVertically(tween(Motion.FAST, easing = Motion.EaseOut)) { if (up) -it / 3 else it / 3 } + fadeOut(tween(Motion.FAST)))
        },
        label = "count",
    ) { Text(it.toString(), style = style, color = color) }
}

/** Opening something slides it in from the right, going back slides it out; switching between the main tabs only cross-fades. */
fun screenTransition(from: String, to: String, on: Boolean): ContentTransform {
    // without a size transform too: the two screens differ in height (the bar), which would otherwise animate
    if (!on || switchesModule(from, to)) return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    val a = depth(from); val b = depth(to)
    return when {
        topIndex(from) >= 0 && topIndex(to) >= 0 || a == b ->
            fadeIn(tween(Motion.BASE, easing = Motion.EaseOut)) togetherWith fadeOut(tween(Motion.FAST, easing = Motion.EaseOut))
        b > a -> (slideInHorizontally(tween(Motion.SLOW, easing = Motion.EaseOut)) { it / 8 } + fadeIn(tween(Motion.BASE, easing = Motion.EaseOut))) togetherWith
            fadeOut(tween(Motion.FAST, easing = Motion.EaseOut))
        else -> (fadeIn(tween(Motion.BASE, easing = Motion.EaseOut)) togetherWith
            (slideOutHorizontally(tween(Motion.BASE, easing = Motion.EaseOut)) { it / 8 } + fadeOut(tween(Motion.BASE, easing = Motion.EaseOut)))).apply { targetContentZIndex = -1f }
    }
}

/** Tasks, notes and calendar are three apps side by side, not one screen deeper than another: switching between them is instant. */
internal fun switchesModule(from: String, to: String): Boolean {
    val a = kindOf(from); val b = kindOf(to)
    return a != b && a in MODULE_ROOTS && b in MODULE_ROOTS
}

private val MODULE_ROOTS = setOf("home", "notes", "calendar")

/** The module a destination belongs to, as far as the bottom bar cares. */
internal fun moduleOf(dest: String): String = kindOf(dest).takeIf { it == "notes" || it == "calendar" } ?: "home"

private fun depth(d: String) = when (kindOf(d)) {
    "home", "search", "settings" -> 0
    "task", "trash", "tags", "share", "reminders", "account", "notepage", "event" -> 2
    // the calendar's page leads to the synchronization and that one to the CalDAV apps
    "set" -> when (d) { "set:sync" -> 2; "set:caldav" -> 3; else -> 1 }
    "eventedit", "eventnew" -> 3
    else -> 1
}

/**
 * The round checkbox of a task. A tap that completes it confirms itself: the circle fills, the check mark bounces in,
 * a ring pulses out and the phone ticks, and only then (about 0.7 s) is the task completed, otherwise it would leave
 * Today before the confirmation could be seen. Reopening, menus and turned-off animations act at once. The visible
 * circle stays 24 dp, the area that takes the tap is 48 dp (Fitts).
 */
@Composable
fun CheckCircle(done: Boolean, color: Color, enabled: Boolean = true, onToggle: () -> Unit) {
    val motion = LocalMotionOn.current
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var completing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val latest by androidx.compose.runtime.rememberUpdatedState(onToggle)
    // tapped, but not completed yet: leaving the screen during the pulse must not lose the tap
    val unsent = androidx.compose.runtime.remember { booleanArrayOf(false) }
    fun send() { if (unsent[0]) { unsent[0] = false; latest() } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { send() } }
    val shown = done || completing
    val ring = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    val fill by androidx.compose.animation.animateColorAsState(if (shown) color else color.copy(alpha = 0f), tween(if (motion) Motion.FAST else 0, easing = Motion.EaseOut), label = "fill")
    androidx.compose.foundation.layout.Box(
        // a square, not clipped: a clip would cut the corners off the tap area too
        Modifier.size(48.dp)
            .toggleable(
                shown, androidx.compose.runtime.remember { MutableInteractionSource() }, androidx.compose.material3.ripple(bounded = false, radius = 20.dp, color = color),
                enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox,
            ) {
                if (completing) return@toggleable
                if (done || !motion) { latest(); return@toggleable }
                completing = true
                unsent[0] = true
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                scope.launch { ring.snapTo(0f); ring.animateTo(1f, tween(500, easing = Motion.EaseOut)) }
                scope.launch {
                    kotlinx.coroutines.delay(700)
                    send()
                    // the change comes back through the database: until then the check stays, or it would blink off;
                    // a recurring task never gets done, it only moves on, so the wait has an end
                    kotlinx.coroutines.delay(400)
                    completing = false
                }
            },
        androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(24.dp)
                .drawBehind {
                    val p = ring.value
                    if (p > 0f && p < 1f) drawCircle(color, radius = size.minDimension / 2 * (1f + 0.9f * p), alpha = 0.7f * (1f - p), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
                .clip(androidx.compose.foundation.shape.CircleShape).background(fill).border(2.dp, color, androidx.compose.foundation.shape.CircleShape),
            androidx.compose.ui.Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                shown,
                enter = if (motion) androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 600f), initialScale = 0.3f) + fadeIn(tween(Motion.FAST)) else EnterTransition.None,
                exit = if (motion) fadeOut(tween(Motion.FAST)) else ExitTransition.None,
            ) { Ic(ic.check, tint = Color.White, size = 16.dp) }
        }
    }
}

/** An icon that appears and disappears with a short fade and scale instead of jumping in. */
@Composable
fun SwapIn(visible: Boolean, content: @Composable () -> Unit) {
    if (!LocalMotionOn.current) { if (visible) content(); return }
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = fadeIn(tween(Motion.BASE, easing = Motion.EaseOut)) + androidx.compose.animation.scaleIn(tween(Motion.BASE, easing = Motion.EaseOut), initialScale = 0.6f),
        exit = fadeOut(tween(Motion.FAST)) + androidx.compose.animation.scaleOut(tween(Motion.FAST), targetScale = 0.6f),
    ) { content() }
}

/**
 * A checklist box in a note: ticking it pops a ring out of the box and ticks the phone once, so the tick confirms
 * itself. The line stays where it is, so nothing waits. Material's checkbox already takes taps in 48 dp.
 */
@Composable
fun PulsingCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?) {
    val motion = LocalMotionOn.current
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ring = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    val color = androidx.compose.material3.MaterialTheme.colorScheme.primary
    androidx.compose.foundation.layout.Box(
        Modifier.drawBehind {
            val p = ring.value
            if (p > 0f && p < 1f) {
                val side = 18.dp.toPx() * (1f + 0.8f * p)
                drawRoundRect(
                    color, topLeft = androidx.compose.ui.geometry.Offset((size.width - side) / 2, (size.height - side) / 2),
                    size = androidx.compose.ui.geometry.Size(side, side), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx() * (1f + 0.8f * p)),
                    alpha = 0.7f * (1f - p), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                )
            }
        },
    ) {
        androidx.compose.material3.Checkbox(checked, onCheckedChange = onCheckedChange?.let { set ->
            { v: Boolean ->
                if (v && motion) {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                    scope.launch { ring.snapTo(0f); ring.animateTo(1f, tween(500, easing = Motion.EaseOut)) }
                }
                set(v)
            }
        })
    }
}
