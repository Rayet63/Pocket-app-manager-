package dev.antigem.appmanager

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class BackgroundType(val label: String) {
    SPACE("Space"),
    CIRCLES("Circles"),
    PARTICLES("Particles"),
    GRID("Grid"),
    RINGS("Rings"),
    MESH("Aurora Mesh"),
    NONE("None"),
}

private const val TWO_PI = 2f * PI.toFloat()

@Composable
internal fun AnimatedBackgroundLayer(
    type: BackgroundType,
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    isAmoled: Boolean,
    enableParallax: Boolean,
    speedMultiplier: Float = 1f,
    isScrolling: () -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    if (type == BackgroundType.NONE) return
    Box(modifier.fillMaxSize()) {
        val parallax = rememberParallaxTilt(enabled = enableParallax && speedMultiplier > 0f)
        when (type) {
            BackgroundType.SPACE -> SpaceBackground(isDark, isAmoled, accent, parallax, speedMultiplier, isScrolling)
            BackgroundType.CIRCLES -> CirclesBackground(accent, secondaryAccent, isDark, parallax, speedMultiplier, isScrolling)
            BackgroundType.PARTICLES -> ParticlesBackground(accent, secondaryAccent, isDark, parallax, speedMultiplier, isScrolling)
            BackgroundType.GRID -> GridBackground(accent, secondaryAccent, isDark, parallax, speedMultiplier, isScrolling)
            BackgroundType.RINGS -> RingsBackground(accent, secondaryAccent, isDark, parallax, speedMultiplier, isScrolling)
            BackgroundType.MESH -> MeshBackground(accent, secondaryAccent, isDark, isAmoled, parallax, speedMultiplier, isScrolling)
            BackgroundType.NONE -> Unit
        }
    }
}

@Composable
private fun rememberParallaxTilt(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val target = remember { mutableStateOf(Offset.Zero) }
    val smoothed = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(context, lifecycleOwner, enabled) {
        if (!enabled) {
            target.value = Offset.Zero
            smoothed.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensorManager == null || accel == null) return@DisposableEffect onDispose {}

        var baseX: Float? = null
        var baseY: Float? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                val startX = baseX ?: x.also { baseX = it }
                val startY = baseY ?: y.also { baseY = it }
                val dx = ((x - startX) / 3.5f).coerceIn(-1f, 1f)
                val dy = ((y - startY) / 3.5f).coerceIn(-1f, 1f)
                val newTarget = Offset(-dx, dy)
                if (kotlin.math.abs(newTarget.x - target.value.x) > 0.008f || kotlin.math.abs(newTarget.y - target.value.y) > 0.008f) {
                    target.value = newTarget
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sensorManager.unregisterListener(listener) }
    }

    LaunchedEffect(enabled, lifecycleOwner) {
        if (!enabled) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                withFrameNanos { _ ->
                    val cur = smoothed.value
                    val tgt = target.value
                    smoothed.value = Offset(
                        cur.x + (tgt.x - cur.x) * 0.13f,
                        cur.y + (tgt.y - cur.y) * 0.13f,
                    )
                }
            }
        }
    }
    return smoothed
}

@Composable
private fun rememberAnimatedClock(speedMultiplier: Float, isScrolling: () -> Boolean = { false }): State<Float> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val timeMs = remember { mutableFloatStateOf(0f) }
    val currentSpeed by rememberUpdatedState(speedMultiplier)

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            var frameIndex = 0
            while (isActive) {
                withFrameNanos { frameNanos ->
                    frameIndex++
                    // Half-rate while the list is scrolling: the motion stays continuous,
                    // but the background leaves more GPU/CPU headroom to the list.
                    if (frameIndex and 1 == 0 && isScrolling()) return@withFrameNanos
                    if (lastNanos != 0L && currentSpeed > 0f) {
                        val deltaMs = ((frameNanos - lastNanos) / 1_000_000f).coerceIn(0f, 64f)
                        timeMs.floatValue = (timeMs.floatValue + deltaMs * currentSpeed) % 3_600_000f
                    }
                    lastNanos = frameNanos
                }
            }
        }
    }
    return timeMs
}

// --- 1. SPACE BACKGROUND (3D starfield + twinkling + occasional meteor) ---

