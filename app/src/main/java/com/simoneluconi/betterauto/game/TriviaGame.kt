package com.simoneluconi.betterauto.game

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.audio.CarVoice
import com.simoneluconi.betterauto.audio.NavPrompts
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.MessageReader
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.VoiceState
import com.simoneluconi.betterauto.voice.cloud.AiKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The passengers' trivia game ("يلا نلعب", "let's play a game"): a question with three choices said in the assistant's
 * voice ([MessageReader.say]: online the persona's Gemini voice, else the phone's) and shown big under the ring
 * ([board]), then the microphone opens by itself for the answer ([VoiceAssistant.ask]): a place, a letter or the
 * answer itself, or a tap on a choice while the car stands. The score goes on until "كفاية" / "stop", Back, two
 * questions in a row with no answer, or the questions run out.
 *
 * Questions: the bundled set (`assets/trivia/<category>.json`, Arabic and English) at once, Claude's fresh batches
 * ([TriviaOnline]) as they come when the assistant is online; never one asked twice in a game.
 *
 * It gives way: nothing is said or listened for during a call, a navigation prompt or another turn of the assistant
 * (a message read aloud); the question waits and is asked again after. The music stays paused for the whole game.
 * Main thread.
 */
object TriviaGame {
    /** What is on screen: the question [number] with its choices, and once answered the one [picked] and the right one. */
    data class Board(
        val question: TriviaQuestion,
        val number: Int,
        val score: Int,
        val picked: Int? = null,
        val revealed: Boolean = false,
    )

    private val _board = MutableStateFlow<Board?>(null)
    /** On screen only while the game itself speaks or listens: never over a call, or another line of the assistant. */
    val board: StateFlow<Board?> = _board

    /** The game's question, also while it waits off the screen. */
    private var shown: Board? = null
        set(value) {
            field = value
            if (onStage) _board.value = value
        }
    private var onStage = false

    /** A game is on (its board may still be coming). */
    val active: Boolean get() = round != null

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val online = TriviaOnline()
    private lateinit var appContext: Context
    private var round: TriviaRound? = null
    /** Bumped by every start and stop: what an older game left running does nothing. */
    private var game = 0
    private var language = "en"
    private var resumeMusic = false
    /** Questions in a row with no answer at all, and answers in a row not understood. */
    private var silent = 0
    private var unclear = 0
    /** A choice tapped while the question is still being said: taken as the answer once it is over. */
    private var tapped: Int? = null
    /** The question's listening was ended by us, for a call or a navigation prompt: asked again after it. */
    private var interrupted = false
    private val fetching = HashSet<TriviaCategory>()
    private var watching: Runnable? = null

    /** Starts a game of [category] (null: all of them in turns); [musicWasPlaying]: the turn that started it paused it. */
    fun start(context: Context, category: TriviaCategory?, musicWasPlaying: Boolean) {
        appContext = context.applicationContext
        if (round != null) {
            EventLog.log("Trivia: already playing")
            return
        }
        val id = ++game
        val r = TriviaRound(category)
        round = r
        silent = 0
        unclear = 0
        tapped = null
        interrupted = false
        fetching.clear()
        val voice = AppLocales.voice(appContext).language
        language = voice
        resumeMusic = musicWasPlaying
        if (NowPlaying.isPlaying) {
            NowPlaying.pause()
            resumeMusic = true
        }
        EventLog.log("Trivia: started (${category?.key ?: "mixed"}, $voice)")
        scope.launch {
            // Arabic or English bundled: the Italian voice plays the English set (Claude asks in Italian)
            val bundled = withContext(Dispatchers.IO) { bundled(if (voice == "ar") "ar" else "en") }
            if (id != game) return@launch
            r.add(bundled, fromBundle = true)
            fetchAhead()
            ask(text(R.string.trivia_intro) + " ", next = true)
        }
    }

    /**
     * Ends the game: [say] the score (asked by voice), or quietly (Back, a tap outside, the car session over). The
     * music the game paused comes back after the last words.
     */
    fun stop(context: Context, say: Boolean) {
        appContext = context.applicationContext
        val r = round ?: return
        round = null
        game++
        stopWatching()
        onStage = false
        shown = null
        _board.value = null
        EventLog.log("Trivia: over, ${r.score} of ${r.answered}")
        // Our question is still listening: it ends without an answer, which the game no longer takes
        if (VoiceAssistant.asking) VoiceAssistant.endAsked(null)
        val music = resumeMusic
        resumeMusic = false
        if (!say) {
            if (music) NowPlaying.resume()
            return
        }
        val line = if (r.answered == 0) text(R.string.trivia_end_none) else text(R.string.trivia_end, r.score, r.answered)
        MessageReader.say(appContext, line, show = true, cut = { if (music) NowPlaying.resume() }) { if (music) NowPlaying.resume() }
    }

