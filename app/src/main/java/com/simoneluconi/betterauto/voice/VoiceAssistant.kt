package com.simoneluconi.betterauto.voice

import android.content.ComponentName
import com.simoneluconi.betterauto.guide.GuideAction
import com.simoneluconi.betterauto.guide.TourGuide
import com.simoneluconi.betterauto.map.hazards.HazardWatch
import com.simoneluconi.betterauto.help.SayGuide
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.car.CarControl
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.audio.CarMicrophone
import com.simoneluconi.betterauto.carcare.CarCare
import com.simoneluconi.betterauto.carcare.DriveScoring
import com.simoneluconi.betterauto.game.TriviaGame
import com.simoneluconi.betterauto.history.VisitPlaces
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.PlaceSearch
import com.simoneluconi.betterauto.map.nav.SavedPlace
import com.simoneluconi.betterauto.map.nav.SavedPlaces
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.phone.CallPhase
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.phone.Contact
import com.simoneluconi.betterauto.phone.PhoneBook
import com.simoneluconi.betterauto.radio.Radio
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.MicSource
import com.simoneluconi.betterauto.settings.NameOrder
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.voice.cloud.AiKeys
import com.simoneluconi.betterauto.voice.cloud.Brain
import com.simoneluconi.betterauto.voice.cloud.ClaudeAgent
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudSpeech
import com.simoneluconi.betterauto.voice.cloud.Conversation
import com.simoneluconi.betterauto.voice.cloud.Gemini
import com.simoneluconi.betterauto.voice.cloud.NewsFeed
import com.simoneluconi.betterauto.voice.cloud.Persona
import com.simoneluconi.betterauto.voice.cloud.WavEncoder
import com.simoneluconi.betterauto.voice.wake.WakeListener
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

sealed interface VoiceState {
    data object Idle : VoiceState

    /**
     * The blue ring: [text] is what the recognizer heard so far, [level] 0..1 follows the voice (our own microphone
     * audio, about 30 times a second); [hint] is shown while nothing is heard yet.
     */
    data class Listening(val text: String, val level: Float, val carMicrophone: Boolean, val hint: String = "") : VoiceState

    /** More contacts fit the name, or the one found is only similar: the driver picks or confirms. */
    data class Choosing(val names: List<String>, val numberType: String?, val confirm: Boolean = false) : VoiceState

    /** About to call: a few seconds to cancel before anything is dialed. */
    data class Calling(val name: String, val numberLabel: String, val until: Long) : VoiceState

    /**
     * The reply, under the green ring for exactly as long as it is said (a moment at least), or a line the assistant says
     * by itself ([VoiceAssistant.showSpoken]); then the conversation goes on ([FollowUp]) or closes.
     */
    data class Done(val heard: String, val message: String, val understood: Boolean) : VoiceState

    /**
     * Thinking: the ring alone, between blue and green. Online the words are with Gemini and Claude ([message] blank;
     * [heard] what was said, Gemini's words as soon as they are known), or the place [heard] names is being looked
     * for ([message] says so). Back or the voice key cancel it.
     */
    data class Searching(val heard: String, val message: String) : VoiceState
}

/**
 * Voice commands: the car's microphone (the phone's as a fallback) goes to the phone's own on-device
 * speech recognizer, the live transcription is shown, and a command runs as soon as the transcription
 * forms one and holds still for a moment, without waiting for the recognizer to close.
 *
 * Online ([Brain]): the same audio is also recorded. When the driver stops, a clear command the phone's parser
 * understands runs at once (the fast path); anything else goes to Gemini (speech to text, started speculatively at
 * the end of speech) and Claude (streamed: acted on as soon as its tool call is complete), whose decision runs
 * through the same commands below, or is an answer spoken by a Gemini voice. Any online failure or timeout falls
 * back to the phone's parser on what it heard, or to listening again offline.
 * Everything on the main thread, but the online calls.
 */
object VoiceAssistant {
    private val _state = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = _state

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var feed: LinkedBlockingQueue<ByteArray>? = null
    /**
     * Our own judge of the end of the sentence, on the audio we hand the recognizer (which stops at the first short
     * pause): null when the recognizer opens the microphone itself.
     */
    @Volatile private var vad: Vad? = null
    /** The words of the recognizer's earlier stretches this round: it stops at every pause, we listen on. */
    private var said = ""
    @Volatile private var phoneMic: AudioRecord? = null
    /** Sample rate and channels of the audio we feed the recognizer. */
    private var source: Pair<Int, Int>? = null
    private var contacts: List<Contact> = emptyList()
    private var parser = CommandParser(emptyList())
    private var resumeMusic = false
    private var heard = ""
    private var pendingCommand: VoiceCommand? = null
    private var startedAt = 0L
    private var request: Intent? = null
    /** This round already moved from the on-device recognizer to the phone's speech service. */
    private var usingSpeechService = false
    private lateinit var appContext: Context

    /** This turn's way ([Brain]); null or not cloud: the phone only, as before. */
    private var route: Brain.Route? = null
    private val _online = MutableStateFlow(false)
    /** The listening may go online (shown in the listening pill). */
    val online: StateFlow<Boolean> = _online
    private var onDeviceRecognizer = false
    private var hasRecognizer = true
    /** Languages the phone's recognizer refused in this run: not asked again for a while. */
    private val refusals = RecognizerMemory()
    /** This turn goes without the recognizer because it refused the voice language: its error (9 or 12), else null. */
    private var refusedWith: Int? = null
    /** When the microphone was asked for this stretch: the VAD's times since the turn began include the greeting. */
    private var listenAt = 0L
    /** The recognizer died before the end of speech (online it doesn't end the turn: our recording goes on). */
    private var recognizerGone = false
    /** Our own recording of the command while the turn may go online, in the microphone's format ([source]). */
    private val capture = ByteArrayOutputStream()
    private var vadEndAt = 0L
    private var decided = false
    private var stt: Deferred<String>? = null
    /** The transcription's request: cancelled (its upload stopped) when the phone turns out to know the command. */
    @Volatile private var sttCall: okhttp3.Call? = null
    /** Bumped by every new turn and cancel: an online answer for an older turn does nothing. */
    private var turn = 0
    private val gemini = Gemini()
    private val claude = ClaudeAgent()
    private val memory = Conversation()
    private val finalWait = Runnable { decideOnline("no final words from the recognizer") }

    private val choiceTimeout = Runnable {
        if (_state.value is VoiceState.Choosing) {
            EventLog.log("Voice: no choice made, nobody called")
            _state.value = VoiceState.Idle
        }
    }

    private val runPending = Runnable { pendingCommand?.let { execute(it) } }
    private val giveUp = Runnable { finish(understood = false) }

    /** Bumped by every reply shown, new turn and cancel: the end of an older reply's speech does nothing. */
    private var reply = 0
    private var replyAt = 0L
    /** This turn follows a reply ([FollowUp]): what it listens for; null for a turn of its own. */
    private var following: FollowUp.Next? = null
    /** Follow-ups in a row so far in this conversation. */
    private var followUps = 0
    /** The reply a follow-up answers, shown under the blue ring until the driver speaks. */
    private var lastReply = ""
    /** A follow-up the driver does not take: nothing said within its window closes the conversation, quietly. */
    private val noSpeech = Runnable {
        // Between two headlines silence means go on
        if (_state.value is VoiceState.Listening && heard.isBlank() && vad?.speaking != true) {
            if (news != null) nextHeadline() else closeQuietly("no follow-up")
        }
    }

    fun toggle(context: Context) {
        if (isBusy) cancel() else start(context)
    }

    /** Listening, or waiting for the driver (a choice, a call about to start): Back and the voice key cancel. */
    val isBusy: Boolean
        get() = _state.value.let { it is VoiceState.Listening || it is VoiceState.Choosing || it is VoiceState.Calling || it is VoiceState.Searching }

    /** Anything of the assistant's on screen, a reply being said included: Back takes it away. */
    val onScreen: Boolean get() = _state.value !is VoiceState.Idle

    private var callNumber: String? = null
    private var search: Job? = null
    private val placeCall = Runnable {
        val number = callNumber ?: return@Runnable
        if (_state.value !is VoiceState.Calling) return@Runnable
        callNumber = null
        Calls.place(appContext, number)
        _state.value = VoiceState.Idle
    }

    fun start(context: Context) = begin(context, null)

    /**
     * A question the assistant asks by itself (reply to a message, answer a call): what the driver says next is its
     * answer, not a command. [hint] is shown while listening, for [listenMs] at most; [yesNo]: a yes or a no ends it
     * at once, heard on the phone when it can. [onAnswer] gets the words (online: Gemini's), or null when nothing was
     * said or the driver cancelled. Always answered, on the main thread. [quick]: words that are an answer as soon as
     * the phone hears them (a game's "التالت"), like a yes or a no.
     */
    class Question(
        val hint: String,
        val listenMs: Long,
        val yesNo: Boolean,
        val quick: ((String) -> Boolean)? = null,
        val onAnswer: (String?) -> Unit,
    )

    private var question: Question? = null

    /** A [Question] is waiting for the driver's answer. */
    val asking: Boolean get() = question != null

    /**
     * How the last [Question] ended, for its [Question.onAnswer] to read: how long the microphone heard speech (ms:
     * an answer whose words were lost in the noise is still an answer), and whether it was cut short instead
     * (refused, cancelled, or replaced by a turn of the driver's own).
     */
    class AnswerInfo(val speechMs: Long, val interrupted: Boolean)

    var lastAnswer = AnswerInfo(0L, interrupted = false)
        private set

    /** Speech heard by this turn's earlier microphones (listening again offline opens a new one). */
    private var spokenMs = 0L

    /** The headlines still to say while the news is read ([nextHeadline]); null otherwise. */
    private var news: ArrayDeque<String>? = null
    /** What the driver said to ask for the news: the first headline's turn in [memory]. */
    private var newsAsked = ""

    /** Asks [q] (the question itself already said): refused, answered null, while voice is off or a turn goes on. */
    fun ask(context: Context, q: Question) {
        appContext = context.applicationContext
        if (!LauncherSettings.get(appContext).voiceEnabled.value || isBusy) {
            lastAnswer = AnswerInfo(0L, interrupted = true)
            q.onAnswer(null)
            return
        }
        begin(context, q)
    }

    /** Shows and says [message] at the end of something the assistant did by itself ("sent"), under [heard]. */
    fun report(context: Context, heard: String, message: String, understood: Boolean = true) {
        appContext = context.applicationContext
        if (isBusy) return
        reply(VoiceState.Done(heard, message, understood), FollowUp.Kind.FINAL, speak = true)
    }