private const val STAR_COUNT = 240

private class StarField {
    val x = FloatArray(STAR_COUNT)
    val y = FloatArray(STAR_COUNT)
    val size = FloatArray(STAR_COUNT)
    val baseAlpha = FloatArray(STAR_COUNT)
    val tint = IntArray(STAR_COUNT)
    val depth = FloatArray(STAR_COUNT)
    val progress = FloatArray(STAR_COUNT)
    val twinkle = FloatArray(STAR_COUNT)
    private val speed = FloatArray(STAR_COUNT)
    private val twinkleRate = FloatArray(STAR_COUNT)

    init {
        for (i in 0 until STAR_COUNT) {
            val depthLayer = i / STAR_COUNT.toFloat()
            place(i, (i * 137.5f) % 360f)
            size[i] = 0.7f + Random.nextFloat() * 1.25f
            baseAlpha[i] = 0.55f + Random.nextFloat() * 0.45f
            tint[i] = Random.nextFloat().let { if (it < 0.65f) 0 else if (it < 0.85f) 1 else 2 }
            twinkleRate[i] = 0.5f + Random.nextFloat()
            twinkle[i] = Random.nextFloat() * TWO_PI
            depth[i] = depthLayer
            speed[i] = 0.28f + depthLayer * 1.9f
            progress[i] = Random.nextFloat()
        }
    }

    fun advance(deltaMs: Float) {
        val travel = 0.0022f * (deltaMs / 16.67f)
        for (i in 0 until STAR_COUNT) {
            twinkle[i] = (twinkle[i] + travel * 36f * twinkleRate[i]) % TWO_PI
            progress[i] += travel * speed[i]
            if (progress[i] >= 1f) {
                progress[i] -= 1f
                place(i, Random.nextFloat() * 360f)
            }
        }
    }

    private fun place(i: Int, angleDegrees: Float) {
        val angleRad = (angleDegrees * PI / 180.0).toFloat()
        var distance: Float
        do {
            distance = sqrt(Random.nextFloat()) * 1.5f
        } while (distance < 0.14f)
        x[i] = cos(angleRad) * distance
        y[i] = sin(angleRad) * distance
    }
}

private data class MeteorState(
    val startX: Float,
    val startY: Float,
    val angle: Float,
    val length: Float,
    val depth: Float,
)

/**
 * Caches the two full-screen nebula shaders for the current viewport. Without this they were
 * rebuilt (native shader allocation included) on every single frame.
 */
private class NebulaGlowCache(
    private val isDark: Boolean,
    private val isAmoled: Boolean,
    private val accent: Color,
    private val warm: Color,
) {
    var center1 = Offset.Zero
    var center2 = Offset.Zero
    var radius1 = 0f
    var radius2 = 0f
    var brush1: Brush = Brush.radialGradient(listOf(Color.Transparent, Color.Transparent))
    var brush2: Brush = Brush.radialGradient(listOf(Color.Transparent, Color.Transparent))
    private var width = -1f
    private var height = -1f

    fun ensure(size: Size) {
        if (size.width == width && size.height == height) return
        width = size.width
        height = size.height
        val nebulaAlpha = when {
            isAmoled -> 0.11f
            isDark -> 0.17f
            else -> 0.10f
        }
        center1 = Offset(width * 0.8f, height * 0.2f)
        center2 = Offset(width * 0.15f, height * 0.75f)
        radius1 = width * 0.75f
        radius2 = width * 0.55f
        brush1 = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = nebulaAlpha), Color.Transparent),
            center = center1,
            radius = radius1,
        )
        brush2 = Brush.radialGradient(
            colors = listOf(warm.copy(alpha = nebulaAlpha * 0.6f), Color.Transparent),
            center = center2,
            radius = radius2,
        )
    }
}

