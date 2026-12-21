package com.simoneluconi.betterauto.ui.widgets

import com.simoneluconi.betterauto.projection.PhoneMirror
import com.simoneluconi.betterauto.projection.MirrorTouchService
import com.simoneluconi.betterauto.media.MediaApps
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.KeyScrub
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.media.Track
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.formatTime
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.media.RecentTracks
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.theme.glassKey
import kotlinx.coroutines.delay

/**
 * Knob nudges in the player: from the transport (previous, play, next) toward the secondary controls
 * (favorite, shuffle, repeat...) and back to play/pause, whichever side the secondary row is on.
 */
private class PlayerLinks {
    val play = FocusRequester()
    val secondary = FocusRequester()
    var secondaryAbove by mutableStateOf(true)
}

private val LocalPlayerLinks = staticCompositionLocalOf<PlayerLinks?> { null }

/** On the transport buttons. */
private fun Modifier.transportLinks(): Modifier = composed {
    val links = LocalPlayerLinks.current ?: return@composed Modifier
    focusProperties {
        if (links.secondaryAbove) up = links.secondary else down = links.secondary
    }
}

/** On every secondary control. */
private fun Modifier.secondaryLinks(): Modifier = composed {
    val links = LocalPlayerLinks.current ?: return@composed Modifier
    focusProperties {
        if (links.secondaryAbove) down = links.play else up = links.play
    }
}

/** Below this width/height ratio the player stacks its parts instead of putting the text beside the cover. */
private const val NARROW_RATIO = 1.45f

/** Progress bar refresh: as often as the knob moves a pixel, within these bounds. */
/** The card's corners on the home screen. */
private val CardShape = RoundedCornerShape(32.dp)

private const val MIN_PROGRESS_STEP_MS = 50L
private const val MAX_PROGRESS_STEP_MS = 500L

/** How long a seek is shown before the player reports it, and how close its report must be to count. */
private const val SEEK_HOLD_MS = 1500L
private const val SEEK_MATCH_MS = 1500L

/** A card at least this wide shows the player's own buttons too, not only in the music section. */
private val EXTRAS_MIN_WIDTH = 560.dp

/** Below this width/height ratio (portrait screens) the cover gets the whole width on top. */
private const val TALL_RATIO = 0.9f

/**
 * Now playing card. Wide: big cover on the left, everything else in a column beside it.
 * Narrow: cover and title on top, progress and transport below, secondary actions at the bottom.
 * Tall: a big cover on top and everything else below it, for portrait screens.
 * A card of glass on the home screen (the full player in the music section sits on the page itself), the play
 * button and the progress in the gold accent, like everything else.
 */
@Composable
fun MusicWidget(modifier: Modifier = Modifier, extended: Boolean = false, onShowPanel: (() -> Unit)? = null) {
    // The music home's "recently played" starts listening wherever the player first shows
    LaunchedEffect(Unit) { RecentTracks.start() }
    MusicCard(modifier, extended, onShowPanel)
}

@Composable
private fun MusicCard(modifier: Modifier, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    val hasAccess by NowPlaying.hasAccess.collectAsStateWithLifecycle()
    val phoneVideo = rememberPhoneVideo()
    val colors = LocalCarColors.current
    val links = remember { PlayerLinks() }

    CompositionLocalProvider(LocalPlayerLinks provides links) {
    BoxWithConstraints(
        modifier
            .then(if (extended) Modifier else Modifier.glass(CardShape))
            .clip(CardShape)
            .padding(28.dp)
    ) {
        val current = track
        val ratio = maxWidth / maxHeight
        // The player's own buttons (favorite...) wherever there is room for them, the home card too
        val withExtras = extended || maxWidth >= EXTRAS_MIN_WIDTH
        // Only the narrow layout has its secondary controls under the transport
        links.secondaryAbove = !(ratio >= TALL_RATIO && ratio < NARROW_RATIO)
        when {
            phoneVideo != null && current?.playing != true -> PhoneVideoPlaying(phoneVideo)
            current == null -> EmptyPlayer(hasAccess)
            ratio < TALL_RATIO -> TallPlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
            ratio < NARROW_RATIO -> NarrowPlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
            else -> WidePlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
        }
    }
    }
}

/**
 * Cover on the left, the rest beside it. The progress and the buttons always fit: on a short card (a wide,
 * low dashboard screen) the title takes what is left, smaller, and the source row and "up next" go.
 */
