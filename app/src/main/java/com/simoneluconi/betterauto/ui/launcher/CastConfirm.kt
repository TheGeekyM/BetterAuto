package com.simoneluconi.betterauto.ui.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.projection.Projection
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.theme.glassKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** "Show the phone's screen on the car?" before the cast button takes the screen over. */
object CastConfirm {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    fun ask() { _open.value = true }
    fun close() { _open.value = false }
    fun confirm() {
        _open.value = false
        Projection.active?.showPhone(true)
    }
}

@Composable
fun CastConfirmDialog(modifier: Modifier = Modifier) {
    val open by CastConfirm.open.collectAsStateWithLifecycle()
    val colors = LocalCarColors.current
    val yes = remember { FocusRequester() }
    AnimatedVisibility(open, modifier, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { CastConfirm.close() } },
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(32.dp)
            Column(
                Modifier
                    .animateEnterExit(enter = scaleIn(spring(dampingRatio = 0.7f, stiffness = 500f), initialScale = 0.9f), exit = scaleOut(targetScale = 0.95f))
                    .widthIn(max = 520.dp)
                    .glass(shape) { it.glass }
                    .pointerInput(Unit) { detectTapGestures { } } // a tap on the card does not close it
                    .focusGroup()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.size(84.dp).background(colors.highlight.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                    CarIcon(CarIcons.Cast, colors.accent, Modifier.size(42.dp))
                }
                CarLabel(stringResource(R.string.cast_confirm_title), 28.sp, colors.text, weight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
                CarLabel(stringResource(R.string.cast_confirm_text), 19.sp, colors.text2, maxLines = 3, textAlign = TextAlign.Center)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val pill = RoundedCornerShape(50)
                    val cancel = stringResource(R.string.cast_confirm_cancel)
                    Box(Modifier.carClickable(pill, cancel) { CastConfirm.close() }.glassKey(pill).padding(horizontal = 32.dp, vertical = 16.dp)) {
                        CarLabel(cancel, 22.sp, colors.text2)
                    }
                    val show = stringResource(R.string.music_phone_video_show)
                    Box(Modifier.focusRequester(yes).carClickable(pill, show) { CastConfirm.confirm() }.glassKey(pill, colors.fill).padding(horizontal = 32.dp, vertical = 16.dp)) {
                        CarLabel(show, 22.sp, colors.text, weight = FontWeight.Bold)
                    }
                }
            }
        }
        // The knob lands on the main button
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { yes.requestFocus() } }
    }
}
