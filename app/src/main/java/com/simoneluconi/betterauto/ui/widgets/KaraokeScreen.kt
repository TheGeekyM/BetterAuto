package com.simoneluconi.betterauto.ui.widgets

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.Karaoke
import com.simoneluconi.betterauto.media.LyricLine
import com.simoneluconi.betterauto.media.Lyrics
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.media.SongLyrics
import com.simoneluconi.betterauto.media.Track
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.carZone
import com.simoneluconi.betterauto.ui.theme.CarText
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.theme.glassKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The song's words (null while looked for or when there are none) and whether they have been looked for. */
internal class SongWords(val lyrics: SongLyrics?, val looked: Boolean)

/** [track]'s lyrics from LRCLIB, or kept on the phone from an earlier time (so also offline). */
@Composable
internal fun rememberSongWords(track: Track): SongWords {
    val context = LocalContext.current
    val key = "${track.artist}|${track.title}"
    var words by remember(key) { mutableStateOf(SongWords(null, looked = false)) }
    LaunchedEffect(key) {
        val found = withContext(Dispatchers.IO) { Lyrics.find(track.title, track.artist, track.album, track.durationMs, context.filesDir) }
        words = SongWords(found, looked = true)
    }
    return words
}

/** Where the song is now, from the player's last position and its speed, every [stepMs] while it plays. */
@Composable
internal fun songPosition(track: Track, stepMs: Long): State<Long> {
    val now = remember { mutableLongStateOf(track.positionMs) }
    LaunchedEffect(track.playing, track.positionMs, track.positionUpdatedAt, track.speed) {
        while (true) {
            val since = if (track.playing) SystemClock.elapsedRealtime() - track.positionUpdatedAt else 0L
            now.longValue = track.positionMs + (since * track.speed).toLong()
            if (!track.playing) break
            delay(stepMs)
        }
    }
    return now
}

/**
 * The karaoke: the line being sung big in the middle, filling with the accent as it is sung (word by word when the
 * lyrics time each word, else evenly until the next line; from the right for Arabic), the next line dimmer under it
 * and the one just sung faded above. On the launcher's backdrop, the cover blurred. A tap or a press of the knob
 * shows play/pause and next for a while; Back closes. Only while the car stands: [MusicScreen] takes it away
 * when the car moves.
 */
@Composable
internal fun KaraokeScreen(track: Track, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val words = rememberSongWords(track)
    var controls by remember { mutableStateOf(false) }
    val surface = remember { FocusRequester() }
    // The button that opened it is gone: the knob lands here, so Back and the press reach it
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { surface.requestFocus() }
    }
    LaunchedEffect(controls) {
        if (!controls) return@LaunchedEffect
        delay(CONTROLS_MS)
        controls = false
        // The knob may have been on a button that is going: back on the words
        runCatching { surface.requestFocus() }
    }
    Box(
        modifier
            .fillMaxSize()
            .carZone()
            .onKeyEvent { event ->
                if (event.key != Key.Back && event.key != Key.Escape) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp) onClose()
                true
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(surface)
                .onKeyEvent { event ->
                    if (event.key != Key.DirectionCenter && event.key != Key.Enter && event.key != Key.NumPadEnter) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyUp) controls = !controls
                    true
                }
                .focusable()
                .pointerInput(Unit) { detectTapGestures { controls = !controls } }
                .padding(horizontal = 40.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val song = words.lyrics
            when {
                song == null -> PanelMessage(stringResource(if (words.looked) R.string.music_no_lyrics else R.string.music_lyrics_loading))
                !song.synced -> PanelMessage(stringResource(R.string.music_karaoke_unsynced))
                else -> Sung(track, song)
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp), enter = fadeIn(), exit = fadeOut()) {
            Controls(track, onClose)
        }
    }
}