@Composable
private fun WidePlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val short = height < SHORT_CARD_HEIGHT
    val gap = if (short) 24.dp else 40.dp
    // The column beside the cover keeps room for the buttons; the cover gives way, or goes when it would be a stamp
    val cover = minOf(height, width * 0.46f, width - gap - MIN_CONTROLS_WIDTH).takeIf { it >= MIN_COVER }
    val column = width - (cover?.plus(gap) ?: 0.dp)
    Row(
        Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        cover?.let { Cover(track, size = it, badge = short, framed = extended) }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (short) 10.dp else 18.dp, Alignment.CenterVertically)) {
            if (!short) SourceRow(track, extended, onShowPanel)
            BoxWithConstraints(Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterStart) {
                when {
                    maxHeight >= 150.dp -> TitleBlock(track, titleSize = 44.sp, maxLines = 2)
                    maxHeight >= 90.dp -> TitleBlock(track, titleSize = 28.sp, maxLines = 1, scale = 0.75f, album = false)
                    else -> CarLabel(
                        track.title.ifBlank { stringResource(R.string.music_unknown_title) }, 22.sp, LocalCarColors.current.text,
                        weight = FontWeight.Bold, maxLines = 1,
                    )
                }
            }
            Progress(track, wave = extended)
            // Previous, play and next side by side within the column
            val playSize = (height * 0.25f).coerceIn(if (short) 60.dp else 104.dp, 160.dp).coerceAtMost(column / 2.8f)
            if (short && onShowPanel != null) {
                // The source row is gone on a short card: its way back to the music home stays, beside the buttons
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Transport(track, playSize) }
                    ShowPanelButton(onShowPanel)
                }
            } else {
                Transport(track, playSize, glow = extended)
            }
            if (!short) track.upNext?.let { UpNext(it) }
        }
    }
}

/** Lower than this, the wide card keeps only what matters: title, progress, buttons. */
private val SHORT_CARD_HEIGHT = 260.dp

/** What the column beside the cover needs for previous, play and next. */
private val MIN_CONTROLS_WIDTH = 240.dp

@Composable
private fun NarrowPlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    // The buttons and the progress are measured first: the cover and the title take what they leave (the home card)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            val room = maxHeight
            val roomy = room >= 170.dp
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (roomy) 28.dp else 18.dp)) {
                minOf(room, width * 0.34f).takeIf { it >= 56.dp }?.let { Cover(track, size = it, badge = roomy) }
                if (roomy) TitleBlock(track, titleSize = 32.sp, maxLines = 2, modifier = Modifier.weight(1f))
                else TitleBlock(track, titleSize = 24.sp, maxLines = 1, modifier = Modifier.weight(1f), scale = 0.7f, album = false)
            }
        }
        Progress(track)
        Transport(track, playSize = (height * 0.4f).coerceIn(84.dp, 124.dp))
        // Only on a tall card: on the home's it would push the buttons out
        if (height >= NARROW_EXTRAS_HEIGHT) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { track.upNext?.let { UpNext(it) } }
            Row(Modifier.focusRequester(LocalPlayerLinks.current?.secondary ?: remember { FocusRequester() }), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (extended) CustomActions(track)
                if (extended) KaraokeButton()
                ShuffleRepeat(track)
                onShowPanel?.let { ShowPanelButton(it) }
            }
        }
    }
}

/** Shorter than this, the narrow player leaves out "up next" and the shuffle/repeat row. */
private val NARROW_EXTRAS_HEIGHT = 380.dp

/**
 * Portrait screens, and narrow home cards (the big widget made wide beside it): the cover takes only what the
 * rest leaves, and goes where it would be a stamp; small cards get smaller text and no "up next".
 */
@Composable
private fun TallPlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val small = width < SMALL_CARD_WIDTH
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (small) 10.dp else 16.dp)) {
        SourceRow(track, extended, onShowPanel)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val size = minOf(maxWidth, maxHeight)
            if (size >= MIN_COVER) Cover(track, size = size, badge = false)
        }
        TitleBlock(track, titleSize = if (small) 28.sp else 42.sp, maxLines = 2, scale = if (small) 0.75f else 1f)
        Progress(track)
        Transport(track, playSize = (height * 0.13f).coerceIn(if (small) 76.dp else 104.dp, 150.dp))
        if (!small) track.upNext?.let { UpNext(it) }
    }
}

