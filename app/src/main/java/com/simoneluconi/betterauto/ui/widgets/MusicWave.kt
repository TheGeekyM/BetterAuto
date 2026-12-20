package com.simoneluconi.betterauto.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.media.AudioLevels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import com.simoneluconi.betterauto.ui.theme.AmbientAnchor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The music page's sound-wave look. The bars are not the song's audio (no app shares that): a shape of their own,
 * the same for a song every time, picked from its title.
 */
// ponytail: a made-up wave; the real one would need the audio's levels, which the players don't give
internal object MusicWave {
    /** [count] bar heights in 0.15..1 for [seed], smooth like a song's loudness with some grain. */
    fun heights(seed: String, count: Int): FloatArray {
        val s = (seed.hashCode() and 0xFFFF) / 6553.6f
        return FloatArray(count) { i ->
            val x = i.toFloat()
            val swell = 0.55f + 0.45f * sin(x * 0.11f + s)
            val grain = abs(sin(x * 1.7f + s * 3f) * sin(x * 0.53f + s))
            (0.15f + 0.85f * swell * (0.45f + 0.55f * grain)).coerceIn(0.15f, 1f)
        }
    }

    /** Draws [heights] as rounded bars across the area, those left of [played] (0..1) in [on], with a glow. */
    fun DrawScope.bars(heights: FloatArray, played: Float, on: Color, off: Color, glow: Boolean) {
        val step = size.width / heights.size
        val barW = step * 0.5f
        heights.forEachIndexed { i, h ->
            val x = i * step + (step - barW) / 2
            val barH = size.height * h
            val lit = (i + 0.5f) / heights.size <= played
            val top = (size.height - barH) / 2
            if (lit && glow) drawRoundRect(on.copy(alpha = 0.22f), Offset(x - barW, top - barW), Size(barW * 3, barH + barW * 2), CornerRadius(barW * 1.5f))
            drawRoundRect(if (lit) on else off, Offset(x, top), Size(barW, barH), CornerRadius(barW / 2))
        }
    }
}

/**
 * While [playing]: rays of dots all around a disc of [radius], violet by it and cyan-blue at the tips (the theme's day
 * or night variants), each ray as long as its band of the sound the phone plays
 * ([AudioLevels]: low notes at the top, high at the bottom, the two sides mirrored); when the phone gives no levels,
 * they breathe on their own. Nothing drawn, nothing read, while paused.
 */
internal fun Modifier.colorWaves(playing: Boolean, seed: String, radius: Dp): Modifier = composed {
    if (!playing) return@composed this
    val context = LocalContext.current
    DisposableEffect(Unit) { onDispose(AudioLevels.acquire(context.applicationContext)) }
    val levels by AudioLevels.bands.collectAsStateWithLifecycle()
    val colors = LocalCarColors.current
    val night = colors.text.luminance() > 0.5f
    // Violet by the cover to cyan-blue at the tips, the theme's day or night variants
    val inkIn = Color(if (night) AmbientAnchor.DUSK.night else AmbientAnchor.DUSK.day)
    val inkOut = Color(if (night) AmbientAnchor.DAY.night else AmbientAnchor.DAY.day)
    val heights = remember(seed) { MusicWave.heights(seed, RAYS) }
    val time by rememberInfiniteTransition(label = "waves").animateFloat(
        0f, 1f, infiniteRepeatable(tween(WAVE_LOOP_MS, easing = LinearEasing)), label = "wavesTime",
    )
    drawBehind {
        val center = Offset(size.width / 2, size.height / 2)
        val inner = radius.toPx() + 4.dp.toPx()
        val room = size.minDimension / 2 - inner
        val step = room / MAX_DOTS
        val small = 0.7.dp.toPx()
        val big = 2.8.dp.toPx()
        val loop = time * 2 * PI.toFloat()
        for (ray in 0 until RAYS) {
            // From the top, clockwise
            val angle = ray * 2 * PI.toFloat() / RAYS - PI.toFloat() / 2
            // The band under this ray (mirrored left and right, lows at the top), else a breath of its own
            val level = levels?.let { smoothBand(it, ray, RAYS) }
                ?: (0.3f + 0.5f * abs(sin(loop * 2 + ray * 0.29f)) * heights[ray % heights.size])
            // Always a few faint dots by the cover, then as many as the sound reaches
            val dots = (MIN_DOTS + level * (MAX_DOTS - MIN_DOTS)).toInt().coerceIn(MIN_DOTS, MAX_DOTS)
            val dx = cos(angle)
            val dy = sin(angle)
            for (d in 0 until dots) {
                // Small and violet by the cover, bigger and cyan-blue out at the tip
                val t = d.toFloat() / (MAX_DOTS - 1)
                val r = inner + step * (d + 0.5f)
                drawCircle(
                    lerp(inkIn, inkOut, t).copy(alpha = 0.55f + 0.45f * t),
                    small + (big - small) * t,
                    Offset(center.x + dx * r, center.y + dy * r),
                )
            }
        }
    }
}

/** The band for ray [i] of [count], mirrored left and right, averaged with its neighbours so the shape flows. */
private fun smoothBand(bands: FloatArray, i: Int, count: Int): Float {
    val half = count / 2
    fun at(p: Int): Float {
        val q = ((p % count) + count) % count
        return bands[((if (q < half) q else count - 1 - q) * bands.size / half).coerceIn(0, bands.size - 1)]
    }
    return (at(i - 1) + 2 * at(i) + at(i + 1)) / 4f
}

private const val RAYS = 120
private const val MIN_DOTS = 3
private const val MAX_DOTS = 18
private const val WAVE_LOOP_MS = 8_000

/** The "NOW PLAYING" pill on the round cover, between two small waves. */
@Composable
internal fun NowPlayingTab(modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    Row(
        modifier.glass(CircleShape) { it.glass }.padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TinyWave()
        CarLabel(stringResource(R.string.music_now_playing_tab), 15.sp, colors.text, weight = FontWeight.Bold)
        TinyWave()
    }
}

@Composable
private fun TinyWave() {
    val color = LocalCarColors.current.text2
    Row(Modifier.height(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (h in floatArrayOf(0.4f, 0.8f, 1f, 0.6f, 0.3f)) {
            Box(Modifier.width(2.dp).fillMaxHeight(h).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}
