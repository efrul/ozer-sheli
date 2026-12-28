package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.slots.HebrewDurations
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.HolyDayEve
import io.github.efrul.ozersheli.nlu.slots.MeaningfulWords
import io.github.efrul.ozersheli.nlu.slots.QuestionWords
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.NormalizedText
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import kotlin.math.abs

/**
 * Multi-part requests (docs/nlu/stage1-rules.md §5): sequences ("ואז", "ו" + a command verb, a comma), immediate
 * conditions ("אם … (אז)") and triggers ("כש…", "ברגע ש…", "בכל פעם ש…").
 *
 * Cut points are connectors, "ו" + a future/imperative verb, punctuation and markers. A trigger or condition clause
 * has no end marker ("כשאני מגיע הביתה תזכיר לי…"), so any word boundary inside it may end it. Every segmentation
 * into at most [NluConfig.maxSegments] parts is scored: each part is recognized on its own (a trigger or condition
 * part against trigger and condition tools, the others against actions and queries), every part must reach
 * [NluConfig.suggestThreshold], and the score is the mean minus [NluConfig.splitPenalty] per cut.
 *
 * A clause can end with a free text ("כשאני אומר לילה טוב תכבה את הפנס"), which would take the words of the action too.
 * It is read as ending before the first command after its first word, unless the parts are then read worse by more than
 * [COMMAND_IN_TEXT]; and among readings that are as good, the one with the shortest text wins ([Plan.isBetterThan]).
 *
 * A trigger clause can also come without a marker, at the start or at the end of the request ("כל יום בשבע תעביר
 * לשקט", "תעביר לשקט כל לילה באחת עשרה"). Such a clause is recognized against trigger tools only and must reach
 * [NluConfig.executeThreshold]. A recurring word in the trigger's clause ("כל", "בכל", "בימי") makes it repeat.
 *
 * Without a marker it is a guess that the clause is one, so its words must say when to act ([UnmarkedClause]: not the
 * number of "כביש 6", nor "עד שבע") and name what happens (not only "הרמקולים"), and the rest must be a whole request
 * without them. An hour that a step lacks is the step's ("תעיר אותי ביום שני בשש"), and the hour of a question is part
 * of the question ("מה מזג האוויר בשבע בערב") unless it is said to come again ("כל יום בשבע"), or comes first and then
 * the assistant is told what to do ("בשבע בבוקר תגיד לי…").
 *
 * The marker says what its clause is. After a trigger marker something happens, and the clause is the trigger when any
 * trigger reads it: "כשהסוללה מתחת ל-20" is the moment the battery goes below 20, though a condition reads the same
 * words. After a condition marker something is so, and the clause is a condition when one reads it about as well as
 * the best reading ([CONDITION_MARGIN]): "אם הסוללה מתחת ל-20" is checked now, while "אם הסוללה יורדת מתחת ל-20" says
 * a change, which only the trigger reads.
 *
 * A condition can be said in the negative: with a negation word in its clause ("אם זה לא שבת", "אם אין חג"), or after
 * an unless marker ("אלא אם זה שבת"). Its clause is recognized without the word, against condition tools only, and the
 * reading is [Interpretation.negated]. A clause that mixes the two ("אם זה שבת ולא חג"), a trigger said in the
 * negative (but not "כשמתקשר מספר לא מוכר"), and a part that starts with a negation word ("ואל תדליק") are not read,
 * since dropping the word reverses them.
 *
 * A later part can refer back with an object pronoun ("תדליק את הפנס ואז תכבי אותו"). Read alone, "תכבי אותו" is a
 * ringing timer, so the part is also read with the pronoun standing for what the previous part acted on, words after its
 * verb ("תכבי את הפנס"). That reading is taken when it is clear ([NluConfig.executeThreshold]), names another tool than
 * the part's own reading, and scores at least as well. A part whose own reading is the same tool keeps its own words:
 * "ותזכיר לי לכבות אותו" stays a reminder to "לכבות אותו". And whoever the previous part named is the "לה" of "תתקשר
 * לאמא ותגיד לה שאני מאחר".
 *
 * A sequence, or a trigger clause without a marker, wins over the single reading when that one is weak, when the
 * compound scores higher, or when every part is strong and every cut is a clear one (connector, "ו" + a command verb).
 * A trigger clause may also stand inside the request ([inside]), and one without a marker wins over a single reading
 * that lacks what the clause says ([fills]).
 * This keeps "תזכיר לי לקנות חלב וגם ביצים" a single reminder, and "תזכיר לי כל יום בשמונה לקחת כדור" a single
 * repeating reminder. An item of a list takes any words, and the name of the list the rest of them, so "תוסיף חלב ותתקשר
 * לאמא" scores high as the item "חלב ותתקשר" of the list "אמא" ([Interpretation.mayBeSeveral]). There it is enough that
 * the part after the item is strong, and that its command is one: "תוסיף מחברת וספר לרשימת הקניות" stays one item.
 */
