package com.simoneluconi.betterauto.ui.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.game.TriviaCategory
import com.simoneluconi.betterauto.game.TriviaGame
import com.simoneluconi.betterauto.media.Karaoke
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.NightColors
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber

/**
 * The trivia question under the ring, where the assistant's words go, but bigger: the question, its three choices
 * numbered as they are said, the score. On the voice scrim, dark in both themes, so in the night palette like the
 * words. The choices take a tap (and the knob) only while the car stands; once answered, the right one lights up
 * and a wrong pick shows in amber.
 */
@Composable
internal fun TriviaBoard(board: TriviaGame.Board, modifier: Modifier = Modifier) {
    val motion by CarMotionState.state.collectAsStateWithLifecycle()
    val standing = motion != CarMotion.MOVING
    AnimatedContent(
        targetState = board,
        contentKey = { it.number },
        transitionSpec = { fadeIn(tween(300, delayMillis = 100)) togetherWith fadeOut(tween(200)) },
        modifier = modifier,
        label = "triviaBoard",
    ) { shown ->
        val q = shown.question
        val rtl = Karaoke.rtl(q.text + q.choices.joinToString(""))
        val direction = if (rtl) TextDirection.Rtl else TextDirection.Content
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CarLabel(
                stringResource(R.string.trivia_board_score, categoryName(q.category), shown.number, shown.score),
                19.sp, NightColors.text2, weight = FontWeight.Bold, textAlign = TextAlign.Center, textDirection = direction,
            )
            CarLabel(
                q.text, 30.sp, NightColors.text, Modifier.fillMaxWidth().widthIn(max = 1000.dp), weight = FontWeight.ExtraBold,
                maxLines = 3, lineHeight = 38.sp, textAlign = TextAlign.Center, shrinkToFit = true, textDirection = direction,
            )
            Choices(shown, standing && !shown.revealed, direction)
        }
    }
}

/** Side by side where they fit, else one under the other; the first takes the knob when they can be picked. */
@Composable
private fun Choices(board: TriviaGame.Board, pickable: Boolean, direction: TextDirection) {
    val first = remember(board.number) { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 1100.dp)) {
        val row = maxWidth >= 720.dp
        val items: @Composable (Modifier) -> Unit = { m ->
            board.question.choices.forEachIndexed { i, text ->
                Choice(board, i, text, pickable, direction, m.then(if (i == 0) Modifier.focusRequester(first) else Modifier))
            }
        }
        if (row) {
            Row(Modifier.fillMaxWidth().focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(Modifier.weight(1f)) }
        } else {
            Column(Modifier.fillMaxWidth().focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(Modifier.fillMaxWidth()) }
        }
    }
    LaunchedEffect(board.number, pickable) { if (pickable) runCatching { first.requestFocus() } }
}

@Composable
private fun Choice(board: TriviaGame.Board, index: Int, text: String, pickable: Boolean, direction: TextDirection, modifier: Modifier) {
    val shape = RoundedCornerShape(50)
    val right = board.revealed && index == board.question.answer
    val wrong = board.revealed && index == board.picked && !right
    val fill = when {
        right -> NightColors.accent
        wrong -> WarningAmber
        board.picked == index -> NightColors.accent.copy(alpha = 0.35f)
        else -> NightColors.surface2
    }
    val ink = if (right || wrong) NightColors.onAccent else NightColors.text
    Row(
        modifier
            .then(if (pickable) Modifier.carClickable(shape, text) { TriviaGame.tap(index) } else Modifier)
            .background(fill, shape)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).background(if (right || wrong) Color.Black.copy(alpha = 0.15f) else NightColors.surface2, CircleShape), contentAlignment = Alignment.Center) {
            CarLabel("${index + 1}", 21.sp, ink, weight = FontWeight.ExtraBold)
        }
        CarLabel(text, 24.sp, ink, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 2, shrinkToFit = true, textDirection = direction)
    }
}

@Composable
private fun categoryName(category: TriviaCategory): String = stringResource(
    when (category) {
        TriviaCategory.EGYPT -> R.string.trivia_cat_egypt
        TriviaCategory.FOOTBALL -> R.string.trivia_cat_football
        TriviaCategory.MOVIES_SONGS -> R.string.trivia_cat_movies_songs
        TriviaCategory.GENERAL -> R.string.trivia_cat_general
        TriviaCategory.ISLAMIC -> R.string.trivia_cat_islamic
    },
)
