package cz.remio.android.ui

import android.app.Activity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import cz.remio.android.R

/*
 * The sign-in screens (artifact page "Mobil · přihlášení"): the picture on top and the form on a sheet over it, side by side
 * on an unfolded phone or a tablet. The picture keeps the brand blue under every palette, the form follows the theme (D-027).
 */

/** Height of the cropped screenshots over their width. */
private const val SHOT_RATIO = 836f / 1486f

/**
 * [compact] shrinks the picture to the mark, while typing or showing an error; [lower] starts the sheet further down
 * (the server step has less to show). [content] gets whether the keyboard is up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginShell(compact: Boolean, lower: Boolean = false, content: @Composable ColumnScope.(keyboard: Boolean) -> Unit, foot: @Composable (keyboard: Boolean) -> Unit) {
    val ime = WindowInsets.isImeVisible
    val surface = MaterialTheme.colorScheme.surface
    BoxWithConstraints(Modifier.fillMaxSize().background(surface)) {
        if (maxWidth >= 700.dp && maxHeight >= 600.dp) {
            StatusIcons(overPicture = false)
            val pane = if (maxWidth >= 800.dp) 412.dp else maxWidth * 0.52f
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(pane).fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 40.dp, vertical = 20.dp)) {
                    Mark(MaterialTheme.colorScheme.onSurface)
                    Box(Modifier.weight(1f), Alignment.Center) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) { content(false) }
                    }
                    foot(false)
                }
                WideArt(Modifier.weight(1f).fillMaxSize().systemBarsPadding().padding(top = 8.dp, bottom = 8.dp, end = 8.dp))
            }
            return@BoxWithConstraints
        }
        // no picture where it would push the form away: a phone on its side, the largest text
        val plain = maxHeight < 500.dp || LocalDensity.current.fontScale >= 1.6f
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val top by animateDpAsState(
            when {
                plain -> status
                compact -> status + if (ime) 76.dp else 122.dp
                else -> min(if (lower) 330.dp else 286.dp, maxHeight * if (lower) 0.4f else 0.36f)
            },
            label = "sheet",
        )
        StatusIcons(overPicture = !plain)
        if (!plain) {
            PhoneArt(compact, status, Modifier.fillMaxWidth().height(top + 40.dp))
        }
        val shape = if (plain) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier.padding(top = top).fillMaxSize().shadow(if (plain) 0.dp else 12.dp, shape).background(surface, shape)
                .navigationBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.weight(1f).widthIn(max = 488.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
                content(ime)
                // on a low screen the foot scrolls with the form instead of covering it
                if (plain) foot(ime)
            }
            if (!plain) Box(Modifier.widthIn(max = 488.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) { foot(ime) }
        }
    }
}

/**
 * White status bar icons while the blue picture is under them, the theme's otherwise. Set on every composition, because
 * unfolding the phone keeps the window's last choice.
 */
@Composable
private fun StatusIcons(overPicture: Boolean) {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
    SideEffect { bars?.isAppearanceLightStatusBars = light && !overPicture }
    DisposableEffect(light) { onDispose { bars?.isAppearanceLightStatusBars = light } }
}

@Composable
private fun PhoneArt(compact: Boolean, status: Dp, modifier: Modifier) {
    Art(modifier) {
        if (!compact) Shot(R.drawable.login_shot_home, 190.dp, Modifier.align(Alignment.TopEnd).offset(x = (-22).dp, y = status + 149.dp))
        Mark(Color.White, Modifier.padding(start = 24.dp, top = status + 8.dp))
        if (!compact) {
            Headline(28, Modifier.padding(start = 24.dp, top = status + 62.dp))
            LoginCard(task = true, Modifier.padding(start = 20.dp, top = status + 166.dp))
        }
    }
}

@Composable
private fun WideArt(modifier: Modifier) {
    BoxWithConstraints(modifier.clip(RoundedCornerShape(24.dp))) {
        val width = maxWidth
        val height = maxHeight
        Art(Modifier.fillMaxSize()) {
            Shot(R.drawable.login_shot_today, 270.dp, Modifier.offset(x = 40.dp, y = height * 0.40f))
            Shot(R.drawable.login_shot_home, 270.dp, Modifier.offset(x = 190.dp, y = height * 0.50f))
            Headline(32, Modifier.padding(start = 40.dp, top = 52.dp))
            Text(
                stringResource(R.string.login_art_text), Modifier.padding(start = 40.dp, top = 140.dp).width(min(width - 80.dp, 390.dp)),
                color = Color.White.copy(alpha = 0.82f), fontSize = 14.sp, lineHeight = 20.sp,
            )
            LoginCard(task = true, Modifier.align(Alignment.TopEnd).offset(x = (-20).dp, y = height * 0.31f))
            LoginCard(task = false, Modifier.align(Alignment.BottomStart).offset(x = 20.dp, y = (-30).dp))
        }
    }
}