    /** A choice tapped on the screen (only offered while the car stands). */
    fun tap(index: Int) {
        val b = shown?.takeIf { onStage } ?: return
        if (b.revealed || round == null) return
        tapped = index
        shown = b.copy(picked = index)
        // Listening already: the tap is the answer, as if said
        if (VoiceAssistant.asking) VoiceAssistant.endAsked(b.question.choices[index])
    }

    /**
     * Says [prefix] and the question ([next]: a new one, else the one on the board again), then listens. Waits while
     * anything else is speaking or listening.
     */
    private fun ask(prefix: String, next: Boolean) {
        val r = round ?: return
        val id = game
        val current = shown
        val board = if (next || current == null) {
            val q = r.next()
            if (q == null) {
                // Every question of the game asked: the score, and the end
                round = null
                game++
                onStage = false
                shown = null
                _board.value = null
                val music = resumeMusic
                resumeMusic = false
                whenFree(-1) {
                    MessageReader.say(appContext, prefix + text(R.string.trivia_out, r.score, r.answered), show = true, cut = { if (music) NowPlaying.resume() }) {
                        if (music) NowPlaying.resume()
                    }
                }
                return
            }
            fetchAhead()
            unclear = 0
            Board(q, r.asked, r.score)
        } else {
            current.copy(picked = null, revealed = false)
        }
        tapped = null
        shown = board
        val q = board.question
        val spoken = prefix + text(R.string.trivia_question, board.number, q.text, q.choices[0], q.choices[1], q.choices[2])
        say(id, spoken) { listen(id) }
    }

    /** Says [line] once nothing else is heard, then [then]; a line cut by something else (a call) is said again. */
    private fun say(id: Int, line: String, then: () -> Unit) {
        whenFree(id) {
            MessageReader.say(appContext, line, show = true, cut = {
                // Not the driver (Back and a tap outside stop the game first): a call or another line took over
                if (id == game) {
                    EventLog.log("Trivia: cut off, the question waits")
                    say(id, line, then)
                }
            }) { if (id == game) then() }
        }
    }

    /** The microphone for the answer to the question on the board. */
    private fun listen(id: Int) {
        if (id != game) return
        val b = shown ?: return
        // Tapped while it was being said
        tapped?.let { return answered(id, b, TriviaReply.Choice(it)) }
        interrupted = false
        var opened = false
        val choices = b.question.choices
        val question = VoiceAssistant.Question(text(R.string.trivia_hint), LISTEN_MS, yesNo = false, quick = { TriviaAnswer.quick(it, choices) }) { words ->
            stopWatching()
            if (id != game) return@Question
            if (!opened) {
                // Refused: voice switched off, or someone else's turn
                if (!LauncherSettings.get(appContext).voiceEnabled.value) stop(appContext, say = false) else whenFree(id) { listen(id) }
                return@Question
            }
            heard(id, words)
        }
        VoiceAssistant.ask(appContext, question)
        opened = true
        if (VoiceAssistant.asking) watch(id)
    }

    /** What came back for the question: words, a tap, or nothing (and why). */
    private fun heard(id: Int, words: String?) {
        val b = shown ?: return
        tapped?.let { return answered(id, b, TriviaReply.Choice(it)) }
        if (words == null) {
            when {
                // A call or a prompt cut in: the same question once it is over
                interrupted || Calls.current.value != null -> {
                    EventLog.log("Trivia: paused, the question is asked again after")
                    ask("", next = false)
                }
                // The voice key or Cancel while listening: the driver wants it over
                VoiceAssistant.cancelledWithin(CANCEL_MS) -> stop(appContext, say = true)
                ++silent >= MAX_SILENT -> stop(appContext, say = true)
                else -> {
                    val q = b.question
                    say(id, text(R.string.trivia_not_heard, q.choices[0], q.choices[1], q.choices[2])) { listen(id) }
                }
            }
            return
        }
        silent = 0
        answered(id, b, TriviaAnswer.reply(words, b.question.choices))
    }

    private fun answered(id: Int, b: Board, reply: TriviaReply) {
        val r = round ?: return
        val q = b.question
        when (reply) {
            TriviaReply.Stop -> stop(appContext, say = true)
            TriviaReply.Repeat -> ask("", next = false)
            TriviaReply.Unknown -> if (++unclear < MAX_UNCLEAR) {
                say(id, text(R.string.trivia_unclear)) { listen(id) }
            } else {
                reveal(id, r, b, -1)
            }
            TriviaReply.Pass -> reveal(id, r, b, -1)
            is TriviaReply.Choice -> reveal(id, r, b, reply.index)
        }
        if (reply is TriviaReply.Choice) EventLog.log("Trivia: answer ${if (reply.index == q.answer) "right" else "wrong"}")
    }