@Composable
private fun SpaceBackground(
    isDark: Boolean,
    isAmoled: Boolean,
    accent: Color,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val starTints = remember(isDark, accent) {
        if (isDark) listOf(Color.White, accent.copy(alpha = 0.95f), Color(0xFFFFE4BE))
        else listOf(Color(0xFF1A2530), accent, Color(0xFF5C4223))
    }
    val stars = remember { StarField() }
    val step = remember { mutableIntStateOf(0) }
    val currentSpeed by rememberUpdatedState(speedMultiplier)

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            var frameIndex = 0
            while (isActive) {
                withFrameNanos { frameNanos ->
                    frameIndex++
                    if (frameIndex and 1 == 0 && isScrolling()) return@withFrameNanos
                    if (lastNanos != 0L && currentSpeed > 0f) {
                        val deltaMs = ((frameNanos - lastNanos) / 1_000_000f).coerceIn(0f, 50f) * currentSpeed
                        stars.advance(deltaMs)
                        step.intValue++
                    }
                    lastNanos = frameNanos
                }
            }
        }
    }

    val meteors = remember { List(3) { mutableStateOf<MeteorState?>(null) } }
    val meteorProgresses = remember { List(3) { Animatable(0f) } }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            kotlinx.coroutines.coroutineScope {
                meteors.indices.forEach { slot ->
                    launch {
                        try {
                            delay(slot * 1_100L + Random.nextLong(600L, 1_800L))
                            while (isActive) {
                                delay(Random.nextLong(2_200L, 6_000L))
                                if (currentSpeed <= 0f) continue
                                val angle = if (Random.nextBoolean()) 130f + Random.nextFloat() * 20f else 30f + Random.nextFloat() * 20f
                                meteors[slot].value = MeteorState(
                                    startX = Random.nextFloat(),
                                    startY = Random.nextFloat() * 0.32f,
                                    angle = angle,
                                    length = 72f + Random.nextFloat() * 58f,
                                    depth = 0.45f + Random.nextFloat() * 0.55f,
                                )
                                meteorProgresses[slot].snapTo(0f)
                                meteorProgresses[slot].animateTo(1f, tween(Random.nextInt(850, 1250), easing = LinearOutSlowInEasing))
                                meteors[slot].value = null
                            }
                        } finally {
                            meteors[slot].value = null
                        }
                    }
                }
            }
        }
    }

    val nebulaCache = remember(isDark, isAmoled, accent, starTints[2]) {
        NebulaGlowCache(isDark = isDark, isAmoled = isAmoled, accent = accent, warm = starTints[2])
    }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val glow = nebulaCache
            glow.ensure(size)
            val width = size.width
            val height = size.height
            val centerX = width * 0.5f
            val centerY = height * 0.5f
            val tiltX = parallax.value.x * 16f * density
            val tiltY = parallax.value.y * 16f * density
            val cullMargin = 48f * density

            // Read the animation tick so this draw block is invalidated every frame.
            step.intValue

            translate(tiltX * 0.6f, tiltY * 0.6f) {
                drawCircle(brush = glow.brush1, radius = glow.radius1, center = glow.center1)
            }
            translate(tiltX * 0.4f, tiltY * 0.4f) {
                drawCircle(brush = glow.brush2, radius = glow.radius2, center = glow.center2)
            }

            for (i in 0 until STAR_COUNT) {
                val z = (1f - stars.progress[i]).coerceAtLeast(0.01f)
                if (z !in 0.05f..1.5f) continue
                val perspective = 1f / z
                val baseX = stars.x[i] * width * 0.5f
                val baseY = stars.y[i] * height * 0.5f
                val parallaxStrength = stars.depth[i] * 2.5f * (1f - z.coerceIn(0f, 1f))
                val finalX = centerX + baseX * perspective + tiltX * parallaxStrength
                val finalY = centerY + baseY * perspective + tiltY * parallaxStrength
                if (finalX < -cullMargin || finalX > width + cullMargin || finalY < -cullMargin || finalY > height + cullMargin) continue

                val finalSize = stars.size[i] * density * perspective * 0.45f
                val fadeIn = if (z > 1.3f) ((1.5f - z) / 0.2f).coerceIn(0f, 1f) else 1f
                val fadeOut = if (z < 0.15f) (z / 0.15f).coerceIn(0f, 1f) else 1f
                val distAlpha = when {
                    z > 0.6f -> ((1f - z) / 0.4f).coerceIn(0f, 1f)
                    z < 0.3f -> (z / 0.3f).coerceIn(0f, 1f)
                    else -> 1f
                }
                val twinkle = if (z > 0.5f) 0.7f + 0.3f * sin(stars.twinkle[i]) else 1f
                val alpha = (stars.baseAlpha[i] * distAlpha * fadeIn * fadeOut * twinkle).coerceIn(0f, 1f)
                val color = starTints[stars.tint[i]]
                val head = Offset(finalX, finalY)

                if (finalSize > 1.8f) {
                    drawCircle(color = color, radius = finalSize * 1.8f, center = head, alpha = alpha * 0.20f)
                }
                drawCircle(color = color, radius = finalSize, center = head, alpha = alpha)
            }

            meteors.indices.forEach { slot ->
                val m = meteors[slot].value ?: return@forEach
                val p = meteorProgresses[slot].value
                val angleRad = (m.angle * PI / 180.0).toFloat()
                val cosA = cos(angleRad)
                val sinA = sin(angleRad)
                val travelDist = width * 1.8f * p
                val curX = m.startX * width + travelDist * cosA + tiltX * m.depth
                val curY = m.startY * height + travelDist * sinA + tiltY * m.depth
                val length = m.length * density
                val tailX = curX - length * cosA
                val tailY = curY - length * sinA
                val starColor = starTints[0]

                drawLine(
                    brush = Brush.linearGradient(
                        0f to starColor.copy(alpha = 0.32f),
                        1f to Color.Transparent,
                        start = Offset(curX, curY),
                        end = Offset(tailX, tailY),
                    ),
                    start = Offset(curX, curY),
                    end = Offset(tailX, tailY),
                    strokeWidth = 4.5f * density,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    brush = Brush.linearGradient(
                        0f to starColor.copy(alpha = 0.95f),
                        1f to Color.Transparent,
                        start = Offset(curX, curY),
                        end = Offset(tailX, tailY),
                    ),
                    start = Offset(curX, curY),
                    end = Offset(tailX, tailY),
                    strokeWidth = 1.4f * density,
                    cap = StrokeCap.Round,
                )
            }
        }
    )
}

