package com.simoneluconi.betterauto.ui.voice

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.game.TriviaGame
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.phone.CallGreen
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import com.simoneluconi.betterauto.ui.theme.DayColors
import com.simoneluconi.betterauto.ui.theme.NightColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.VoiceState

/**
 * The voice panel at the bottom of the screen, only where the driver has buttons to press: the contacts to pick
 * from, and the call about to start with its Cancel. It takes the knob meanwhile. Listening, thinking and the
 * spoken reply have no panel: only the ring and the words ([VoiceScrim]).
 */
@Composable
fun VoiceOverlay(modifier: Modifier = Modifier) {
    val state by VoiceAssistant.state.collectAsStateWithLifecycle()
    // Kept while the panel slides away
    val shown = remember { Last() }
    if (state is VoiceState.Choosing || state is VoiceState.Calling) shown.value = state
    AnimatedVisibility(
        visible = state is VoiceState.Choosing || state is VoiceState.Calling,
        modifier = modifier,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        val current = shown.value ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(26)
        Column(
            Modifier
                .widthIn(min = 480.dp, max = 760.dp)
                .shadow(20.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .glass(shape) { it.glass }
                .clip(shape)
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (current) {
                is VoiceState.Choosing -> Choosing(current)
                is VoiceState.Calling -> Calling(current)
                else -> Unit
            }
        }
    }
}

/** The last state shown, for the exit animation; not a state itself, it never triggers recomposition. */
private class Last { var value: VoiceState? = null }

/** The ring's phases: what the driver sees, and in which colour. */
private enum class Phase { LISTENING, THINKING, SPEAKING }

private fun phaseOf(state: VoiceState?): Phase? = when (state) {
    is VoiceState.Listening -> Phase.LISTENING
    is VoiceState.Searching -> Phase.THINKING
    is VoiceState.Done -> Phase.SPEAKING
    else -> null
}

/**
 * Behind everything of the assistant's: while it listens, thinks or talks the screen goes dark and shows only the
 * ring of light (blue listening, drifting between blue and green thinking, green talking) with the words under it:
 * the driver's as they are heard, then the reply as it is said. Behind the panels ([VoiceOverlay]) only a light dim.
 * A tap anywhere cancels, as Back does. [area] is where the ring and the words go: beside the app bar.
 */
@Composable
fun VoiceScrim(modifier: Modifier = Modifier, area: Modifier = Modifier) {
    val state by VoiceAssistant.state.collectAsStateWithLifecycle()
    // The trivia game keeps the stage between its lines, its question and choices where the words go
    val board by TriviaGame.board.collectAsStateWithLifecycle()
    val game = board != null
    val context = LocalContext.current
    // Kept while they fade away: the last state, and the last one with the ring
    val shown = remember { Last() }
    val ringShown = remember { Last() }
    if (state !is VoiceState.Idle) shown.value = state
    val phase = phaseOf(state)
    if (phase != null) ringShown.value = state
    // Enough to keep the screen behind as a hint, as a cockpit's glass would
    val dim by animateFloatAsState(if (phase != null || game) 0.72f else 0.25f, tween(400), label = "voiceDim")
    // By day a light stage (a pale globe, dark words); the trivia game's board stays on the dark one
    val day = LocalCarColors.current.bg.luminance() > 0.5f && !game
    CompositionLocalProvider(LocalVoiceInk provides if (day) DayColors else NightColors) {
    AnimatedVisibility(visible = state !is VoiceState.Idle || game, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                // A scrim the screen shows through: dark by night for the globe of light and light words, the page's own
                // pale by day, lighter still (the pale globe and dark words need less)
                .background((if (day) DayColors.bg else Color.Black).copy(alpha = if (day) dim * DAY_SCRIM else dim))
                .pointerInput(Unit) {
                    detectTapGestures {
                        // A tap outside the choices ends the game too, before its question hears the cancel
                        TriviaGame.stop(context, say = false)
                        VoiceAssistant.cancel()
                    }
                }
        ) {
            // The ring goes when a panel comes; when everything goes, it fades with the scrim
            AnimatedVisibility(game || phase != null || state is VoiceState.Idle && phaseOf(shown.value) != null, enter = fadeIn(), exit = fadeOut()) {
                Stage(if (phase != null || !game) ringShown.value else null, area, board)
            }
            // Close, for the finger, at the top right under the status bar's icons (a tap anywhere does it too, Back and
            // the voice key as well)
            if (phase != null && !game) CloseButton(Modifier.align(Alignment.TopEnd).padding(top = 92.dp, end = 28.dp))
        }
    }
    }
}

