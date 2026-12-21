package com.simoneluconi.betterauto.ui.voice

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.theme.DayColors
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The assistant's mind, in a HUD as a cockpit draws a target (two thin circles, ticks at the four points, a lit dot at
 * each corner, a line out on each side): a glowing globe of ribbons and orbits (`res/drawable-nodpi/voice_mind.webp`,
 * its sky taken out: its light is its opacity, so it lies on anything, a fading layer too, with no square round it), turning slowly, its heart pulsing and sparks
 * twinkling round it. [level] swells it (the voice while it listens); [tint] other than the listening blue washes it
 * toward that colour (green while it speaks). Hard-coded colours on purpose: the screen is dark under it in day and
 * night alike. Every motion turns a whole number of times per loop, so the loop never jumps.
 */
@Composable
internal fun VoiceOrb(level: Float, tint: Color, modifier: Modifier = Modifier) {
    val loop by rememberInfiniteTransition(label = "voiceOrb").animateFloat(
        0f, 1f, infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing)), label = "voiceOrbLoop",
    )
    val swell by animateFloatAsState(level.coerceIn(0f, 1f), tween(140), label = "voiceOrbSwell")
    // By day the pale globe, its edge fading into the light stage
    val day = LocalVoiceInk.current === DayColors
    val picture = ImageBitmap.imageResource(if (day) R.drawable.voice_mind_day else R.drawable.voice_mind)
    val sparks = remember { Random(11).let { r -> FloatArray(SPARKS * 3) { r.nextFloat() } } }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = min(maxWidth.value, maxHeight.value).dp
        Canvas(Modifier.size(side)) {
            hud(if (day) VoiceRingListening else Cyan)
            mind(picture, loop * TAU, swell, tint, sparks, day)
        }
    }
}

private fun DrawScope.mind(picture: ImageBitmap, a: Float, level: Float, tint: Color, sparks: FloatArray, day: Boolean) {
    val c = center
    // The globe itself is about 60% of its picture, the orbits the rest
    val box = size.minDimension * 0.86f * (1f + 0.07f * level + 0.015f * sin(a * 6))
    // Multiplied, so the dark round it stays dark and only the light takes the colour
    // (by day the pale round it would take it too: a lighter wash there)
    val wash = tint.takeIf { it != VoiceRingListening }?.let { ColorFilter.tint(lerp(it, Core, if (day) 0.7f else 0.4f), BlendMode.Modulate) }
    val r = box * 0.3f
    // Its glow on the dark round it
    drawCircle(Brush.radialGradient(listOf(lerp(Cyan, tint, 0.3f).copy(alpha = 0.18f), Violet.copy(alpha = 0.06f), Color.Transparent), c, r * 1.8f), r * 1.8f, c)
    rotate(a * 57.2958f, c) {
        drawImage(
            picture,
            dstOffset = IntOffset((c.x - box / 2).toInt(), (c.y - box / 2).toInt()),
            dstSize = IntSize(box.toInt(), box.toInt()),
            colorFilter = wash,
        )
    }
    // The heart pulsing, brighter as the voice rises
    val heart = r * (0.25f + 0.12f * level)
    drawCircle(
        Brush.radialGradient(listOf(Core.copy(alpha = 0.35f + 0.4f * level), lerp(Cyan, tint, 0.3f).copy(alpha = 0.2f), Color.Transparent), c, heart),
        heart, c, blendMode = BlendMode.Plus,
    )
    // Sparks round it, twinkling
    for (s in 0 until SPARKS) {
        val ang = sparks[s * 3] * TAU + a
        val dist = r * (1.2f + sparks[s * 3 + 1] * 0.9f)
        val tw = 0.5f + 0.5f * sin(a * (2 + s % 4) + sparks[s * 3 + 2] * TAU)
        drawCircle(Core, (1f + tw).dp.toPx(), Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist), alpha = 0.2f + 0.6f * tw)
    }
}

/** The HUD round the mind: thin circles, ticks, corner dots and the side lines. */
private fun DrawScope.hud(line: Color) {
    val c = center
    val r = size.minDimension / 2 * 0.96f
    val hair = 1.dp.toPx()
    drawCircle(line.copy(alpha = 0.22f), r, c, style = Stroke(hair))
    drawCircle(line.copy(alpha = 0.14f), r * 0.86f, c, style = Stroke(hair))
    for (i in 0 until 4) {
        val a = i * HALF_PI
        val dx = cos(a); val dy = sin(a)
        drawLine(line.copy(alpha = 0.55f), Offset(c.x + dx * r * 0.93f, c.y + dy * r * 0.93f), Offset(c.x + dx * r * 1.04f, c.y + dy * r * 1.04f), 2.dp.toPx())
        val d = a + HALF_PI / 2
        val dot = Offset(c.x + cos(d) * r * 0.86f, c.y + sin(d) * r * 0.86f)
        drawCircle(line.copy(alpha = 0.25f), 9.dp.toPx(), dot)
        drawCircle(Core, 3.5.dp.toPx(), dot)
    }
    val reach = r * 0.7f
    for (side in listOf(-1f, 1f)) {
        val from = Offset(c.x + side * r * 1.04f, c.y)
        val to = Offset(c.x + side * (r * 1.04f + reach), c.y)
        drawLine(Brush.linearGradient(listOf(line.copy(alpha = 0.45f), Color.Transparent), from, to), from, to, hair * 1.5f)
    }
}

/** The assistant's blue while it listens, and its green while it speaks (the header, the pills, the mind's light). */
val VoiceRingListening = Color(0xFF3D8BFF)
val VoiceRingSpeaking = Color(0xFF2FD180)

private const val LOOP_MS = 60_000
private const val TAU = (2 * PI).toFloat()
private const val HALF_PI = (PI / 2).toFloat()
private const val SPARKS = 36

private val Cyan = Color(0xFF6FE3FF)
private val Core = Color(0xFFE6FAFF)
private val Violet = Color(0xFFB18CFF)