// --- 2. CIRCLES BACKGROUND ---

private class CircleSpec(
    val x: Float, val swayX: Float, val periodX: Float,
    val y: Float, val swayY: Float, val periodY: Float,
    val radiusDp: Float, val useSecondary: Boolean, val alpha: Float, val depth: Float,
)

private val CIRCLE_SPECS = listOf(
    CircleSpec(0.20f, 0.05f, 8000f, 0.22f, 0.03f, 7000f, 130f, false, 0.14f, 0.8f),
    CircleSpec(0.84f, 0.03f, 9000f, 0.18f, 0.04f, 6500f, 96f, true, 0.11f, 0.6f),
    CircleSpec(0.72f, 0.04f, 7500f, 0.45f, 0.04f, 8500f, 70f, true, 0.12f, 0.4f),
    CircleSpec(0.82f, 0.04f, 9500f, 0.79f, 0.03f, 7200f, 110f, false, 0.10f, 0.7f),
    CircleSpec(0.22f, 0.04f, 8200f, 0.77f, 0.04f, 6800f, 64f, false, 0.12f, 0.5f),
    CircleSpec(0.52f, 0.03f, 8800f, 0.89f, 0.03f, 7800f, 78f, true, 0.11f, 0.6f),
)

@Composable
private fun CirclesBackground(
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val time = rememberAnimatedClock(speedMultiplier, isScrolling)
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val tiltX = parallax.value.x * 18f * density
        val tiltY = parallax.value.y * 18f * density
        val alphaBoost = if (isDark) 1f else 1.15f

        CIRCLE_SPECS.forEach { c ->
            val x = c.x + c.swayX * sin(t * TWO_PI / c.periodX)
            val y = c.y + c.swayY * sin(t * TWO_PI / c.periodY)
            val center = Offset(size.width * x + tiltX * c.depth, size.height * y + tiltY * c.depth)
            val color = if (c.useSecondary) secondaryAccent else accent
            drawCircle(color = color, radius = c.radiusDp * density, center = center, alpha = (c.alpha * alphaBoost).coerceAtMost(0.35f))
        }
    }
}

// --- 3. PARTICLES BACKGROUND ---

private class Particle(
    var x: Float, var y: Float, var vx: Float, var vy: Float, val radiusDp: Float, val useSecondary: Boolean,
)