internal class CompoundRecognizer(
    lexicon: Lexicon,
    private val config: NluConfig,
    /** Future and imperative verb forms (keys): "ותדליק" starts a new command. */
    private val commandForms: Set<String>,
    /** Infinitives (keys): "ולהתקשר" is a weaker cut, usually part of the same request. */
    private val infinitives: Set<String>,
    /** Words a template can start with. */
    private val startWords: Set<String>,
    private val kindOf: (String) -> IntentKind,
    /**
     * Whether the template a reading matched has a slot that every way through it passes: a condition read with
     * such a template and without any param ("אם היום…" by "[היום] {days}") skipped its slot, and is no condition.
     */
    private val needsSlot: (Interpretation) -> Boolean = { false },
    /**
     * Whether a reading left out an item of a list that every way through its template passes: the {state} of "{state}
     * את {kind}" in "את הרמקולים". It names a thing, and not what happens to it.
     */
    private val leavesOutItem: (Interpretation) -> Boolean = { false },
    private val runsByDefault: (Interpretation) -> Boolean = { false },
    /** Whether a reading has every value it needs, but for a date and time: those the trigger says. */
    private val isWhole: (Interpretation) -> Boolean = { true },
    private val recognizeSpan: (String, RecognitionContext) -> List<Interpretation>,
    /** The tools whose change can be put back ([IntentSpec.restorable]). */
    private val restorable: Set<String> = emptySet(),
    /** False when no tool is a trigger: then no clause without a marker is tried. */
    private val hasTriggers: Boolean = true,
) {
    private enum class MarkerType { SEQUENCE, TRIGGER, CONDITION, UNLESS, REPEAT, THEN }

    private class Marker(val keys: List<String>, val glued: String?, val type: MarkerType)

    private val markers: List<Marker> = buildList {
        fun add(texts: List<String>, type: MarkerType) {
            for (text in texts) {
                val tokens = Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }
                if (tokens.isEmpty()) continue
                val last = tokens.last()
                if (last.type == TokenType.PROCLITIC) {
                    add(Marker(tokens.dropLast(1).map { it.key }, last.key, type))
                } else {
                    add(Marker(tokens.map { it.key }, null, type))
                }
            }
        }
        add(lexicon.sequenceConnectors, MarkerType.SEQUENCE)
        add(lexicon.triggerMarkers, MarkerType.TRIGGER)
        add(lexicon.conditionMarkers, MarkerType.CONDITION)
        add(lexicon.unlessMarkers, MarkerType.UNLESS)
        add(lexicon.repeatMarkers, MarkerType.REPEAT)
        add(listOf(SO, "אזי"), MarkerType.THEN)
    }.sortedByDescending { it.keys.size + (if (it.glued != null) 1 else 0) }

    /** Keys of the words that make a trigger clause repeat ("כל", "בכל", "בימי"), with and without a leading ו. */
    private val recurring: Set<String> = lexicon.recurringWords
        .flatMap { word -> Tokenizer.tokenize(word).filter { it.type != TokenType.PUNCT }.map { it.key } }
        .flatMap { listOf(it, "ו$it") }
        .toSet()

    /** Keys of the words that say a clause in the negative ("לא", "אין", "אל"). */
    private val negations: Set<String> = lexicon.negations
        .flatMap { word -> Tokenizer.tokenize(word).filter { it.type != TokenType.PUNCT }.map { it.key } }
        .toSet()

    /** Keys of the words between the verb of a request and what it is about ("תזכיר לי", "תעיר אותי"). */
    private val forMe: Set<String> = FOR_ME.map(HebrewNormalizer::key).toSet()

    /** Keys of the object pronouns a later part refers back with ("אותו", "אותה", "אותם", "אותן"). */
    private val pronouns: Set<String> = PRONOUNS.map(HebrewNormalizer::key).toSet()

    /** Keys of the words for whoever the previous part named ("תגיד לה", "תתקשר אליו"). */
    private val personPronouns: Set<String> = PERSON_PRONOUNS.map(HebrewNormalizer::key).toSet()

    private val objectMarker: String = HebrewNormalizer.key(OBJECT_MARKER)

    /**
     * What a part is recognized as. [UNMARKED] is a trigger clause without a marker, at the start or the end of the
     * request: it is recognized against trigger tools only. [UNLESS] is a condition that holds when its clause does not.
     */
    private enum class Role { ACTION, TRIGGER, CONDITION, UNLESS, UNMARKED }

    /** A position: token index and character offset inside the token. */
    private data class Pos(val token: Int, val offset: Int)

    /**
     * Why a request may be cut here. [LEAD] starts the request with a trigger clause without a marker (a cut before the
     * first word); [TAIL] makes the rest of the request one (the last cut). [AND] is a "ו" that may add a condition to
     * the clause before it, and may also be the first letter of a word.
     */
    private enum class CutType { SEQUENCE, THEN, PUNCT, VAV, TRIGGER, CONDITION, AND, IMPLICIT, LEAD, TAIL }

    /** The segment before the cut ends at token boundary [end]; the next one starts at [next] with [role]. */
    private data class Cut(val end: Int, val next: Pos, val type: CutType, val role: Role, val hard: Boolean)

    private class Segment(val start: Pos, val end: Int, val role: Role, val interpretation: Interpretation) {
        val isWait: Boolean get() = role == Role.ACTION && interpretation.toolId == WAIT_TOOL
    }

    /** [score] is what the reading is worth, and [rank] how it compares with the other ways to cut the request. */
    private class Plan(val segments: List<Segment>, val cuts: List<Cut>, val score: Double, val rank: Double) {
        private val commands = cuts.count { it.hard }
        private val freeWords = segments.filter { it.role != Role.ACTION }
            .sumOf { it.interpretation.specificity?.freeWords ?: 0 }

        /** Whether a clause has no marker, so that only its words tell where it ends. */
        private val unmarked = segments.any { it.role == Role.UNMARKED }

        /** A better [rank]; and as good, fewer parts, more of them starting with a command, less left to free text. */
        fun isBetterThan(other: Plan): Boolean = when {
            // "כל שלושה ימים בתשע | תזכיר לי", and not "כל שלושה ימים | בתשע תזכיר לי".
            unmarked && other.unmarked && segments.size == other.segments.size && commands != other.commands &&
                abs(rank - other.rank) <= NEAR -> commands > other.commands

            abs(rank - other.rank) > TIE -> rank > other.rank

            segments.size != other.segments.size -> segments.size < other.segments.size

            freeWords == other.freeWords -> false

            commands != other.commands -> commands > other.commands

            else -> freeWords < other.freeWords
        }
    }

    /**
     * The automation of a request that ends by asking to put back what it changed ([Ending.putBack]), read without those
     * words; [single] is the best reading of a text as one request. Null when it does not end so, or is no automation.
     */
    fun withPutBack(
        text: String,
        context: RecognitionContext,
        single: (String) -> Interpretation?,
    ): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        val at = Ending.putBack(tokens) ?: return null
        // "ובעוד שעה תחזיר" is a wait and then to put back, and the hour is not when to start.
        if ((1 until at).any { waitAt(tokens, it, afterTrigger = true)?.next?.token == at }) return null
        val rest = normalized.originalSpan(tokens[0].start, tokens[at - 1].end)
        // "כשאני בעבודה" is only a condition here: what is so is over when it ends, as its trigger is.
        return recognize(rest, context, single(rest))
            ?.takeIf { it.trigger != null || (it.kind == CompoundKind.AUTOMATION && it.conditions.isNotEmpty()) }
            ?.copy(putBack = true)
    }

    /**
     * A request that says when to put back what it changes ([Ending.putBackLater]): "תעביר לשקט ובעוד שעה תחזיר" is to do it
     * for an hour. Null when it says no such time, or what it changes cannot be put back.
     */
    fun putBackLater(
        text: String,
        context: RecognitionContext,
        single: (String) -> Interpretation?,
    ): CompoundInterpretation? {
        val tokens = Tokenizer.tokenize(HebrewNormalizer.normalize(text))
        if (tokens.size > MAX_TOKENS) return null
        return Ending.putBackLater(tokens)?.let { forSoLong(it, context, single, always = true) }
    }

    /**
     * The automation of a request that asks to be asked first ([Asking]), read by [read] without those words. Null when
     * there are none, or when the rest is no automation that is clear: they are then words like any others.
     */
    fun withAsking(text: String, read: (String) -> CompoundInterpretation?): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        val words = Asking.words(tokens) ?: return null
        val next = words.last + 1
        val before = words.first.takeIf { it > 0 }
            ?.let { normalized.originalSpan(tokens[0].start, tokens[it - 1].end) }
        val after = if (next < tokens.size) normalized.originalSpan(tokens[next].start, tokens.last().end) else null
        // What to do is in the infinitive now, which by itself does not end the clause before it.
        val rest = if (before != null && after != null) "$before $SO $after" else before ?: after ?: return null
        return read(rest)?.takeIf { found ->
            found.kind == CompoundKind.AUTOMATION &&
                (listOfNotNull(found.trigger) + found.conditions + found.steps).all {
                    it.score >= config.executeThreshold && it.unparsed.isEmpty()
                }
        }?.copy(askFirst = true)
    }

    /**
     * A request to change something for a while ([Ending.forSoLong]): "תשתיק את הטלפון לעשרים דקות" is to do it, to wait
     * so long and to put it back, and so is an automation that ends so ("כשאני נכנס לשיעור תשתיק את הטלפון לשעה").
     * [single] is the best reading of a text as one request. Null when what is changed cannot be put back
     * ([IntentSpec.restorable]), or the words say something else: a level ("תגביר עד שמונים"), or when to do it. With
     * [always], also what one tool does by itself.
     */
    fun forSoLong(
        text: String,
        context: RecognitionContext,
        single: (String) -> Interpretation?,
        always: Boolean = false,
    ): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized).dropLastWhile { it.type == TokenType.PUNCT }
        if (tokens.size > MAX_TOKENS) return null
        val long = Ending.forSoLong(tokens, context.now, context.zmanim) ?: return null
        fun words(from: Int, to: Int) =
            if (from < to) normalized.originalSpan(tokens[from].start, tokens[to - 1].end) else ""
        val rest = "${words(0, long.first)} ${words(long.last + 1, tokens.size)}".trim()
        if (rest.isEmpty()) return null
        fun clear(reading: Interpretation?) = reading != null && !lacks(reading) && isWhole(reading) &&
            reading.score >= config.executeThreshold
        val wait = Interpretation(WAIT_TOOL, mapOf(long.param to long.value), 1.0)
        playsForSoLong(rest, words(long.first, long.last + 1), wait, context, single) { clear(it) }?.let { return it }
        val whole = single(text)
        val isValue = clear(whole) && (whole!!.toolId !in restorable || long.value !is SlotValue.Duration)
        if (isValue && !always) return null
        val after = listOf(wait, Interpretation(RESTORE_TOOL, emptyMap(), 1.0))
        val one = single(rest)?.takeIf { clear(it) }
        if (one != null) {
            if (one.toolId !in restorable) return null
            return CompoundInterpretation(
                kind = CompoundKind.IMMEDIATE,
                steps = listOf(one) + after,
                score = one.score - config.splitPenalty,
                marked = true,
                said = listOf(rest, words(long.first, long.last + 1), ""),
            )
        }
        // "תשתיק את הטלפון | בלילה | עד שש": when to start, and until when, and not six at night.
        val part = (0 until long.first).firstOrNull { WhenWords.isPartOfDay(SlotWords.words(words(it, long.first))) }
        val leads = part == 0 && tokens.getOrNull(long.last + 1)?.let(::isCommand) == true
        if (long.last < tokens.size - 1 && !leads) {
            return whileThen(normalized, tokens, long, context) { clear(it) }
        }
        // "כל לילה באחת עשרה תשתיק את הטלפון עד שש" is all said by its trigger, which lasts until six.
        val plain = recognize(text, context, whole)
            ?.takeIf { part == null || it.trigger?.params?.containsKey(UNTIL_PARAM) == true }
        // The minutes of "תדליק את הפנס ותגביר את הווליום לעשרים דקות" are no level of the last step, nor only of it.
        val ofLast = plain != null && long.value is SlotValue.Duration &&
            (plain.kind == CompoundKind.IMMEDIATE || plain.steps.lastOrNull()?.toolId in restorable)
        if (plain != null && !ofLast && (listOfNotNull(plain.trigger) + plain.steps).all { clear(it) }) {
            val until = plain.trigger?.params?.containsKey(UNTIL_PARAM) == true || saysHowLong(plain.steps.last())
            if (!always) return null
            if (until) return plain
        }
        val several = recognize(rest, context, single(rest)) ?: return null
        // "תשתיק את הטלפון ותפעיל חיסכון בסוללה לשעה" is both for an hour, and a message among them would not be.
        val all = several.kind == CompoundKind.AUTOMATION || several.steps.all { it.toolId in restorable }
        if (!all || several.steps.lastOrNull()?.toolId !in restorable || !several.steps.all { clear(it) }) return null
        return several.copy(steps = several.steps + after, marked = true, said = emptyList())
    }

    /**
     * "תנגן שיר | לשעה", and "כל יום בשבע תנגן מוזיקה | לשעה": [rest] plays, and after [wait] ([long]) it stops. Null when it
     * does not play, or nothing here stops it.
     */
    private fun playsForSoLong(
        rest: String,
        long: String,
        wait: Interpretation,
        context: RecognitionContext,
        single: (String) -> Interpretation?,
        clear: (Interpretation) -> Boolean,
    ): CompoundInterpretation? {
        val one = single(rest)
        val playing = one?.takeIf { clear(it) && plays(it) }
        val starts = if (playing == null && hasTriggers) recognize(rest, context, one) else null
        val automation = starts?.takeIf { it.kind == CompoundKind.AUTOMATION }
            ?.takeIf { found -> found.steps.singleOrNull()?.let { clear(it) && plays(it) } == true }
        if (playing == null && automation == null) return null
        val stop = recognizeSpan(STOP_PLAYING, context.copy(kinds = SINGLE, maxResults = 1)).firstOrNull()
            ?.takeIf { it.toolId == MEDIA_TOOL } ?: return null
        automation?.let { return it.copy(steps = it.steps + wait + stop, marked = true, said = emptyList()) }
        return CompoundInterpretation(
            kind = CompoundKind.IMMEDIATE,
            steps = listOf(playing!!, wait, stop),
            score = playing.score - config.splitPenalty,
            marked = true,
            said = listOf(rest, long, STOP_PLAYING),
        )
    }

    /** Whether [reading] starts music, by its name or of the player as it is. */
    private fun plays(reading: Interpretation): Boolean = when (reading.toolId) {
        PLAY_TOOL -> true
        MEDIA_TOOL -> (reading.params["command"] as? SlotValue.Enum)?.let { it.id == "play" } ?: true
        else -> false
    }

    /** Whether [step] is a tool that itself does something for a while: "תשתיק את הטלפון לשעה" of a pack. */
    private fun saysHowLong(step: Interpretation): Boolean =
        step.toolId !in restorable && step.params.keys.any { it == UNTIL_PARAM || it == DURATION_PARAM }

    /**
     * "תדליק את הפנס לחמש דקות | ואז תכבה": how long ([long]) is the wait before what comes next, when a word says that it
     * comes after ([THEN]). Null when none does, or a part is not [clear].
     */
    private fun whileThen(
        normalized: NormalizedText,
        tokens: List<Token>,
        long: Ending.ForSoLong,
        context: RecognitionContext,
        clear: (Interpretation) -> Boolean,
    ): CompoundInterpretation? {
        val length = (long.value as? SlotValue.Duration)?.raw ?: return null
        val next = (long.last + 1 until tokens.size).firstOrNull { tokens[it].type != TokenType.PUNCT } ?: return null
        val then = THEN.firstOrNull { words -> words.indices.all { tokens.getOrNull(next + it)?.key == words[it] } }
            ?.let { next + it.size } ?: return null
        if (long.first == 0 || then >= tokens.size) return null
        val before = normalized.originalSpan(tokens[0].start, tokens[long.first - 1].end)
        val after = normalized.originalSpan(tokens[then].start, tokens.last().end)
        return recognize("$before ואחרי $length $after", context, null)?.takeIf { found ->
            found.steps.size > 2 && found.steps.any { it.toolId == WAIT_TOOL } &&
                found.steps.all { it.toolId == WAIT_TOOL || clear(it) }
        }
    }

    /** The compound reading of [text], or null when a single-tool reading ([single]) is better. */
    fun recognize(text: String, context: RecognitionContext, single: Interpretation?): CompoundInterpretation? {
        val found = read(text, context, single)
        // "תזכיר לי כשאני מגיע הביתה בלילה לקחת כביסה" is no reminder of tonight that says "כשאני מגיע הביתה".
        val clear = single != null && !lacks(single) && single.score >= config.executeThreshold && !holdsTrigger(single)
        if (found == null && clear) return null
        // "בבוקר ובערב" is each of the two, and conditions are all at once: as two of them it would never run.
        if (TimeWords.joined(Tokenizer.tokenize(HebrewNormalizer.normalize(text)))) {
            return held(text, context, found?.copy(conditions = emptyList())) ?: found
        }
        return onlyWhen(text, context, found, MAX_TIMES) ?: held(text, context, found) ?: found
    }

    /**
     * [found], the reading of [text], with the time that narrows its trigger as a condition: "כשאני מגיע הביתה | בלילה |
     * תדליק את הפנס" is arriving, only at night, and so are "רק בלילה" at the end and "בשבת" at the start. A clause leaves
     * such words out, or takes them into the name of a place ("הבית בבוקר"). Up to [times] of them are looked for. Null
     * without them, and when they are what the trigger itself says ("כשאני קם בבוקר", "כשהשעה שמונה בערב").
     */
    private fun onlyWhen(
        text: String,
        context: RecognitionContext,
        found: CompoundInterpretation?,
        times: Int,
    ): CompoundInterpretation? {
        if (times == 0 || !hasTriggers || context.kinds?.contains(IntentKind.CONDITION) == false) return null
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized).dropLastWhile { it.type == TokenType.PUNCT }
        if (tokens.size > MAX_TOKENS) return null
        val trigger = tokens.indices.firstOrNull { startsTrigger(tokens, it) } ?: return null
        fun words(from: Int, to: Int) =
            if (from < to) normalized.originalSpan(tokens[from].start, tokens[to - 1].end) else ""
        for (time in TimeWords.all(tokens)) {
            val next = tokens.getOrNull(time.last + 1)?.let {
                if (it.type ==
                    TokenType.PUNCT
                ) {
                    time.last + 2
                } else {
                    time.last + 1
                }
            }
            val ends = next == null || next >= tokens.size
            val leads = time.first == 0 && trigger == next
            // Inside the clause of the trigger, whose command comes right after it, or before it.
            val inside = time.first > trigger + 1 && (trigger until time.first).none { isCommand(tokens[it]) } &&
                (ends || startsPart(tokens, next!!, afterCommand = trigger > 0) || TimeWords.at(tokens, next))
            if (!leads && !inside && !(ends && time.only)) continue
            val words = words(time.start, time.last + 1)
            // "זה בשבת", as after an "אם": "בשבת" alone is as near to "בישיבה".
            val clause =
                recognizeSpan("$IT_IS $words", context.copy(kinds = setOf(IntentKind.CONDITION), maxResults = 1))
                    .firstOrNull()?.takeIf { isClear(it) && !emptyCondition(it) } ?: continue
            val before = (time.first - 1 downTo 0).firstOrNull { tokens[it].type != TokenType.PUNCT }
            val rest = "${words(0, (before ?: -1) + 1)} ${words(next ?: tokens.size, tokens.size)}".trim()
            val single = recognizeSpan(rest, context.copy(kinds = SINGLE, maxResults = 1)).firstOrNull()
            val without = read(rest, context, single) ?: continue
            val narrowed = onlyWhen(rest, context, without, times - 1) ?: without
            if (without.trigger?.let(::isClear) != true || !isLeftOut(words, found, without)) continue
            // In the order that they are said in, after those that have an "אם" of their own.
            val (own, more) = narrowed.conditions.withIndex().partition { it.index < without.conditions.size }
            return narrowed.copy(conditions = own.map { it.value } + clause + more.map { it.value }, marked = true)
        }
        return null
    }

    /** Whether [reading] says all that it has to, and leaves nothing out that was said. */
    private fun isClear(reading: Interpretation): Boolean =
        reading.score >= config.executeThreshold && reading.missing.isEmpty() && reading.unparsed.isEmpty()

    /**
     * Whether [found] has no use for the words [said], a time, that [without] is read without: it has no trigger, or the
     * same one with no more words of its own, or they went into the name of a place or a person.
     */
    private fun isLeftOut(said: String, found: CompoundInterpretation?, without: CompoundInterpretation): Boolean {
        val trigger = found?.trigger ?: return true
        val same = without.trigger!!
        // "תזכיר לי לקנות חלה רק בשבת" is what to be reminded of.
        if (found.steps.any { step -> step.params.values.any { it is SlotValue.Text && said in it.raw } }) return false
        if (trigger.toolId == same.toolId && trigger.params == same.params) {
            // Of "כשאני קם בבוקר" they are the sentence's own.
            return (trigger.specificity?.anchored ?: 0) <= (same.specificity?.anchored ?: 0)
        }
        // Of "העבודה בימי | שני תזכיר לי" the name took only how they start.
        val start = said.substringBefore(' ')
        fun took(name: String) = said in name || name.endsWith(" $start")
        return trigger.params.values.any { value ->
            (value is SlotValue.Entity && took(value.raw)) ||
                (value is SlotValue.Text && trigger.toolId.startsWith(PLACES) && took(value.raw))
        }
    }

    /** Whether a text of [reading] starts as a trigger clause does: "כשאני מגיע הביתה לקחת כביסה". */
    private fun holdsTrigger(reading: Interpretation): Boolean = reading.params.values.any { value ->
        value is SlotValue.Text && Tokenizer.tokenize(value.value).let { it.isNotEmpty() && startsTrigger(it, 0) }
    }

    /**
     * Whether what to do starts at token [i]: a command, the word before it ("אז"), or, when it was said [afterCommand],
     * what it is about ("תזכיר לי כשאני מגיע הביתה בלילה | לקחת את הכביסה").
     */
    private fun startsPart(tokens: List<Token>, i: Int, afterCommand: Boolean): Boolean {
        val key = tokens[i].key
        return isCommand(tokens[i]) || startsCommand(key) || (afterCommand && key.length > 3 && key.startsWith("ל")) ||
            markers.any { it.type == MarkerType.THEN && matchAt(tokens, i, it) != null }
    }

    private fun startsTrigger(tokens: List<Token>, i: Int): Boolean =
        markers.any { it.type == MarkerType.TRIGGER && matchAt(tokens, i, it) != null }

    /** As [recognize], with the words that narrow the trigger to a time where its clause has them. */
    private fun read(text: String, context: RecognitionContext, single: Interpretation?): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        return if (tokens.size < 2 || tokens.size > MAX_TOKENS) null else parts(normalized, tokens, context, single)
    }

    /** The parts that the request says, whatever words it leaves out. */
    private fun parts(
        normalized: NormalizedText,
        tokens: List<Token>,
        context: RecognitionContext,
        single: Interpretation?,
    ): CompoundInterpretation? {
        val inOrder = inOrder(normalized, tokens, context, single)
        // "תזכיר לי | כשנכנסת שבת | לכבות את הדוד" in its order is a reminder of nothing, and then another action.
        val clear = inOrder != null && inOrder.steps.all(isWhole) &&
            (listOfNotNull(inOrder.trigger) + inOrder.conditions + inOrder.steps)
                .all { it.score >= config.executeThreshold }
        if (!clear || endsInValue(inOrder, normalized, tokens)) {
            lastsUntil(normalized, tokens, context, single)?.let { return it }
        }
        if (!clear) during(normalized, tokens, context, single)?.let { return it }
        val found = inOrder.takeIf { clear }
            ?: (if (lacks(single)) inside(normalized, tokens, context) else null)
            ?: inOrder
        return found?.let { eachTime(it, context) ?: it }
    }

    /**
     * [found] with the words of the request that say when it holds, and are no value of its trigger or its steps, as
     * conditions: "כשאני מגיע הביתה בלילה תדליק את הפנס" is "כשאני מגיע הביתה ואם זה בלילה…". What is done and what it
     * waits for are read without them. Words of time that no condition says ("מחר", "בשבע בערב") are
     * [CompoundInterpretation.leftOut]. Null when there are no such words, or [found] has a use for them.
     *
     * Such words are in the clause of the trigger, before the command, where only the trigger itself may take them (a
     * step takes a day or an hour that no condition says: "כשאני מגיע הביתה מחר תזכיר לי…"); at the end after "רק"; or
     * wherever [found] left them out, which costs its score. In a text of a step they are a part of it.
     */
    private fun held(
        text: String,
        context: RecognitionContext,
        found: CompoundInterpretation?,
    ): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        if (tokens.size < 2 || tokens.size > MAX_TOKENS) return null
        if (context.kinds?.containsAll(setOf(IntentKind.TRIGGER, IntentKind.CONDITION)) == false) return null
        val clause = tokens.indices.firstNotNullOfOrNull { i ->
            markers.firstNotNullOfOrNull { m -> if (m.type == MarkerType.TRIGGER) matchAt(tokens, i, m) else null }
        } ?: return null
        fun ends(k: Int) = k >= tokens.size || tokens[k].type == TokenType.PUNCT || isCommand(tokens[k]) ||
            QuestionWords.starts(tokens[k].key) || markers.any { matchAt(tokens, k, it) != null }
        val spans = HeldWhen.spans(tokens.map { t -> t.text.takeIf { t.type != TokenType.PUNCT } }, ::ends)
        // A clause that starts with a time is a trigger of its own: "כשבערב".
        if (spans.isEmpty() || spans.any { clause.token in it.start until it.to }) return null
        val clauseEnd = (clause.token + 1..tokens.size).first(::ends)
        val conditions = ArrayList<Interpretation>()
        val leftOut = ArrayList<String>()
        val out = HashSet<Int>()
        // What the words went into: values of the trigger, and steps.
        val inTrigger = HashSet<SlotValue>()
        val inSteps = HashSet<Interpretation>()
        for (span in spans) {
            val words = (span.from until span.to).map { tokens[it].text }
            val said = if (span.readable) conditionsOf(words, context) else null
            val steps = found?.steps.orEmpty().filter { step -> step.params.values.any { says(it, words) } }
            val ofTrigger = found?.trigger?.params?.values.orEmpty().filter { says(it, words) }
            if (steps.any { step -> step.params.values.any { it is SlotValue.Text && says(it, words) } }) continue
            val apart = span.only || (span.start >= clause.token && span.to <= clauseEnd)
            if (steps.isNotEmpty() && (said == null || !apart)) continue
            // The name of a place has no time in it ("לעבודה בימי חול"), and what is said may ("כשאני אומר נתראה מחר").
            if (ofTrigger.any { it is SlotValue.Text } && found?.trigger?.let(::isPlace) != true) continue
            inSteps += steps
            inTrigger += ofTrigger
            if (said != null) conditions += said else leftOut += words.joinToString(" ")
            out += span.start until span.to
        }
        if (out.isEmpty() || (found == null && leftOut.isNotEmpty())) return null
        val rest = tokens.indices.filter { it !in out }
        if (HeldWhen.namesZman(rest.filter { it in clause.token until clauseEnd }.map { tokens[it].text })) return null
        val others = without(normalized, tokens, out)
        val restOf = HebrewNormalizer.normalize(others)
        val kinds = setOf(IntentKind.ACTION, IntentKind.QUERY)
        val single = recognizeSpan(others, context.copy(kinds = kinds, maxResults = 1)).firstOrNull()
        val base = parts(restOf, Tokenizer.tokenize(restOf), context, single) ?: return null
        if (base.trigger == null) {
            val said = spans.filter { it.from in out }.map { span -> (span.from until span.to).map { tokens[it].text } }
            return heldWhile(base, found, conditions, said)
        }
        val trigger = base.trigger.takeUnless(::isTime) ?: return null
        // "כשמגיע יום שישי": without the day it waits for an hour that nobody said.
        if (trigger.missing.any { it !in found?.trigger?.missing.orEmpty() }) return null
        if (found?.trigger?.let(::isTime) == true) {
            // "כשאמא מתקשרת בין עשר בלילה לשש בבוקר" may read as only the hours: the call is what it waits for.
            val onlyHours = inTrigger.containsAll(found.trigger.params.values)
            if (!onlyHours || leftOut.isNotEmpty() || trigger.score < config.executeThreshold) return null
        }
        if (found != null) {
            val sameTrigger = trigger.toolId == found.trigger?.toolId && trigger.params == found.trigger.params
            if (!sameTrigger && inTrigger.isEmpty()) return null
            // Of "כשאני מגיע לעבודה בימי חול תזכיר לי…" the days made it a reminder that repeats.
            val sameSteps = base.steps.size == found.steps.size &&
                base.steps.zip(found.steps).all { (step, was) -> step.toolId == was.toolId || was in inSteps }
            if (!sameSteps) return null
            if (base.conditions.map { it.toolId to it.params } != found.conditions.map { it.toolId to it.params }) {
                return null
            }
            // Words that a sentence has cost nothing: the "היום" of "מה מזג האוויר היום".
            val dropped = inSteps.isEmpty() && inTrigger.isEmpty()
            if (dropped && base.score < found.score + LEFT_OUT) return null
        }
        return base.copy(
            conditions = base.conditions + conditions,
            repeat = if (found?.repeat == Repeat.ALWAYS) Repeat.ALWAYS else base.repeat,
            leftOut = leftOut,
        )
    }

    /**
     * [base], of what is so for a while ("כשאני בבית"), with the words that say when it holds too ([said]): days are a
     * condition of when it starts, and a part of the day is not ("בלילה" may come when one is home already), so it is
     * told as left out. Null when [base] is no such request, or [found] does something else.
     */
    private fun heldWhile(
        base: CompoundInterpretation,
        found: CompoundInterpretation?,
        conditions: List<Interpretation>,
        said: List<List<String>>,
    ): CompoundInterpretation? {
        if (base.kind != CompoundKind.AUTOMATION || base.conditions.isEmpty()) return null
        if (found != null && found.steps.map { it.toolId } != base.steps.map { it.toolId }) return null
        val days = conditions.size == said.size && said.all(HeldWhen::isDays)
        return if (days) {
            base.copy(conditions = base.conditions + conditions)
        } else {
            base.copy(leftOut = said.map { it.joinToString(" ") })
        }
    }

    /** The conditions that [words], when something holds, say: one, or two ("ביום שישי בערב"); null for none. */
    private fun conditionsOf(words: List<String>, context: RecognitionContext): List<Interpretation>? {
        val only = context.copy(kinds = setOf(IntentKind.CONDITION), maxResults = 1)
        fun read(phrases: List<String>) = phrases.mapNotNull { recognizeSpan(it, only).firstOrNull() }
            .filter {
                it.score >= config.executeThreshold && it.missing.isEmpty() && it.unparsed.isEmpty() &&
                    it.leftOut.isEmpty() && !emptyCondition(it)
            }.maxByOrNull { it.score }
        return HeldWhen.conditions(words).firstNotNullOfOrNull { parts ->
            parts.map(::read).takeIf { null !in it }?.filterNotNull()
        }
    }

    /** Whether [value] was read from some of [words], or from words that they are among: "עשר" of "בין שמונה לעשר". */
    private fun says(value: SlotValue, words: List<String>): Boolean {
        val said = SlotWords.words(value.raw)
        val (few, many) = if (said.size < words.size) said to words else words to said
        return few.isNotEmpty() && many.windowed(few.size).any { run ->
            run.indices.all { i ->
                val key = SlotWords.key(few[i])
                key == SlotWords.key(run[i]) || key in SlotWords.strippedReadings(run[i]) ||
                    SlotWords.key(run[i]) in SlotWords.strippedReadings(few[i])
            }
        }
    }

    /** Whether [trigger] waits for a time, which the words of time next to it are then a part of. */
    private fun isTime(trigger: Interpretation): Boolean = trigger.params.values.any {
        it is SlotValue.Time || it is SlotValue.Date || it is SlotValue.DateTime || it is SlotValue.Weekdays
    }

    private fun isPlace(trigger: Interpretation): Boolean = trigger.toolId.startsWith(PLACE_TRIGGERS)

    /** The words of the request without the tokens [out]. */
    private fun without(normalized: NormalizedText, tokens: List<Token>, out: Set<Int>): String = buildList {
        var k = 0
        while (k < tokens.size) {
            if (k in out) {
                k++
                continue
            }
            val first = k
            while (k < tokens.size && k !in out) k++
            add(normalized.originalSpan(tokens[first].start, tokens[k - 1].end))
        }
    }.joinToString(" ")

    /**
     * A request that starts with its hour and says at its end until when ([Ending.until]), read as if both were said
     * together: "כל לילה באחת עשרה תשתיק את הטלפון עד שש בבוקר" is "כל לילה באחת עשרה עד שש בבוקר | תשתיק את הטלפון".
     * Null when it is not such a request, or as one request ([single]) it reads well: "עד שש" is then a part of it.
     */
    private fun lastsUntil(
        normalized: NormalizedText,
        tokens: List<Token>,
        context: RecognitionContext,
        single: Interpretation?,
    ): CompoundInterpretation? {
        if (single != null && !lacks(single) && single.score >= config.executeThreshold) return null
        val until = Ending.until(tokens) ?: return null
        val verb = (1 until until).firstOrNull { isCommand(tokens[it]) } ?: return null
        val said = listOf(
            normalized.originalSpan(tokens[0].start, tokens[verb - 1].end),
            normalized.originalSpan(tokens[until].start, tokens.last().end),
            normalized.originalSpan(tokens[verb].start, tokens[until - 1].end),
        ).joinToString(" ")
        val together = HebrewNormalizer.normalize(said)
        return inOrder(together, Tokenizer.tokenize(together), context, null)?.takeIf { found ->
            found.trigger?.params?.containsKey(UNTIL_PARAM) == true &&
                (listOf(found.trigger) + found.steps).all { it.unparsed.isEmpty() && it.missing.isEmpty() }
        }
    }

    /**
     * Whether the "עד …" that the automation [found] ends with is a value of its last step ("תשתיק את הטלפון עד שש" is a
     * quiet until six) and not of its words ("להזכיר לי לעבוד עד שש"): then it may as well be when the trigger is over,
     * which the automation shows and puts back.
     */
    private fun endsInValue(found: CompoundInterpretation?, normalized: NormalizedText, tokens: List<Token>): Boolean {
        val until = Ending.until(tokens) ?: return false
        val said = normalized.originalSpan(tokens[until].start, tokens.last().end)
        return found?.trigger != null &&
            found.steps.last().params.values.none { it is SlotValue.Text && said in it.raw }
    }

    /**
     * A request that says during what it is so ([Ending.during]), at its start or at its end: "בזמן פגישות תשתיק את
     * הטלפון". It is an automation with that condition and no trigger, as "כשאני בפגישה תשתיק את הטלפון" is. Null when
     * the words are no clear condition, or as one request ([single]) it reads well.
     */
    private fun during(
        normalized: NormalizedText,
        tokens: List<Token>,
        context: RecognitionContext,
        single: Interpretation?,
    ): CompoundInterpretation? {
        if (single != null && !lacks(single) && single.score >= config.executeThreshold) return null
        if (context.kinds?.contains(IntentKind.CONDITION) == false) return null
        val at = if (Ending.startsDuring(tokens)) 0 else Ending.during(tokens) ?: return null
        val verb = if (at == 0) (2 until tokens.size).firstOrNull { isCommand(tokens[it]) } ?: return null else 0
        fun read(from: Int, to: Int, kinds: Set<IntentKind>): Interpretation? = recognizeSpan(
            normalized.originalSpan(tokens[from].start, tokens[to - 1].end),
            context.copy(kinds = kinds, maxResults = 1),
        )
            .firstOrNull()
            ?.takeIf { it.score >= config.executeThreshold && it.unparsed.isEmpty() && it.missing.isEmpty() }
        val clause = read(at, if (at == 0) verb else tokens.size, setOf(IntentKind.CONDITION)) ?: return null
        val to = if (at == 0) tokens.size else at
        val step = read(verb, to, setOf(IntentKind.ACTION, IntentKind.QUERY)) ?: return null
        return CompoundInterpretation(
            kind = CompoundKind.AUTOMATION,
            conditions = listOf(clause),
            steps = listOf(step),
            repeat = Repeat.ALWAYS,
            score = (clause.score + step.score) / 2 - config.splitPenalty,
            marked = true,
            said = listOf(normalized.originalSpan(tokens[verb].start, tokens[to - 1].end)),
        )
    }

    /**
     * [found], a condition of now with one step that repeats, as an automation: the condition of "כל יום בשמונה תזכיר לי
     * לקחת כדור אם אני בבית" is asked each day at eight, and not once, when the reminder is set. Null when it is something
     * else, or the step does not say when as a trigger would.
     */
    private fun eachTime(found: CompoundInterpretation, context: RecognitionContext): CompoundInterpretation? {
        if (found.kind != CompoundKind.IMMEDIATE || found.conditions.isEmpty()) return null
        val step = found.steps.singleOrNull() ?: return null
        val repeats = step.params.values.any { it is SlotValue.Weekdays }
        // "כל שעה" is no value of a reminder: it lacks when.
        if (!repeats && step.missing.isEmpty()) return null
        val normalized = HebrewNormalizer.normalize(found.said.single())
        val tokens = Tokenizer.tokenize(normalized)
        // Of "כל בוקר | בשבע תזכיר לי", the clause is not all of when: it has to say the hour and the days of the step.
        val times = times(step)
        fun CompoundInterpretation.sayWhen() = trigger?.let { !repeats || times(it) == times } == true
        val repeated = inside(normalized, tokens, context)?.takeIf { it.sayWhen() }
            ?: inOrder(normalized, tokens, context, null)?.takeIf { it.sayWhen() }
            ?: return null
        return repeated.copy(
            conditions = found.conditions,
            repeat = if (repeats) Repeat.ALWAYS else repeated.repeat,
            score = minOf(repeated.score, found.score),
            marked = true,
        )
    }

    /** The days and the hours in [reading]: what a reminder that repeats and the trigger at the same times have alike. */
    private fun times(reading: Interpretation): Set<Any> = reading.params.values.mapNotNullTo(HashSet()) {
        when (it) {
            is SlotValue.Weekdays -> it.days
            is SlotValue.Time -> it.time
            else -> null
        }
    }

    /** The parts of the request one after the other, or null when [single] is a better reading. */
    private fun inOrder(
        normalized: NormalizedText,
        tokens: List<Token>,
        context: RecognitionContext,
        single: Interpretation?,
    ): CompoundInterpretation? {
        val analysis = analyze(tokens)
        if (analysis.cuts.isEmpty()) return null
        val plan = bestPlan(normalized, tokens, analysis, context)?.takeUnless(::repeatsOnce) ?: return null
        val usesMarker = plan.segments.any { it.role != Role.ACTION && it.role != Role.UNMARKED }
        if (!usesMarker) {
            if (single != null && namesAfterComma(plan, single)) return null
            // A plain sequence, or a trigger clause without a marker, must beat the single reading, unless every part
            // and every cut is clear. The cut of a clause without a marker never is.
            val swallowed = single?.mayBeSeveral == true
            // An item that holds a command reads well whatever comes in it: what comes after it is what has to be clear.
            val judged = if (swallowed) plan.segments.drop(1) else plan.segments
            val strong = judged.all { it.interpretation.score >= config.executeThreshold } &&
                plan.cuts.all { it.hard } && !(swallowed && judged.any { isNoCommand(tokens, it) })
            if (!strong && single != null && plan.score <= single.score && !fills(plan, single)) return null
        }
        return build(plan, analysis.repeat, tokens, normalized, SameDay(context.now))
    }

    /**
     * Whether what comes after the comma in [plan] is the name of what is before it, and no second request: of "תבטלו את
     * התזכורת, להתקשר לרופא" the first part alone would cancel whichever reminder is next. So it is when all of it is a
     * clear request of the same tool ([single]), with a name that the first part leaves out. An "ו" or "ואז" still starts
     * another request.
     */
    private fun namesAfterComma(plan: Plan, single: Interpretation): Boolean {
        if (plan.cuts.singleOrNull()?.type != CutType.PUNCT || plan.segments.size != 2 ||
            single.mayBeSeveral
        ) {
            return false
        }
        val first = plan.segments.first().interpretation
        return first.toolId == single.toolId && first.params.isEmpty() && single.score >= config.executeThreshold &&
            single.missing.isEmpty() && single.unparsed.isEmpty() && single.params.values.any { it is SlotValue.Text }
    }

    /**
     * Whether [plan] is once to start what repeats: of "תזכיר לי כל ערב להתפלל | עשרים דקות לפני השקיעה" the clause says
     * when it is every evening, and not when to set a reminder of every evening.
     */
    private fun repeatsOnce(plan: Plan): Boolean = plan.segments.any { it.role == Role.UNMARKED } &&
        plan.segments.any { s ->
            s.role == Role.ACTION && s.interpretation.params.values.any { it is SlotValue.Weekdays }
        }

    /**
     * Whether the trigger clause of [plan], which has no marker, says what [single] lacks or left out: as one request
     * "תזכיר לי להתפלל כל יום עשרים דקות לפני השקיעה" is a reminder without a time.
     */
    private fun fills(plan: Plan, single: Interpretation): Boolean = lacks(single) &&
        plan.segments.any { it.role == Role.UNMARKED && it.interpretation.missing.isEmpty() }

    private fun lacks(single: Interpretation?): Boolean =
        single != null && (single.missing.isNotEmpty() || single.unparsed.isNotEmpty())

    /**
     * A request with its trigger inside, right after its verb: "תזכיר לי | כל יום עשרים דקות לפני השקיעה | להתפלל",
     * "תזכיר לי | כשנכנסת שבת | לכבות את הדוד". What is to be done is the rest without the clause. It is looked for only
     * when the whole as one request lacks a value or left one out ("תזכיר לי כל יום בשמונה לקחת כדור" has a tool of its
     * own), or has a condition too ([eachTime]). The clause and the rest have to be clear, and lack nothing but a time, which the trigger says.
     */
    private fun inside(
        normalized: NormalizedText,
        tokens: List<Token>,
        context: RecognitionContext,
    ): CompoundInterpretation? {
        if (!hasTriggers || context.kinds?.contains(IntentKind.TRIGGER) == false) return null
        val verb = tokens.indices.take(MAX_WORDS_BEFORE_VERB + 1).firstOrNull { isCommand(tokens[it]) } ?: return null
        var from = verb + 1
        while (from < tokens.size && tokens[from].key in forMe) from++
        if (from >= tokens.size - 1) return null
        val marker = markers.filter { it.type == MarkerType.TRIGGER }.firstNotNullOfOrNull { matchAt(tokens, from, it) }
        val start = marker ?: Pos(from, 0)
        val whole = insideWhole(tokens)
        val clauses = (start.token + 1..tokens.size).mapNotNull { end ->
            if (end in whole || tokens[end - 1].type == TokenType.PUNCT) return@mapNotNull null
            clause(normalized, tokens, start, end, marked = marker != null, context)?.let { it to end }
        }
        for ((trigger, end) in clauses.sortedWith(compareBy({ -it.first.score }, { -it.second }))) {
            val head = normalized.originalSpan(tokens[0].start, tokens[from - 1].end)
            // "תעיר אותי | כל יום שעה לפני הנץ": what to do may be all said before the clause.
            val rest = (end until tokens.size).firstOrNull { tokens[it].type != TokenType.PUNCT }
            val action = if (rest ==
                null
            ) {
                head
            } else {
                "$head ${normalized.originalSpan(tokens[rest].start, tokens.last().end)}"
            }
            val kinds = setOf(IntentKind.ACTION, IntentKind.QUERY)
            val step = recognizeSpan(action, context.copy(kinds = kinds, maxResults = 1)).firstOrNull() ?: continue
            if (step.score < config.executeThreshold || step.unparsed.isNotEmpty() || !isWhole(step)) continue
            if (saysOnlyPartOfDay(trigger) &&
                step.params.values.any { it is SlotValue.DateTime && !it.dayOnly }
            ) {
                continue
            }
            val again = (from until end).any { tokens[it].key in recurring }
            return CompoundInterpretation(
                kind = CompoundKind.AUTOMATION,
                trigger = trigger,
                steps = listOf(step),
                repeat = if (again) Repeat.ALWAYS else Repeat.ONCE,
                score = (trigger.score + step.score) / 2 - config.splitPenalty,
                marked = marker != null,
                said = listOf(action),
            )
        }
        return null
    }

    /**
     * Whether [trigger] is at the usual hour of a part of the day, which is no hour when another is said: of "תזכיר לי כל
     * ערב להתפלל עשרים דקות לפני השקיעה", "כל ערב" says only how often.
     */
    private fun saysOnlyPartOfDay(trigger: Interpretation): Boolean = trigger.params.values.any {
        it is SlotValue.Time && SlotWords.words(it.raw).let { w -> HebrewTimes.periodAt(w, 0)?.second == w.size }
    }

    /**
     * The tokens that no clause without a marker starts at or ends before, for they go on with what the word before them
     * says: the clause of "כל ערב שבת להדליק" is no "כל ערב", the one of "כשנכנסת שבת לכבות" no "כשנכנסת", and the one of
     * "להתפלל כל יום עשרים דקות לפני השקיעה" is neither "לפני השקיעה" nor "עשרים דקות לפני השקיעה". And "כל יום שישי 20
     * דקות לפני הסעודה" is no "כל יום שישי 20", which is eight in the evening.
     */
    private fun insideWhole(tokens: List<Token>): Set<Int> {
        val words = tokens.map { it.text }
        val zmanim = ZmanTimes.phrases(words)
        val lengths = words.indices.mapNotNull { i ->
            HebrewDurations.parsePrefix(words, i)?.let { i + 1 until it.end }
        }
        return (1 until words.size).filterTo(HashSet()) { k ->
            lengths.any { k in it } || zmanim.any { k in it && (k > it.first || afterRepeat(words, k)) } ||
                HolyDayEve.isAt(words, k - 1) || HolyDayEve.goesOnAt(words, k)
        }
    }

    /** Whether the words before the one at [k] say which days something repeats on: "כל יום | בשקיעה". */
    private fun afterRepeat(words: List<String>, k: Int): Boolean =
        (maxOf(0, k - MAX_REPEAT_WORDS) until k).any { MeaningfulWords.isRepeat(words.subList(it, k)) }

    /** The trigger that the words from [start] to [end] say all by themselves, clearly and whole; null when they do not. */
    private fun clause(
        normalized: NormalizedText,
        tokens: List<Token>,
        start: Pos,
        end: Int,
        marked: Boolean,
        context: RecognitionContext,
    ): Interpretation? {
        if ((start.token until end).any { tokens[it].key in negations }) return null
        val said = normalized.originalSpan(tokens[start.token].startOf(start.offset), tokens[end - 1].end)
        val text = withMidnight(said, tokens)
        return recognizeSpan(text, context.copy(kinds = setOf(IntentKind.TRIGGER), maxResults = READINGS)).firstOrNull {
            it.score >= config.executeThreshold && it.missing.isEmpty() && it.unparsed.isEmpty() &&
                (marked || saysWhen(tokens, start.token, end, it))
        }
    }

    /**
     * A clause that says when, with the whole name of a "חצות" that a prayer elsewhere in the request ([tokens]) tells: of
     * "תזכיר לי קריאת שמע | כל יום עשרים דקות לפני חצות" it is by "חצות הלילה".
     */
    private fun withMidnight(clause: String, tokens: List<Token>): String =
        ZmanTimes.midnight(tokens.map { it.text })?.let { ZmanTimes.named(clause.split(' '), it).joinToString(" ") }
            ?: clause

    private class Analysis(val cuts: List<Cut>, val ignored: Set<Int>, val repeat: Boolean)

    private fun analyze(tokens: List<Token>): Analysis {
        val cuts = ArrayList<Cut>()
        val ignored = HashSet<Int>()
        val clauseStarts = ArrayList<Pos>()
        var repeat = false
        var i = 0
        while (i < tokens.size) {
            // Before the markers: "אחרי שעה" is not "אחרי ש" and a word.
            val waited = waitAt(tokens, i, afterTrigger = cuts.any { it.type == CutType.TRIGGER })
            if (waited != null) {
                // "ואחרי חמש דקות תכבה": the wait is a step of its own, and the command after it another.
                cuts += Cut(i, Pos(i, waited.offset), CutType.SEQUENCE, Role.ACTION, hard = true)
                if (waited.end < tokens.size) {
                    cuts += Cut(waited.end, waited.next, CutType.SEQUENCE, Role.ACTION, hard = true)
                }
                i = waited.next.token
                continue
            }
            val hits = markers.mapNotNull { m -> matchAt(tokens, i, m)?.let { m to it } }
            if (hits.any { it.first.type == MarkerType.REPEAT }) repeat = true
            val main = hits.firstOrNull { it.first.type != MarkerType.REPEAT }
            val repeatOnly = hits.firstOrNull { it.first.type == MarkerType.REPEAT }
            if (main != null) {
                val (m, hit) = main
                when (m.type) {
                    MarkerType.SEQUENCE -> cuts += if (goesOnWithCondition(cuts, tokens, i, hit.token)) {
                        Cut(i, hit, CutType.AND, Role.CONDITION, hard = false)
                    } else {
                        Cut(i, hit, CutType.SEQUENCE, Role.ACTION, hard = true)
                    }

                    MarkerType.THEN -> cuts += Cut(i, hit, CutType.THEN, Role.ACTION, hard = true)

                    MarkerType.TRIGGER -> {
                        cuts += Cut(i, hit, CutType.TRIGGER, Role.TRIGGER, hard = true)
                        clauseStarts += hit
                    }

                    MarkerType.CONDITION -> {
                        cuts += Cut(i, hit, CutType.CONDITION, Role.CONDITION, hard = true)
                        clauseStarts += hit
                    }

                    MarkerType.UNLESS -> {
                        cuts += Cut(i, hit, CutType.CONDITION, Role.UNLESS, hard = true)
                        clauseStarts += hit
                    }

                    MarkerType.REPEAT -> Unit
                }
                i = if (hit.offset == 0) hit.token else hit.token + 1
                continue
            }
            if (repeatOnly != null && repeatOnly.second.offset == 0) {
                // "תמיד", "כל פעם": not part of any segment.
                for (k in i until repeatOnly.second.token) ignored += k
                i = repeatOnly.second.token
                continue
            }
            val t = tokens[i]
            when {
                t.type == TokenType.PUNCT && t.text in BOUNDARY_PUNCT && i > 0 && i + 1 < tokens.size -> {
                    cuts += Cut(i, Pos(i + 1, 0), CutType.PUNCT, Role.ACTION, hard = startsCommand(tokens[i + 1].key))
                }

                t.type == TokenType.WORD && i > 0 && t.key.length >= 3 && t.key[0] == 'ו' -> {
                    val rest = t.key.substring(1)
                    when {
                        // "ולא", "ואין": one more thing that is not so ("לא שבת ולא חג"), not a new command.
                        // After "כש" it is a condition: "כשאני יוצא מהבית ואין וויפי".
                        rest in negations -> if (cuts.lastOrNull()?.type == CutType.TRIGGER &&
                            goesOnWithCondition(cuts, tokens, i, i)
                        ) {
                            cuts += Cut(i, Pos(i, 1), CutType.AND, Role.CONDITION, hard = false)
                        }

                        rest in commandForms -> cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = true)

                        goesOnWithCondition(cuts, tokens, i, i) ->
                            cuts += Cut(i, Pos(i, 1), CutType.AND, Role.CONDITION, hard = false)

                        rest in infinitives || rest in startWords ->
                            cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = false)
                    }
                }
            }
            i++
        }
        // A trigger or condition clause has no end marker: any later word boundary up to the next clear cut may end
        // it. A cut that only might start a new part does not stop it: in "אם יש וויפי תדליק" the ו of "וויפי" could
        // be "and" before a word a template starts with, and the clause still runs past it.
        val explicit = cuts.toList()
        val whole = insideWhole(tokens)
        fun implicitCuts(from: Int, until: Int) {
            for (k in from + 1 until until) {
                if (tokens[k].type == TokenType.PUNCT || tokens[k - 1].type == TokenType.PUNCT) continue
                if (k in whole) continue
                // Templates start with "בערב" and "ביום" too, and of "כל יומיים בשמונה | בערב תזכיר לי" that is no command.
                val command = startsCommand(tokens[k].key) && !WhenWords.isFirst(tokens[k].text)
                cuts += Cut(k, Pos(k, 0), CutType.IMPLICIT, Role.ACTION, hard = command)
            }
        }
        for (start in clauseStarts) {
            val next = explicit.filter { it.end > start.token && it.hard }.minOfOrNull { it.end }
            implicitCuts(start.token, next ?: tokens.size)
        }
        // A request has one trigger: with a trigger marker ("כשאני…") it is that clause.
        if (hasTriggers &&
            explicit.none { it.type == CutType.TRIGGER }
        ) {
            unmarkedClauses(tokens, explicit, cuts, whole, ::implicitCuts)
        }
        cuts.sortWith(compareBy({ it.end }, { it.type.ordinal }))
        return Analysis(cuts.distinctBy { Triple(it.end, it.next, it.role) }, ignored, repeat)
    }

    /**
     * How long to wait before the next step: the words from [offset] of a token to [end], and the command after them
     * from [next].
     */
    private class Wait(val offset: Int, val end: Int, val next: Pos)

    /**
     * A wait between steps that starts at token [i], or null: a word of [WAITS] ("אחרי", "ואחרי", "בעוד") and up to
     * [MAX_WAIT_WORDS] words, one of them a unit of time, and then a command, or the end of a request that has two
     * commands already ("תדליק ותכבה אותו אחרי דקה"), or one [afterTrigger] ("כשאני מגיע הביתה תדליק אותו אחרי דקה").
     */
    private fun waitAt(tokens: List<Token>, i: Int, afterTrigger: Boolean): Wait? {
        if (i == 0 || tokens[i].type != TokenType.WORD) return null
        val key = tokens[i].key
        val offset = if (key !in WAITS && key.startsWith("ו") && key.substring(1) in WAITS) 1 else 0
        if (key.substring(offset) !in WAITS) return null
        var unit = false
        for (k in i + 1..minOf(tokens.size, i + 1 + MAX_WAIT_WORDS)) {
            val token = tokens.getOrNull(k)
            val comma = token != null && token.type == TokenType.PUNCT
            val command = if (comma) k + 1 else k
            val next = tokens.getOrNull(command)
            when {
                next == null -> {
                    val enough = commands(tokens, i) >= if (afterTrigger) 1 else 2
                    return if (unit && enough) Wait(offset, k, Pos(tokens.size, 0)) else null
                }

                unit && startsCommand(next.key) -> return Wait(offset, k, Pos(command, 0))

                comma -> return null
            }
            if (token != null && token.key in UNITS) unit = true
        }
        return null
    }

    /** How many commands there are before token [end]: the first word, and each "ו" + a command verb. */
    private fun commands(tokens: List<Token>, end: Int): Int = (0 until end).count { k ->
        val key = tokens[k].key
        key in commandForms || (k > 0 && key.startsWith("ו") && key.substring(1) in commandForms)
    }

    /**
     * Trigger clauses without a marker: one that starts the request ("כל יום בשבע | תעביר לשקט", a [CutType.LEAD] cut
     * before the first word), and one that ends it ("תעביר לשקט | כל לילה באחת עשרה", a [CutType.TAIL] cut). A leading
     * clause runs up to the first clear cut, so a comma inside it ("בכל ערב שבת, שעה לפני הדלקת נרות, תזכיר…") does not
     * end it; a trailing one is at most [MAX_TAIL_WORDS] words, after the last of the [explicit] cuts.
     *
     * Neither starts with a command verb: "תחבר את האוזניות ותדליק את הפנס" asks for two things, even though "תחבר" is
     * one letter away from the "מחבר" of a trigger ("כשאני מחבר אוזניות"), which fuzzy matching forgives.
     */
    private fun unmarkedClauses(
        tokens: List<Token>,
        explicit: List<Cut>,
        cuts: MutableList<Cut>,
        whole: Set<Int>,
        implicitCuts: (Int, Int) -> Unit,
    ) {
        if (explicit.none { it.end == 0 } && !isCommand(tokens[0])) {
            cuts += Cut(0, Pos(0, 0), CutType.LEAD, Role.UNMARKED, hard = false)
            implicitCuts(0, explicit.filter { it.hard }.minOfOrNull { it.end } ?: tokens.size)
        }
        val after = explicit.maxOfOrNull { it.next.token } ?: 1
        for (k in maxOf(after, 1, tokens.size - MAX_TAIL_WORDS) until tokens.size) {
            if (tokens[k].type == TokenType.PUNCT || isCommand(tokens[k]) || k in whole) continue
            cuts += Cut(k, Pos(k, 0), CutType.TAIL, Role.UNMARKED, hard = false)
        }
    }

    /** Whether [token] is a verb that asks the assistant to do something: "תחבר", "חבר", "לחבר", "ותחבר". */
    private fun isCommand(token: Token): Boolean {
        if (token.type != TokenType.WORD) return false
        val key = token.key
        val bare = if (key.length > 3 && key[0] == 'ו') key.substring(1) else key
        return key in commandForms || key in infinitives || bare in commandForms || bare in infinitives
    }

    private fun startsCommand(key: String): Boolean = key in commandForms || key in startWords

    /** Whether the word that [segment] starts with is one more item, and no command: "ספר" of "ספר לרשימת הקניות". */
    private fun isNoCommand(tokens: List<Token>, segment: Segment): Boolean {
        val first = HebrewNormalizer.key(tokens[segment.start.token].text.substring(segment.start.offset))
        return segment.interpretation.params.values.any { value ->
            value is SlotValue.Text && Tokenizer.tokenize(value.value).firstOrNull()?.key == first
        }
    }

    /** Where the marker's content starts when [m] matches at token [i], or null. A leading ו is allowed. */
    private fun matchAt(tokens: List<Token>, i: Int, m: Marker): Pos? {
        var j = i
        for ((k, key) in m.keys.withIndex()) {
            val t = tokens.getOrNull(j) ?: return null
            if (t.key != key && !(k == 0 && t.key == "ו$key")) return null
            j++
        }
        val g = m.glued ?: return if (j > i) Pos(j, 0) else null
        val t = tokens.getOrNull(j) ?: return null
        val vav = m.keys.isEmpty()
        if (t.type == TokenType.PROCLITIC && (t.key == g || (vav && t.key == "ו$g"))) {
            return if (j + 1 < tokens.size) Pos(j + 1, 0) else null
        }
        if (t.type != TokenType.WORD) return null
        val prefix = when {
            t.key.startsWith(g) -> g
            vav && t.key.startsWith("ו$g") -> "ו$g"
            else -> return null
        }
        if (t.key.length - prefix.length < 2 || !t.text.startsWith(prefix)) return null
        // "אחרי שבת", "אחרי שמונה": the letter is the word's own.
        if (!vav && t.key in STARTS_WITH_SHIN) return null
        return Pos(j, prefix.length)
    }

    private fun bestPlan(
        normalized: NormalizedText,
        tokens: List<Token>,
        analysis: Analysis,
        context: RecognitionContext,
    ): Plan? {
        val cuts = analysis.cuts
        val mandatory = cuts.filter { it.type == CutType.TRIGGER || it.type == CutType.CONDITION }
        val memo = HashMap<Triple<Pos, Int, Role>, Interpretation?>()
        var best: Plan? = null

        /** The part from [start] to [end] without the ignored words and punctuation at its ends; null if none is left. */
        fun trim(start: Pos, end: Int): Pair<Pos, Int>? {
            var s = start
            var e = end
            while (s.token < e &&
                (s.offset == 0 && (s.token in analysis.ignored || tokens[s.token].type == TokenType.PUNCT))
            ) {
                s = Pos(s.token + 1, 0)
            }
            while (e > s.token && (e - 1 in analysis.ignored || tokens[e - 1].type == TokenType.PUNCT)) e--
            return if (e > s.token) s to e else null
        }

        /** The part from [s] to [e], which [segment] keeps. */
        fun read(s: Pos, e: Int, role: Role, negation: Negation): Interpretation? {
            // The clause without its negation words: "זה לא שבת" is recognized as "זה שבת", and "לא שבת ולא חג"
            // as "שבת או חג", which is what it says is not so.
            val parts = ArrayList<String>()
            var k = s.token
            while (k < e) {
                when (k) {
                    in negation.drop -> k++

                    in negation.or -> {
                        parts += OR
                        k++
                    }

                    else -> {
                        val first = k
                        while (k < e && k !in negation.drop && k !in negation.or) k++
                        val a = if (first == s.token) tokens[first].startOf(s.offset) else tokens[first].start
                        parts += normalized.originalSpan(a, tokens[k - 1].end)
                    }
                }
            }
            val said = parts.joinToString(" ")
            if (said.isBlank()) return null
            val text = if (role == Role.ACTION) said else withMidnight(said, tokens)
            val kinds = when {
                negation.negated -> setOf(IntentKind.CONDITION)
                role == Role.ACTION -> setOf(IntentKind.ACTION, IntentKind.QUERY)
                role == Role.UNMARKED -> setOf(IntentKind.TRIGGER)
                else -> setOf(IntentKind.TRIGGER, IntentKind.CONDITION)
            }
            val allowed = context.kinds?.let { kinds intersect it } ?: kinds
            if (allowed.isEmpty()) return null
            // Without a marker only a clear trigger makes a clause: "בשבע" alone is not one.
            // And a clause that is mostly about something else is none: "כשיורד גשם" is not when the battery falls.
            val threshold = when (role) {
                Role.UNMARKED -> config.executeThreshold
                Role.ACTION -> config.suggestThreshold
                else -> maxOf(config.suggestThreshold, CLAUSE)
            }
            val readings = recognizeSpan(text, context.copy(kinds = allowed, maxResults = READINGS))
                .filter { it.score >= threshold && (role != Role.UNMARKED || saysWhen(tokens, s.token, e, it)) }
            return marked(readings, role)
                ?.takeIf { !emptyCondition(it) }
                ?.takeIf { role != Role.ACTION || !runsByDefault(it) }
                ?.takeIf { !negation.inside || saidWith(said, it, context.copy(kinds = allowed)) }
                ?.let { if (negation.negated) it.copy(negated = true) else it }
        }

        fun segment(start: Pos, end: Int, role: Role): Interpretation? {
            val (s, e) = trim(start, end) ?: return EMPTY
            return memo.cached(Triple(s, e, role)) {
                if (memo.size >= MAX_PARTS) return@cached null
                negation(tokens, s, e, role)?.let { read(s, e, role, it) }
                    // "כשאין אינטרנט" and "כשאני לא בבית" are no trigger of the opposite, and say what is not so: the
                    // engine starts it when that is over.
                    ?: negation(tokens, s, e, Role.CONDITION)
                        ?.takeIf { role == Role.TRIGGER && it.negated }
                        ?.let { read(s, e, role, it) }
                        ?.takeIf { it.score >= config.executeThreshold && it.missing.isEmpty() }
            }
        }

        val referMemo = HashMap<List<Any>, Interpretation?>()

        /** The words of the part from [start] to [end], without the ignored words and punctuation at its ends. */
        fun words(start: Pos, end: Int): IntRange? {
            var s = start.token
            var e = end
            while (s < e && (s in analysis.ignored || tokens[s].type == TokenType.PUNCT)) s++
            while (e > s && (e - 1 in analysis.ignored || tokens[e - 1].type == TokenType.PUNCT)) e--
            return if (e > s) s until e else null
        }

        /**
         * The action part from [start] to [end] read with its object pronoun standing for what [previous] acted on:
         * "תכבי אותו" after "תדליק את הפנס" is read as "תכבי את הפנס". Which words of the previous part that is is not
         * known, so every run of up to [MAX_OBJECT_WORDS] words after its verb is tried ("טיימר", "טיימר לעשר דקות",
         * "דקות"…), and the best clear reading wins. Null when the part has no pronoun after a verb, or no reading is
         * clear.
         */
        fun referring(previous: Segment, start: Pos, end: Int): Interpretation? {
            val range = words(start, end) ?: return null
            val said = range.firstOrNull { k ->
                tokens[k].type == TokenType.WORD && tokens[k].key in pronouns && !(k == start.token && start.offset > 0)
            }
            // "ואחרי שעה תכבה": a command alone is about the same thing, as if "אותו" were said.
            val bare = said == null && range.first == range.last && isCommand(tokens[range.first])
            val pronoun = said ?: if (bare) range.last + 1 else return null
            if (pronoun == range.first) return null
            negation(tokens, start, end, Role.ACTION) ?: return null
            return referMemo.cached(listOf(previous.start, previous.end, start, end)) {
                val before = words(previous.start, previous.end) ?: return@cached null
                // The previous part's verb is its first word; what it acted on comes after it.
                val after = (before.first + 1..before.last).filter { tokens[it].type == TokenType.WORD }
                    .take(MAX_OBJECT_WORDS)
                val objects = after.indices.flatMap { i ->
                    (i until after.size).map { j -> after[i] to after[j] }
                }.filter { (a, b) -> tokens[a].key != objectMarker && tokens[b].key != objectMarker }
                    .map { (a, b) -> normalized.originalSpan(tokens[a].start, tokens[b].end) }
                    .distinct()
                if (objects.isEmpty()) return@cached null
                val from = when (range.first) {
                    start.token -> tokens[start.token].startOf(start.offset)
                    else -> tokens[range.first].start
                }
                val head = normalized.originalSpan(
                    from,
                    if (bare) tokens[range.last].end else tokens[pronoun].start,
                ).trim()
                val tail = if (pronoun < range.last) {
                    normalized.originalSpan(tokens[pronoun + 1].start, tokens[range.last].end).trim()
                } else {
                    ""
                }
                val kinds = setOf(IntentKind.ACTION, IntentKind.QUERY)
                val allowed = context.kinds?.let { kinds intersect it } ?: kinds
                if (allowed.isEmpty()) return@cached null
                objects.mapNotNull { thing ->
                    val text = listOf(head, "$OBJECT_MARKER $thing", tail).filter { it.isNotEmpty() }.joinToString(" ")
                    recognizeSpan(text, context.copy(kinds = allowed, maxResults = 1)).firstOrNull()
                }.filter { it.score >= config.executeThreshold && (!bare || turnsBack(previous.interpretation, it)) }
                    .maxWithOrNull(compareBy({ it.score }, { it.toolId == previous.interpretation.toolId }))
            }
        }

        /**
         * The action part from [start] to [end] with the person that [previous] named in place of the "לה" after its
         * verb: "ותגיד לה שאני מאחר" after "תתקשר לאמא" is read as "תגיד לאמא שאני מאחר". Null when the previous part
         * names no one, or several people, or the reading is not clear.
         */
        fun toPerson(previous: Segment, start: Pos, end: Int): Interpretation? {
            val range = words(start, end) ?: return null
            val pronoun = range.first + 1
            if (pronoun > range.last || tokens[pronoun].key !in personPronouns) return null
            val person = previous.interpretation.params.values.filterIsInstance<SlotValue.Entity>()
                .singleOrNull { it.type == SlotType.CONTACT }?.query ?: return null
            negation(tokens, start, end, Role.ACTION) ?: return null
            return referMemo.cached(listOf(person, start, end)) {
                val allowed = context.kinds?.let { setOf(IntentKind.ACTION) intersect it } ?: setOf(IntentKind.ACTION)
                if (allowed.isEmpty()) return@cached null
                val from = when (range.first) {
                    start.token -> tokens[start.token].startOf(start.offset)
                    else -> tokens[range.first].start
                }
                val head = normalized.originalSpan(from, tokens[pronoun].start).trim()
                val tail = if (pronoun < range.last) {
                    normalized.originalSpan(tokens[pronoun + 1].start, tokens[range.last].end).trim()
                } else {
                    ""
                }
                recognizeSpan("$head ל$person $tail".trim(), context.copy(kinds = allowed, maxResults = 1))
                    .firstOrNull()?.takeIf { it.score >= config.executeThreshold }
            }
        }

        val carriedMemo = HashMap<List<Any>, Interpretation?>()

        /**
         * The action part from [start] to [end], which has no verb of its own, read with the one of [previous]: the
         * "בלוטוס" of "תכבה וויפי ובלוטוס" is "תכבה בלוטוס", and not the name alone, which turns over whatever it is
         * now. Null when it starts with a command, the previous part does not, or the reading is not clear.
         */
        fun carried(previous: Segment, start: Pos, end: Int): Interpretation? {
            val range = words(start, end) ?: return null
            val first = tokens[range.first]
            val from = if (range.first == start.token) start.offset else 0
            val said = first.key.drop(from)
            if (first.type != TokenType.WORD || said in commandForms || said in infinitives) return null
            if (QuestionWords.starts(said)) return null
            val lead = words(previous.start, previous.end)?.first ?: return null
            // A thing between the two that was not read ("הבלוטוס והוויפי והמיקום") would be left out without a word.
            if (!isCommand(tokens[lead]) || previous.interpretation.score < config.executeThreshold) return null
            negation(tokens, start, end, Role.ACTION) ?: return null
            return carriedMemo.cached(listOf(previous.start, previous.end, start, end)) {
                val allowed = context.kinds?.let { setOf(IntentKind.ACTION) intersect it } ?: setOf(IntentKind.ACTION)
                if (allowed.isEmpty()) return@cached null
                val verb = tokens[lead].startOf(if (lead == previous.start.token) previous.start.offset else 0)
                val text = normalized.originalSpan(verb, tokens[lead].end) + " " +
                    normalized.originalSpan(first.startOf(from), tokens[range.last].end)
                recognizeSpan(text, context.copy(kinds = allowed, maxResults = 1)).firstOrNull()
                    ?.takeIf { it.score >= config.executeThreshold && isWhole(it) && it.unparsed.isEmpty() }
                    // Only things of the phone: "תזכיר לי לקנות חלב וביצים" is one reminder.
                    ?.takeIf { it.params.isNotEmpty() && it.params.values.all { value -> value is SlotValue.Enum } }
            }
        }

        /**
         * Whether the trigger clause without a marker in [segments] belongs to a question next to it: "מה מזג האוויר |
         * בשבע בערב". Not when it comes again and again ("כל יום בשבע"), nor when it comes first and the assistant is
         * then told what to do ("בשבע בבוקר | תגיד לי…").
         */
        fun isHourOfQuestion(segments: List<Segment>): Boolean {
            val i = segments.indexOfFirst { it.role == Role.UNMARKED }
            val clause = segments[i]
            if (analysis.repeat || recurs(tokens, clause)) return false
            val asked = segments.getOrNull(if (i == 0) 1 else i - 1)?.takeIf { it.role == Role.ACTION } ?: return false
            val first = words(asked.start, asked.end)?.first?.let { tokens[it] } ?: return false
            if (QuestionWords.starts(first.key)) return true
            return kindOf(asked.interpretation.toolId) == IntentKind.QUERY && !(i == 0 && isCommand(first))
        }

        /**
         * Whether the clause without a marker in [segments] is only the day of an hour that a step says: "תעיר אותי בשבע |
         * מחר בבוקר" is an alarm of tomorrow at seven, and nothing to do tomorrow at eight.
         */
        fun isDayOfHour(segments: List<Segment>): Boolean {
            val i = segments.indexOfFirst { it.role == Role.UNMARKED }.takeIf { it >= 0 } ?: return false
            if (analysis.repeat || recurs(tokens, segments[i])) return false
            // Before several steps it says when all of them are: "מחר בעשר תדליק את הפנס ותעיר אותי בשבע".
            val step = if (i > 0) segments[i - 1] else segments.singleOrNull { it.role == Role.ACTION } ?: return false
            return step.role == Role.ACTION && step.interpretation.params.values.any {
                it is SlotValue.Time || (it is SlotValue.DateTime && !it.dayOnly)
            }
        }

        var ways = 0

        fun evaluate(chosen: List<Cut>) {
            ways++
            val parts = ArrayList<Triple<Pos, Int, Role>>(chosen.size + 1)
            var start = Pos(0, 0)
            var role = Role.ACTION
            for (k in 0..chosen.size) {
                parts += Triple(start, if (k < chosen.size) chosen[k].end else tokens.size, role)
                if (k < chosen.size) {
                    start = chosen[k].next
                    role = chosen[k].role
                }
            }
            // A plan of one part is the request itself, never a compound one.
            if (parts.count { (s, e, _) -> trim(s, e) != null } < 2) return
            // The clauses first: they are read against the few trigger and condition tools, and when one is not read
            // the plan fails before its actions, the costly part, are read at all.
            if (parts.any { (s, e, r) -> r != Role.ACTION && segment(s, e, r) == null }) return
            val segments = ArrayList<Segment>()
            for ((s, e, r) in parts) {
                val own = segment(s, e, r)
                val previous = segments.lastOrNull { it.role == Role.ACTION && !it.isWait }
                val toPerson = if (r == Role.ACTION && previous != null) toPerson(previous, s, e) else null
                val referred = if (r == Role.ACTION && previous != null) referring(previous, s, e) else null
                val carried =
                    if (r == Role.ACTION && previous != null && referred == null) carried(previous, s, e) else null
                val interpretation = when {
                    toPerson != null -> toPerson
                    carried != null && (own == null || carried.score >= own.score) -> carried
                    referred == null -> own
                    own == null -> referred
                    referred.toolId != own.toolId && referred.score >= own.score -> referred
                    else -> own
                }
                if (interpretation == null) return
                if (interpretation !== EMPTY) segments += Segment(s, e, r, interpretation)
            }
            if (segments.size < 2 || segments.size > config.maxSegments) return
            if (segments.none { it.role == Role.ACTION && !it.isWait }) return
            // A wait said after what waits comes before it: "תדליק ותכבה אותו | אחרי דקה".
            if (segments.last().isWait) {
                val at = segments.size - 2
                val others = segments.count { it.role == Role.ACTION && !it.isWait }
                val triggered = segments.any { it.role == Role.TRIGGER }
                if (others < (if (triggered) 1 else 2) || segments[at].role != Role.ACTION ||
                    segments[at].isWait
                ) {
                    return
                }
                segments.add(at, segments.removeAt(segments.size - 1))
            }
            // Without a marker, the split itself is a guess: every part must be clear, not only the trigger, and lack
            // nothing. A time left over at the end of a sequence ("ותכוון חדש לשש וחצי") is the last step's, not a
            // trigger, and so is the hour of a question.
            if (segments.any { it.role == Role.UNMARKED } &&
                (
                    segments.any { it.interpretation.score < config.executeThreshold } ||
                        segments.any { it.role == Role.ACTION && !isWhole(it.interpretation) } ||
                        isHourOfQuestion(segments)
                    )
            ) {
                return
            }
            if (isDayOfHour(segments)) return
            if (segments.count { it.role != Role.ACTION && kindOf(it.interpretation.toolId) == IntentKind.TRIGGER } >
                1
            ) {
                return
            }
            val mean = segments.sumOf { it.interpretation.score } / segments.size
            val score = mean - config.splitPenalty * (segments.size - 1)
            val rank = score - COMMAND_IN_TEXT * segments.sumOf { commandsInText(tokens, it) } -
                COMMAND_IN_TEXT * cuts.count { cut -> cut !in chosen && segments.any { isInName(cut, it) } }
            // A copy: choose() goes on changing the list after this plan is kept.
            val plan = Plan(segments, chosen.toList(), score, rank)
            if (best?.let { plan.isBetterThan(it) } != false) best = plan
        }

        // Choose cut subsets in order; mandatory cuts are always taken. Implicit cuts only end a clause.
        val maxCuts = config.maxSegments + 1
        fun choose(from: Int, chosen: MutableList<Cut>) {
            if (memo.size >= MAX_PARTS || ways > MAX_WAYS) return
            if (from == cuts.size) {
                if (chosen.containsAll(mandatory)) evaluate(chosen)
                return
            }
            val cut = cuts[from]
            if (chosen.lastOrNull()?.type == CutType.TAIL) {
                // The clause after a trailing cut runs to the end of the request.
                if (cut !in mandatory) choose(from + 1, chosen)
                return
            }
            if (cut in mandatory) {
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
                return
            }
            // Skip this cut.
            choose(from + 1, chosen)
            // Take it.
            if (chosen.size < maxCuts &&
                (chosen.isEmpty() || chosen.last().end < cut.end || cut.type == CutType.LEAD)
            ) {
                if (cut.type == CutType.IMPLICIT && !closesClause(chosen)) return
                if (cut.type == CutType.LEAD && chosen.isNotEmpty()) return
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
            }
        }
        choose(0, ArrayList())
        return best
    }

    /**
     * Whether an "and" at token [at] goes on with the clause before it, and [next], what comes after it, is one more
     * condition: "אם אני בבית ואחרי עשר בלילה תשתיק…". Nothing was asked for yet since "אם" or "כש", and nothing is there.
     */
    private fun goesOnWithCondition(cuts: List<Cut>, tokens: List<Token>, at: Int, next: Int): Boolean {
        val clause = cuts.lastOrNull { it.role != Role.ACTION } ?: return false
        if (cuts.last() !== clause || clause.role !in setOf(Role.CONDITION, Role.TRIGGER)) return false
        fun commands(k: Int) = tokens[k].key.let { it in commandForms || it in infinitives }
        return next < tokens.size && !commands(next) && (clause.next.token until at).none(::commands)
    }

    /**
     * How a part is said: [negated], the tokens of its negation word, which its reading leaves out ([drop]), and of the
     * ones that join another thing to it ("ולא"), which it reads as "או" ([or]).
     */
    private class Negation(
        val negated: Boolean,
        val drop: Set<Int> = emptySet(),
        val or: Set<Int> = emptySet(),
        /** The word is inside a trigger clause, which is read only when it is a part of what happens ([saidWith]). */
        val inside: Boolean = false,
    )

    /**
     * Whether the negation word of the trigger clause [said] is a part of what happens and not its opposite: without it
     * the clause is another trigger than [reading], which is a clear one, or none. "מתקשר מספר לא מוכר" is, and so is
     * "אמא מתקשרת ולא עניתי"; "אמא לא מתקשרת" is not.
     */
    private fun saidWith(said: String, reading: Interpretation, context: RecognitionContext): Boolean {
        if (reading.score < config.executeThreshold || reading.missing.isNotEmpty()) return false
        // "אמא מתקשרת ולא עניתי" too, whose word is joined to what comes before it.
        val without = said.split(' ').filterNot { word ->
            HebrewNormalizer.key(word).let { it in negations || it.removePrefix("ו") in negations }
        }.joinToString(" ")
        if (without.isBlank()) return false
        return recognizeSpan(without, context.copy(maxResults = 1)).firstOrNull()?.toolId != reading.toolId
    }

    /**
     * Whether the part from [s] to [e] with [role] is said in the negative, or null when it cannot be read: a part that
     * starts with a negation word ("ואל תדליק", "לא להדליק") would be read as its own opposite, a trigger clause
     * ("כשאני לא בבית") says something that happens and is not read in the negative, unless the word is a part of what
     * happens ("כשמתקשר מספר לא מוכר", [saidWith]), and neither is the clause of an
     * unless marker ("אלא אם זה לא שבת"). A condition clause is negated by one negation word ("זה לא שבת"), or by one
     * for each thing it names ("לא שבת ולא חג"); a clause that mixes the two ("שבת ולא חג") is not read, and neither is
     * one where the word ends the clause or comes before a command, since then it is the command's ("אם זה שבת אל
     * תדליק").
     */
    private fun negation(tokens: List<Token>, s: Pos, e: Int, role: Role): Negation? {
        val bare = ArrayList<Int>()
        val joined = ArrayList<Int>()
        for (k in s.token until e) {
            val token = tokens[k]
            if (token.type != TokenType.WORD) continue
            val inside = k == s.token && s.offset > 0
            val key = if (inside) HebrewNormalizer.key(token.text.substring(s.offset)) else token.key
            when {
                key in negations -> bare += k
                key.length > 1 && key[0] == 'ו' && key.substring(1) in negations -> joined += k
            }
        }
        val first = (bare + joined).minOrNull() ?: return Negation(negated = role == Role.UNLESS)
        val last = (bare + joined).max()
        return when (role) {
            Role.ACTION -> if (first == s.token) null else Negation(negated = false)

            Role.CONDITION -> {
                val one = bare.size == 1 && bare[0] == first
                // "אם זה שבת אל תדליק": a negation before a command is the command's, not the condition's.
                val command = (bare + joined).any { k ->
                    tokens.getOrNull(k + 1)?.key?.let { it in commandForms || it in infinitives } == true
                }
                if (one && last < e - 1 && !command) {
                    Negation(negated = true, drop = bare.toSet(), or = joined.toSet())
                } else {
                    null
                }
            }

            // "כשמתקשר מספר לא מוכר": only when the word is not the clause's own, which its reading tells.
            Role.TRIGGER -> if (first == s.token || last == e - 1) null else Negation(negated = false, inside = true)

            Role.UNLESS, Role.UNMARKED -> null
        }
    }

    /**
     * Whether the words from token [first] to token [end], a trigger clause without a marker, say when to act, and
     * [reading] says what happens then.
     */
    private fun saysWhen(tokens: List<Token>, first: Int, end: Int, reading: Interpretation): Boolean {
        val words = (first until end).filter { tokens[it].type != TokenType.PUNCT }.map { tokens[it].text }
        val before = (first - 1 downTo maxOf(0, first - 2)).takeWhile { tokens[it].type != TokenType.PUNCT }
            .map { tokens[it].text }.reversed()
        return !leavesOutItem(reading) && UnmarkedClause.saysWhen(words, before, reading)
    }

    /**
     * The commands inside the free text that the clause [segment] ends with, after its first word: "תכבה" in "לילה טוב
     * תכבה את", and none in "תדליק אור", which can be what is said.
     */
    private fun commandsInText(tokens: List<Token>, segment: Segment): Int {
        if (segment.role == Role.ACTION) return 0
        // The words that a text must start with are the template's: in "בקניון תעבירו" the free one is only "תעבירו".
        val free = segment.interpretation.specificity?.let { it.freeWords + if (it.headed > 0) 1 else 0 } ?: 0
        return (segment.start.token until segment.end).filter { tokens[it].type != TokenType.PUNCT }
            .takeLast(free).drop(1).count { tokens[it].key in commandForms }
    }

    /**
     * Whether the free text that the clause [segment] ends with took in one more condition, which [cut] starts: "הבית
     * ואני בשיחה" as the name of a place, in "כשאני יוצא מהבית ואני בשיחה".
     */
    private fun isInName(cut: Cut, segment: Segment): Boolean {
        if (cut.type != CutType.AND || segment.role == Role.ACTION) return false
        val free = segment.interpretation.specificity?.freeWords ?: 0
        return cut.end < segment.end && cut.end > segment.end - free && cut.end > segment.start.token
    }

    /** Whether [segment]'s own words say that it comes again and again: "כל יום בשבע", "בכל ערב שבת". */
    private fun recurs(tokens: List<Token>, segment: Segment): Boolean =
        (segment.start.token until segment.end).any { tokens[it].key in recurring }

    /**
     * The reading of a clause after [role]'s marker, out of [readings] (best first): a trigger after a trigger marker
     * whenever one reads it, a condition after a condition marker when it is at most [CONDITION_MARGIN] below the best.
     */
    private fun marked(readings: List<Interpretation>, role: Role): Interpretation? {
        val best = readings.firstOrNull() ?: return null
        return when (role) {
            Role.TRIGGER -> readings.firstOrNull { kindOf(it.toolId) == IntentKind.TRIGGER }

            Role.CONDITION -> readings.firstOrNull {
                kindOf(it.toolId) == IntentKind.CONDITION && it.score >= best.score - CONDITION_MARGIN
            }

            else -> null
        } ?: best
    }

    /**
     * A condition read without any param, by a template that cannot do without one: "אם היום תדליק" is not "אם היום
     * {days}" with no days, it says no condition at all. The template matched only its leading words ("היום", "זה"),
     * and its slot was left out. A template with no slot of its own ("<battery> חלשה") needs none.
     */
    private fun emptyCondition(reading: Interpretation): Boolean =
        reading.params.isEmpty() && kindOf(reading.toolId) == IntentKind.CONDITION && needsSlot(reading)

    /** Whether [next] does something else with what [previous] acted on: "תכבה" after "תדליק את הפנס". */
    private fun turnsBack(previous: Interpretation, next: Interpretation): Boolean {
        fun items(reading: Interpretation) =
            reading.params.mapNotNull { (name, value) -> (value as? SlotValue.Enum)?.let { name to it.id } }.toSet()
        return next.toolId == previous.toolId && items(next).isNotEmpty() && items(next) != items(previous)
    }

    /** An implicit cut must directly follow a trigger or condition cut, or the start of a leading clause. */
    private fun closesClause(chosen: List<Cut>): Boolean = when (chosen.lastOrNull()?.type) {
        CutType.TRIGGER, CutType.CONDITION, CutType.AND, CutType.LEAD -> true
        else -> false
    }

    private fun build(
        plan: Plan,
        repeat: Boolean,
        tokens: List<Token>,
        normalized: NormalizedText,
        sameDay: SameDay,
    ): CompoundInterpretation {
        var trigger: Interpretation? = null
        val conditions = ArrayList<Interpretation>()
        val steps = ArrayList<Interpretation>()
        var triggerMarker = false
        var recurs = repeat
        for (s in plan.segments) {
            when (s.role) {
                Role.ACTION -> steps += s.interpretation

                Role.TRIGGER, Role.CONDITION, Role.UNLESS, Role.UNMARKED -> {
                    if (s.role == Role.TRIGGER) triggerMarker = true
                    if (kindOf(s.interpretation.toolId) == IntentKind.TRIGGER) {
                        trigger = s.interpretation
                        if (recurs(tokens, s)) recurs = true
                    } else {
                        conditions += s.interpretation
                    }
                }
            }
        }
        val automation = trigger != null || repeat || triggerMarker
        val said = plan.segments.filter { it.role == Role.ACTION }.map { s ->
            normalized.originalSpan(tokens[s.start.token].startOf(s.start.offset), tokens[s.end - 1].end)
        }
        return CompoundInterpretation(
            kind = if (automation) CompoundKind.AUTOMATION else CompoundKind.IMMEDIATE,
            trigger = trigger,
            conditions = conditions,
            // A question about a day is no plan for it: "מה יש לי מחר ותזכיר לי בתשע…".
            steps = if (automation || steps.any { kindOf(it.toolId) != IntentKind.ACTION }) {
                steps
            } else {
                steps.zip(said, sameDay::of)
            },
            repeat = if (recurs && automation) Repeat.ALWAYS else Repeat.ONCE,
            score = plan.score,
            marked = repeat || plan.segments.any { it.role != Role.ACTION && it.role != Role.UNMARKED },
            said = said,
        )
    }

    private companion object {
        /** What may come between a clause and what to do ("כשאני מגיע הביתה אז תדליק"). */
        const val SO = "אז"

        /** The value for [key], computed once: a null one too, which getOrPut would compute again on every call. */
        inline fun <K, V> HashMap<K, V?>.cached(key: K, compute: () -> V?): V? {
            if (containsKey(key)) return get(key)
            return compute().also { put(key, it) }
        }

        val BOUNDARY_PUNCT = setOf(",", ".", "?", "!", ";", "،")
        val EMPTY = Interpretation(toolId = "", params = emptyMap(), score = 1.0)

        /** What "ולא" joins in a negated clause: "לא שבת ולא חג" is "שבת או חג". */
        const val OR = "או"

        /** The object pronouns a later part refers back with: "ואז תכבי אותו". */
        val PRONOUNS = listOf("אותו", "אותה", "אותם", "אותן")

        /** The words that a later part refers to a person with: "ותגיד לה", "ותתקשר אליו". */
        val PERSON_PRONOUNS = listOf("לו", "לה", "להם", "להן", "אליו", "אליה", "אליהם", "אליהן")

        val FOR_ME = listOf("לי", "לנו", "אותי", "אותנו")

        /** What comes between one thing for a while and the next. */
        val THEN: List<List<String>> = listOf(
            listOf("ואז"),
            listOf("ואחר", "כך"),
            listOf("אחר", "כך"),
            listOf("ואחרי", "זה"),
            listOf("ואחרי", "כן"),
        ).map { it.map(HebrewNormalizer::key) }

        /** How many times may narrow a trigger: "ביום שישי" and "בערב". */
        const val MAX_TIMES = 2

        /** The kinds of a request of one part. */
        val SINGLE = setOf(IntentKind.ACTION, IntentKind.QUERY)

        /** What a condition starts with: "זה בלילה". */
        const val IT_IS = "זה"

        /** The triggers of a place, whose name is any words. */
        const val PLACES = "trigger.place"

        /** The tool of a wait between the steps (ADR-0027), which is no action by itself. */
        const val WAIT_TOOL = "steps.wait"

        /** The tools of core.music and core.device that play, and what stops both. */
        const val PLAY_TOOL = "music.play"
        const val MEDIA_TOOL = "media.control"
        const val STOP_PLAYING = "תעצור את המוזיקה"

        /** The triggers of places (core.automation.device), some of which take a name that is not known yet. */
        const val PLACE_TRIGGERS = "trigger.place."

        /** What words that were left out cost a reading, at the least. */
        const val LEFT_OUT = 0.005

        /** The tool that puts back what the steps before it changed. */
        const val RESTORE_TOOL = "steps.restore"

        /** Times that start with the letter of "אחרי ש…", "לפני ש…". */
        val STARTS_WITH_SHIN: Set<String> = setOf(
            "שבת", "שבתות", "שבוע", "שבועיים", "שבועות", "שעה", "שעתיים", "שעות", "שנה", "שנתיים", "שניה", "שנייה",
            "שניות", "שקיעה", "שחרית", "שיעור", "שני", "שלישי", "שישי", "שביעי", "שתיים", "שתים", "שלוש", "שלושה",
            "שש", "שישה", "ששה", "שבע", "שבעה", "שמונה",
        ).mapTo(mutableSetOf(), HebrewNormalizer::key)

        /** The words that start a wait between steps, "אחרי חמש דקות". */
        val WAITS: Set<String> = setOf(
            "אחרי",
            "לאחר",
            "כעבור",
            "בעוד",
            "תוך",
        ).mapTo(mutableSetOf(), HebrewNormalizer::key)
        val UNITS: Set<String> = setOf(
            "שניה", "שנייה", "שניות", "דקה", "דקות", "דקותיים", "שעה", "שעתיים", "שעות", "רבע", "רגע",
        ).mapTo(mutableSetOf(), HebrewNormalizer::key)

        /** "אחרי שעה ועשרים וחמש דקות". */
        const val MAX_WAIT_WORDS = 5

        /** How many words may come before the verb of a request ("בבקשה תזכיר לי", "אפשר להזכיר לי"). */
        const val MAX_WORDS_BEFORE_VERB = 2

        /** The most words that say on which days something repeats: "בימים ראשון, שלישי וחמישי". */
        const val MAX_REPEAT_WORDS = 6

        /** What a definite object comes after, and what the pronoun is replaced with in front of it: "את הפנס". */
        const val OBJECT_MARKER = "את"

        /** How many words after the previous part's verb a pronoun may stand for ("טיימר לעשר דקות"). */
        const val MAX_OBJECT_WORDS = 4

        /** The most words a trigger clause without a marker at the end of a request has ("כל יום ראשון בשבע וחצי"). */
        const val MAX_TAIL_WORDS = 8

        /** How many readings of a clause after a marker are weighed, so that the marker can choose its kind. */
        const val READINGS = 5

        /**
         * How far below the best reading a condition after a condition marker may be and still be the clause: a state
         * read by a trigger and a condition alike scores alike, while a change ("יורדת") leaves a condition's words
         * short by more.
         */
        const val CONDITION_MARGIN = 0.03

        /** What a command inside the free text of a clause costs a way to cut the request, in rank only. */
        const val COMMAND_IN_TEXT = 0.1

        /** The param of a trigger tool that says until when it lasts. */
        const val UNTIL_PARAM = "until"

        /** The param of a tool that says for how long. */
        const val DURATION_PARAM = "duration"

        /** What a trigger or a condition clause scores at least. */
        const val CLAUSE = 0.7

        const val MAX_PARTS = 80
        const val MAX_TOKENS = 45
        const val MAX_WAYS = 20_000

        /** Ranks this close are about the same: the hour before a command makes its reading no better. */
        const val NEAR = 0.02

        /** Ranks this close are the same. */
        const val TIE = 1e-9
    }
}
