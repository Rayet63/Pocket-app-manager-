package dev.antigem.appmanager

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorFilter.Companion.tint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.withFrameNanos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/**
 * The gear is replaced by the reference's solid inner emblem. The surrounding glass bubble
 * supplies the only ring; this asset contains no circular outline.
 */
@Composable
internal fun SettingsGlyph(color: Color, modifier: Modifier = Modifier, custom: Boolean? = null) {
    if (custom ?: AppSettings.settingsIconCustom.value) {
        Image(
            painter = painterResource(R.drawable.settings_emblem),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit,
            colorFilter = tint(color),
        )
    } else GeneralSettingsGlyph(color, modifier)
}

@Composable
internal fun GeneralSettingsGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.43f
        val points = Path()
        repeat(32) { index ->
            val toothPhase = index % 4
            val r = radius * if (toothPhase < 2) 0.76f else 1f
            val angle = (-90.0 + index * 360.0 / 32.0) * PI / 180.0
            val point = Offset(center.x + cos(angle).toFloat() * r, center.y + sin(angle).toFloat() * r)
            if (index == 0) points.moveTo(point.x, point.y) else points.lineTo(point.x, point.y)
        }
        points.close()
        drawPath(points, color, style = Stroke(width = size.minDimension * 0.075f))
        drawCircle(color, radius = size.minDimension * 0.15f, center = center, style = Stroke(width = size.minDimension * 0.075f))
    }
}

/** A restrained, uniform expansion on press for the home-screen Settings bubble. */
@Composable
internal fun Modifier.settingsBubblePress(onClick: () -> Unit): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 1.045f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 650f),
        label = "settingsBubblePress",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        interactionSource = interactionSource,
        indication = null,
        onClick = onClick,
    )
}

/** The same reference crescent is used for the refresh action and the pull progress animation. */
@Composable
internal fun RefreshGlyph(
    color: Color,
    modifier: Modifier = Modifier,
    spinning: Boolean = false,
    custom: Boolean? = null,
) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(spinning) {
        if (spinning) {
            // Positive rotation is clockwise. Keep the head leading and loop without a reset jump.
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(2400, easing = LinearEasing),
                )
            }
        } else {
            // Finish the in-progress turn before resting at zero so a fast refresh never snaps.
            val degreesLeft = (360f - (rotation.value % 360f)) % 360f
            if (degreesLeft > 0.1f) {
                val remainingMs = (2400f * degreesLeft / 360f).roundToInt().coerceAtLeast(1)
                rotation.animateTo(
                    targetValue = rotation.value + degreesLeft,
                    animationSpec = tween(remainingMs, easing = LinearEasing),
                )
            }
            rotation.snapTo(0f)
        }
    }

    val useCustom = custom ?: AppSettings.refreshIconCustom.value
    if (useCustom) {
        Image(
            painter = painterResource(R.drawable.dragon_crescent),
            contentDescription = null,
            modifier = modifier.rotate(rotation.value),
            contentScale = ContentScale.Fit,
            colorFilter = tint(color),
        )
    } else GeneralRefreshGlyph(color, modifier.rotate(rotation.value))
}