@Composable
private fun ParticlesBackground(
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val particles = remember {
        ArrayList<Particle>(55).apply {
            repeat(55) { i ->
                val radius = when {
                    i % 10 == 0 -> 2.4f + Random.nextFloat() * 1.4f
                    i % 3 == 0 -> 1.4f + Random.nextFloat() * 1.1f
                    else -> 0.9f + Random.nextFloat() * 0.9f
                }
                add(Particle(Random.nextFloat(), Random.nextFloat(), (Random.nextFloat() - 0.5f) * 0.00020f, (Random.nextFloat() - 0.5f) * 0.00020f, radius, i % 2 == 1))
            }
        }
    }
    val step = remember { mutableIntStateOf(0) }
    val screenX = remember { FloatArray(particles.size) }
    val screenY = remember { FloatArray(particles.size) }
    val currentSpeed by rememberUpdatedState(speedMultiplier)

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            var frameIndex = 0
            while (isActive) {
                withFrameNanos { frameNanos ->
                    frameIndex++
                    if (frameIndex and 1 == 0 && isScrolling()) return@withFrameNanos
                    if (lastNanos != 0L && currentSpeed > 0f) {
                        val deltaMs = ((frameNanos - lastNanos) / 1_000_000f).coerceIn(0f, 50f) * currentSpeed
                        val scale = deltaMs / 16.67f
                        particles.forEach { p ->
                            var nx = p.x + p.vx * scale
                            var ny = p.y + p.vy * scale
                            if (nx < 0.02f) { p.vx = abs(p.vx); nx = 0.02f }
                            if (nx > 0.98f) { p.vx = -abs(p.vx); nx = 0.98f }
                            if (ny < 0.02f) { p.vy = abs(p.vy); ny = 0.02f }
                            if (ny > 0.98f) { p.vy = -abs(p.vy); ny = 0.98f }
                            p.x = nx
                            p.y = ny
                        }
                        step.intValue++
                    }
                    lastNanos = frameNanos
                }
            }
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        step.intValue
        val tiltX = parallax.value.x * 12f * density
        val tiltY = parallax.value.y * 12f * density
        val maxDist = 110f * density

        for (i in particles.indices) {
            val p = particles[i]
            val depthScale = (p.radiusDp / 3.5f).coerceIn(0.3f, 1f)
            screenX[i] = p.x * size.width + tiltX * depthScale
            screenY[i] = p.y * size.height + tiltY * depthScale
        }

        val lineAlpha = if (isDark) 0.16f else 0.12f
        for (i in particles.indices) {
            for (j in i + 1 until particles.size) {
                val dx = screenX[i] - screenX[j]
                val dy = screenY[i] - screenY[j]
                val d2 = dx * dx + dy * dy
                if (d2 < maxDist * maxDist) {
                    val ratio = 1f - sqrt(d2) / maxDist
                    drawLine(
                        color = accent.copy(alpha = ratio * lineAlpha),
                        start = Offset(screenX[i], screenY[i]),
                        end = Offset(screenX[j], screenY[j]),
                        strokeWidth = 0.9f * density,
                    )
                }
            }
        }

        val dotAlpha = if (isDark) 0.55f else 0.42f
        particles.forEachIndexed { i, p ->
            val color = if (p.useSecondary) secondaryAccent else accent
            drawCircle(color = color.copy(alpha = dotAlpha), radius = p.radiusDp * density, center = Offset(screenX[i], screenY[i]))
        }
    }
}

// --- 4. BREATHING GRID BACKGROUND ---

