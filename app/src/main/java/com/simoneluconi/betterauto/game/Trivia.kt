package com.simoneluconi.betterauto.game

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** What the trivia game asks about; [key] names it in the bundled files and to Claude. */
enum class TriviaCategory(val key: String) {
    EGYPT("egypt"),
    FOOTBALL("football"),
    MOVIES_SONGS("movies_songs"),
    GENERAL("general"),
    ISLAMIC("islamic"),
    ;

    companion object {
        fun of(key: String?): TriviaCategory? = entries.firstOrNull { it.key == key }
    }
}

/** A question with its three [choices], [answer] the index of the right one. */
data class TriviaQuestion(val category: TriviaCategory, val text: String, val choices: List<String>, val answer: Int) {
    /** The same question whatever its choices' order or spelling: what "asked already" goes by. */
    val key: String get() = TriviaText.key(text)

    /** The choices in a new order, the answer following its choice: no question always has its answer first. */
    fun shuffled(random: Random): TriviaQuestion {
        val order = choices.indices.shuffled(random)
        return copy(choices = order.map { choices[it] }, answer = order.indexOf(answer))
    }
}

/** The words of questions and answers as they are compared: [CommandParser.normalize], one spelling of ى/ة, Western digits, no "ال". */
internal object TriviaText {
    fun key(text: String): String = words(text).joinToString(" ")

    fun words(text: String): List<String> = CommandParser.normalize(digits(text))
        .replace('ى', 'ي').replace('ة', 'ه')
        .split(' ')
        .filter { it.isNotEmpty() }
        // The article sticks to the word in Arabic: "القاهرة" and "قاهرة" are the same answer
        .map { if (it.length > 3 && it.startsWith("ال")) it.substring(2) else it }

    private fun digits(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in '٠'..'٩') '0' + (c - '٠') else if (c in '۰'..'۹') '0' + (c - '۰') else c)
    }
}

/**
 * Questions from JSON, checked one by one: Claude's batches (`{"questions":[{"q", "choices", "answer"}]}`, maybe
 * inside other text or a code fence) and the bundled files (`{"category", "questions":[{"answer", "ar":{"q",
 * "choices"}, "en":{…}}]}`). A question that could confuse the game is left out, not repaired: three different,
 * short choices, none that is itself a way of picking one ("2", "B", "the second"), the answer one of them.
 */
object TriviaJson {
    const val MAX_QUESTION = 220
    const val MAX_CHOICE = 60

    /** Claude's batch for [category]; anything unreadable gives nothing. */
    fun parse(text: String, category: TriviaCategory): List<TriviaQuestion> {
        val array = runCatching {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) JSONObject(text.substring(start, end + 1)).optJSONArray("questions")
            else JSONArray(text.substring(text.indexOf('['), text.lastIndexOf(']') + 1))
        }.getOrNull() ?: return emptyList()
        return distinct((0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { question(it, category) } })
    }

    /** A bundled file, in [language] ("ar" or "en"): its category from the file itself. */
    fun bundled(text: String, language: String): List<TriviaQuestion> {
        val file = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val category = TriviaCategory.of(file.optString("category")) ?: return emptyList()
        val array = file.optJSONArray("questions") ?: return emptyList()
        return distinct((0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val words = item.optJSONObject(language) ?: return@mapNotNull null
            question(JSONObject().put("q", words.opt("q")).put("choices", words.opt("choices")).put("answer", item.opt("answer")), category)
        })
    }

    /** One question as it may be asked, or null. */
    fun question(o: JSONObject, category: TriviaCategory): TriviaQuestion? {
        val text = (o.opt("q") ?: o.opt("question")) as? String ?: return null
        val q = text.trim().replace(Spaces, " ")
        if (q.length < 8 || q.length > MAX_QUESTION) return null
        val array = o.optJSONArray("choices") ?: return null
        if (array.length() != 3) return null
        val choices = (0 until 3).map { (array.opt(it) as? String)?.trim()?.replace(Spaces, " ") ?: return null }
        if (choices.any { it.isEmpty() || it.length > MAX_CHOICE || TriviaAnswer.picks(it) }) return null
        val keys = choices.map(TriviaText::key)
        if (keys.any { it.isEmpty() } || keys.toSet().size < 3) return null
        // Near the same: a passenger saying one would match the other
        for (a in 0 until 3) for (b in a + 1 until 3) if (CommandParser.similarity(keys[a], keys[b]) >= NEAR_SAME) return null
        val answer = o.opt("answer").let { (it as? Number)?.toInt() ?: (it as? String)?.trim()?.toIntOrNull() } ?: return null
        if (answer !in 0..2) return null
        return TriviaQuestion(category, q, choices, answer)
    }

    private fun distinct(list: List<TriviaQuestion>) = list.distinctBy { it.key }

    private const val NEAR_SAME = 0.8
    private val Spaces = Regex("\\s+")
}

