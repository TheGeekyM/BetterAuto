package com.simoneluconi.betterauto.ui.launcher

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.ui.theme.LocalAmbient
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.RamadanTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * What the glass sits on, behind the whole launcher: the page color, the playing song's cover blurred over it,
 * darkened by night and washed white by day, or with no cover a faint glow in the accent (during Ramadan a deep teal
 * one with a lantern and a crescent drawn faintly on it). Static between songs, to stay cheap for the video sent to the car:
 * the cover is blurred once, on a small copy off the main thread (that alone is the blur on Android 10 and 11), and
 * on Android 12+ softened by the GPU, a blur of a layer that does not change (the system keeps its result until
 * the layer changes; not measured on the car).
 */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    // Only the cover: a new Track arrives on every position update, this must not recompose for those
    val art by remember { NowPlaying.track.map { it?.art }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    // A light page (day) wants the cover pale under dark text, a dark one dark under light text: flips once, mid-fade
    val light = colors.bg.luminance() > 0.5f
    val ramadan = LocalAmbient.current.ramadan
    val blurred by produceState<ImageBitmap?>(null, art, light) {
        value = art?.let { withContext(Dispatchers.Default) { runCatching { blurredCopy(it, light) }.getOrNull() } }
    }
    Box(
        modifier
            .background(colors.bg)
            .drawWithCache {
                // Ramadan's lantern and crescent, built once per size; drawn in the accent (gold then), barely there
                val motif = if (ramadan) RamadanMotif(size) else null
                onDrawBehind {
                    // The page's own light, for when nothing plays: from the top corner, as a lamp on the glass; in
                    // the ambient accent, or Ramadan's deep teal
                    val glow = if (ramadan) Color(if (light) RamadanTint.GLOW_DAY else RamadanTint.GLOW_NIGHT) else colors.accent
                    val strength = if (!ramadan) 0.10f else if (light) RamadanTint.GLOW_ALPHA_DAY else RamadanTint.GLOW_ALPHA_NIGHT
                    drawRect(
                        Brush.radialGradient(
                            listOf(glow.copy(alpha = strength), glow.copy(alpha = 0f)),
                            center = Offset(size.width * 0.12f, 0f),
                            radius = maxOf(size.width, size.height) * 0.75f,
                        ),
                    )
                    motif?.draw(this, colors.accent.copy(alpha = if (light) RamadanTint.MOTIF_ALPHA_DAY else RamadanTint.MOTIF_ALPHA_NIGHT))
                }
            },
    ) {
        // Night with nothing playing: a starry sky with tonight's moon
        if (!light && blurred == null && !ramadan) NightSky(Modifier.fillMaxSize())
        Crossfade(blurred, animationSpec = tween(900), label = "backdrop") { image ->
            if (image != null) {
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(24.dp, BlurredEdgeTreatment.Rectangle) else Modifier),
                )
            }
        }
        // The page's color over it, more toward the bottom where the bar and the pills sit (dark by night, white by
        // day): the words stay legible whatever the cover
        if (blurred != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(colors.bg.copy(alpha = 0.66f), colors.bg.copy(alpha = 0.84f)))),
            )
        }
    }
}

/**
 * Ramadan's motif on the page's glow: a lantern hanging from the top edge and a crescent beside it, our own simple
 * lines. Static and nearly invisible (a few percent of the accent, `RamadanTint`: text over it keeps its contrast, see
 * `AmbientTest`), in the status bar's empty middle rather than under the clock or the buttons.
 */