/** Narrower than this, the tall card shrinks its text. */
private val SMALL_CARD_WIDTH = 420.dp

/** A cover smaller than this says nothing: left out. */
private val MIN_COVER = 96.dp

/**
 * A video app in front on the phone playing sound ([PhoneMirror.VIDEO_APPS]), asked every few seconds while the
 * player is shown: its package, else null. Needs BetterAuto's accessibility service (which app is in front).
 */
@Composable
private fun rememberPhoneVideo(): String? {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    return produceState<String?>(null) {
        while (true) {
            value = MirrorTouchService.instance?.frontApp()?.takeIf { it in PhoneMirror.VIDEO_APPS && audio.isMusicActive }
            delay(PHONE_VIDEO_CHECK_MS)
        }
    }.value
}

/** YouTube (or another video app) playing on the phone: what it is, and the button that shows it on the car. */
@Composable
private fun PhoneVideoPlaying(packageName: String) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val app = remember(packageName) { MediaApps.info(context, packageName) }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (app != null) Image(app.icon, contentDescription = null, modifier = Modifier.size(96.dp).clip(CircleShape))
        CarLabel(stringResource(R.string.music_phone_video_title, app?.label ?: packageName), 30.sp, colors.text, weight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
        CarLabel(stringResource(R.string.music_phone_video_text), 20.sp, colors.text2, maxLines = 2, textAlign = TextAlign.Center)
        Row(
            Modifier
                .contentFocus()
                .carClickable(RoundedCornerShape(50), stringResource(R.string.rail_phone_screen)) { com.simoneluconi.betterauto.ui.launcher.CastConfirm.ask() }
                .glassKey(RoundedCornerShape(50), colors.fill)
                .padding(horizontal = 28.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CarIcon(CarIcons.Cast, colors.accent, Modifier.size(28.dp))
            CarLabel(stringResource(R.string.music_phone_video_show), 22.sp, colors.text, weight = FontWeight.Bold)
        }
    }
}

private const val PHONE_VIDEO_CHECK_MS = 2_000L

@Composable
private fun EmptyPlayer(hasAccess: Boolean) {
    val colors = LocalCarColors.current
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp).background(colors.surface2, CircleShape), contentAlignment = Alignment.Center) {
            CarIcon(CarIcons.Music, colors.text2, Modifier.size(44.dp))
        }
        CarLabel(stringResource(R.string.music_nothing_playing), 34.sp, colors.text, weight = FontWeight.Bold)
        CarLabel(
            stringResource(if (hasAccess) R.string.music_start_hint else R.string.music_access_hint),
            22.sp, colors.text2, maxLines = 2, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Cover(track: Track, size: Dp, badge: Boolean, modifier: Modifier = Modifier, framed: Boolean = false, shape: Shape = CardArtShape) {
    if (framed) {
        // The music page's: round, in a round glass frame, "NOW PLAYING" on a pill at its top; while it plays,
        // colourful waves move around it
        val disc = size * DISC_SHARE
        Box(modifier.size(size).colorWaves(track.playing, track.title, disc / 2), contentAlignment = Alignment.Center) {
            Box(Modifier.size(disc).glass(FramedOuterShape) { it.glass }.padding(10.dp)) {
                Cover(track, disc - 20.dp, badge, shape = FramedArtShape)
                // Inside the circle, low enough to clear its curve
                NowPlayingTab(Modifier.align(Alignment.TopCenter).padding(top = disc * 0.07f))
            }
        }
        return
    }
    val colors = LocalCarColors.current
    Box(modifier.size(size)) {
        val art = track.art
        if (art != null) {
            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape))
        } else {
            Box(Modifier.fillMaxSize().clip(shape).background(colors.surface2), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Music, colors.text2, Modifier.size(size * 0.36f))
            }
        }
        val icon = track.appIcon
        if (badge && icon != null) {
            Image(
                icon,
                contentDescription = stringResource(R.string.music_playing_from, track.appLabel),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .border(3.dp, colors.bg, CircleShape),
            )
        }
    }
}

@Composable
private fun SourceRow(track: Track, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val colors = LocalCarColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // The app's chip gives way to the buttons on a narrow card: its name shortens instead
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier
                    .background(colors.text.copy(alpha = 0.08f), RoundedCornerShape(50))
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                track.appIcon?.let { Image(it, contentDescription = null, modifier = Modifier.size(28.dp).clip(CircleShape)) }
                CarLabel(track.appLabel, 18.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
            }
        }
        Row(Modifier.focusRequester(LocalPlayerLinks.current?.secondary ?: remember { FocusRequester() }), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (extended) CustomActions(track)
            if (extended) KaraokeButton()
            ShuffleRepeat(track)
            onShowPanel?.let { ShowPanelButton(it) }
        }
    }
}