/**
 * "يلا نلعب", "تعالوا نلعب كورة", "let's play a game", "quiz on movies", "giochiamo": the game, maybe of a category. In
 * English and Italian "let's play" alone with something after it is music ("let's play some Fairuz") unless a game
 * word follows; in Arabic "نلعب" is never music. Pure.
 */
object TriviaStart {
    /** [t]: the phrase as [CommandParser] has it (normalized). Null when it is not the game. */
    fun parse(t: String): VoiceCommand.Trivia? {
        val words = TriviaText.words(t)
        if (words.isEmpty()) return null
        val start = Starts.firstOrNull { p -> p.size <= words.size && p.indices.all { words[it] == p[it] } } ?: return null
        val rest = words.drop(start.size)
        val category = rest.firstNotNullOfOrNull { w -> Categories.firstOrNull { w in it.second }?.first }
        if (!rest.all { it in GameWords || it in Fillers || Categories.any { c -> it in c.second } }) return null
        // "let's play" + a category alone: music by that name, unless a game word says otherwise
        if (start in Bare && rest.isNotEmpty() && rest.none { it in GameWords }) return null
        return VoiceCommand.Trivia(category)
    }

    private fun phrases(vararg p: String) = p.map(TriviaText::words)

    /** Longest first, so "let's play a game" wins over "let's play". */
    private val Starts = phrases(
        "يلا نلعب", "يلا بينا نلعب", "تعالوا نلعب", "تعالى نلعب", "تعالي نلعب", "ما تيجوا نلعب", "ما تيجي نلعب", "نلعب لعبة",
        "عايز ألعب", "عايزة ألعب", "عايزين نلعب", "العب معانا", "العبي معانا", "اسألنا أسئلة", "اسألينا أسئلة", "لعبة أسئلة",
        "لعبة", "مسابقة", "فوازير", "let's play a game", "lets play a game", "let us play a game", "play a game", "start a game",
        "start the game", "start a quiz", "let's play", "lets play", "let us play", "play trivia", "trivia", "quiz",
        "giochiamo", "facciamo un gioco", "facciamo un quiz",
    ).sortedByDescending { it.size }

    private val Bare = phrases("let's play", "lets play", "let us play", "giochiamo").toSet()

    private val GameWords = TriviaText.words(
        "لعبة أسئلة سؤال مسابقة فوازير game trivia quiz questions question gioco domande",
    ).toSet()

    private val Fillers = TriviaText.words(
        "a an some the about on of with me us in un una sul sulla sui di del della cultura في عن على بتاع حاجة شوية معايا معانا بقى يا",
    ).toSet()

    private val Categories: List<Pair<TriviaCategory, Set<String>>> = listOf(
        TriviaCategory.MOVIES_SONGS to "أفلام فيلم أغاني أغنية سينما movies movie films film songs cinema canzoni",
        TriviaCategory.FOOTBALL to "كورة كرة ماتشات football soccer calcio",
        TriviaCategory.ISLAMIC to "دين ديني دينية إسلامية إسلامي الإسلام قرآن القرآن religion islamic islam quran religione islamica",
        TriviaCategory.EGYPT to "مصر تاريخ egypt history egitto storia",
        TriviaCategory.GENERAL to "عامة معلومات general knowledge generale",
    ).map { (c, w) -> c to TriviaText.words(w).toSet() }
}