    /** The right answer shown and said (with the score now and then), then the next question. */
    private fun reveal(id: Int, r: TriviaRound, b: Board, choice: Int) {
        val q = b.question
        val right = r.answer(q, choice)
        tapped = null
        shown = b.copy(picked = choice.takeIf { it >= 0 }, revealed = true, score = r.score)
        val verdict = when {
            right -> text(R.string.trivia_right).split('|').random()
            choice < 0 -> text(R.string.trivia_pass, q.choices[q.answer])
            else -> text(R.string.trivia_wrong, q.choices[q.answer])
        }
        val score = if (r.answered % SCORE_EVERY == 0) " " + text(R.string.trivia_score, r.score, r.answered) else ""
        say(id, verdict + score) { if (id == game) ask("", next = true) }
    }

    /**
     * While the microphone waits for the answer: a call ringing or a navigation prompt starting ends the listening
     * (the prompt would be heard as the answer), and the question comes again once it is over.
     */
    private fun watch(id: Int) {
        stopWatching()
        val check = object : Runnable {
            override fun run() {
                if (id != game || !VoiceAssistant.asking) return
                if (Calls.current.value != null || navigationSpeaking()) {
                    EventLog.log("Trivia: a call or a prompt, listening stopped")
                    interrupted = true
                    onStage = false
                    _board.value = null
                    VoiceAssistant.endAsked(null)
                    return
                }
                main.postDelayed(this, WATCH_MS)
            }
        }
        watching = check
        main.postDelayed(check, WATCH_MS)
    }

    private fun stopWatching() {
        watching?.let(main::removeCallbacks)
        watching = null
    }

    /** Runs [block] once nothing else speaks or listens: no call, no prompt, no turn or line of the assistant. */
    private fun whenFree(id: Int, block: () -> Unit) {
        if (id >= 0 && id != game) return
        val free = Calls.current.value == null && !navigationSpeaking() && !CarVoice.speaking &&
            VoiceAssistant.state.value is VoiceState.Idle && !VoiceAssistant.asking
        if (free) {
            // The game's own line or question: its board comes back
            onStage = id >= 0
            _board.value = if (onStage) shown else null
            block()
        } else {
            // Someone else's turn (a call, a message read aloud): the screen is theirs meanwhile
            onStage = false
            _board.value = null
            main.postDelayed({ whenFree(id, block) }, WAIT_MS)
        }
    }

    private fun navigationSpeaking() = NavPrompts.speaking(appContext) || CarVoice.guiding

    /** Claude's next batches, for the categories about to be asked, while the assistant would go online. */
    private fun fetchAhead() {
        val r = round ?: return
        val key = AiKeys.anthropic(appContext)
        if (key.isBlank() || !VoiceAssistant.online(appContext)) return
        val id = game
        val model = LauncherSettings.get(appContext).claudeModel.value.id
        val lang = language
        for (c in r.upcoming().take(AHEAD)) {
            if (c in fetching || r.waiting(c) >= LOW) continue
            fetching += c
            val avoid = r.askedIn(c)
            scope.launch {
                val batch = withContext(Dispatchers.IO) { online.fetch(key, model, c, lang, avoid) }
                if (id != game) return@launch
                // A batch that failed is not asked for again this game: the bundled questions go on
                if (batch.isNotEmpty()) fetching -= c
                r.add(batch)
            }
        }
    }

    /** Every bundled question in [lang]. */
    private fun bundled(lang: String): List<TriviaQuestion> {
        val files = runCatching { appContext.assets.list("trivia") }.getOrNull().orEmpty().filter { it.endsWith(".json") }
        return files.flatMap { name ->
            runCatching { appContext.assets.open("trivia/$name").bufferedReader().use { it.readText() } }
                .map { TriviaJson.bundled(it, lang) }
                .onFailure { EventLog.log("Trivia: $name unreadable ($it)") }
                .getOrDefault(emptyList())
        }
    }

    private fun text(id: Int, vararg args: Any): String = AppLocales.voiceContext(appContext).getString(id, *args)

    /** How long the players have to answer. */
    private const val LISTEN_MS = 12_000L
    /** Questions in a row without a word before the game ends by itself (nobody is playing any more). */
    private const val MAX_SILENT = 2
    /** Answers not understood before the answer is told. */
    private const val MAX_UNCLEAR = 2
    private const val SCORE_EVERY = 5
    private const val WAIT_MS = 700L
    private const val WATCH_MS = 400L
    private const val CANCEL_MS = 1_500L
    /** Batches fetched for the next categories; another once fewer than [LOW] questions wait. */
    private const val AHEAD = 2
    private const val LOW = 3
}
