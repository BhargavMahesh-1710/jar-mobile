package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.data.model.ReactorState
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.IndigoThinking
import com.example.ui.theme.LocalJarvisColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private data class OrbParticle(
    var angle: Float,
    var baseRadiusFraction: Float,
    var speed: Float,
    var sizeDp: Float,
    var phase: Float,
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var alpha: Float = 0.7f
)

private data class GlassBubble(
    var angle: Float,
    var orbitFraction: Float,
    var speed: Float,
    var radiusDp: Float,
    var phase: Float
)

/**
 * Hardware-accelerated Neural Reactor Holographic AI Engine:
 * - 210 micro-particles (scaled to 110 in battery-saver mode)
 * - 10 glass bubbles with refraction rims
 * - All 5 physics states: IDLE (touch repulsion), LISTENING (live RMS),
 *   THINKING (vortex recombination + synaptic lines d < 46dp),
 *   RESPONDING (concentric shockwaves), ERROR (crimson #F43F5E jitter)
 */
@Composable
fun NeuralReactorCanvas(
    state: ReactorState,
    rmsLevel: Float,
    batterySaver: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    onTapOrb: (() -> Unit)? = null
) {
    val density = LocalDensity.current
    val jarvisColors = LocalJarvisColors.current
    val particleCount = if (batterySaver) 110 else 210
    val synapticLimitPx = with(density) { 46.dp.toPx() }

    val particles = remember(particleCount) {
        val rng = Random(2026)
        List(particleCount) {
            OrbParticle(
                angle = rng.nextFloat() * (2f * PI.toFloat()),
                baseRadiusFraction = 0.19f + rng.nextFloat() * 0.27f,
                speed = (0.28f + rng.nextFloat() * 0.75f) * if (rng.nextBoolean()) 1f else -1f,
                sizeDp = 1.1f + rng.nextFloat() * 2.1f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                alpha = 0.35f + rng.nextFloat() * 0.58f
            )
        }
    }

    val bubbles = remember {
        val rng = Random(77)
        List(10) { idx ->
            GlassBubble(
                angle = (idx / 10f) * 2f * PI.toFloat(),
                orbitFraction = 0.23f + rng.nextFloat() * 0.16f,
                speed = (0.18f + rng.nextFloat() * 0.35f) * if (idx % 2 == 0) 1f else -1f,
                radiusDp = 6f + rng.nextFloat() * 10f,
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }

    var simTime by remember { mutableStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var pointerPos by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos
                simTime += dt
                frameTick++
            }
        }
    }

    Canvas(
        modifier = modifier
            .semantics { contentDescription = "Interactive Neural Reactor orb showing ${state.displayLabel}" }
            .pointerInput(Unit) {
                detectTapGestures { onTapOrb?.invoke() }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset -> pointerPos = offset },
                    onDrag = { change, _ -> pointerPos = change.position },
                    onDragEnd = { pointerPos = null },
                    onDragCancel = { pointerPos = null }
                )
            }
    ) {
        // Read frameTick so Canvas invalidates at display refresh rate
        val tick = frameTick
        val w = size.width
        val h = size.height
        val minDim = minOf(w, h)
        if (minDim <= 0f) return@Canvas
        val cx = w / 2f
        val cy = h / 2f
        val t = simTime

        val accentColor = when (state) {
            ReactorState.ERROR -> CrimsonError
            ReactorState.THINKING -> IndigoThinking
            ReactorState.LISTENING -> jarvisColors.verified
            ReactorState.RESPONDING -> ElectricCyan
            ReactorState.IDLE -> ElectricCyan
        }
        val secondaryAccent = when (state) {
            ReactorState.ERROR -> Color(0xFFFF7A90)
            ReactorState.THINKING -> ElectricCyan
            ReactorState.LISTENING -> ElectricCyan
            ReactorState.RESPONDING -> Color(0xFF7CF3FF)
            ReactorState.IDLE -> Color(0xFF0EA5E9)
        }

        val audioPulse = rmsLevel.coerceIn(0f, 1f)
        val jitterX = if (state == ReactorState.ERROR) sin(t * 70f) * minDim * 0.012f else 0f
        val jitterY = if (state == ReactorState.ERROR) cos(t * 82f) * minDim * 0.012f else 0f
        val center = Offset(cx + jitterX, cy + jitterY)

        // 1. Ambient radial halo backdrop
        val haloRadius = minDim * (0.48f + audioPulse * 0.08f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.24f + audioPulse * 0.14f),
                    secondaryAccent.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = center,
                radius = haloRadius
            ),
            radius = haloRadius,
            center = center
        )

        // 2. Concentric orbital guide rings
        listOf(0.20f, 0.30f, 0.40f).forEachIndexed { i, frac ->
            val ringRadius = minDim * frac * (1f + if (state == ReactorState.LISTENING) audioPulse * 0.09f else 0f)
            drawCircle(
                color = accentColor.copy(alpha = 0.18f - i * 0.04f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = (1.1f + if (i == 0) 0.5f else 0f) * density.density)
            )
        }

        // 3. Acoustic / Wave Release shockwaves (State A & State C)
        if (state == ReactorState.RESPONDING || state == ReactorState.LISTENING) {
            val waveCount = if (state == ReactorState.RESPONDING) 3 else 2
            for (wIdx in 0 until waveCount) {
                val speed = if (state == ReactorState.RESPONDING) 0.85f else 0.55f + audioPulse * 0.9f
                val progress = ((t * speed) + wIdx / waveCount.toFloat()) % 1f
                val waveRadius = minDim * (0.14f + progress * 0.36f)
                val alpha = (1f - progress) * (if (state == ReactorState.RESPONDING) 0.55f else (0.2f + audioPulse * 0.55f))
                drawCircle(
                    color = accentColor.copy(alpha = alpha),
                    radius = waveRadius,
                    center = center,
                    style = Stroke(width = (2.4f * (1f - progress * 0.6f)) * density.density)
                )
            }
        }

        // 4. Update & render particles
        val pointer = pointerPos
        val repulsionRadius = minDim * 0.24f
        val stateSpeedMul = when (state) {
            ReactorState.THINKING -> 2.15f
            ReactorState.ERROR -> 3.0f
            ReactorState.RESPONDING -> 1.55f
            ReactorState.LISTENING -> 1.25f + audioPulse * 1.4f
            ReactorState.IDLE -> 1.0f
        }

        for (i in particles.indices) {
            val p = particles[i]
            val angle = p.angle + t * p.speed * stateSpeedMul * 0.5f
            val harmonicWobble = when (state) {
                ReactorState.THINKING -> sin(t * 2.8f + p.phase) * 0.06f
                ReactorState.ERROR -> sin(t * 14f + p.phase) * 0.03f
                ReactorState.LISTENING -> sin(t * 4f + p.phase) * (0.02f + audioPulse * 0.07f)
                ReactorState.RESPONDING -> cos(t * 3.2f + p.phase) * 0.045f
                ReactorState.IDLE -> sin(t * 1.2f + p.phase) * 0.022f
            }
            val burstBoost = if (state == ReactorState.RESPONDING) {
                ((t * 0.85f + p.phase) % 1f) * 0.07f
            } else 0f

            val r = minDim * (p.baseRadiusFraction + harmonicWobble + burstBoost)
            var px = center.x + cos(angle) * r
            var py = center.y + sin(angle) * r * (if (state == ReactorState.THINKING) 0.92f else 1f)

            // Real-time magnetic touch repulsion (mobile equivalent of desktop hover)
            if (pointer != null) {
                val dx = px - pointer.x
                val dy = py - pointer.y
                val dist = hypot(dx, dy)
                if (dist > 0.1f && dist < repulsionRadius) {
                    val force = ((repulsionRadius - dist) / repulsionRadius) * minDim * 0.11f
                    px += (dx / dist) * force
                    py += (dy / dist) * force
                }
            }

            p.x = px
            p.y = py

            val pColor = if (i % 3 == 0) secondaryAccent else accentColor
            drawCircle(
                color = pColor.copy(alpha = p.alpha),
                radius = p.sizeDp * density.density * (1f + audioPulse * 0.35f),
                center = Offset(px, py)
            )
        }

        // 5. State B — Synaptic network lines (d < 46dp)
        if (state == ReactorState.THINKING || (state == ReactorState.IDLE && tick >= 0L)) {
            val maxConnections = if (state == ReactorState.THINKING) 110 else 40
            var drawn = 0
            val stride = if (state == ReactorState.THINKING) 2 else 5
            for (i in particles.indices step stride) {
                val a = particles[i]
                for (j in (i + stride) until particles.size step stride) {
                    val b = particles[j]
                    val dx = a.x - b.x
                    val dy = a.y - b.y
                    val dist = hypot(dx, dy)
                    if (dist < synapticLimitPx) {
                        val lineAlpha = (1f - dist / synapticLimitPx) *
                            (if (state == ReactorState.THINKING) 0.58f else 0.18f)
                        drawLine(
                            color = accentColor.copy(alpha = lineAlpha),
                            start = Offset(a.x, a.y),
                            end = Offset(b.x, b.y),
                            strokeWidth = (if (state == ReactorState.THINKING) 1.25f else 0.8f) * density.density
                        )
                        drawn++
                        if (drawn >= maxConnections) break
                    }
                }
                if (drawn >= maxConnections) break
            }
        }

        // 6. 10 Glass Bubbles with refraction borders (dissolve slightly during THINKING)
        val bubbleScaleAlpha = if (state == ReactorState.THINKING) 0.28f else 1f
        bubbles.forEach { b ->
            val a = b.angle + t * b.speed * (if (state == ReactorState.ERROR) 2.2f else 0.7f)
            val rad = minDim * (b.orbitFraction + sin(t * 1.4f + b.phase) * 0.025f + audioPulse * 0.04f)
            val bx = center.x + cos(a) * rad
            val by = center.y + sin(a) * rad
            val br = b.radiusDp * density.density * (1f + audioPulse * 0.35f) *
                (if (state == ReactorState.THINKING) 0.58f else 1f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f * bubbleScaleAlpha),
                        accentColor.copy(alpha = 0.10f * bubbleScaleAlpha),
                        Color.Transparent
                    ),
                    center = Offset(bx - br * 0.28f, by - br * 0.28f),
                    radius = br * 1.15f
                ),
                radius = br,
                center = Offset(bx, by)
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.52f * bubbleScaleAlpha),
                radius = br,
                center = Offset(bx, by),
                style = Stroke(width = 1.1f * density.density)
            )
        }

        // 7. Living Core Sphere
        val coreRadius = minDim * (0.115f + sin(t * 2.6f) * 0.008f + audioPulse * 0.045f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.92f),
                    accentColor.copy(alpha = 0.88f),
                    secondaryAccent.copy(alpha = 0.35f),
                    Color.Transparent
                ),
                center = center,
                radius = coreRadius * 1.55f
            ),
            radius = coreRadius * 1.55f,
            center = center
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.8f),
            radius = coreRadius,
            center = center,
            style = Stroke(width = 1.8f * density.density)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = coreRadius * 0.38f,
            center = center
        )
    }
}