/** By day the scrim is this share of the night's. */
private const val DAY_SCRIM = 0.55f

/** The colours of the assistant's stage: [NightColors] on its dark scrim, [DayColors] on the light one by day. */
internal val LocalVoiceInk = staticCompositionLocalOf { NightColors }

/**
 * The ring, and under it a block kept for the words, so the ring does not move when they come and go. During the
 * trivia game ([board]) the block is the game's, bigger, and the ring breathes between its lines ([state] null).
 */
@Composable
private fun Stage(state: VoiceState?, area: Modifier, board: TriviaGame.Board? = null) {
    val phase = phaseOf(state) ?: if (board != null) Phase.THINKING else return
    BoxWithConstraints(Modifier.fillMaxSize().then(area).padding(horizontal = 32.dp, vertical = 8.dp)) {
        val words = if (board != null) maxHeight * 0.62f else min(maxHeight * 0.3f, 150.dp)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (board == null) Header(phase, state)
            Ring(phase, (state as? VoiceState.Listening)?.level ?: 0f, Modifier.fillMaxWidth().weight(1f))
            Box(Modifier.fillMaxWidth().height(words), contentAlignment = Alignment.TopCenter) {
                if (board != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // What the players said, as it is heard
                        val heard = (state as? VoiceState.Listening)?.text.orEmpty()
                        CarLabel(tail(heard), 20.sp, LocalVoiceInk.current.text2, weight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        TriviaBoard(board)
                    }
                } else {
                    // Before a word is heard the examples are pills; then the words take their place
                    val examples = (state as? VoiceState.Listening)?.takeIf { it.text.isBlank() }?.let { examplesOf(it.hint) }.orEmpty()
                    if (examples.isNotEmpty()) Examples(examples) else Words(line(state))
                }
            }
        }
    }
}

/** The ring as it is in [phase]; [level] is the voice's while it listens. */
@Composable
private fun Ring(phase: Phase, level: Float, modifier: Modifier) {
    val motion = rememberInfiniteTransition(label = "voiceRing")
    // Talking: the ring swells as a voice does (the reply's own loudness is not followed)
    val talk by motion.animateFloat(0.25f, 0.75f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "talk")
    // Thinking: calm, a slow breath and the colour drifting from the listening blue to the talking green and back
    val breath by motion.animateFloat(0.1f, 0.35f, infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val drift by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
    // One mind through every phase ([VoiceOrb]): it goes on, only its swell and its light's colour change
    VoiceOrb(
        when (phase) {
            Phase.LISTENING -> level
            Phase.THINKING -> breath
            Phase.SPEAKING -> talk
        },
        when (phase) {
            Phase.LISTENING -> VoiceRingListening
            Phase.THINKING -> lerp(VoiceRingListening, VoiceRingSpeaking, drift * 0.7f)
            Phase.SPEAKING -> VoiceRingSpeaking
        },
        modifier,
    )
}

/** Over the ring: what the assistant is doing, by a small wave, and while nothing is heard yet the question. */
@Composable
private fun Header(phase: Phase, state: VoiceState?) {
    val label = when (phase) {
        Phase.LISTENING -> R.string.voice_listening
        Phase.THINKING -> R.string.voice_thinking
        Phase.SPEAKING -> R.string.voice_speaking
    }
    val ask = state is VoiceState.Listening && state.text.isBlank()
    Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CarIcon(CarIcons.Waveform, VoiceRingListening, Modifier.size(24.dp))
            CarLabel(stringResource(label), 22.sp, VoiceRingListening, weight = FontWeight.SemiBold)
        }
        if (ask) CarLabel(stringResource(R.string.voice_how_can_i_help), 32.sp, LocalVoiceInk.current.text, weight = FontWeight.Bold)
    }
}