/** The three lines, sized by the screen: the sung one as big as a few words across fit. */
@Composable
private fun Sung(track: Track, song: SongLyrics) {
    val colors = LocalCarColors.current
    val position by songPosition(track, FRAME_MS)
    val frame = Karaoke.frame(song.lines, position)
    val lines = song.lines
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val big = minOf(maxWidth.value / 15f, maxHeight.value / 6.5f).coerceIn(30f, 64f).sp
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            val before = lines.getOrNull(frame.current - 1)
            Plain(before?.text.orEmpty(), big * 0.55f, colors.text2.copy(alpha = colors.text2.alpha * 0.6f))
            AnimatedContent(
                targetState = frame.current,
                transitionSpec = {
                    (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(320))) togetherWith
                        (slideOutVertically(tween(260)) { -it / 2 } + fadeOut(tween(200)))
                },
                label = "karaokeLine",
            ) { index ->
                val line = lines.getOrNull(index)
                // The fill only for the line on now: the one leaving keeps what it had
                val sung = if (index == frame.current) frame.sung else line?.text?.length?.toFloat() ?: 0f
                if (line == null || line.text.isBlank()) Plain("♪", big, colors.text2, bold = true)
                else Filling(line, sung, big)
            }
            val after = lines.drop(frame.current + 1).firstOrNull { it.text.isNotBlank() }
            Plain(after?.text.orEmpty(), big * 0.6f, colors.text2)
        }
    }
}

/** The line in two colours: what has been sung in the accent, the rest in the text colour, the edge blended. */
@Composable
private fun Filling(line: LyricLine, sung: Float, size: TextUnit) {
    val colors = LocalCarColors.current
    val text = line.text
    val whole = sung.toInt().coerceIn(0, text.length)
    val edge = sung - whole
    val annotated: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = colors.accent)) { append(text.substring(0, whole)) }
        if (whole < text.length) {
            withStyle(SpanStyle(color = lerp(colors.text, colors.accent, edge))) { append(text[whole]) }
            withStyle(SpanStyle(color = colors.text)) { append(text.substring(whole + 1)) }
        }
    }
    BasicText(
        annotated,
        Modifier.fillMaxWidth().widthIn(max = 1200.dp),
        style = CarText.copy(
            fontSize = size,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = size * 1.2f,
            textAlign = TextAlign.Center,
            // Colours by character follow the reading order: an Arabic line fills from the right
            textDirection = if (Karaoke.rtl(text)) TextDirection.Rtl else TextDirection.Ltr,
        ),
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Plain(text: String, size: TextUnit, color: Color, bold: Boolean = false) {
    CarLabel(
        text, size, color, Modifier.fillMaxWidth().widthIn(max = 1200.dp),
        weight = if (bold) FontWeight.ExtraBold else FontWeight.Bold, maxLines = 2, lineHeight = size * 1.2f,
        textAlign = TextAlign.Center, textDirection = if (Karaoke.rtl(text)) TextDirection.Rtl else TextDirection.Content,
    )
}

/** Close, play or pause, next: a floating pill of glass. */
@Composable
private fun Controls(track: Track, onClose: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .shadow(16.dp, shape, clip = false)
            .glass(shape) { it.glass }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RoundButton(CarIcons.Close, stringResource(R.string.music_karaoke_close), null, colors.text, onClose)
        RoundButton(
            if (track.playing) CarIcons.Pause else CarIcons.Play,
            stringResource(if (track.playing) R.string.music_pause else R.string.music_play),
            colors.accent, colors.text,
        ) { NowPlaying.playPause() }
        RoundButton(CarIcons.Next, stringResource(R.string.music_next), null, colors.text) { NowPlaying.next() }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color?, ink: Color, onClick: () -> Unit) {
    Box(
        Modifier.carClickable(CircleShape, label, onClick = onClick).glassKey(CircleShape, tint).size(64.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(icon, ink, Modifier.size(28.dp))
    }
}

/** Shown this long after a tap, then the words have the screen again. */
private const val CONTROLS_MS = 5_000L

/** About 25 times a second: a smooth fill without redrawing at the display's rate. */
private const val FRAME_MS = 40L
