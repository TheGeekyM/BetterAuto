package com.simoneluconi.betterauto.ui.widgets

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

/**
 * The full player's page (and the radio's and the phone's), under the whole screen: a still picture with a glowing wave
 * across it, dark blue by night, pale by day (both made for this screen's 20:9), faded into the page so it stays a hint
 * behind the controls. Nothing moves.
 */
@Composable
internal fun MusicBackdrop(modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val picture = if (colors.bg.luminance() > 0.5f) R.drawable.music_backdrop_day else R.drawable.music_backdrop
    Image(painterResource(picture), null, modifier.background(colors.bg), contentScale = ContentScale.Crop, alpha = PICTURE_ALPHA)
}

private const val PICTURE_ALPHA = 0.5f