@Composable
private fun GridBackground(
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val time = rememberAnimatedClock(speedMultiplier, isScrolling)
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val tiltX = parallax.value.x * 8f * density
        val tiltY = parallax.value.y * 8f * density
        val spacing = 26f * density
        val cols = (size.width / spacing).roundToInt().coerceAtLeast(2) + 1
        val rows = (size.height / spacing).roundToInt().coerceAtLeast(2) + 1
        val cellW = size.width / (cols - 1).toFloat()
        val cellH = size.height / (rows - 1).toFloat()
        val maxDist = sqrt(size.width * size.width + size.height * size.height) * 0.5f

        val srcAX = size.width * (0.5f + 0.32f * sin(t * TWO_PI / 23000f))
        val srcAY = size.height * (0.5f + 0.30f * sin(t * TWO_PI / 31000f + 1.1f))
        val srcBX = size.width * (0.5f + 0.32f * sin(t * TWO_PI / 27000f + 2.4f))
        val srcBY = size.height * (0.5f + 0.30f * cos(t * TWO_PI / 19000f + 0.4f))

        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bx = col * cellW + tiltX
                val by = row * cellH + tiltY
                val dx = bx - size.width * 0.5f
                val dy = by - size.height * 0.5f
                val dist = sqrt(dx * dx + dy * dy)
                val distA = sqrt((bx - srcAX) * (bx - srcAX) + (by - srcAY) * (by - srcAY))
                val distB = sqrt((bx - srcBX) * (bx - srcBX) + (by - srcBY) * (by - srcBY))
                val wave = 0.5f * (
                    sin(t * TWO_PI / 3800f - distA / density * 0.036f) +
                        sin(t * TWO_PI / 4300f - distB / density * 0.036f + 1.7f)
                    )
                val radius = (1.6f + wave * 0.85f).coerceAtLeast(0.35f) * density
                val edgeDim = (1f - dist / maxDist).coerceIn(0.45f, 1f)
                val alpha = ((if (isDark) 0.32f else 0.25f) + wave * 0.12f) * edgeDim
                val color = if ((col + row) % 2 == 0) accent else secondaryAccent
                drawCircle(color = color.copy(alpha = alpha.coerceIn(0f, 0.52f)), radius = radius, center = Offset(bx, by))
            }
        }
    }
}

// --- 5. RINGS BACKGROUND ---

@Composable
private fun RingsBackground(
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val time = rememberAnimatedClock(speedMultiplier, isScrolling)
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val tiltX = parallax.value.x * 16f * density
        val tiltY = parallax.value.y * 16f * density
        val maxR = size.maxDimension * 0.72f
        val ringCount = 6

        for (i in 0 until ringCount) {
            val phase = ((t / 9000f) + i / ringCount.toFloat()) % 1f
            val radius = (0.12f + phase * 0.88f) * maxR
            val alpha = sin(phase * PI.toFloat()) * (if (isDark) 0.24f else 0.18f)
            val cx = size.width * (0.5f + 0.08f * sin(t * TWO_PI / 14000f + i)) + tiltX * (0.4f + i * 0.1f)
            val cy = size.height * (0.42f + 0.08f * cos(t * TWO_PI / 17000f + i)) + tiltY * (0.4f + i * 0.1f)
            val color = if (i % 2 == 0) accent else secondaryAccent
            drawCircle(
                color = color.copy(alpha = alpha.coerceIn(0f, 0.35f)),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = (1.6f + (1f - phase) * 1.4f) * density),
            )
        }
    }
}

// --- 6. AURORA MESH BACKGROUND (pure radial gradients, zero blur shaders) ---

@Composable
private fun MeshBackground(
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    isAmoled: Boolean,
    parallax: State<Offset>,
    speedMultiplier: Float,
    isScrolling: () -> Boolean = { false },
) {
    val time = rememberAnimatedClock(speedMultiplier, isScrolling)
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val tiltX = parallax.value.x * 20f * density
        val tiltY = parallax.value.y * 20f * density
        val alpha = when {
            isAmoled -> 0.18f
            isDark -> 0.25f
            else -> 0.20f
        }

        val blobs = listOf(
            Triple(0.22f + 0.18f * sin(t * TWO_PI / 15000f), 0.20f + 0.14f * cos(t * TWO_PI / 19000f), accent),
            Triple(0.78f + 0.16f * cos(t * TWO_PI / 17000f), 0.38f + 0.18f * sin(t * TWO_PI / 21000f), secondaryAccent),
            Triple(0.45f + 0.22f * sin(t * TWO_PI / 23000f + 1.5f), 0.80f + 0.14f * cos(t * TWO_PI / 16000f), accent),
        )
        val radius = size.maxDimension * 0.62f
        blobs.forEachIndexed { idx, (fx, fy, color) ->
            val center = Offset(size.width * fx + tiltX * (0.5f + idx * 0.2f), size.height * fy + tiltY * (0.5f + idx * 0.2f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }
}