/** The examples the hint quotes («…» or “…”), each its own pill. */
internal fun examplesOf(hint: String): List<String> = EXAMPLE.findAll(hint).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()

private val EXAMPLE = Regex("[«“\"]([^»”\"]+)[»”\"]")

/** What to say, as glass pills with an icon of what each does. Not buttons: they are said, a tap closes as anywhere. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Examples(examples: List<String>) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        examples.forEach { example ->
            val arabic = example.any { it in '\u0600'..'\u06FF' }
            Row(
                // Tapped: done as if said (a tap beside it still closes the assistant)
                Modifier.glass(CircleShape) { it.glass }
                    .carClickable(CircleShape, example) { VoiceAssistant.tapped(example) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CarIcon(iconOf(example), VoiceRingListening, Modifier.size(24.dp))
                CarLabel(
                    if (arabic) "«$example»" else "“$example”", 21.sp, LocalVoiceInk.current.text, weight = FontWeight.SemiBold, maxLines = 1,
                    textDirection = if (arabic) TextDirection.Rtl else TextDirection.Content,
                )
            }
        }
    }
}

/** The example's icon by its first word: play, call, else the microphone. */
private fun iconOf(example: String) = example.lowercase().let {
    when {
        PLAY_WORDS.any(it::startsWith) -> CarIcons.Music
        CALL_WORDS.any(it::startsWith) -> CarIcons.Phone
        else -> CarIcons.Mic
    }
}

private val PLAY_WORDS = listOf("play", "شغ")
private val CALL_WORDS = listOf("call", "كلم", "اتصل")

/** Close, a glass pill: ends the voice command, as a tap anywhere does. */
@Composable
private fun CloseButton(modifier: Modifier = Modifier) {
    val shape = CircleShape
    Row(
        modifier
            .carClickable(shape, stringResource(R.string.voice_close)) { VoiceAssistant.cancel() }
            .glass(shape) { it.glass }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CarIcon(CarIcons.Close, LocalVoiceInk.current.text, Modifier.size(22.dp))
        CarLabel(stringResource(R.string.voice_close), 21.sp, LocalVoiceInk.current.text, weight = FontWeight.SemiBold)
    }
}

/** What is written under the ring: who says it decides the look; a new [role] fades in, new words of the same one just update. */
private data class Line(val role: Int, val text: String, val dim: Boolean)

private const val HEARD = 0
private const val SEARCH = 1
private const val THINK = 2
private const val REPLY = 3
private const val HINT = 4

/** The driver's words (a long sentence by its end, the latest words), the place looked for, or the reply. */
@Composable
private fun line(state: VoiceState?): Line = when (state) {
    is VoiceState.Listening -> if (state.text.isNotBlank()) Line(HEARD, tail(state.text), dim = false) else Line(HINT, state.hint, dim = true)
    is VoiceState.Searching -> when {
        state.message.isNotBlank() -> Line(SEARCH, state.message, dim = false)
        state.heard.isNotBlank() -> Line(HEARD, tail(state.heard), dim = false)
        else -> Line(THINK, stringResource(R.string.voice_thinking), dim = true)
    }
    is VoiceState.Done -> Line(REPLY, state.message, dim = false)
    else -> Line(HINT, "", dim = true)
}

private fun tail(text: String) = if (text.length <= MAX_HEARD) text else "…" + text.takeLast(MAX_HEARD).substringAfter(' ')

