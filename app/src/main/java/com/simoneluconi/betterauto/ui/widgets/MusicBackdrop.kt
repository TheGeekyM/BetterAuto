package com.simoneluconi.betterauto.ui.widgets

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.palette.graphics.Palette
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.theme.AmbientAnchor
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The full player's page (and the radio's), under the whole screen: by night a still picture, dark blue with a glowing
 * wave; by day the page's colour lit by the song's own colour (picked from its cover, [tint]; the theme's accent without one), from behind the cover on the left and faintly from the far
 * corner. Nothing moves; a new song fades to its colour.
 */
@Composable
internal fun MusicBackdrop(tint: Color?, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val light = colors.bg.luminance() > 0.5f
    // By night blues, whatever the cover (the route's deep blue, ice blue in the far corner); by day the song's colour
    val glow by animateColorAsState(if (light) tint ?: colors.accent else colors.map.route, tween(900), label = "musicTint")
    val corner by animateColorAsState(if (light) glow else Color(AmbientAnchor.DAY.night), tween(900), label = "musicCorner")
    // A light page takes less of it, or the dark text greys out
    val strength = if (light) 0.28f else 0.42f
    // By night a picture of its own: dark blue with a glowing wave across it (made for this screen's 20:9)
    if (!light) {
        // Faded into the page, so it stays a hint behind the controls
        Image(painterResource(R.drawable.music_backdrop), null, modifier.background(colors.bg), contentScale = ContentScale.Crop, alpha = PICTURE_ALPHA)
        return
    }
    Box(
        modifier.background(colors.bg).drawBehind {
            val reach = maxOf(size.width, size.height)
            drawRect(
                Brush.radialGradient(
                    listOf(glow.copy(alpha = strength), glow.copy(alpha = 0f)),
                    center = Offset(size.width * 0.27f, size.height * 0.5f), radius = reach * 0.6f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(corner.copy(alpha = strength * if (light) 0.45f else 0.7f), corner.copy(alpha = 0f)),
                    center = Offset(size.width, size.height), radius = reach * 0.55f,
                ),
            )
        },
    )
}

/** The radio page's: the same still glow, in the colour of the radio's picture (read once, off the main thread). */
@Composable
internal fun RadioBackdrop(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tint by produceState<Color?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.radio_default, BitmapFactory.Options().apply { inSampleSize = 4 })
                Palette.from(bitmap).maximumColorCount(16).generate().let { it.vibrantSwatch ?: it.dominantSwatch }?.rgb?.let { Color(it) }
            }.getOrNull()
        }
    }
    MusicBackdrop(tint, modifier)
}

private const val PICTURE_ALPHA = 0.5f