    /**
     * A line the assistant says by itself (a message read aloud, a caller announced, a question of the driving
     * assistant), shown under the green ring while it is said; [endSpoken] with the token takes it away. Nothing is
     * shown (0) while a turn waits for the driver.
     */
    fun showSpoken(context: Context, text: String): Int {
        appContext = context.applicationContext
        if (isBusy) return 0
        val id = ++reply
        // A reply of ours it replaces will not close the conversation: the music it kept aside comes back now
        restoreMusic()
        _state.value = VoiceState.Done("", text, understood = true)
        return id
    }

    /**
     * The line [token] has been said: off the screen, unless something else is there now. False when the driver
     * dismissed it meanwhile (or started a turn): its caller asks nothing after it.
     */
    fun endSpoken(token: Int): Boolean {
        if (token == 0) return true
        if (token != reply) return false
        if (_state.value is VoiceState.Done) _state.value = VoiceState.Idle
        return true
    }

    /** The assistant would go online now (keys, internet, setting): its Gemini voice can speak. */
    fun online(context: Context): Boolean {
        appContext = context.applicationContext
        return Brain.route(LauncherSettings.get(appContext).voiceBrain.value, hasKeys(), internet(), Build.VERSION.SDK_INT).cloud
    }

    /** A turn: of its own, [q]'s answer, or one that [follow]s the reply just heard (no greeting, the music kept aside). */
    private fun begin(context: Context, q: Question?, follow: FollowUp.Next? = null) {
        appContext = context.applicationContext
        val settings = LauncherSettings.get(appContext)
        if (!settings.voiceEnabled.value) return
        following = follow
        if (follow == null) followUps = 0
        // A turn of the driver's own ends the news being read
        if (follow == null) news = null
        reply++
        main.removeCallbacks(noSpeech)
        // One capture at a time: the wake listener lets the phone's microphone go before anything here opens one
        WakeListener.releaseMic()
        // A new turn while a question waited: that question gets no answer
        question?.takeIf { it !== q }?.let { old -> question = null; lastAnswer = AnswerInfo(0L, interrupted = true); old.onAnswer(null) }
        question = q
        search?.cancel()
        search = null
        turn++
        CloudSpeech.stop()
        // A recognizer that refused the voice language earlier in this drive is not asked again: online goes without it
        refusedWith = refusals.refused(AppLocales.voice(appContext).toLanguageTag(), SystemClock.elapsedRealtime())
        // No on-device recognizer (e.g. Xiaomi China ROMs): the phone's speech service, Google's when installed
        val onDevice = refusedWith == null && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        hasRecognizer = refusedWith == null && (onDevice || SpeechRecognizer.isRecognitionAvailable(appContext))
        onDeviceRecognizer = onDevice
        var way = Brain.route(settings.voiceBrain.value, hasKeys(), internet(), Build.VERSION.SDK_INT)
        // A yes or a no needs no cloud, and the phone hears it sooner
        if (q?.yesNo == true && hasRecognizer && way.cloud) way = Brain.Route(false, true, "a yes or no: on the phone")
        route = way
        _online.value = way.cloud
        EventLog.log("Voice: ${if (q != null) "question, " else ""}${way.why}")
        // Online the command is recorded by us: no recognizer only means no fast path
        if (!hasRecognizer && !way.cloud) {
            val refused = refusedWith
            if (refused != null) {
                EventLog.log("Voice: the phone's recognizer refused ${AppLocales.voice(appContext).toLanguageTag()} earlier (error $refused): nothing offline to listen with")
                // A question still gets its answer (none), or its asker would wait for ever
                if (q != null) return answerQuestion(null)
                reply(VoiceState.Done("", voiceText(R.string.voice_offline_refused), understood = false), FollowUp.Kind.FINAL, speak = false)
                return
            }
            EventLog.log("Voice: no speech recognition on this phone")
            reply(VoiceState.Done("", voiceText(R.string.voice_unavailable), understood = false), FollowUp.Kind.FINAL, speak = false)
            return
        }
        stopRecognition()
        heard = ""
        spokenMs = 0L
        pendingCommand = null
        usingSpeechService = !onDevice
        startedAt = SystemClock.elapsedRealtime()
        loadContacts()

        // The music steps aside while listening, and comes back unless the command was about music. A follow-up, or a turn
        // that cuts in on a reply, finds it aside already (still owed): it comes back once the conversation is over
        if (NowPlaying.isPlaying) {
            resumeMusic = true
            NowPlaying.pause()
        }
        Speech.stop()
        // A one-word "mm?" first, as Siri does, and only then the microphone: it would hear the greeting in the car's speakers
        val started = startedAt
        _state.value = VoiceState.Listening("", 0f, false, hint())
        if (follow != null) {
            // Straight after the reply, without a greeting: a moment for its last words to leave the car's speakers
            main.postDelayed({
                if (startedAt == started && _state.value is VoiceState.Listening && request == null) {
                    Speech.chime()
                    listen(onDevice)
                }
            }, FOLLOW_UP_GAP_MS)
            return
        }
        // The question was just said: straight to the microphone
        if (q != null) {
            Speech.chime()
            listen(onDevice)
            return
        }
        val greeting = greet {
            main.post { if (startedAt == started && _state.value is VoiceState.Listening && recognizer == null) listen(onDevice) }
        }
        if (!greeting) {
            Speech.chime()
            listen(onDevice)
        }
    }