/** What the players said to a question. */
sealed interface TriviaReply {
    data class Choice(val index: Int) : TriviaReply
    /** "كفاية", "stop": the game is over. */
    data object Stop : TriviaReply
    /** "عيد", "repeat": the question once more. */
    data object Repeat : TriviaReply
    /** "مش عارف", "pass": the answer is told, no point. */
    data object Pass : TriviaReply
    data object Unknown : TriviaReply
}

/**
 * The players' answer, in Egyptian Arabic, English or Italian: by place ("الأول", "التانية", "رقم ٣", "b", "the third"),
 * by letter (أ ب ج, a b c), or by saying the choice itself, fuzzily ("القاهره" for "القاهرة", the answer inside a
 * sentence: "أظن الأهلي"). A place or a letter counts only alone (with fillers like "الإجابة"): "a" is also an
 * article. Pure.
 */
object TriviaAnswer {
    fun reply(heard: String, choices: List<String>): TriviaReply {
        val words = TriviaText.words(heard)
        if (words.isEmpty()) return TriviaReply.Unknown
        val said = words.joinToString(" ")
        if (stops(words, said)) return TriviaReply.Stop
        // The choice itself, word for word: before the places (a choice may be "التالت" of something)
        choices.indexOfFirst { TriviaText.key(it) == said }.takeIf { it >= 0 }?.let { return TriviaReply.Choice(it) }
        place(words)?.let { return TriviaReply.Choice(it) }
        if (said in RepeatPhrases || words.size <= 4 && words.any { it in RepeatWords }) return TriviaReply.Repeat
        if (said in PassPhrases || PassPhrases.any { said.startsWith("$it ") || said.endsWith(" $it") }) return TriviaReply.Pass
        fuzzy(words, choices)?.let { return TriviaReply.Choice(it) }
        return TriviaReply.Unknown
    }

    /**
     * The answer said quickly enough to take it from the first words heard: an ordinal or a letter alone, or stop.
     * Never a number word ("ألف", "one", "تلاتة": a year or a count may follow), and no place at all when a choice is
     * a number.
     */
    fun quick(heard: String, choices: List<String>): Boolean {
        val words = TriviaText.words(heard)
        if (words.isEmpty()) return false
        if (stops(words, words.joinToString(" "))) return true
        if (choices.any { c -> c.any(Char::isDigit) }) return false
        val rest = words.filter { it !in Fillers }
        return rest.isNotEmpty() && rest.all { it in QuickPlaces } && place(words) != null
    }

    /** [choice] is itself a way of picking a choice: it would make the game ambiguous. */
    fun picks(choice: String): Boolean {
        val words = TriviaText.words(choice)
        return words.isNotEmpty() && place(words) != null
    }

    /** The index a place or letter names, when that is all that was said. */
    private fun place(words: List<String>): Int? {
        var rest = words.filter { it !in Fillers }
        // "the second one": "one" is the choice, not the first
        if (rest.size == 2 && "one" in rest) rest = rest - "one"
        if (rest.isEmpty() || rest.size > 2) return null
        val found = rest.map { Places[it] ?: return null }
        // "التاني التاني" is one place; "الأول لا التاني" is not an answer yet
        return found.distinct().singleOrNull()
    }

    private fun stops(words: List<String>, said: String): Boolean {
        if (StopPhrases.any { said == it || said.contains(" $it") || said.startsWith("$it ") }) return true
        return words.size <= 4 && words.any { it in StopWords } && words.all { it in StopWords || it in Fillers || it in StopFillers }
    }