/** Next track in the queue: an icon instead of a label, to leave room for title and artist. */
@Composable
private fun UpNext(text: String, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CarIcon(CarIcons.UpNext, colors.text2, Modifier.size(24.dp))
        CarLabel(text, 19.sp, colors.text2)
    }
}

/** Back from the full-screen player to the music home. */
@Composable
private fun ShowPanelButton(onClick: () -> Unit) {
    ToggleButton(CarIcons.Tiles, stringResource(R.string.music_show_panel), active = false, onClick = onClick)
}

/** The karaoke, from the music section's player while the car stands ([LocalOpenKaraoke]); nothing elsewhere. */
@Composable
private fun KaraokeButton() {
    val open = LocalOpenKaraoke.current ?: return
    ToggleButton(CarIcons.Karaoke, stringResource(R.string.music_karaoke), active = false, onClick = open)
}

/** The player's own buttons, except shuffle/repeat which our toggles already cover. */
@Composable
private fun CustomActions(track: Track) {
    val colors = LocalCarColors.current
    for (action in track.customActions) {
        val name = action.name.lowercase()
        if ("shuffle" in name || "repeat" in name) continue
        Box(
            Modifier
                .secondaryLinks()
                .carClickable(CircleShape, action.name) { NowPlaying.sendCustomAction(action.action) }
                .background(colors.text.copy(alpha = 0.08f), CircleShape)
                .size(52.dp),
            contentAlignment = Alignment.Center,
        ) {
            val icon = action.icon
            if (icon != null) {
                Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(colors.text2), modifier = Modifier.size(24.dp))
            } else {
                CarLabel(action.name.take(1), 20.sp, colors.text2, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ShuffleRepeat(track: Track) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleButton(
            CarIcons.Shuffle,
            stringResource(if (track.shuffle) R.string.music_shuffle_on else R.string.music_shuffle_off),
            track.shuffle,
        ) { NowPlaying.toggleShuffle() }
        ToggleButton(
            CarIcons.Repeat,
            stringResource(if (track.repeat) R.string.music_repeat_on else R.string.music_repeat_off),
            track.repeat,
        ) { NowPlaying.toggleRepeat() }
    }
}

@Composable
private fun ToggleButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier
            .secondaryLinks()
            .carClickable(CircleShape, label, onClick = onClick)
            .background(if (active) colors.highlight.copy(alpha = 0.3f) else colors.surface2, CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(icon, if (active) colors.text else colors.text2, Modifier.size(24.dp))
    }
}

@Composable
private fun TitleBlock(track: Track, titleSize: TextUnit, maxLines: Int, modifier: Modifier = Modifier, scale: Float = 1f, album: Boolean = true) {
    val colors = LocalCarColors.current
    Column(modifier) {
        CarLabel(
            track.title.ifBlank { stringResource(R.string.music_unknown_title) }, titleSize, colors.text,
            weight = FontWeight.Bold, maxLines = maxLines, lineHeight = 1.24.em,
        )
        // Plain grey lines under the title, no icons: the artist, then the album smaller
        if (track.artist.isNotBlank()) {
            Spacer(Modifier.height(12.dp * scale))
            CarLabel(track.artist, 26.sp * scale, colors.text2, lineHeight = 1.3.em)
        }
        if (album && track.album.isNotBlank()) {
            Spacer(Modifier.height(6.dp * scale))
            CarLabel(track.album, 22.sp * scale, colors.text2.copy(alpha = 0.8f), lineHeight = 1.3.em)
        }
    }
}

@Composable
private fun Progress(track: Track, wave: Boolean = false) {
    val colors = LocalCarColors.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var barWidthPx by remember { mutableIntStateOf(0) }
    // Where the finger is while dragging the knob, as a fraction of the track
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    // A seek the player has not reported back yet (target, when): shown so the knob does not jump back first
    var pendingSeek by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(track.playing, track.positionUpdatedAt, track.durationMs, barWidthPx) {
        now = SystemClock.elapsedRealtime()
        // About a pixel per step: smooth, without redrawing (and re-encoding for the car) every frame
        val step = if (barWidthPx > 0 && track.durationMs > 0) (track.durationMs / barWidthPx).coerceIn(MIN_PROGRESS_STEP_MS, MAX_PROGRESS_STEP_MS) else MAX_PROGRESS_STEP_MS
        while (track.playing) {
            delay(step)
            now = SystemClock.elapsedRealtime()
        }
    }
    LaunchedEffect(pendingSeek) {
        if (pendingSeek == null) return@LaunchedEffect
        delay(SEEK_HOLD_MS)
        pendingSeek = null
    }
    // Read where it is drawn, not here: a tick of the clock only redraws the bar, the time under it changes once a second
    fun position(): Long {
        val reported = track.positionAt(now)
        val pending = pendingSeek?.let { (target, at) -> target + if (track.playing) (now - at).coerceAtLeast(0) else 0 }
            ?.takeIf { kotlin.math.abs(it - reported) > SEEK_MATCH_MS }
        return dragFraction?.let { (it * track.durationMs).toLong() } ?: pending ?: reported
    }
    val shownSeconds by remember(track) { derivedStateOf { position() / 1000 } }

    // Touchscreens: a tap along the bar (or on the times under it) seeks there, dragging the knob seeks on release
    val seek = if (track.canSeek && track.durationMs > 0) {
        fun commit(f: Float) {
            val target = (f * track.durationMs).toLong()
            pendingSeek = target to SystemClock.elapsedRealtime()
            NowPlaying.seekTo(target)
        }
        Modifier
            .pointerInput(track.durationMs) {
                detectTapGestures { offset -> commit((offset.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(track.durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { dragFraction = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragFraction?.let(::commit)
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, _ ->
                    change.consume()
                    dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    } else {
        Modifier
    }
    val rail = colors.text.copy(alpha = 0.16f)
    val fill = colors.accent
    val heights = remember(track.title) { MusicWave.heights(track.title, WAVE_BARS) }
    Column(seek.onSizeChanged { barWidthPx = it.width }) {
        if (wave) Box(
            Modifier.fillMaxWidth().height(44.dp).drawBehind {
                // The music page's: a sound wave lit up to where the song is, the knob glowing on it
                val played = if (track.durationMs > 0) (position().toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f
                with(MusicWave) { bars(heights, played, fill, colors.text.copy(alpha = 0.22f), glow = true) }
                if (track.durationMs <= 0) return@drawBehind
                val x = size.width * played
                val knob = (if (dragFraction != null) 34.dp else 26.dp).toPx()
                drawCircle(fill.copy(alpha = 0.18f), knob, Offset(x, size.height / 2))
                drawCircle(fill.copy(alpha = 0.35f), knob * 0.72f, Offset(x, size.height / 2))
                drawCircle(fill, knob / 2.4f, Offset(x, size.height / 2))
            }
        ) else Box(
            Modifier.fillMaxWidth().height(20.dp).drawBehind {
                // A thin line, as the player it follows draws it
                val barHeight = 5.dp.toPx()
                val top = (size.height - barHeight) / 2
                val radius = CornerRadius(barHeight / 2)
                drawRoundRect(rail, Offset(0f, top), Size(size.width, barHeight), radius)
                if (track.durationMs <= 0) return@drawBehind
                val x = size.width * (position().toFloat() / track.durationMs).coerceIn(0f, 1f)
                drawRoundRect(fill, Offset(0f, top), Size(x, barHeight), radius)
                // Knob centred on the playback position, bigger while dragged
                val knob = (if (dragFraction != null) 28.dp else 16.dp).toPx()
                drawCircle(fill, knob / 2, Offset(x, size.height / 2))
            }
        )
        if (wave) {
            // Elapsed on the left; on the right what is left, then the whole length
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CarLabel(formatTime(shownSeconds * 1000), 19.sp, colors.text2, tabularNumbers = true)
                CarLabel(stringResource(R.string.music_elapsed), 13.sp, colors.text2, Modifier.padding(start = 10.dp).weight(1f))
                if (track.durationMs > 0) {
                    CarLabel("-" + formatTime((track.durationMs - shownSeconds * 1000).coerceAtLeast(0)), 15.sp, colors.text2, tabularNumbers = true)
                    CarLabel(stringResource(R.string.music_total), 13.sp, colors.text2, Modifier.padding(horizontal = 10.dp))
                    CarLabel(formatTime(track.durationMs), 19.sp, colors.text, tabularNumbers = true)
                }
            }
        } else Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            CarLabel(formatTime(shownSeconds * 1000), 19.sp, colors.text2, tabularNumbers = true)
            if (track.durationMs > 0) CarLabel(formatTime(track.durationMs), 19.sp, colors.text2, tabularNumbers = true)
        }
    }
}

/** A turning arc: the player was asked to play and is still loading. Animated only while shown. */
@Composable
internal fun LoadingSpinner(color: Color, modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "loading").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "loadingTurn",
    )
    androidx.compose.foundation.Canvas(modifier) {
        val stroke = size.minDimension * 0.12f
        drawArc(
            color, startAngle = turn - 90f, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

/**
 * The play button's size for previous, play and next across [width]: [play], or smaller so the three fit with
 * [transportGap] between them.
 */
internal fun fitTransport(width: Dp, play: Dp): Dp {
    val wide = width / (1 + 2 * SKIP_SHARE + 2 * GAP_SHARE)
    return minOf(play, if (wide * GAP_SHARE >= MIN_GAP) wide else (width - MIN_GAP * 2) / (1 + 2 * SKIP_SHARE))
}

/** Between the buttons: a quarter of the play button (its glow reaches a sixth beyond it), at least 12 dp. */
internal fun transportGap(play: Dp): Dp = maxOf(MIN_GAP, play * GAP_SHARE)

private const val GAP_SHARE = 0.25f
private val MIN_GAP = 12.dp

/** Previous and next against the play button. */
internal const val SKIP_SHARE = 0.78f

@Composable
private fun Transport(track: Track, playSize: Dp, glow: Boolean = false) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val colors = LocalCarColors.current
    val playSize = fitTransport(maxWidth, playSize)
    val skipSize = playSize * SKIP_SHARE
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(transportGap(playSize), Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.transportLinks().carClickable(CircleShape, stringResource(R.string.music_previous)) { NowPlaying.previous() }
                .glassKey(CircleShape).size(skipSize),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Previous, colors.text, Modifier.size(skipSize * 0.5f))
        }
        // While a held car key runs through the track the player pauses at each jump: show where it goes
        // instead of play and pause flickering
        val running by KeyScrub.running.collectAsStateWithLifecycle()
        // Circle while playing, rounded square while paused
        val corner by animateIntAsState(
            targetValue = if (glow || track.playing || track.buffering || running != 0) 50 else 28,
            animationSpec = spring(dampingRatio = 0.5f, stiffness = 300f),
            label = "playCorner",
        )
        val playShape = RoundedCornerShape(corner)
        Box(
            Modifier
                // The music page's play button glows: a soft ring of the accent around it
                .then(if (glow) Modifier.drawBehind {
                    drawCircle(colors.accent.copy(alpha = 0.10f), size.minDimension * 0.66f)
                    drawCircle(colors.accent.copy(alpha = 0.16f), size.minDimension * 0.56f)
                } else Modifier)
                .contentFocus()
                .focusRequester(LocalPlayerLinks.current?.play ?: remember { FocusRequester() })
                .transportLinks()
                .carClickable(playShape, stringResource(if (track.playing) R.string.music_pause else R.string.music_play)) {
                    NowPlaying.playPause()
                }
                .glassKey(playShape, colors.fill)
                .size(playSize),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                running > 0 -> CarIcons.FastForward
                running < 0 -> CarIcons.FastRewind
                track.buffering -> null
                track.playing -> CarIcons.Pause
                else -> CarIcons.Play
            }
            Crossfade(icon, animationSpec = tween(180), label = "playIcon") {
                if (it == null) LoadingSpinner(colors.text, Modifier.size(playSize * 0.42f))
                else CarIcon(it, colors.text, Modifier.size(playSize * 0.46f))
            }
        }
        Box(
            Modifier.transportLinks().carClickable(CircleShape, stringResource(R.string.music_next)) { NowPlaying.next() }
                .glassKey(CircleShape).size(skipSize),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Next, colors.text, Modifier.size(skipSize * 0.5f))
        }
    }
}

/** The music page's cover is round, like a record, in a round glass frame. */
private val FramedArtShape = CircleShape
private val FramedOuterShape = CircleShape

/** How much of the cover's square the disc takes: the rest is the waves' ring. */
private const val DISC_SHARE = 0.62f

/** Bars in the music page's wave. */
private const val WAVE_BARS = 90