@Composable
internal fun GeneralRefreshGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val unit = size.minDimension
        drawTaperedArrow(color, center, unit * 0.33f, unit * 0.105f, unit * 0.19f, unit * 0.25f, 200f, 330f)
        drawTaperedArrow(color, center, unit * 0.33f, unit * 0.105f, unit * 0.19f, unit * 0.25f, 20f, 150f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTaperedArrow(
    color: Color,
    center: Offset,
    radius: Float,
    shaftWidth: Float,
    headLength: Float,
    headWidth: Float,
    startDegrees: Float,
    endDegrees: Float,
) {
    val steps = 40
    fun angleAt(index: Int) = (startDegrees + (endDegrees - startDegrees) * index / steps) * PI / 180.0
    fun point(angle: Double, r: Float) = Offset(center.x + cos(angle).toFloat() * r, center.y + sin(angle).toFloat() * r)
    val outer = (0..steps).map { index ->
        val angle = angleAt(index)
        val width = shaftWidth * index / steps
        point(angle, radius + width / 2f)
    }
    val inner = (0..steps).map { index ->
        val angle = angleAt(index)
        val width = shaftWidth * index / steps
        point(angle, radius - width / 2f)
    }
    val end = angleAt(steps)
    val tipBase = point(end, radius)
    val tangent = Offset(-sin(end).toFloat(), cos(end).toFloat())
    val radial = Offset(cos(end).toFloat(), sin(end).toFloat())
    val arrowTip = Offset(tipBase.x + tangent.x * headLength, tipBase.y + tangent.y * headLength)
    val headSide = Offset(radial.x * headWidth / 2f, radial.y * headWidth / 2f)
    val path = Path().apply {
        moveTo(outer.first().x, outer.first().y) // zero-width tapered tail
        outer.drop(1).forEach { lineTo(it.x, it.y) }
        lineTo(tipBase.x + headSide.x, tipBase.y + headSide.y)
        lineTo(arrowTip.x, arrowTip.y)
        lineTo(tipBase.x - headSide.x, tipBase.y - headSide.y)
        lineTo(inner.last().x, inner.last().y)
        inner.dropLast(1).asReversed().forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, color)
}

/**
 * Small four-point sparkle for the About “New” capsule. Drawn in the same flat accent style
 * as the other glyphs so it follows the active theme colour.
 */
@Composable
internal fun SparkleGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension
        fun star(cx: Float, cy: Float, outer: Float, inner: Float) {
            val path = Path()
            repeat(8) { index ->
                val angle = (-90.0 + index * 45.0) * PI / 180.0
                val radius = if (index % 2 == 0) outer else inner
                val x = cx + cos(angle).toFloat() * radius
                val y = cy + sin(angle).toFloat() * radius
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color)
        }
        star(unit * 0.40f, unit * 0.42f, unit * 0.34f, unit * 0.11f)
        star(unit * 0.78f, unit * 0.24f, unit * 0.15f, unit * 0.05f)
        star(unit * 0.79f, unit * 0.72f, unit * 0.10f, unit * 0.035f)
    }
}

/**
 * Tappable settings emblem. Each tap adds angular velocity; friction settles to a slow idle turn.
 * A short stack of faint, offset copies gives a restrained speed trail without blurring the shape.
 */
@Composable
internal fun SpinningSettingsEmblem(color: Color, size: Dp, modifier: Modifier = Modifier) {
    var angle by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(34f) }
    val interactionSource = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val seconds = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                // A 0.9 s decay time keeps the tap spin visibly active for about three seconds.
                speed = (speed * exp(-seconds / 0.9f)).coerceAtLeast(34f)
                angle = (angle + speed * seconds) % 360f
            }
        }
    }

    val blurAmount = ((speed - 170f) / 830f).coerceIn(0f, 1f)
    val ghostStep = speed * 0.0065f
    Box(
        modifier
            .size(size)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) {
                speed = (speed + 900f).coerceAtMost(1000f)
            },
        contentAlignment = Alignment.Center,
    ) {
        for (ghost in 4 downTo 1) {
            Image(
                painter = painterResource(R.drawable.settings_emblem),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .rotate(angle - ghostStep * ghost),
                contentScale = ContentScale.Fit,
                colorFilter = tint(color.copy(alpha = color.alpha * 0.20f * blurAmount / ghost)),
            )
        }
        Image(
            painter = painterResource(R.drawable.settings_emblem),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().rotate(angle),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(color),
        )
    }
}

/** Pull-to-refresh mark: the dragon crescent replaces the stock spinner on Home and Storage. */
@Composable
internal fun BoxScope.PullRefreshMark(state: PullToRefreshState, refreshing: Boolean, sky: Unit) {
    val fraction = state.distanceFraction
    if (!refreshing && fraction <= 0.01f) return
    val visible = if (refreshing) 1f else fraction.coerceIn(0f, 1f)

    Box(
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = 8.dp)
            .graphicsLayer {
                alpha = visible
                scaleX = 0.6f + 0.4f * visible
                scaleY = 0.6f + 0.4f * visible
            }
    ) {
        GlassSurface(sky, Modifier.size(38.dp), RoundedCornerShape(50)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RefreshGlyph(
                    color = Green,
                    modifier = Modifier
                        .size(width = 30.dp, height = 36.dp)
                        .rotate(if (refreshing) 0f else 300f * fraction),
                    spinning = refreshing,
                )
            }
        }
    }
}