    /**
     * The choice said in other words: the best by the words of each choice found among the ones heard (a word near
     * enough counts), or by the whole sentence, clearly ahead of the others.
     */
    private fun fuzzy(words: List<String>, choices: List<String>): Int? {
        val heard = words.filter { it !in Fillers }.ifEmpty { words }
        val joined = heard.joinToString(" ")
        val scores = choices.map { choice ->
            val own = TriviaText.words(choice).let { w -> w.filter { it !in Fillers }.ifEmpty { w } }
            if (own.isEmpty()) return@map 0.0
            // Each word of the choice by the closest word heard: "الهادي" is the Pacific, only like "الهندي"
            val found = own.sumOf { w -> heard.maxOf { near(it, w) } } / own.size
            val whole = own.joinToString(" ")
            maxOf(found * FOUND_WEIGHT, if (joined.any(Char::isDigit) || whole.any(Char::isDigit)) near(joined, whole) else CommandParser.similarity(joined, whole))
        }
        val best = scores.indices.maxByOrNull { scores[it] } ?: return null
        val second = scores.filterIndexed { i, _ -> i != best }.maxOrNull() ?: 0.0
        return best.takeIf { scores[it] >= MIN_SCORE && scores[it] - second >= MARGIN }
    }

    /** How alike two words are, 0 below [WORD_NEAR]; numbers only when equal ("1952" is not "1956"). */
    private fun near(a: String, b: String): Double = when {
        a.any(Char::isDigit) || b.any(Char::isDigit) -> if (a == b) 1.0 else 0.0
        else -> CommandParser.similarity(a, b).takeIf { it >= WORD_NEAR } ?: 0.0
    }

    private const val WORD_NEAR = 0.75
    private const val FOUND_WEIGHT = 0.95
    private const val MIN_SCORE = 0.7
    private const val MARGIN = 0.2

    private fun keys(vararg words: String) = words.map(TriviaText::key)

    /** Ways of naming each place, as [TriviaText.words] leaves them (no "ال", digits Western, ة as ه). */
    private val Places: Map<String, Int> = buildMap {
        fun put(index: Int, vararg words: String) = keys(*words).forEach { put(it, index) }
        put(0, "الأول", "الاول", "أول", "الأولى", "الأولي", "اولاني", "الأولاني", "واحد", "1", "أ", "ألف", "a", "first", "one", "primo", "prima", "uno")
        put(1, "التاني", "الثاني", "تاني", "ثاني", "التانية", "الثانية", "اتنين", "إثنين", "اثنين", "2", "ب", "باء", "بي", "b", "bee", "second", "two", "secondo", "seconda", "due")
        put(2, "التالت", "الثالث", "تالت", "ثالث", "التالتة", "الثالثة", "تلاتة", "ثلاثة", "تلاته", "3", "ج", "جيم", "سي", "c", "see", "sea", "third", "three", "terzo", "terza", "tre")
    }

    /** Places that are only places, never the start of a number: ordinals and letters. */
    private val QuickPlaces = keys(
        "الأول", "أول", "الأولى", "الأولاني", "التاني", "الثاني", "تاني", "ثاني", "التانية", "الثانية", "التالت", "الثالث",
        "تالت", "ثالث", "التالتة", "الثالثة", "أ", "ب", "ج", "a", "b", "c", "first", "second", "third",
        "primo", "prima", "secondo", "seconda", "terzo", "terza",
    ).toSet()

    /** Words around a place that don't change it: "الإجابة التانية", "رقم 2", "I think b", "option c". */
    private val Fillers = keys(
        "الإجابة", "الاجابة", "إجابة", "اجابه", "الاختيار", "اختيار", "رقم", "هي", "هو", "أكيد", "اكيد", "أظن", "اظن", "يمكن",
        "أعتقد", "اعتقد", "طبعا", "يا", "عم", "بقى", "يلا", "ايوه", "أيوه", "the", "answer", "is", "it", "its", "number",
        "option", "choice", "i", "s", "think", "say", "maybe", "letter", "risposta", "la", "il", "numero", "è", "e", "credo",
    ).toSet()

