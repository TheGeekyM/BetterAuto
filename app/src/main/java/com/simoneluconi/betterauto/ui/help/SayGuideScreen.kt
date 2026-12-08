package com.simoneluconi.betterauto.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.help.Guide
import com.simoneluconi.betterauto.help.GuideGroup
import com.simoneluconi.betterauto.help.SayGuide
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LazyVerticalGridWithBar
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.voice.VoiceAssistant

/** For the launcher: whether the focus is in the guide's page, and its first control (the first knob move lands there). */
object SayGuideShown {
    var hasFocus = false
        internal set
    var first: FocusRequester? = null
        internal set
}

/**
 * The car's "What can I say?" page, over the screen while [SayGuide] is open: only the phrases, big, a card per
 * chapter of the guide, in the voice language. Gone as soon as the car moves. Turning the knob goes card by card; a
 * press (or a tap) on a card starts the assistant, to say one of them. Back, Close or a tap outside shut it.
 */
@Composable
fun SayGuideScreen(modifier: Modifier = Modifier, area: Modifier = Modifier) {
    val open by SayGuide.open.collectAsStateWithLifecycle()
    val motion by CarMotionState.state.collectAsStateWithLifecycle()
    LaunchedEffect(motion) { if (motion == CarMotion.MOVING) SayGuide.close() }
    if (!open) return
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val arabic = remember { AppLocales.voice(context).language == "ar" }
    val groups = remember(arabic) {
        GuideGroup.entries.mapNotNull { group ->
            Guide.of(group).flatMap { Guide.carPhrases(it, arabic) }.map { it.text }.takeIf { it.isNotEmpty() }?.let { group to it }
        }
    }
    val close = remember { FocusRequester() }
    DisposableEffect(Unit) {
        SayGuideShown.first = close
        onDispose {
            SayGuideShown.first = null
            SayGuideShown.hasFocus = false
        }
    }
    // Waits for the driver: the knob starts on Close
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { close.requestFocus() }
    }
    val shape = RoundedCornerShape(32.dp)
    // The screen under it takes no taps: a tap outside the page closes it, like the arrival panel
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .pointerInput(Unit) { detectTapGestures { SayGuide.close() } },
    )
    Column(
        area
            .fillMaxSize()
            // Taps on the page's own empty parts stay on it
            .pointerInput(Unit) { detectTapGestures { } }
            .shadow(24.dp, shape, clip = false)
            .glass(shape) { it.glass }
            .clip(shape)
            .onFocusChanged { SayGuideShown.hasFocus = it.hasFocus }
            // The knob stays in the page: past the last card it does not slip under it
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            .onKeyEvent { event ->
                if (event.key != Key.Back && event.key != Key.Escape) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp) SayGuide.close()
                true
            }
            .padding(start = 26.dp, end = 26.dp, top = 22.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(52.dp).background(colors.surface2, CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Help, colors.accent, Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f)) {
                CarLabel(stringResource(R.string.guide_car_title), 26.sp, colors.text, weight = FontWeight.ExtraBold, shrinkToFit = true)
                CarLabel(stringResource(R.string.guide_car_hint), 18.sp, colors.text2, shrinkToFit = true)
            }
            val closeLabel = stringResource(R.string.guide_car_close)
            Box(
                Modifier
                    .focusRequester(close)
                    .carClickable(CircleShape, closeLabel) { SayGuide.close() }
                    .background(colors.surface2, CircleShape)
                    .size(52.dp),
                contentAlignment = Alignment.Center,
            ) {
                CarIcon(CarIcons.Close, colors.text, Modifier.size(24.dp))
            }
        }
        LazyVerticalGridWithBar(
            GridCells.Adaptive(360.dp),
            Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(groups, key = { it.first.name }) { (group, phrases) ->
                val title = stringResource(group.title)
                val card = RoundedCornerShape(26.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (group == groups.last().first) 14.dp else 0.dp)
                        // A press: the assistant listens, for one of these
                        .carClickable(card, title) {
                            SayGuide.close()
                            VoiceAssistant.start(context)
                        }
                        .background(colors.surface2, card)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CarLabel(title, 19.sp, colors.text2, weight = FontWeight.Bold, shrinkToFit = true)
                    for (p in phrases) {
                        CarLabel(
                            p, 23.sp, colors.text, Modifier.fillMaxWidth(), weight = FontWeight.Bold, maxLines = 2,
                            textDirection = if (arabic) TextDirection.Rtl else TextDirection.Ltr,
                        )
                    }
                }
            }
        }
    }
}