private class RamadanMotif(size: Size) {
    private val unit = minOf(size.width, size.height) / 100f
    private val x = size.width * 0.34f
    private val top = 0f
    private val stroke = Stroke(width = unit * 0.7f)
    private val lantern = Path().apply {
        // The chain, the ring, the cap, the body (wider in the middle, like a fanous), the point below
        val chainEnd = top + unit * 9f
        moveTo(x, top)
        lineTo(x, chainEnd)
        addOval(Rect(x - unit * 1.2f, chainEnd, x + unit * 1.2f, chainEnd + unit * 2.4f))
        val capTop = chainEnd + unit * 2.4f
        val capBottom = capTop + unit * 3.5f
        moveTo(x - unit * 2f, capTop + unit * 0.6f)
        lineTo(x + unit * 2f, capTop + unit * 0.6f)
        lineTo(x + unit * 4.5f, capBottom)
        lineTo(x - unit * 4.5f, capBottom)
        close()
        val bodyBottom = capBottom + unit * 11f
        moveTo(x - unit * 4.5f, capBottom)
        lineTo(x - unit * 6f, capBottom + unit * 5.5f)
        lineTo(x - unit * 4f, bodyBottom)
        lineTo(x + unit * 4f, bodyBottom)
        lineTo(x + unit * 6f, capBottom + unit * 5.5f)
        lineTo(x + unit * 4.5f, capBottom)
        // Its windows
        moveTo(x, capBottom)
        lineTo(x, bodyBottom)
        moveTo(x - unit * 6f, capBottom + unit * 5.5f)
        lineTo(x + unit * 6f, capBottom + unit * 5.5f)
        moveTo(x - unit * 4f, bodyBottom)
        lineTo(x - unit * 2.5f, bodyBottom + unit * 2.5f)
        lineTo(x + unit * 2.5f, bodyBottom + unit * 2.5f)
        lineTo(x + unit * 4f, bodyBottom)
        moveTo(x, bodyBottom + unit * 2.5f)
        lineTo(x, bodyBottom + unit * 5f)
    }
    private val crescent = Path().apply {
        val cx = x + unit * 16f
        val cy = top + unit * 10f
        val r = unit * 5f
        val full = Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }
        val cut = Path().apply { addOval(Rect(cx - r * 0.55f, cy - r * 1.15f, cx + r * 1.35f, cy + r * 0.75f)) }
        op(full, cut, PathOperation.Difference)
    }

    /** In [ink]: the accent at the motif's own faint alpha. */
    fun draw(scope: DrawScope, ink: Color) {
        scope.drawPath(lantern, ink, style = stroke)
        scope.drawPath(crescent, ink)
    }
}

/** Side of the small copy the cover is blurred at: drawn screen-wide, its pixels are what makes it soft. */
private const val BLUR_PX = 40
private const val BLUR_RADIUS = 3

/**
 * By night, the brightest a channel of the blurred cover may be (0..255). A white cover blurred is a white wash:
 * under the scrim (66% of the page at the top) and a pane of glass, grey text on it fell to about 2.3:1. Capped
 * here, the worst case stays near 4.5:1 for `text2` and well above for `text`; a dark cover keeps its own colors.
 */
private const val MAX_CHANNEL = 110

/**
 * By day, the darkest a channel may be: the mirror case, a black cover under the white scrim left grey text on the
 * bare page at 2.2:1. Lifted toward white, it stays at 4.6:1 (and dark text at 14:1): a pastel tint of the cover.
 */
private const val MIN_CHANNEL = 200

/**
 * The cover's center square brought down to [BLUR_PX] and box-blurred three times (close to a gaussian), its
 * brightness kept within what the text on it needs: no lighter than [MAX_CHANNEL] for a dark page, no darker than
 * [MIN_CHANNEL] for a [light] one.
 */