/** Gradient, two lights and the rings, with the text of the picture kept at its drawn size. */
@Composable
private fun Art(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val dark = isDark()
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        Box(modifier.clipToBounds().drawBehind { backdrop(dark) }, content = content)
    }
}

@Composable
private fun isDark() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

private fun DrawScope.backdrop(dark: Boolean) {
    drawRect(
        Brush.linearGradient(
            0f to Color(if (dark) 0xFF070F26 else 0xFF0B1D45), 0.48f to Color(if (dark) 0xFF0A2458 else 0xFF0A3F9E),
            1f to Color(if (dark) 0xFF0C4A94 else 0xFF1579E6),
            start = Offset(size.width * 0.25f, 0f), end = Offset(size.width * 0.75f, size.height),
        ),
    )
    fun light(color: Color, x: Float, y: Float) {
        val center = Offset(size.width * x, size.height * y)
        val radius = maxOf(size.width, size.height) * 0.55f
        drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius))
    }
    light(if (dark) Color(0x734696EB) else Color(0xBF7AC4FF), 0.88f, 0.06f)
    light(if (dark) Color(0x596E50E6) else Color(0x8C785CFF), 0.04f, 1f)
    val rings = Offset(size.width - 90.dp.toPx(), 60.dp.toPx())
    for (r in listOf(90, 140, 190, 240, 279)) drawCircle(Color.White.copy(alpha = 0.14f), r.dp.toPx(), rings, style = Stroke(1.dp.toPx()))
}

@Composable
private fun Shot(id: Int, width: Dp, modifier: Modifier) {
    val shape = RoundedCornerShape(width * 0.12f)
    Image(
        painterResource(id), null,
        modifier.wrapContentWidth(Alignment.Start, unbounded = true).wrapContentHeight(Alignment.Top, unbounded = true)
            .width(width).aspectRatio(SHOT_RATIO).shadow(24.dp, shape).border(0.5.dp, Color.White.copy(alpha = 0.35f), shape).clip(shape),
    )
}

/** A floating card over the screenshots: the urgent reminder or the lunch. */
@Composable
private fun LoginCard(task: Boolean, modifier: Modifier) {
    val dark = isDark()
    val shape = RoundedCornerShape(16.dp)
    val ink = if (dark) Color(0xFFF2F2F4) else Color(0xFF1B1B1F)
    val muted = if (dark) Color(0xFFB4B4BA) else Color(0xFF5A5D66)
    Row(
        modifier.shadow(12.dp, shape).background(if (dark) Color(0xF0303036) else Color(0xF2FFFFFF), shape).padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (task) Box(Modifier.size(30.dp).background(Color(0xFF0A6CFF), RoundedCornerShape(8.dp)), Alignment.Center) { Ic(ic.check, tint = Color.White, size = 18.dp) }
        else Box(Modifier.width(4.dp).height(30.dp).background(Color(if (dark) 0xFF4DA3FF else 0xFF0066CC), RoundedCornerShape(2.dp)))
        Column {
            Text(stringResource(if (task) R.string.login_card_task else R.string.login_card_event), color = ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(if (task) R.string.login_card_task_detail else R.string.login_card_event_detail), color = muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun Headline(size: Int, modifier: Modifier) {
    Text(
        stringResource(R.string.login_headline), modifier.semantics { heading() }, color = Color.White,
        fontSize = size.sp, lineHeight = (size * 1.18f).sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp,
    )
}

@Composable
private fun Mark(color: Color, modifier: Modifier = Modifier) {
    Row(modifier.padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).background(Brush.verticalGradient(listOf(Color(0xFF3B8BFF), Color(0xFF0A64E8))), RoundedCornerShape(8.dp)),
            Alignment.Center,
        ) { Ic(ic.check, tint = Color.White, size = 18.dp) }
        Text("remio", color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** Dot, host and the way back to the server step. */
@Composable
internal fun ServerChip(host: String, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(OkColor, RoundedCornerShape(4.dp)))
        Text(
            host, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.material3.TextButton(onChange) { Text(stringResource(R.string.server_change)) }
    }
}