private const val MAX_HEARD = 120

/** Centered, big and light (the scrim is dark in both themes), right to left when Arabic. */
@Composable
private fun Words(line: Line) {
    AnimatedContent(
        targetState = line,
        contentKey = { it.role },
        transitionSpec = { fadeIn(tween(300, delayMillis = 100)) togetherWith fadeOut(tween(200)) },
        label = "voiceWords",
    ) { shown ->
        // By the script most of it is in: an Italian sentence quoting an Arabic name stays left to right
        val arabic = shown.text.count { it in '\u0600'..'\u06FF' } > shown.text.count { it in 'A'..'Z' || it in 'a'..'z' || it in '\u00C0'..'\u024F' }
        CarLabel(
            shown.text,
            if (shown.dim) 22.sp else 28.sp,
            if (shown.dim) LocalVoiceInk.current.text2 else LocalVoiceInk.current.text,
            Modifier.fillMaxWidth().widthIn(max = 900.dp),
            weight = if (shown.dim) FontWeight.SemiBold else FontWeight.Bold,
            maxLines = 3,
            lineHeight = if (shown.dim) 30.sp else 36.sp,
            textAlign = TextAlign.Center,
            textDirection = if (arabic) TextDirection.Rtl else TextDirection.Content,
        )
    }
}

/** Cancel under the knob: a press, a tap, Back or the voice key all end the voice command. */
@Composable
private fun CancelButton(focus: FocusRequester) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .focusRequester(focus)
            .carClickable(shape, stringResource(R.string.voice_call_cancel)) { VoiceAssistant.cancel() }
            .background(colors.surface2, shape)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarLabel(stringResource(R.string.voice_call_cancel), 22.sp, colors.text, weight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choosing(state: VoiceState.Choosing) {
    val colors = LocalCarColors.current
    val first = remember { FocusRequester() }
    // A similar name is only a guess: it is asked, never dialed on its own
    CarLabel(stringResource(if (state.confirm) R.string.voice_did_you_mean else R.string.voice_which), 24.sp, colors.text, weight = FontWeight.ExtraBold)
    FlowRow(
        Modifier
            .fillMaxWidth()
            .focusProperties { onExit = { if (requestedFocusDirection != FocusDirection.Enter) cancelFocusChange() } }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.names.forEachIndexed { i, name ->
            val shape = RoundedCornerShape(50)
            Row(
                Modifier
                    .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                    .carClickable(shape, name) { VoiceAssistant.choose(name) }
                    .background(colors.surface2, shape)
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CarIcon(CarIcons.CallAnswer, colors.text2, Modifier.size(22.dp))
                CarLabel(name, 22.sp, colors.text, weight = FontWeight.Bold)
            }
        }
    }
    LaunchedEffect(state) { runCatching { first.requestFocus() } }
}

/** About to call: who, which number, a bar running out, and Cancel under the knob. */
@Composable
private fun Calling(state: VoiceState.Calling) {
    val colors = LocalCarColors.current
    val cancel = remember { FocusRequester() }
    val total = remember(state) { (state.until - SystemClock.elapsedRealtime()).coerceAtLeast(1) }
    val progress = remember(state) { Animatable(1f) }
    LaunchedEffect(state) {
        runCatching { cancel.requestFocus() }
        progress.animateTo(0f, tween(total.toInt(), easing = LinearEasing))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(64.dp).background(CallGreen, CircleShape), contentAlignment = Alignment.Center) {
            CarIcon(CarIcons.CallAnswer, Color.White, Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CarLabel(stringResource(R.string.voice_calling, state.name, state.numberLabel), 28.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 2)
            Box(Modifier.fillMaxWidth().height(6.dp).background(colors.surface2, RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(progress.value).height(6.dp).background(CallGreen, RoundedCornerShape(3.dp)))
            }
        }
        CancelButton(cancel)
    }
}