    /** The recognizer on the car's microphone (or the phone's), once the greeting is over. */
    private fun listen(onDevice: Boolean) {
        val settings = LauncherSettings.get(appContext)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLocales.voice(appContext).toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
            // Drivers pause mid-sentence ("ممكن… تفتحي التكييف"): end only after a real silence.
            // ponytail: some recognizers ignore these; then their own ~1 s pause rules
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3_000L)
            if (Build.VERSION.SDK_INT >= 33) {
                // Contact names and command words: the recognizer leans towards them
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(Biasing + contacts.take(200).map { it.name }))
            }
        }
        // The car's microphone whenever the car has one, unless the driver chose the phone's
        said = ""
        listenAt = SystemClock.elapsedRealtime()
        val carMic = settings.voiceMicrophone.value == MicSource.CAR && Build.VERSION.SDK_INT >= 33 && attachCarMicrophone(intent)
        // Otherwise the phone's, recorded by us: the VAD hears what the recognizer hears
        if (!carMic && Build.VERSION.SDK_INT >= 33) attachPhoneMicrophone(intent)
        // Online needs our own recording of the command
        if (vad == null && route?.cloud == true) {
            EventLog.log("Voice: no recording of our own, offline")
            route = null
            _online.value = false
        }
        val noRecognizer = refusedWith?.let { ", no recognizer (it refused the language earlier, error $it)" }.orEmpty()
        EventLog.log("Voice: listening (${if (carMic) "car" else "phone"} microphone, ${AppLocales.voice(appContext).toLanguageTag()}, VAD ${if (vad != null) "on" else "off"}$noRecognizer)")
        if (route?.cloud == true) {
            // TLS to Google and Anthropic while the driver talks: the requests at the end find it open
            scope.launch(Dispatchers.IO) {
                gemini.prewarm(AiKeys.gemini(appContext))
                claude.prewarm(AiKeys.anthropic(appContext))
            }
        }

        request = intent
        _state.value = VoiceState.Listening("", 0f, carMic, hint())
        main.postDelayed(giveUp, question?.listenMs ?: MAX_LISTEN_MS)
        following?.let { main.postDelayed(noSpeech, if (news != null) NEWS_GAP_MS else if (it == FollowUp.Next.MORE) FOLLOW_UP_MS else ANSWER_WAIT_MS) }
        if (!hasRecognizer) return
        val rec = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) else speechService()
        recognizer = rec
        rec.setRecognitionListener(listener)
        rec.startListening(intent)
    }

    /** Development: shows a state on screen with nothing behind it (a call preview dials no one). */
    fun preview(state: VoiceState) {
        callNumber = null
        _state.value = state
    }

    /** A suggestion under the ring tapped while it listens: done as if it had been said. */
    fun tapped(example: String) {
        if (_state.value !is VoiceState.Listening) return
        val command = parser.parse(example) ?: return
        EventLog.log("Voice: suggestion tapped, ${command::class.simpleName}")
        stopRecognition()
        heard = example
        memory.add(example, "[${command::class.simpleName}]")
        execute(command)
    }

    fun cancel() {
        EventLog.log("Voice: cancelled")
        cancelledAt = SystemClock.elapsedRealtime()
        end(tone = true)
    }

    private var cancelledAt = 0L

    /** The driver (or a call coming) cancelled the assistant within the last [ms]: what was asked is not wanted now. */
    fun cancelledWithin(ms: Long): Boolean = cancelledAt > 0 && SystemClock.elapsedRealtime() - cancelledAt < ms

    /**
     * The asker ends its own [Question] while it listens: with [text] as the answer (a choice tapped on the screen), or
     * none (a navigation prompt cutting in). Quietly: no tone, no reply.
     */
    fun endAsked(text: String?) {
        if (question == null) return
        main.removeCallbacks(giveUp)
        main.removeCallbacks(finalWait)
        answerQuestion(text)
    }

    /** The conversation is over without a word (no follow-up came, or the driver said thanks). */
    private fun closeQuietly(why: String) {
        EventLog.log("Voice: conversation over ($why)")
        end(tone = false)
    }

    private fun end(tone: Boolean) {
        val asked = question
        question = null
        main.removeCallbacks(placeCall)
        main.removeCallbacks(choiceTimeout)
        callNumber = null
        search?.cancel()
        search = null
        turn++
        reply++
        following = null
        followUps = 0
        route = null
        _online.value = false
        CloudSpeech.stop()
        stopRecognition()
        Speech.stop()
        if (tone) Speech.cancelTone()
        news = null
        restoreMusic()
        _state.value = VoiceState.Idle
        asked?.let { lastAnswer = AnswerInfo(0L, interrupted = true); it.onAnswer(null) }
    }

    /** The driver answered the [Question] (null: nothing): the turn ends here, the asker goes on. */
    private fun answerQuestion(text: String?) {
        val q = question ?: return
        question = null
        turn++
        lastAnswer = AnswerInfo(spokenMs + (vad?.speechMs ?: 0L), interrupted = false)
        cancelTranscription()
        route = null
        _online.value = false
        stopRecognition()
        restoreMusic()
        _state.value = VoiceState.Idle
        val words = text?.trim()?.takeIf { it.isNotEmpty() }
        // What was said is personal: only its length goes to the log
        EventLog.log("Voice: question answered after ${SystemClock.elapsedRealtime() - startedAt} ms, ${words?.let { "${it.length} characters" } ?: "nothing"}")
        q.onAnswer(words)
    }

    /** From the list of contacts that fit the spoken name. */
    fun choose(name: String) {
        val choosing = _state.value as? VoiceState.Choosing ?: return
        main.removeCallbacks(choiceTimeout)
        call(name, choosing.numberType)
    }

    /** The car's microphone through a pipe, in its own format; false if the car has none. */
    private fun attachCarMicrophone(intent: Intent): Boolean {
        val format = CarMicrophone.format.value ?: return false
        startFeed(intent, format.sampleRate, format.channels, Vad.Mic.CAR)
        if (CarMicrophone.start { pcm -> onPcm(pcm) }) return true
        stopFeed()
        return false
    }

    /** The phone's microphone, recorded by us (we hold it as the foreground service); false if it would not open. */
    @SuppressLint("MissingPermission")
    private fun attachPhoneMicrophone(intent: Intent): Boolean {
        val rate = 16_000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            rec?.release()
            return false
        }
        startFeed(intent, rate, 1, Vad.Mic.PHONE)
        phoneMic = rec
        rec.startRecording()
        thread(name = "VoicePhoneMic") {
            // 40 ms reads: the ring's level gets 25 steps a second
            val buffer = ByteArray(rate / 25 * 2)
            while (phoneMic === rec) {
                val n = rec.read(buffer, 0, buffer.size)
                if (n <= 0) break
                onPcm(buffer.copyOf(n))
            }
        }
        return true
    }

    private fun startFeed(intent: Intent, rate: Int, channels: Int, mic: Vad.Mic) {
        source = rate to channels
        // Online every pause counts toward the answer's wait: a shorter silence ends the sentence. The ring follows the
        // voice from this same audio (the recognizer's own level does not come with audio we feed it)
        val meter = VoiceLevel()
        levelPeak = 0f
        vad = Vad(rate, channels, if (route?.cloud == true) CLOUD_VAD_SILENCE_MS else VAD_SILENCE_MS, mic) { level ->
            meter.feed(level, SystemClock.elapsedRealtime())?.let {
                if (it > levelPeak) levelPeak = it
                showLevel(it)
            }
        }
        synchronized(capture) { capture.reset() }
        vadEndAt = 0L
        decided = false
        recognizerGone = false
        stt = null
        // No recognizer to read a pipe: a pipe nobody reads fills in 2 s and holds its writer for ever
        if (hasRecognizer) pipeInto(intent)
    }

    private fun stopFeed() {
        vad?.let {
            spokenMs += it.speechMs
            // Was the driver below the bar, or silent? Levels only
            if (!it.speaking) EventLog.log("Voice: VAD heard no speech in ${SystemClock.elapsedRealtime() - listenAt} ms (${it.levels()})")
        }
        vad = null
        source = null
        phoneMic?.let {
            phoneMic = null
            runCatching { it.stop() }
            it.release()
        }
        feed?.offer(ByteArray(0))
        feed = null
        closePipe()
    }

    /**
     * Our copy of the recognizer's end of the pipe, closed with its stretch: a recognizer that stopped reading (an
     * error at once, as in the car) left the writer stuck on the full pipe, its thread and the pipe kept for good.
     */
    @Volatile private var pipeRead: ParcelFileDescriptor? = null

    private fun closePipe() {
        pipeRead?.let { runCatching { it.close() } }
        pipeRead = null
    }

    /** A fresh pipe for one stretch of the recognizer, the last one closed. */
    private fun pipeInto(intent: Intent) {
        val (rate, channels) = source ?: return
        val (read, write) = ParcelFileDescriptor.createPipe()
        val queue = LinkedBlockingQueue<ByteArray>()
        feed?.offer(ByteArray(0))
        closePipe()
        pipeRead = read
        feed = queue
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, channels)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
        // The microphone's thread must never wait on the recognizer: a queue and a writer of our own
        thread(name = "VoiceFeed") {
            runCatching {
                FileOutputStream(write.fileDescriptor).use { out ->
                    while (true) {
                        val chunk = queue.take()
                        if (chunk.isEmpty()) break
                        out.write(chunk)
                    }
                }
            }
            runCatching { write.close() }
            runCatching { read.close() }
        }
    }

    /** The ring's highest level this stretch, logged at the end of speech (does ordinary speech reach 0.6 to 1?). */
    @Volatile private var levelPeak = 0f

    /** From a microphone's thread: the ring's level, on the main thread. */
    private fun showLevel(level: Float) {
        main.post { (_state.value as? VoiceState.Listening)?.let { _state.value = it.copy(level = level) } }
    }

    /** Audio from either microphone: to the recognizer, and through the VAD. */
    private fun onPcm(pcm: ByteArray) {
        feed?.offer(pcm)
        if (route?.cloud == true) synchronized(capture) { if (capture.size() < MAX_CAPTURE_BYTES) capture.write(pcm) }
        val events = vad?.feed(pcm) ?: return
        if (events.isNotEmpty()) main.post { events.forEach(::onVad) }
    }

    private fun onVad(event: Vad.Event) {
        if (_state.value !is VoiceState.Listening) return
        val after = SystemClock.elapsedRealtime() - startedAt
        when (event) {
            Vad.Event.SPEECH -> {
                EventLog.log("Voice: VAD hears speech after $after ms, ${SystemClock.elapsedRealtime() - listenAt} ms after the microphone was asked for (${vad?.levels()})")
                main.removeCallbacks(noSpeech)
            }
            Vad.Event.END -> {
                EventLog.log("Voice: VAD end of sentence after $after ms, ring level up to ${"%.2f".format(java.util.Locale.ROOT, levelPeak)}")
                if (route?.cloud == true) {
                    vadEndAt = SystemClock.elapsedRealtime()
                    // Speculative: the transcription starts now, while the phone's recognizer gives its last words,
                    // unless what the phone heard so far is already a command it runs itself (nothing is sent then)
                    // An answer to our own question is never a command: Gemini hears it
                    val local = question == null && route?.localFirst == true && Brain.fastPath(heard.takeIf { it.isNotBlank() }?.let(parser::parse), recentPlaces())
                    if (!local) startTranscription()
                    if (recognizer == null || recognizerGone) {
                        decideOnline("no recognizer")
                        return
                    }
                    main.postDelayed(finalWait, FINAL_WAIT_MS)
                }
                // The recognizer gives its last words, then onResults finishes
                recognizer?.stopListening()
            }
        }
    }

    /** The recognizer stopped at a pause the VAD does not take for the end: another stretch on a new pipe. */
    private fun listenOn(): Boolean {
        val v = vad ?: return false
        val rec = recognizer ?: return false
        val intent = request ?: return false
        if (v.ended || SystemClock.elapsedRealtime() - startedAt > MAX_LISTEN_MS - 1_500) return false
        pipeInto(intent)
        EventLog.log("Voice: the recognizer stopped at a pause, listening on after \"$said\"")
        rec.startListening(intent)
        return true
    }

    /** What all the stretches heard so far, with [latest] at the end. */
    private fun joined(latest: String) = listOf(said, latest).filter { it.isNotBlank() }.joinToString(" ")

    private val listener = object : RecognitionListener {
        // What a failed listen went through: ready, speech heard, how loud at most (a silenced microphone stays at -2)
        override fun onReadyForSpeech(params: Bundle?) {
            peakRms = -100f
            EventLog.log("Voice: recognizer ready")
        }

        override fun onBeginningOfSpeech() {
            EventLog.log("Voice: speech begins")
            if (vad == null) main.removeCallbacks(noSpeech)
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onRmsChanged(rmsdB: Float) {
            peakRms = maxOf(peakRms, rmsdB)
            // With our own audio the ring follows it ([showLevel]): one source only
            if (vad != null) return
            val listening = _state.value as? VoiceState.Listening ?: return
            _state.value = listening.copy(level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { onText(joined(it)) }
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
            text?.let { onText(joined(it)) }
            // A pause, not the end: the VAD has not heard the driver stop
            if (vad?.ended == false) {
                text?.let { said = joined(it) }
                if (listenOn()) return
            }
            finish(understood = pendingCommand != null)
        }

        override fun onEndOfSpeech() {
            // With our own audio the VAD decides when the sentence is over
            if (vad != null) return
            // The transcription is final enough: act now (after a last partial) rather than wait for the recognizer
            if (pendingCommand != null) {
                main.removeCallbacks(runPending)
                main.postDelayed(runPending, END_GRACE_MS)
            }
        }

        override fun onError(error: Int) {
            EventLog.log("Voice: recognizer error $error, loudest ${"%.1f".format(peakRms)} dB")
            val language = AppLocales.voice(appContext).toLanguageTag()
            if (refusals.refused(language, SystemClock.elapsedRealtime()) == null && refusals.error(language, error, SystemClock.elapsedRealtime())) {
                EventLog.log("Voice: the phone's recognizer refuses $language (error $error): not asked again for an hour")
            }
            // Nothing in this stretch (a long pause before or inside the sentence): listen on while the VAD has no end
            if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && listenOn()) return
            // Online our recording goes on: the end of speech (or the time limit) decides
            if (route?.cloud == true) {
                recognizerGone = true
                if (vad?.ended == true) decideOnline("recognizer error $error")
                return
            }
            when {
                error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED && pendingCommand == null -> languageMissing()
                // The speech app may not record (seen at once, before a word): offline there is nothing else to listen with
                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && pendingCommand == null -> recognizerRefused()
                error != SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || pendingCommand != null -> finish(understood = pendingCommand != null)
                !usingSpeechService && SpeechRecognizer.isRecognitionAvailable(appContext) -> useSpeechService()
                else -> modelMissing()
            }
        }
    }

    private fun onText(text: String) {
        if (_state.value !is VoiceState.Listening) return
        if (text == heard) return
        heard = text
        if (text.isNotBlank()) main.removeCallbacks(noSpeech)
        (_state.value as? VoiceState.Listening)?.let { _state.value = it.copy(text = text) }
        question?.let { q ->
            pendingCommand = null
            // A yes or a no is enough at once: the phone won't ring forever
            val enough = q.yesNo && CommandParser.yesNo(text) != null || q.quick?.invoke(text) == true
            if (enough) main.post { if (question === q && _state.value is VoiceState.Listening) answerQuestion(heard) }
            return
        }
        val command = parser.parse(text)
        pendingCommand = command
        main.removeCallbacks(runPending)
        // Between two headlines the end of the sentence decides: "التالي" skips no song
        if (news != null && following != null) return
        // A command that holds still for a moment is what the driver meant. Not a call: a pause after
        // "call Mario" may come before the surname, so calls wait for the end of the sentence. Nor a place to drive
        // to: "portami a piazza" may go on with "del Campo".
        if (vad == null && command != null && command !is VoiceCommand.Call && command !is VoiceCommand.Navigate &&
            command !is VoiceCommand.AddStop && command !is VoiceCommand.Reply &&
            // A name follows: "ابعت لأحمد" may go on with his surname
            command !is VoiceCommand.ShareEta && command !is VoiceCommand.NavigateShared &&
            // The day follows: "روحت فين" may go on with "امبارح"
            command !is VoiceCommand.Visits
        ) {
            main.postDelayed(runPending, STABLE_MS)
        }
    }

    private fun finish(understood: Boolean) {
        if (_state.value !is VoiceState.Listening) return
        if (question != null && route?.cloud != true) {
            answerQuestion(heard)
            return
        }
        if (route?.cloud == true) {
            decideOnline("recognizer done")
            return
        }
        if (newsControl(heard, spoke = false)) return
        // A follow-up that brought nothing, or the driver's thanks: the conversation is over, without a word
        if (following != null && (heard.isBlank() || CommandParser.endsConversation(heard))) {
            closeQuietly(if (heard.isBlank()) "nothing said" else "the driver is done")
            return
        }
        val command = pendingCommand
        if (understood && command != null) {
            execute(command)
            return
        }
        if (overheard()) return
        stopRecognition()
        Speech.cancelTone()
        // Say what went wrong when we can tell: an unknown contact or place, not just "not understood"
        val message = when {
            heard.isBlank() -> voiceText(R.string.voice_nothing_heard)
            else -> when (val miss = parser.miss(heard)) {
                is CommandParser.Miss.ContactNotFound -> voiceText(R.string.voice_contact_not_found, titleCase(miss.name))
                is CommandParser.Miss.UnknownPlace -> voiceText(R.string.voice_unknown_place, miss.name)
                null -> voiceText(R.string.voice_not_understood, heard)
            }
        }
        EventLog.log("Voice: not understood after ${SystemClock.elapsedRealtime() - startedAt} ms: \"$heard\"")
        reply(VoiceState.Done(heard, message, understood = false), if (heard.isBlank()) FollowUp.Kind.FINAL else FollowUp.Kind.MISSED, speak = true)
    }

    /**
     * The on-device recognizer lacks the voice language, while the phone's speech service (Speech Services by
     * Google, also asked to stay offline) often has it: the same request, same microphone, goes there instead.
     * The on-device model is still asked for, for next time.
     */
    private fun useSpeechService() {
        val intent = request ?: return modelMissing()
        usingSpeechService = true
        recognizer?.let {
            if (Build.VERSION.SDK_INT >= 33) runCatching { it.triggerModelDownload(intent) }
            it.setRecognitionListener(null)
            runCatching { it.cancel() }
            it.destroy()
        }
        EventLog.log("Voice: no on-device model for ${AppLocales.voice(appContext).toLanguageTag()}, using the phone's speech service")
        val rec = speechService()
        recognizer = rec
        rec.setRecognitionListener(listener)
        rec.startListening(intent)
    }

    /** Google's recognizer when installed: the phone's default may only know Chinese (Xiaomi's on China ROMs). */
    private fun speechService(): SpeechRecognizer {
        val google = appContext.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }.firstOrNull { it.packageName in GoogleRecognizers }
        if (google == null) return SpeechRecognizer.createSpeechRecognizer(appContext)
        val component = ComponentName(google.packageName, google.name)
        holdWithMicrophone(component)
        return SpeechRecognizer.createSpeechRecognizer(appContext, component)
    }

    private var hold: ServiceConnection? = null
    private var peakRms = -100f

    /**
     * The speech app may record only while "in use", and on the car screen nothing of it is: bound by us with our
     * capabilities (our microphone service), it should count as in use while it listens. HyperOS silenced it otherwise.
     * ponytail: an experiment, unverified; a recognizer of our own on the car's microphone if it doesn't hold.
     */
    private fun holdWithMicrophone(component: ComponentName) {
        if (hold != null) return
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val bound = runCatching {
            appContext.bindService(
                Intent(RecognitionService.SERVICE_INTERFACE).setComponent(component), connection,
                Context.BIND_AUTO_CREATE or Context.BIND_INCLUDE_CAPABILITIES,
            )
        }.getOrDefault(false)
        if (bound) hold = connection
        EventLog.log("Voice: speech app ${if (bound) "held with our microphone" else "not held"}")
    }

    /** The phone's speech app has no such language at all (Arabic on some phones): no download will help. */
    private fun languageMissing() {
        if (_state.value !is VoiceState.Listening) return
        EventLog.log("Voice: the speech app has no ${AppLocales.voice(appContext).toLanguageTag()}")
        stopRecognition()
        restoreMusic()
        Speech.cancelTone()
        reply(VoiceState.Done("", voiceText(R.string.voice_language_missing), understood = false), FollowUp.Kind.FINAL, speak = false)
    }

    /** The phone's speech app refused to record for us: offline voice can't work in this drive (online still can). */
    private fun recognizerRefused() {
        if (_state.value !is VoiceState.Listening) return
        if (question != null) return answerQuestion(null)
        stopRecognition()
        restoreMusic()
        Speech.cancelTone()
        reply(VoiceState.Done("", voiceText(R.string.voice_offline_refused), understood = false), FollowUp.Kind.FINAL, speak = false)
    }

    /** The voice language has no on-device model (e.g. the language was changed): it is fetched for next time. */
    private fun modelMissing() {
        if (_state.value !is VoiceState.Listening) return
        val rec = recognizer
        val intent = request
        if (Build.VERSION.SDK_INT >= 33 && rec != null && intent != null) {
            runCatching { rec.triggerModelDownload(intent) }
                .onSuccess { EventLog.log("Voice: no on-device model for ${AppLocales.voice(appContext).toLanguageTag()}, download asked") }
                .onFailure { EventLog.log("Voice: model download refused: $it") }
        }
        stopRecognition()
        restoreMusic()
        Speech.cancelTone()
        reply(VoiceState.Done("", voiceText(R.string.voice_model_missing), understood = false), FollowUp.Kind.FINAL, speak = false)
    }

    private fun execute(command: VoiceCommand) {
        // Listening, or thinking online
        if (_state.value !is VoiceState.Listening && _state.value !is VoiceState.Searching) return
        EventLog.log("Voice: ${command::class.simpleName} after ${SystemClock.elapsedRealtime() - startedAt} ms")
        stopRecognition()
        val settings = LauncherSettings.get(appContext)
        when (command) {
            is VoiceCommand.Call -> {
                resumeMusic = false
                EventLog.log("Voice: call, ${command.candidates.size} candidates, ${if (command.exact) "exact" else "similar"} name")
                when {
                    command.candidates.size == 1 && command.exact -> call(command.candidates.first(), command.numberType)
                    // A similar name is a guess: dial only after the driver confirms it
                    command.candidates.size == 1 -> _state.value = VoiceState.Choosing(command.candidates, command.numberType, confirm = true)
                    else -> _state.value = VoiceState.Choosing(command.candidates, command.numberType)
                }
                // No answer: nobody is called
                if (_state.value is VoiceState.Choosing) main.postDelayed(choiceTimeout, CHOICE_TIMEOUT_MS)
                return
            }
            is VoiceCommand.Play -> {
                resumeMusic = false
                val before = NowPlaying.track.value?.title
                // Looked up and opened as a link: the song starts seconds later than a player's own search
                val wait = if (NowPlaying.searchByLookup) LOOKUP_CHECK_MS else SEARCH_CHECK_MS
                val ok = NowPlaying.playFromSearch(command.query)
                done(if (ok) voiceText(R.string.voice_playing, command.query) else voiceText(R.string.voice_no_player))
                // The player says nothing when the search finds nothing: the same song (or still none) means not found.
                // A new song counts even paused: the driver may have paused it already
                if (ok) {
                    main.postDelayed({
                        val now = NowPlaying.track.value
                        if (now?.title == before) {
                            EventLog.log("Voice: search gave nothing to play")
                            // Not asked again: the player may be on something else by now
                            reply(VoiceState.Done(heard, voiceText(R.string.voice_track_not_found, command.query), understood = false), FollowUp.Kind.FINAL, speak = true)
                        }
                    }, wait)
                }
            }
            VoiceCommand.Pause -> {
                resumeMusic = false
                NowPlaying.pause()
                done(voiceText(R.string.voice_paused), speak = false)
            }
            VoiceCommand.Resume -> {
                resumeMusic = false
                NowPlaying.resume()
                done(voiceText(R.string.voice_resumed), speak = false)
            }
            VoiceCommand.Next -> {
                resumeMusic = true
                NowPlaying.skipNext()
                done(voiceText(R.string.voice_next), speak = false)
            }
            VoiceCommand.Previous -> {
                resumeMusic = true
                NowPlaying.skipPrevious()
                done(voiceText(R.string.voice_previous), speak = false)
            }
            is VoiceCommand.Open -> {
                settings.setSection(command.section)
                done(voiceText(R.string.voice_opening), speak = false)
            }
            is VoiceCommand.Quiet -> {
                settings.setQuietMode(command.on)
                done(voiceText(if (command.on) R.string.voice_quiet_on else R.string.voice_quiet_off))
            }
            is VoiceCommand.Trivia -> {
                // The game asks and listens by itself from here, the music kept paused until it is over
                val music = resumeMusic
                resumeMusic = false
                _state.value = VoiceState.Idle
                TriviaGame.start(appContext, command.category, music)
                return
            }
            VoiceCommand.ReadNotifications -> {
                // Who wrote and what (only who with the privacy setting on, never a code), then maybe a reply to the newest
                val reading = MessageReader.reading(appContext)
                when {
                    reading == null -> done(voiceText(R.string.voice_no_notifications))
                    settings.voiceReplies.value -> {
                        // The reader says it under the green ring and asks for the reply itself: the turn ends here
                        _state.value = VoiceState.Idle
                        restoreMusic()
                        MessageReader.speak(appContext, reading)
                    }
                    else -> reply(VoiceState.Done(heard, reading.text, understood = true), FollowUp.Kind.FINAL, speak = false)
                }
            }
            is VoiceCommand.Reply -> {
                // "رد" while the phone rings: the call, not a message
                if (command.contact == null && command.text.isBlank() && Calls.current.value?.phase == CallPhase.RINGING) {
                    resumeMusic = false
                    _state.value = VoiceState.Idle
                    Calls.answer()
                    return
                }
                val target = MessageReader.target(appContext, command.contact)
                when {
                    target == null -> done(
                        command.contact?.let { voiceText(R.string.voice_reply_no_message, titleCase(it)) } ?: voiceText(R.string.voice_reply_none),
                    )
                    command.text.isBlank() -> {
                        // Nothing dictated yet: asked for, like after a message read aloud
                        _state.value = VoiceState.Idle
                        restoreMusic()
                        MessageReader.askReply(appContext, target)
                        return
                    }
                    MessageReader.send(appContext, target, command.text) -> done(voiceText(R.string.voice_reply_sent_to, target.title))
                    else -> done(voiceText(R.string.voice_reply_failed))
                }
            }
            VoiceCommand.Cancel -> {
                // "Nothing, close": gone at once, like the Cancel button, with no reply
                cancel()
                return
            }
            is VoiceCommand.Navigate -> {
                searchPlace(command.place, asStop = false)
                return
            }
            is VoiceCommand.AddStop -> {
                searchPlace(command.place, asStop = true)
                return
            }
            VoiceCommand.SkipStop -> {
                val places = Trip.places.value
                if (places.size > 1) {
                    Trip.removeAt(0)
                    done(voiceText(R.string.voice_stop_skipped, places.first().name))
                } else {
                    done(voiceText(R.string.voice_no_stops))
                }
            }
            VoiceCommand.EndNavigation -> {
                if (Trip.places.value.isNotEmpty()) {
                    Navigation.end()
                    done(voiceText(R.string.voice_navigation_ended))
                } else {
                    done(voiceText(R.string.voice_no_navigation))
                }
            }
            is VoiceCommand.AcPower -> car("hvac.power", { put("on", command.on) }) {
                voiceText(if (command.on) R.string.voice_ac_on else R.string.voice_ac_off)
            }
            VoiceCommand.AcAuto -> car("hvac.auto", { put("on", true) }) { voiceText(R.string.voice_ac_auto) }
            is VoiceCommand.AcTemp -> car("hvac.temp", { if (command.value != null) put("value", command.value) else put("delta", command.delta) }) {
                val value = it.optDouble("value", Double.NaN)
                if (value.isNaN()) voiceText(R.string.voice_ac_temp_plain) else voiceText(R.string.voice_ac_temp, formatDegrees(value))
            }
            is VoiceCommand.Fan -> car("hvac.fan", { put("delta", command.delta) }) {
                voiceText(if (command.delta > 0) R.string.voice_fan_up else R.string.voice_fan_down)
            }
            is VoiceCommand.Volume -> car("volume", { put("dir", command.dir) }) {
                voiceText(
                    when (command.dir) {
                        "up" -> R.string.voice_volume_up
                        "down" -> R.string.voice_volume_down
                        "mute" -> R.string.voice_mute
                        else -> R.string.voice_unmute
                    },
                )
            }
            VoiceCommand.Tires -> car("tires") { tiresAnswer(it) }
            VoiceCommand.Trips -> {
                Destinations.init(appContext)
                val trips = Destinations.recents.value.take(5)
                done(if (trips.isEmpty()) voiceText(R.string.voice_no_trips) else voiceText(R.string.voice_trips, trips.joinToString("\n") { "• ${it.name}" }))
            }
            is VoiceCommand.ShareEta -> {
                shareEta(command.contact)
                return
            }
            is VoiceCommand.NavigateShared -> {
                navigateShared(command.contact)
                return
            }
            is VoiceCommand.CarLog -> done(CarCare.logAnswer(appContext, command.period, command.fuel))
            VoiceCommand.DrivingScore -> done(DriveScoring.answer(appContext))
            is VoiceCommand.Visits -> done(VisitPlaces.answer(appContext, command.daysAgo, command.weekday))
            is VoiceCommand.News -> {
                news(command.topic)
                return
            }
            VoiceCommand.QuranRadio -> {
                // The radio takes over: no song comes back after the conversation
                resumeMusic = false
                // Not said over the recitation: only shown
                if (Radio.playQuran(appContext)) done(voiceText(R.string.voice_radio_quran), speak = false)
                else done(voiceText(R.string.voice_radio_no_quran))
            }
            // Where the bump was felt: a moment before this turn began
            is VoiceCommand.ReportHazard -> done(voiceText(HazardWatch.report(appContext, command.kind, startedAt)))
            VoiceCommand.HazardGone -> {
                // Only right after a warning; otherwise "مفيش" is nothing to do
                if (HazardWatch.gone(appContext, startedAt)) done(voiceText(R.string.hazard_removed))
                else {
                    cancel()
                    return
                }
            }
            is VoiceCommand.TourGuide -> {
                tourGuide(command.action)
                return
            }
            // The guide's page while parked; three examples for this screen while driving
            VoiceCommand.WhatCanISay -> done(SayGuide.answer(appContext, settings.section.value))
            is VoiceCommand.SavePlace -> {
                savePlace(command.kind)
                return
            }
        }
        // The music came back with the reply ([reply]), or comes back once the conversation is over
    }

    /**
     * "ابعت لماما إني جاي": the trip's arrival time in a short message ([EtaText]), through the person's chat (its own
     * reply action), else by SMS to the contact's mobile. Sent at once when the name surely is that person's; a name
     * only like it is asked about first. No trip: said so.
     */
    private fun shareEta(contact: String?) {
        resumeMusic = true
        Trip.init(appContext)
        if (Trip.places.value.isEmpty()) return done(voiceText(R.string.voice_eta_no_trip))
        val chat = ChatActions.chatFor(contact)
        // No chat to answer: a contact of the phone, by SMS
        val person = if (chat == null && contact != null) parser.callCommand(contact, null) else null
        val name = chat?.chat?.title ?: person?.candidates?.firstOrNull()
        if (name == null) {
            EventLog.log("Voice: ETA, nobody to send it to")
            return done(contact?.let { voiceText(R.string.voice_contact_not_found, titleCase(it)) } ?: voiceText(R.string.voice_reply_none))
        }
        if (chat == null && appContext.checkSelfPermission(android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            EventLog.log("Voice: ETA by SMS, SEND_SMS not granted")
            return done(voiceText(R.string.voice_sms_not_allowed))
        }
        val exact = chat?.exact ?: (person?.exact == true && person.candidates.size == 1)
        EventLog.log("Voice: ETA ${if (chat != null) "through a chat of ${chat.chat.packageName}" else "by SMS"}, ${if (exact) "exact" else "similar"} name")
        _state.value = VoiceState.Searching(heard, voiceText(R.string.voice_eta_working))
        search = scope.launch {
            val seconds = etaSeconds()
            search = null
            if (_state.value !is VoiceState.Searching) return@launch
            if (seconds == null) return@launch done(voiceText(R.string.voice_eta_unknown))
            val text = etaMessage(seconds)
            if (exact) return@launch done(sendEta(chat?.chat, name, text, seconds))
            // A guess: the driver says yes first, like a call to a similar name
            _state.value = VoiceState.Idle
            restoreMusic()
            MessageReader.say(appContext, voiceText(R.string.voice_eta_confirm, name), show = true) {
                ask(appContext, Question(voiceText(R.string.voice_confirm_hint), CONFIRM_LISTEN_MS, yesNo = true) { words ->
                    when (words?.let(CommandParser::yesNo)) {
                        true -> scope.launch { report(appContext, words, sendEta(chat?.chat, name, text, seconds)) }
                        false -> report(appContext, words, voiceText(R.string.voice_reply_cancelled))
                        null -> EventLog.log("Voice: ETA not confirmed, nothing sent")
                    }
                })
            }
        }
    }

    /** What is left of the trip, in seconds: the guidance's own figure, else a route asked now; null when unknown. */
    private suspend fun etaSeconds(): Double? {
        Navigation.state.value?.takeIf { !it.arrived }?.let { return it.remainingS }
        val fix = MapLocation.fix.value ?: return null
        val place = Trip.places.value.lastOrNull() ?: return null
        return kotlinx.coroutines.withTimeoutOrNull(ETA_WAIT_MS) { Navigation.eta(appContext, fix, place) }
    }

    /**
     * "البيت ده", "set this as work": the place in front of the driver ([SavedPlaces.target]: the trip's destination,
     * else a recent place where the car stands, else the position itself) saved as [kind]. Another place saved as
     * [kind] already: asked first, with a yes or a no.
     */
    private fun savePlace(kind: SavedPlace) {
        resumeMusic = true
        Trip.init(appContext)
        Destinations.init(appContext)
        val label = if (kind == SavedPlace.HOME) R.string.map_chip_home else R.string.map_chip_work
        // Only a live position: one kept from before, or estimated in a tunnel, would save the wrong place
        val fix = MapLocation.fix.value
            ?.takeIf { it.source != com.simoneluconi.betterauto.map.MapSource.ESTIMATED && SystemClock.elapsedRealtime() - it.at < SAVE_FIX_MS }
            ?.let { it.latitude to it.longitude }
        val place = SavedPlaces.target(Trip.places.value, Destinations.recents.value, fix, voiceText(label))
            ?: return done(voiceText(R.string.voice_save_nowhere))
        val asWhat = voiceText(if (kind == SavedPlace.HOME) R.string.voice_kind_home else R.string.voice_kind_work)
        val said = if (place.name == voiceText(label)) voiceText(R.string.voice_saved_here, asWhat) else voiceText(R.string.voice_saved_place, place.name, asWhat)
        fun save() {
            Destinations.save(kind, place)
            EventLog.log("Voice: ${kind.name.lowercase()} saved")
        }
        if (Destinations.saved.value[kind] == null || Destinations.savedAs(place) == kind) {
            save()
            return done(said)
        }
        // Another place is home already: a slip of the tongue must not move it
        _state.value = VoiceState.Idle
        restoreMusic()
        MessageReader.say(appContext, voiceText(R.string.voice_save_replace, asWhat), show = true) {
            ask(appContext, Question(voiceText(R.string.voice_confirm_hint), CONFIRM_LISTEN_MS, yesNo = true) { words ->
                when (words?.let(CommandParser::yesNo)) {
                    true -> {
                        save()
                        report(appContext, words, said)
                    }
                    false -> report(appContext, words, voiceText(R.string.voice_save_kept, asWhat))
                    null -> EventLog.log("Voice: ${kind.name.lowercase()} not replaced, no answer")
                }
            })
        }
    }

    /** "جاي بعد ٢٠ دقيقة 🚗" in the voice language. */
    private fun etaMessage(seconds: Double): String {
        val res = AppLocales.voiceContext(appContext).resources
        return EtaText.message(
            seconds, System.currentTimeMillis(), java.time.ZoneId.systemDefault(), AppLocales.voice(appContext).language == "ar",
            EtaText.Words(
                soon = res.getString(R.string.eta_message_soon),
                minutes = { n, said -> res.getQuantityString(R.plurals.eta_message_minutes, n, said) },
                plain = { res.getString(R.string.eta_message, it) },
                withClock = { said, clock -> res.getString(R.string.eta_message_clock, said, clock) },
            ),
        )
    }

    /**
     * [text] to [chat] through its reply action, else by SMS to [name]'s mobile; what to say back. Once sent, the
     * same person gets the updates on this trip ([EtaUpdates], [seconds] left when sent), when the setting is on.
     */
    private suspend fun sendEta(chat: com.simoneluconi.betterauto.notifications.CarNotification?, name: String, text: String, seconds: Double): String {
        fun sent(to: EtaUpdates.To, who: String): String {
            EtaUpdates.follow(appContext, to, who, seconds, ::etaMessage)
            val updates = LauncherSettings.get(appContext).etaUpdates.value
            return voiceText(if (updates) R.string.voice_eta_sent_updates else R.string.voice_eta_sent, who, text)
        }
        if (chat != null) {
            return if (MessageReader.send(appContext, chat, text)) sent(EtaUpdates.To.Chat(chat), chat.title) else voiceText(R.string.voice_reply_failed)
        }
        val contact = contacts.firstOrNull { it.name == name } ?: return voiceText(R.string.voice_contact_not_found, name)
        val numbers = PhoneBook.numbers(appContext, contact.id)
        val number = (numbers.firstOrNull { it.type == Phone.TYPE_MOBILE } ?: numbers.firstOrNull { it.primary } ?: numbers.firstOrNull())?.number
            ?: return voiceText(R.string.voice_no_number, name)
        return when (ChatActions.sms(appContext, number, text)) {
            ChatActions.Sms.SENT -> sent(EtaUpdates.To.Sms(number), name)
            ChatActions.Sms.NOT_ALLOWED -> voiceText(R.string.voice_sms_not_allowed)
            ChatActions.Sms.FAILED -> voiceText(R.string.voice_reply_failed)
        }
    }

    /**
     * "وديني للوكيشن اللي أحمد بعته": the newest location in the session's chats from that person (or anyone), followed
     * to its place ([com.simoneluconi.betterauto.map.nav.SharedLocation]), then driven to like a place said, with the
     * time it takes. WhatsApp's pin often says nowhere in its notification: said so.
     */
    private fun navigateShared(contact: String?) {
        resumeMusic = true
        Trip.init(appContext)
        val (pin, anyFrom) = ChatActions.sharedLocation(contact)
        if (pin == null) {
            EventLog.log("Voice: no location in the chats${if (anyFrom) "" else ", nobody by that name"}")
            return done(contact?.let { voiceText(R.string.voice_shared_none_from, titleCase(it)) } ?: voiceText(R.string.voice_shared_none))
        }
        if (pin.found == com.simoneluconi.betterauto.map.nav.SharedLocation.Found.PinOnly) {
            EventLog.log("Voice: a location pin without its place in the notification")
            return done(voiceText(R.string.voice_shared_no_coordinates, pin.who))
        }
        _state.value = VoiceState.Searching(heard, voiceText(R.string.voice_shared_opening, pin.who))
        search = scope.launch {
            val label = appContext.getString(R.string.shared_location_name, pin.who)
            val resolved = com.simoneluconi.betterauto.map.nav.SharedLocation.resolve(appContext, pin.found, label)
            val found = resolved?.destination
            if (_state.value !is VoiceState.Searching) return@launch
            if (found == null) {
                search = null
                EventLog.log("Voice: the location sent could not be read (${pin.found::class.simpleName})")
                reply(VoiceState.Done(heard, voiceText(R.string.voice_shared_unreadable, pin.who), understood = false), FollowUp.Kind.FINAL, speak = true)
                return@launch
            }
            EventLog.log("Voice: driving to a location sent in a chat (${pin.found::class.simpleName})")
            if (Trip.places.value.isNotEmpty()) {
                search = null
                // During a trip the driver says on the screen: a stop, or the new destination
                Trip.choose(found)
                return@launch done(voiceText(R.string.voice_choose_stop, found.name))
            }
            Trip.newDestination(found)
            LauncherSettings.get(appContext).setSection(Section.MAP)
            // A place found by its name is a search's guess: said by name, so a wrong one is heard
            if (resolved?.searched == true) {
                search = null
                return@launch done(voiceText(R.string.voice_navigating, listOfNotNull(found.name, found.address).joinToString(", ")))
            }
            val seconds = MapLocation.fix.value?.let { fix -> kotlinx.coroutines.withTimeoutOrNull(ETA_WAIT_MS) { Navigation.eta(appContext, fix, found) } }
            search = null
            if (_state.value !is VoiceState.Searching) return@launch
            val res = AppLocales.voiceContext(appContext).resources
            done(
                seconds?.let { s ->
                    val minutes = kotlin.math.max(1, kotlin.math.round(s / 60.0).toInt())
                    val said = EtaText.digits(minutes.toString(), AppLocales.voice(appContext).language == "ar")
                    res.getQuantityString(R.plurals.voice_shared_navigating_min, minutes, pin.who, said)
                } ?: voiceText(R.string.voice_shared_navigating, pin.who),
            )
        }
    }

    /**
     * The nearest place by that name (the driver's "roadhouse" is the one nearby), then a trip to it or, as a stop
     * ([asStop]), on the way. The search may take a while: the panel says so, and Back or the voice key cancel it;
     * an answer that comes after that does nothing.
     */
    /** The tour guide's words ([TourGuide.command]): one more fact goes online, so the ring thinks meanwhile. */
    private fun tourGuide(action: GuideAction) {
        resumeMusic = true
        _state.value = VoiceState.Searching(heard, "")
        search = scope.launch {
            val said = TourGuide.command(appContext, action)
            search = null
            if (_state.value !is VoiceState.Searching) return@launch
            if (said.online) answer(said.text, 0L) else done(said.text)
        }
    }

    private fun searchPlace(place: String, asStop: Boolean) {
        resumeMusic = true
        // "روحني البيت" with no home known yet: no search for the word "home" anywhere, the way to save it instead
        val kind = SavedPlaces.kindOf(place)
        if (kind != null && PlaceSearch.savedPlace(appContext, place) == null) {
            EventLog.log("Voice: ${kind.name.lowercase()} asked for, none saved")
            return done(voiceText(R.string.voice_saved_none, voiceText(if (kind == SavedPlace.HOME) R.string.voice_kind_home else R.string.voice_kind_work)))
        }
        _state.value = VoiceState.Searching(heard, voiceText(R.string.voice_searching_place, place))
        search = scope.launch {
            val found = PlaceSearch.search(appContext, place, limit = 1).firstOrNull()?.destination
            search = null
            if (_state.value !is VoiceState.Searching) return@launch
            val settings = LauncherSettings.get(appContext)
            when {
                found == null -> {
                    EventLog.log("Voice: no place found ${if (asStop) "for a stop" else "to drive to"}")
                    reply(VoiceState.Done(heard, voiceText(R.string.voice_place_not_found, place), understood = false), FollowUp.Kind.MISSED, speak = true)
                }
                Trip.places.value.isEmpty() -> {
                    // No trip yet: a stop too is where to go
                    Trip.newDestination(found)
                    settings.setSection(Section.MAP)
                    done(voiceText(R.string.voice_navigating, listOfNotNull(found.name, found.address).joinToString(", ")))
                }
                asStop -> {
                    val fix = MapLocation.fix.value
                    val added = Trip.addStop(found, fix?.latitude, fix?.longitude)
                    done(voiceText(if (added) R.string.voice_stop_added else R.string.voice_stop_already, found.name))
                }
                else -> {
                    // During a trip the driver says on the screen: a stop, or the new destination
                    Trip.choose(found)
                    done(voiceText(R.string.voice_choose_stop, found.name))
                }
            }
        }
    }

    private fun call(name: String, numberType: String?) {
        val contact = contacts.firstOrNull { it.name == name }
        if (contact == null) {
            done(voiceText(R.string.voice_not_understood, name))
            return
        }
        scope.launch {
            val numbers = PhoneBook.numbers(appContext, contact.id)
            val wanted = when (numberType) {
                "mobile" -> listOf(Phone.TYPE_MOBILE, Phone.TYPE_WORK_MOBILE)
                "home" -> listOf(Phone.TYPE_HOME)
                "work" -> listOf(Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE, Phone.TYPE_COMPANY_MAIN)
                else -> emptyList()
            }
            val number = numbers.firstOrNull { it.type in wanted }
                ?: numbers.firstOrNull { it.primary }
                ?: numbers.firstOrNull { it.type == Phone.TYPE_MOBILE }
                ?: numbers.firstOrNull()
            if (number == null) {
                done(voiceText(R.string.voice_no_number, name))
                return@launch
            }
            // Nothing is dialed yet: a few seconds to cancel with Back or the voice key
            callNumber = number.number
            _state.value = VoiceState.Calling(name, number.label, SystemClock.elapsedRealtime() + CALL_DELAY_MS)
            if (LauncherSettings.get(appContext).voiceReplies.value) Speech.say(appContext, voiceText(R.string.voice_calling, name, number.label))
            main.removeCallbacks(placeCall)
            main.postDelayed(placeCall, CALL_DELAY_MS)
        }
    }

    /**
     * A request to the car through our head unit app ([CarControl]); [answer] makes the reply from the car's answer.
     * No head unit of ours, or no answer: said so.
     */
    private fun car(op: String, fields: org.json.JSONObject.() -> Unit = {}, answer: (org.json.JSONObject) -> String) {
        scope.launch {
            val reply = CarControl.request(op, fields)
            done(
                when {
                    reply == null -> voiceText(R.string.voice_car_unreachable)
                    !reply.optBoolean("ok") -> voiceText(R.string.voice_car_refused)
                    else -> answer(reply)
                },
            )
        }
    }

    private fun formatDegrees(value: Double) = if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)

    /** Each tyre's pressure in bar; all fine unless the car warns about one or one is far from the usual 2.0-3.0 bar. */
    private fun tiresAnswer(reply: org.json.JSONObject): String {
        val tires = reply.optJSONArray("tires") ?: return voiceText(R.string.voice_car_refused)
        val names = mapOf("FL" to R.string.voice_tire_fl, "FR" to R.string.voice_tire_fr, "RL" to R.string.voice_tire_rl, "RR" to R.string.voice_tire_rr)
        var check = false
        val lines = (0 until tires.length()).map { i ->
            val tire = tires.getJSONObject(i)
            val bar = tire.optDouble("kpa", Double.NaN) / 100.0
            if (tire.optBoolean("warning") || bar.isNaN() || bar < 2.0 || bar > 3.0) check = true
            val name = names[tire.optString("pos")]?.let { voiceText(it) } ?: tire.optString("pos")
            if (bar.isNaN()) "$name: ?" else "$name: ${"%.1f".format(bar)} bar"
        }
        return voiceText(if (check) R.string.voice_tires_check else R.string.voice_tires_ok, lines.joinToString(" · "))
    }

    private fun done(message: String, speak: Boolean = true) {
        reply(VoiceState.Done(heard, message, understood = true), FollowUp.Kind.COMMAND, speak = speak)
    }

    /**
     * Shows the reply [state], of [kind] ([FollowUp]): said when [speak] and replies are on ([cloudVoice]: in the Gemini
     * voice, [start] the end of speech for the log), and on screen for exactly as long as it is heard, [MIN_REPLY_MS]
     * at least (unsaid: long enough to read). Then the conversation closes, or listens again without a greeting.
     */
    private fun reply(state: VoiceState.Done, kind: FollowUp.Kind, speak: Boolean, cloudVoice: Boolean = false, start: Long = 0L) {
        val id = ++reply
        replyAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(noSpeech)
        _state.value = state
        val next = FollowUp.next(kind, state.message, followUps)
        // The music comes back under a last reply, never between a reply and the driver's answer
        if (next == FollowUp.Next.CLOSE) restoreMusic()
        val over = { replyOver(id, next, state.message) }
        if (!speak || !LauncherSettings.get(appContext).voiceReplies.value) {
            main.postDelayed(over, readMs(state.message))
            return
        }
        val firstAudio = {
            if (start > 0) EventLog.log("Voice online: answer audio starts ${SystemClock.elapsedRealtime() - start} ms after the end of speech")
        }
        Speech.sayHeard(appContext, state.message, cloudVoice, firstAudio, over)
    }

    /** Reply [id] has been heard: still on screen (not cancelled or replaced), it closes or goes on to [next]. */
    private fun replyOver(id: Int, next: FollowUp.Next, said: String) {
        if (id != reply || _state.value !is VoiceState.Done) return
        val left = MIN_REPLY_MS - (SystemClock.elapsedRealtime() - replyAt)
        if (left > 0) {
            main.postDelayed({ replyOver(id, next, said) }, left)
            return
        }
        if (next == FollowUp.Next.CLOSE) {
            _state.value = VoiceState.Idle
            return
        }
        followUps++
        lastReply = said
        EventLog.log("Voice: listening again, follow-up $followUps (${if (next == FollowUp.Next.MORE) "a moment for more" else "an answer wanted"})")
        begin(appContext, null, follow = next)
        // Voice switched off meanwhile: nothing listens
        if (_state.value is VoiceState.Done) {
            restoreMusic()
            _state.value = VoiceState.Idle
        }
    }

    /**
     * Not understood in the moment left for more after an answer: most likely talk in the car, not for the assistant,
     * so the conversation closes quietly instead of asking (a question of its own asks again).
     */
    private fun overheard(): Boolean {
        if (following != FollowUp.Next.MORE) return false
        closeQuietly("not understood after an answer, taken for talk in the car")
        return true
    }

    /** Long enough to read [text], for a reply that is not said. */
    private fun readMs(text: String) = (2_000L + text.length * 50L).coerceAtMost(10_000L)

    // ---- Online --------------------------------------------------------------------------------------------------

    /** One word before the microphone opens, as Siri's "mm?" ("اها؟", "ممم؟"); false: none recorded. */
    private fun greet(then: () -> Unit): Boolean = Speech.greet(appContext, then = then)

    private fun hasKeys() = AiKeys.hasBoth(appContext)

    private fun internet(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Gemini gets what was recorded so far (16 kHz mono WAV); once per turn. */
    private fun startTranscription() {
        if (stt != null) return
        val (rate, channels) = source ?: return
        val pcm = synchronized(capture) { capture.toByteArray() }
        val model = LauncherSettings.get(appContext).sttModel.value.id
        stt = scope.async(Dispatchers.IO) {
            val wav = WavEncoder.encode(pcm, rate, channels)
            EventLog.log("Voice online: ${wav.size / 1024} kB of speech to $model")
            val key = AiKeys.gemini(appContext)
            try {
                gemini.transcribe(key, model, wav) { sttCall = it }
            } catch (e: java.io.IOException) {
                // A slow mobile network (seen in the car: a timeout): once more, unless cancelled or out of credits
                if (!isActive || sttCall?.isCanceled() == true || e.message == Gemini.NO_CREDITS) throw e
                EventLog.log("Voice online: speech to text failed (${e.message}), trying once more")
                gemini.transcribe(key, model, wav) { sttCall = it }
            }
        }
    }

    private fun cancelTranscription() {
        sttCall?.cancel()
        sttCall = null
        stt?.cancel()
        stt = null
    }

    /** The end of an online-capable turn: a clear local command runs now, anything else goes online. */
    private fun decideOnline(why: String) {
        val way = route ?: return
        if (decided || _state.value !is VoiceState.Listening) return
        decided = true
        main.removeCallbacks(finalWait)
        if (question != null) {
            // The answer's words, as Gemini hears them; no command, no Claude
            if (vad?.speaking != true && heard.isBlank()) answerQuestion(null) else goOnline(null)
            return
        }
        // Between two headlines: go on or enough is the phone's to tell; anything else (more about it) goes online
        if (newsControl(heard, spoke = vad?.speaking == true)) return
        // The phone already heard the driver's thanks: nothing goes online
        if (following != null && heard.isNotBlank() && CommandParser.endsConversation(heard)) {
            cancelTranscription()
            closeQuietly("the driver is done")
            return
        }
        val command = heard.takeIf { it.isNotBlank() }?.let(parser::parse)
        val since = if (vadEndAt > 0) SystemClock.elapsedRealtime() - vadEndAt else -1
        if (way.localFirst && Brain.fastPath(command, recentPlaces())) {
            EventLog.log("Voice: fast path, ${command!!::class.simpleName} $since ms after the end of speech")
            cancelTranscription()
            memory.add(heard, "[${command::class.simpleName}]")
            execute(command)
            return
        }
        if (vad?.speaking != true && heard.isBlank()) {
            // Nothing said: the usual "I didn't hear anything"
            route = null
            cancelTranscription()
            finish(understood = false)
            return
        }
        EventLog.log("Voice: cloud path ($why, $since ms after the end of speech; the phone heard \"$heard\" → ${command?.let { it::class.simpleName } ?: "no command"})")
        goOnline(command)
    }

    private fun goOnline(offline: VoiceCommand?) {
        startTranscription()
        val transcription = stt ?: return fallBack(offline, NOTHING_RECORDED)
        val id = turn
        val start = vadEndAt.takeIf { it > 0 } ?: SystemClock.elapsedRealtime()
        // What the phone's own recognizer heard: often right where Gemini isn't ("عاملة" heard as "عمل")
        val phone = heard
        stopRecognition()
        // Only the ring while it thinks, with what was heard under it
        _state.value = VoiceState.Searching(heard, "")
        val settings = LauncherSettings.get(appContext)
        search = scope.launch {
            fun current() = id == turn && _state.value is VoiceState.Searching
            val text = try {
                transcription.await()
            } catch (e: Exception) {
                if (current()) fallBack(offline, "speech to text failed: ${e.message}")
                return@launch
            }
            val sttMs = SystemClock.elapsedRealtime() - start
            EventLog.log("Voice online: speech to text $sttMs ms after the end of speech")
            if (!current()) return@launch
            if (text.isBlank()) {
                fallBack(offline, NOTHING_HEARD_ONLINE)
                return@launch
            }
            // The screen keeps the phone's words when it had some; Gemini's otherwise
            heard = phone.ifBlank { text }
            // An answer to a question may be a dictated message: only its length is logged (answerQuestion)
            if (question == null) EventLog.log("Voice online: Gemini heard \"$text\"")
            if (question != null) {
                answerQuestion(text)
                return@launch
            }
            if (newsControl(text, spoke = false)) return@launch
            if (following != null && CommandParser.endsConversation(text)) {
                closeQuietly("the driver is done")
                return@launch
            }
            // A fixed command in Gemini's words (pause, next, the A/C): run now, Claude would only take 2 s to agree
            val fixed = parser.parse(text)?.takeIf { route?.localFirst == true && Brain.fastPath(it, recentPlaces()) }
            if (fixed != null) {
                EventLog.log("Voice online: fast path on Gemini's words, ${fixed::class.simpleName} ${SystemClock.elapsedRealtime() - start} ms after the end of speech")
                memory.add(text, "[${fixed::class.simpleName}]")
                execute(fixed)
                return@launch
            }
            // The words under the ring at once, while Claude decides
            _state.value = VoiceState.Searching(heard, "")
            // Both hearings for Claude when they differ: it picks what makes sense
            val asked = if (phone.isBlank() || CommandParser.normalize(phone) == CommandParser.normalize(text)) text
                else "$text\n(the phone's own recognizer heard: \"$phone\")"
            // The contacts' names let Claude match a name heard in another script; capped (they go to Anthropic)
            val names = contacts.take(MAX_CONTACTS_ONLINE).map { it.name }
            val result = try {
                withContext(Dispatchers.IO) {
                    val persona = Persona.prompt(settings.driverName.value, settings.nicknames.value)
                    claude.decide(AiKeys.anthropic(appContext), settings.claudeModel.value.id, asked, names, memory.history(), parser::callCommand, persona) {
                        EventLog.log("Voice online: Claude's first token ${SystemClock.elapsedRealtime() - start} ms after the end of speech")
                    }
                }
            } catch (e: Exception) {
                // Claude failed or took too long: the phone's parser on Gemini's (better) words
                if (current()) fallBack(parser.parse(text) ?: offline, "Claude failed: ${e.message} (${e.cause})", online = true)
                return@launch
            }
            if (!current()) return@launch
            EventLog.log("Voice online: ${result::class.simpleName} ${SystemClock.elapsedRealtime() - start} ms after the end of speech")
            when (result) {
                is CloudResult.Command -> {
                    memory.add(text, "[${result.command::class.simpleName}]")
                    execute(result.command)
                }
                is CloudResult.Answer -> {
                    memory.add(text, result.text)
                    answer(result.text, start)
                }
                CloudResult.NotUnderstood -> notUnderstoodOnline()
            }
        }
    }

    /** An online step failed: the phone's own command when it has one, else a miss, else listening again offline. */
    /** [online]: Claude itself failed (not the speech), so a sentence with no command says so instead of "I didn't get it". */
    private fun fallBack(command: VoiceCommand?, why: String, online: Boolean = false) {
        EventLog.log("Voice: offline fallback ($why)")
        // A question takes what the phone heard, or nothing
        if (question != null) return answerQuestion(heard)
        if (newsControl(heard, spoke = false)) return
        // A follow-up where nobody said anything to us (a bump, the radio): over, not listened for again
        if (following != null && command == null && heard.isBlank()) return closeQuietly("nothing heard online")
        route = null
        _online.value = false
        when {
            command != null -> execute(command)
            heard.isNotBlank() && online -> {
                stopRecognition()
                Speech.cancelTone()
                reply(VoiceState.Done(heard, voiceText(R.string.voice_online_failed), understood = false), FollowUp.Kind.MISSED, speak = true)
            }
            heard.isNotBlank() -> notUnderstoodOnline()
            else -> listenAgainOffline(nothingHeard = why == NOTHING_RECORDED || why == NOTHING_HEARD_ONLINE)
        }
    }

    private fun listenAgainOffline(nothingHeard: Boolean) {
        // Nothing to listen with offline (no recognizer, or it refused the language): say what went wrong online
        if (!hasRecognizer) {
            stopRecognition()
            val message = voiceText(if (nothingHeard) R.string.voice_nothing_heard else R.string.voice_online_failed)
            reply(VoiceState.Done("", message, understood = false), FollowUp.Kind.FINAL, speak = true)
            return
        }
        stopRecognition()
        heard = ""
        pendingCommand = null
        startedAt = SystemClock.elapsedRealtime()
        Speech.chime()
        listen(onDeviceRecognizer)
    }

    private fun notUnderstoodOnline() {
        if (overheard()) return
        stopRecognition()
        Speech.cancelTone()
        val message = if (heard.isBlank()) voiceText(R.string.voice_nothing_heard) else voiceText(R.string.voice_not_understood, heard)
        reply(VoiceState.Done(heard, message, understood = false), if (heard.isBlank()) FollowUp.Kind.FINAL else FollowUp.Kind.MISSED, speak = true)
    }

    /**
     * Claude's own answer: shown, and spoken by the Gemini voice (the phone's voice if Gemini can't). A question of its
     * own is listened for at once; any other answer leaves a moment for a follow-up (the conversation's memory goes on).
     */
    private fun answer(text: String, start: Long) {
        reply(VoiceState.Done(heard, text, understood = true), FollowUp.Kind.ANSWER, speak = true, cloudVoice = true, start = start)
    }

    // ---- News ----------------------------------------------------------------------------------------------------

    /** "إيه الأخبار": today's headlines, online only ([NewsFeed]), then said one at a time ([nextHeadline]). */
    private fun news(topic: NewsTopic) {
        if (!online(appContext)) {
            done(voiceText(R.string.voice_news_offline))
            return
        }
        val id = turn
        val asked = heard
        _state.value = VoiceState.Searching(heard, voiceText(R.string.voice_news_working))
        search = scope.launch {
            val found = NewsFeed.headlines(appContext, topic)
            if (id != turn || _state.value !is VoiceState.Searching) return@launch
            if (found.isEmpty()) {
                // The search failed or found nothing to trust: said so, never made up
                reply(VoiceState.Done(heard, voiceText(R.string.voice_news_failed), understood = false), FollowUp.Kind.FINAL, speak = true)
                return@launch
            }
            news = ArrayDeque(found)
            newsAsked = asked
            nextHeadline()
        }
    }

    /**
     * The next headline, in the assistant's voice under the green ring; then a short moment to say "التالي",
     * "كفاية" or "more about this one" ([newsControl]), silence going on to the next. The last leaves the usual moment.
     */
    private fun nextHeadline() {
        val left = news ?: return
        val line = left.removeFirstOrNull()
        if (left.isEmpty()) news = null
        if (line == null) return closeQuietly("no more news")
        stopRecognition()
        cancelTranscription()
        route = null
        _online.value = false
        // "This one" in a follow-up is the headline just said
        memory.add(newsAsked.ifBlank { "next" }, line)
        newsAsked = ""
        // Every headline is a turn of its own: the follow-ups' cap is for a chat
        followUps = 0
        EventLog.log("Voice: news headline, ${news?.size ?: 0} left")
        reply(VoiceState.Done("", line, understood = true), FollowUp.Kind.ANSWER, speak = true, cloudVoice = true)
    }

    /**
     * Between two headlines, what the driver said ([text]; blank: nothing, unless [spoke]: words still to come
     * online): go on, enough, or anything else, which ends the news and goes the usual way ("tell me more about this
     * one" online, with the headline in the conversation's memory). True when it was about the news.
     */
    private fun newsControl(text: String, spoke: Boolean): Boolean {
        if (news == null || following == null) return false
        val reaction = if (text.isBlank()) {
            if (spoke) return false
            NewsReaction.NEXT
        } else NewsCommands.reaction(text)
        when (reaction) {
            NewsReaction.NEXT -> nextHeadline()
            NewsReaction.STOP -> {
                news = null
                closeQuietly("enough news")
            }
            NewsReaction.MORE, null -> {
                news = null
                return false
            }
        }
        return true
    }

    private fun recentPlaces(): List<String> {
        Destinations.init(appContext)
        return Destinations.recents.value.mapNotNull { it.name }
    }

    private fun stopRecognition() {
        main.removeCallbacks(runPending)
        main.removeCallbacks(giveUp)
        main.removeCallbacks(finalWait)
        main.removeCallbacks(noSpeech)
        recognizer?.let {
            it.setRecognitionListener(null)
            runCatching { it.cancel() }
            it.destroy()
        }
        recognizer = null
        request = null
        hold?.let { runCatching { appContext.unbindService(it) } }
        hold = null
        CarMicrophone.stop()
        stopFeed()
    }

    /** Examples from the driver's own world: an artist they listen to and a contact of theirs, picked at random. */
    private fun hint(): String {
        question?.let { return it.hint }
        when (following) {
            FollowUp.Next.MORE -> return voiceText(R.string.voice_follow_up_hint)
            FollowUp.Next.ANSWER -> return lastReply
            else -> Unit
        }
        val examples = listOfNotNull(
            NowPlaying.recentArtists.randomOrNull()?.let { voiceText(R.string.voice_example_play, it) },
            contacts.randomOrNull()?.let { voiceText(R.string.voice_example_call, it.name) },
        ).ifEmpty { listOf(voiceText(R.string.voice_example_pause)) }
        return voiceText(R.string.voice_hint_examples, examples.joinToString(", "))
    }

    private fun titleCase(name: String) = name.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(AppLocales.voice(appContext)) } }

    /** What the assistant shows and says, in the voice language (it may differ from the interface's). */
    private fun voiceText(id: Int, vararg args: Any): String = AppLocales.voiceContext(appContext).getString(id, *args)

    private fun restoreMusic() {
        if (resumeMusic) NowPlaying.resume()
        resumeMusic = false
    }

    /** Contacts by the natural spoken order ("Mario Rossi"), refreshed at every use. */
    private fun loadContacts() {
        parser = CommandParser(contacts.map { it.name })
        scope.launch {
            val firstTime = contacts.isEmpty()
            contacts = PhoneBook.contacts(appContext, NameOrder.FIRST_LAST)
            parser = CommandParser(contacts.map { it.name })
            // The very first time the hint had no contact yet
            if (firstTime) (_state.value as? VoiceState.Listening)?.takeIf { it.text.isBlank() }?.let { _state.value = it.copy(hint = hint()) }
            // Text heard while the contacts were loading gets another look
            if (heard.isNotBlank()) {
                val again = heard
                heard = ""
                onText(again)
            }
        }
    }

    private val Biasing = listOf("chiama", "metti", "pausa", "avanti", "indietro", "apri", "cellulare", "casa", "lavoro")

    // A pause of a second and a half before a command that holds still is run: the driver may not be done
    private const val STABLE_MS = 1_500L
    /** [fallBack]'s reasons that mean nothing was said (not a failure online). */
    private const val NOTHING_RECORDED = "nothing recorded"
    private const val NOTHING_HEARD_ONLINE = "Gemini heard nothing"
    private const val MAX_LISTEN_MS = 15_000L
    /** The silence that ends a sentence, asked of the recognizer. */
    private const val SILENCE_MS = 2_000L
    /** The green ring's least time on screen, so a short reply is seen. */
    private const val MIN_REPLY_MS = 1_200L
    /** After a reply, before the microphone opens again: its last words still in the car's speakers. */
    private const val FOLLOW_UP_GAP_MS = 300L
    /** No speech this long after an answer to a chat question: the conversation closes. */
    private const val FOLLOW_UP_MS = 5_000L
    /** Between two headlines: this long to say "التالي" or "كفاية", silence goes on. */
    private const val NEWS_GAP_MS = 3_000L
    /** The same after a question of the assistant's own, or a command it did not get. */
    private const val ANSWER_WAIT_MS = 8_000L
    private const val CALL_DELAY_MS = 3_000L
    private const val END_GRACE_MS = 300L
    /** The silence after speech that the VAD takes for the end of the sentence. */
    private const val VAD_SILENCE_MS = 1_400L
    /** The same when the turn may go online: every pause adds to the wait for the answer. */
    private const val CLOUD_VAD_SILENCE_MS = 1_000L
    /** How long the phone's recognizer has, after the end of speech, for its last words before we go on without. */
    private const val FINAL_WAIT_MS = 700L
    private const val MAX_CONTACTS_ONLINE = 200
    /** 15 s of 48 kHz stereo at most. */
    private const val MAX_CAPTURE_BYTES = 15 * 48_000 * 2 * 2
    private const val CHOICE_TIMEOUT_MS = 8_000L
    /** A yes or a no to "send it to Ahmed?". */
    private const val CONFIRM_LISTEN_MS = 6_000L
    /** A position older than this is not where the car is now, for "البيت ده". */
    private const val SAVE_FIX_MS = 30_000L
    /** A route asked only for its time (no guidance yet): not waited for longer. */
    private const val ETA_WAIT_MS = 8_000L
    private const val SEARCH_CHECK_MS = 2_500L
    private const val LOOKUP_CHECK_MS = 12_000L

    /** Speech Services by Google, then the Google app. */
    private val GoogleRecognizers = listOf("com.google.android.tts", "com.google.android.googlequicksearchbox")
}