private fun blurredCopy(art: ImageBitmap, light: Boolean): ImageBitmap {
    var source = art.asAndroidBitmap()
    // A hardware bitmap cannot be read pixel by pixel
    if (source.config == Bitmap.Config.HARDWARE) source = source.copy(Bitmap.Config.ARGB_8888, false)
    val side = minOf(source.width, source.height)
    val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
    val small = Bitmap.createScaledBitmap(square, BLUR_PX, BLUR_PX, true)
    val pixels = IntArray(BLUR_PX * BLUR_PX)
    small.getPixels(pixels, 0, BLUR_PX, 0, 0, BLUR_PX, BLUR_PX)
    val scratch = IntArray(pixels.size)
    repeat(3) {
        boxBlur(pixels, scratch, BLUR_PX, horizontal = true)
        boxBlur(scratch, pixels, BLUR_PX, horizontal = false)
    }
    for (i in pixels.indices) {
        val p = pixels[i]
        val r = p shr 16 and 0xFF
        val g = p shr 8 and 0xFF
        val b = p and 0xFF
        // Scaled as a whole (toward black, or toward white by day), so the cover's hue stays
        if (light) {
            val min = minOf(r, g, b)
            if (min < MIN_CHANNEL) {
                val k = 255 - MIN_CHANNEL
                val d = 255 - min
                pixels[i] = (0xFF shl 24) or (255 - (255 - r) * k / d shl 16) or (255 - (255 - g) * k / d shl 8) or (255 - (255 - b) * k / d)
            }
        } else {
            val max = maxOf(r, g, b)
            if (max > MAX_CHANNEL) pixels[i] = (0xFF shl 24) or (r * MAX_CHANNEL / max shl 16) or (g * MAX_CHANNEL / max shl 8) or (b * MAX_CHANNEL / max)
        }
    }
    return Bitmap.createBitmap(pixels, BLUR_PX, BLUR_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** One pass of a box blur along rows or columns of a square of [n] pixels, edges clamped. */
private fun boxBlur(from: IntArray, to: IntArray, n: Int, horizontal: Boolean) {
    val window = BLUR_RADIUS * 2 + 1
    for (line in 0 until n) {
        var r = 0
        var g = 0
        var b = 0
        fun at(i: Int): Int {
            val c = i.coerceIn(0, n - 1)
            return if (horizontal) from[line * n + c] else from[c * n + line]
        }
        for (i in -BLUR_RADIUS..BLUR_RADIUS) {
            val p = at(i)
            r += p shr 16 and 0xFF
            g += p shr 8 and 0xFF
            b += p and 0xFF
        }
        for (i in 0 until n) {
            val index = if (horizontal) line * n + i else i * n + line
            to[index] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            val out = at(i - BLUR_RADIUS)
            val inn = at(i + BLUR_RADIUS + 1)
            r += (inn shr 16 and 0xFF) - (out shr 16 and 0xFF)
            g += (inn shr 8 and 0xFF) - (out shr 8 and 0xFF)
            b += (inn and 0xFF) - (out and 0xFF)
        }
    }
}

/** Where the moon is in its month: 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. Pure. */
internal object MoonPhase {
    // A new moon (2000-01-06 18:14 UTC) and the mean synodic month: within about half a day of the real phase
    private const val NEW_MOON_MS = 947_182_440_000L
    private const val MONTH_DAYS = 29.530588853

    fun of(epochMs: Long): Double {
        val months = (epochMs - NEW_MOON_MS) / 86_400_000.0 / MONTH_DAYS
        return months - kotlin.math.floor(months)
    }
}

/**
 * The night page: faint stars (the same ones every night, a third of them twinkling slowly) and the moon as it is
 * tonight ([MoonPhase]: lit from the right while it waxes, as seen from Egypt), small, in the status bar's empty
 * middle. Only the twinkle moves, in its own layer, a few percent of the light: the text over it keeps its contrast.
 */
@Composable
private fun NightSky(modifier: Modifier = Modifier) {
    val twinkle by rememberInfiniteTransition(label = "stars").animateFloat(
        0f, 1f, infiniteRepeatable(tween(6_000, easing = LinearEasing)), label = "twinkle",
    )
    val phase = remember { MoonPhase.of(System.currentTimeMillis()) }
    Box(
        modifier.graphicsLayer().drawWithCache {
            val random = kotlin.random.Random(11)
            val unit = minOf(size.width, size.height) / 100f
            val stars = List(90) {
                Star(Offset(random.nextFloat() * size.width, random.nextFloat() * size.height * 0.85f), unit * (0.12f + random.nextFloat() * 0.22f),
                    0.18f + random.nextFloat() * 0.4f, if (random.nextInt(3) == 0) random.nextFloat() else -1f)
            }
            val r = unit * 3.2f
            val c = Offset(size.width * 0.58f, unit * 8f)
            val lit = moonLit(c, r, phase)
            onDrawBehind {
                for (s in stars) {
                    val a = if (s.twinkle < 0f) s.alpha else s.alpha * (0.55f + 0.45f * kotlin.math.sin(2 * Math.PI * (twinkle + s.twinkle)).toFloat())
                    drawCircle(Color.White.copy(alpha = a), s.radius, s.at)
                }
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), c, r * 4f), r * 4f, c)
                drawCircle(Color.White.copy(alpha = 0.06f), r, c)
                drawPath(lit, Color(0xFFF4F1E6).copy(alpha = 0.85f))
            }
        },
    )
}

private class Star(val at: Offset, val radius: Float, val alpha: Float, val twinkle: Float)

/** The moon's lit part for [phase]: the lit half, closed by the terminator (an ellipse as wide as the phase says). */
internal fun moonLit(c: Offset, r: Float, phase: Double): Path {
    val k = kotlin.math.cos(2 * Math.PI * phase).toFloat()
    val disc = Rect(c.x - r, c.y - r, c.x + r, c.y + r)
    val ellipse = Rect(c.x - r * kotlin.math.abs(k), c.y - r, c.x + r * kotlin.math.abs(k), c.y + r)
    val waxing = phase < 0.5
    val crescent = k > 0
    return Path().apply {
        moveTo(c.x, c.y - r)
        // The lit half, top to bottom: the right one while waxing, the left one after the full moon
        arcTo(disc, -90f, if (waxing) 180f else -180f, false)
        // Back up the terminator: on the lit side for a crescent, across the disc for a gibbous moon
        val viaRight = if (waxing) crescent else !crescent
        arcTo(ellipse, 90f, if (viaRight) -180f else 180f, false)
        close()
    }
}