    private val StopWords = keys("كفاية", "كفايه", "خلاص", "بطلنا", "خلصنا", "stop", "enough", "quit", "basta", "end").toSet()
    private val StopFillers = keys("كده", "بقى", "كدا", "يا", "جماعة", "خلاص", "now", "it", "please", "the", "game", "playing", "let's", "lets", "ok", "okay").toSet()
    private val StopPhrases = keys(
        "وقف اللعبة", "اقفل اللعبة", "اقفلي اللعبة", "انهي اللعبة", "كفاية لعب", "مش عايز ألعب", "مش عايزين نلعب",
        "stop the game", "end the game", "stop playing", "game over", "no more questions", "basta giocare", "fine del gioco",
    ).toSet()
    private val RepeatWords = keys("عيد", "عيدي", "كرر", "كرري", "repeat", "again", "ripeti").toSet()
    private val RepeatPhrases = keys("قول تاني", "قولي تاني", "تاني السؤال", "السؤال تاني", "مسمعتش", "say again", "say it again", "what was the question", "come again").toSet()
    private val PassPhrases = keys(
        "مش عارف", "مش عارفه", "معرفش", "مانعرفش", "منعرفش", "مش عارفين", "عدي", "اللي بعده", "السؤال اللي بعده",
        "i don't know", "i dont know", "don't know", "dont know", "no idea", "pass", "skip", "next question", "non lo so", "passo",
    ).toSet()
}

/**
 * One game, what it has asked and scored. Questions come from the bundled set and from Claude's batches (preferred:
 * fresher), never one asked already this game. With a [category] every question is of it; without, the categories
 * take turns. Pure: the caller feeds it questions and takes the next.
 */
class TriviaRound(val category: TriviaCategory?, private val random: Random = Random.Default) {
    var score = 0
        private set
    var asked = 0
        private set
    /** Questions answered (or told), the score's "out of". */
    var answered = 0
        private set
    private val seen = HashSet<String>()
    private val online = HashMap<TriviaCategory, ArrayDeque<TriviaQuestion>>()
    private val bundled = HashMap<TriviaCategory, ArrayDeque<TriviaQuestion>>()
    private var turn = random.nextInt(TriviaCategory.entries.size)

    /** Claude's batch, or with [fromBundle] the bundled ones, for later questions. */
    fun add(questions: List<TriviaQuestion>, fromBundle: Boolean = false) {
        val into = if (fromBundle) bundled else online
        val fresh = questions.filter { it.key !in seen && (category == null || it.category == category) }
            .filter { q -> into[q.category]?.none { it.key == q.key } ?: true }
        for (q in if (fromBundle) fresh.shuffled(random) else fresh) into.getOrPut(q.category) { ArrayDeque() }.addLast(q)
    }

    /** The categories in the order they will be asked next: the next one first. */
    fun upcoming(): List<TriviaCategory> = category?.let { listOf(it) }
        ?: TriviaCategory.entries.indices.map { TriviaCategory.entries[(turn + it) % TriviaCategory.entries.size] }

    /** Claude's questions still waiting for [c]. */
    fun waiting(c: TriviaCategory): Int = online[c]?.size ?: 0

    /** The texts asked so far in [c], so Claude doesn't make them again. */
    fun askedIn(c: TriviaCategory): List<String> = askedTexts.filter { it.first == c }.map { it.second }
    private val askedTexts = ArrayList<Pair<TriviaCategory, String>>()

    /** The next question (its choices shuffled), counted as asked; null when every source is used up. */
    fun next(): TriviaQuestion? {
        for (c in upcoming()) {
            val q = take(online[c]) ?: take(bundled[c]) ?: continue
            if (category == null) turn = (TriviaCategory.entries.indexOf(c) + 1) % TriviaCategory.entries.size
            seen += q.key
            askedTexts += c to q.text
            asked++
            return q.shuffled(random)
        }
        return null
    }

    private fun take(queue: ArrayDeque<TriviaQuestion>?): TriviaQuestion? {
        while (queue != null && queue.isNotEmpty()) {
            val q = queue.removeFirst()
            if (q.key !in seen) return q
        }
        return null
    }

    /** [question] answered with [choice] (-1: not answered); true when right. */
    fun answer(question: TriviaQuestion, choice: Int): Boolean {
        val right = choice == question.answer
        answered++
        if (right) score++
        return right
    }
}
